// Clang's coverage instrumentation sets one flag per branch of the recompiled code. Once per
// game frame this takes the flags, packs them into bits and clears them: the models flicker
// from one frame to the next, so two frames must never share a sample.
//
// trace.bin: "XTRC", u32 branches, u32 samples, u32 bytes per sample, then one u32 code
// offset in libmain.so per branch, then per sample (oldest first) a u32 local time of day
// in ms and the bits.

#include "trace.h"

#if defined(__ANDROID__) && defined(XIII_TRACE)

#include <dlfcn.h>
#include <sys/time.h>
#include <unistd.h>

#include <atomic>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <mutex>
#include <string>
#include <thread>
#include <utility>
#include <vector>

#include "ffxiii_pch.h"  // REX_LOAD_*: guest memory reads

#include <fmt/format.h>

#include <rex/cvar.h>
#include <rex/hook.h>
#include <rex/logging.h>

// The function that presents a frame (the only caller of VdSwap).
REX_EXTERN(__imp__sub_826CF990);
// Draws the parts of one model, leaving out those its flags say are not to be seen.
REX_EXTERN(__imp__sub_827E7BB8);
// The octree of the objects in a scene: update once a frame, search for what a view sees,
// list all, insert, remove, rebuild one node.
REX_EXTERN(__imp__sub_827ECFE8);
REX_EXTERN(__imp__sub_827EE960);
REX_EXTERN(__imp__sub_827EEB98);
REX_EXTERN(__imp__sub_827ECCB8);
REX_EXTERN(__imp__sub_827ECDA0);
REX_EXTERN(__imp__sub_827EE110);

REXCVAR_DEFINE_BOOL(trace_map_lock, false, "Trace", "Let one thread at a time use an octree")
    .lifecycle(rex::cvar::Lifecycle::kHotReload);

namespace {

// Plain pointers: the init calls below run before any constructor in this file would.
bool* g_flags_begin;
bool* g_flags_end;
const uintptr_t* g_pcs_begin;
const uintptr_t* g_pcs_end;

constexpr uint32_t kSamples = 1800;  // a minute at 30 frames a second

std::mutex g_mutex;
std::vector<uint8_t> g_bits;
std::vector<uint32_t> g_times;
uint32_t g_next, g_count, g_sample_bytes;

uint32_t LocalTimeOfDayMs() {
  timeval now;
  gettimeofday(&now, nullptr);
  tm local;
  localtime_r(&now.tv_sec, &local);
  return uint32_t((local.tm_hour * 3600 + local.tm_min * 60 + local.tm_sec) * 1000 +
                  now.tv_usec / 1000);
}

// The game's threads keep running. A flag set between the read and the clear is lost for
// this sample, which does not matter for code that runs every frame.
void Sample() {
  const size_t flags = size_t(g_flags_end - g_flags_begin);
  uint8_t* out = g_bits.data() + size_t(g_next) * g_sample_bytes;
  size_t i = 0;
  for (; i + 8 <= flags; i += 8) {
    uint64_t eight;
    std::memcpy(&eight, g_flags_begin + i, 8);
    *out++ = uint8_t((eight * 0x0102040810204080ull) >> 56);
    if (eight) std::memset(g_flags_begin + i, 0, 8);
  }
  if (i < flags) {
    uint8_t last = 0;
    for (size_t bit = 0; i + bit < flags; ++bit) {
      if (g_flags_begin[i + bit]) last |= uint8_t(1u << bit);
      g_flags_begin[i + bit] = false;
    }
    *out = last;
  }
  g_times[g_next] = LocalTimeOfDayMs();
  g_next = (g_next + 1) % kSamples;
  if (g_count < kSamples) ++g_count;
}

// What became of the model parts seen since the last frame: the first test each one failed.
std::atomic<uint32_t> g_models, g_parts, g_no_bit25, g_no_352, g_no_144, g_no_visible, g_no_enabled,
    g_drawn;

// While no frame has been presented for a while, files/stall exists: a script on the device
// watches for it and dumps every thread.
constexpr char kStallFile[] = "/sdcard/Android/data/io.github.xiiidroid/files/stall";
std::atomic<uint32_t> g_frames;
std::atomic<int64_t> g_last_frame_ms;

int64_t MonotonicMs() {
  timespec now;
  clock_gettime(CLOCK_MONOTONIC, &now);
  return int64_t(now.tv_sec) * 1000 + now.tv_nsec / 1000000;
}

void WatchForStalls() {
  bool stalled = false;
  int64_t started = 0;
  for (;;) {
    timespec wait = {0, 50 * 1000 * 1000};
    nanosleep(&wait, nullptr);
    const int64_t last = g_last_frame_ms;
    const bool now_stalled = g_frames > 300 && MonotonicMs() - last > 600;
    if (now_stalled && !stalled) {
      started = last;
      if (std::FILE* file = std::fopen(kStallFile, "w")) std::fclose(file);
      REXLOG_WARN("trace: no frame for 600 ms");
    } else if (!now_stalled && stalled) {
      std::remove(kStallFile);
      REXLOG_WARN("trace: frames again after {} ms", last - started);
    }
    stalled = now_stalled;
  }
}

void LogParts() {
  const uint32_t parts = g_parts.exchange(0);
  if (!parts) return;
  REXLOG_WARN("trace parts: {} models, {} parts: {} drawn, {} no25, {} no352, {} no144, {} not40, {} not20",
              g_models.exchange(0), parts, g_drawn.exchange(0), g_no_bit25.exchange(0),
              g_no_352.exchange(0), g_no_144.exchange(0), g_no_visible.exchange(0),
              g_no_enabled.exchange(0));
}

struct MapEvent {
  char kind;
  uint32_t tree, entries, mask, matching, result;
  uint32_t flags_before, flags_after, content_before, content_after;
  float box[6];
  pid_t thread;
  int64_t start_us, end_us;
  std::string detail;
};

std::mutex g_map_mutex;
std::recursive_mutex g_map_use;
std::vector<MapEvent> g_map_events[3];  // this frame, the last one and the one before
uint32_t g_map_models[3];
int64_t g_map_logged_ms;

int64_t MonotonicUs() {
  timespec now;
  clock_gettime(CLOCK_MONOTONIC, &now);
  return int64_t(now.tv_sec) * 1000000 + now.tv_nsec / 1000;
}

float LoadFloat(uint8_t* base, uint32_t address) {
  const uint32_t bits = REX_LOAD_U32(address);
  float value;
  std::memcpy(&value, &bits, sizeof value);
  return value;
}

MapEvent BeginMapEvent(char kind, uint32_t tree, uint32_t mask, uint8_t* base) {
  MapEvent e{};
  e.kind = kind;
  e.tree = tree;
  e.mask = mask;
  e.entries = REX_LOAD_U32(tree + 280);
  const uint32_t root = REX_LOAD_U32(tree + 260);
  if (root) {
    e.flags_before = REX_LOAD_U32(root + 108);
    e.content_before = REX_LOAD_U32(root + 112);
    for (uint32_t i = 0; i < 6; ++i) e.box[i] = LoadFloat(base, root + (i / 3) * 16 + (i % 3) * 4);
  }
  e.thread = gettid();
  e.start_us = MonotonicUs();
  return e;
}

void EndMapEvent(MapEvent& e, uint8_t* base) {
  e.end_us = MonotonicUs();
  const uint32_t root = REX_LOAD_U32(e.tree + 260);
  if (root) {
    e.flags_after = REX_LOAD_U32(root + 108);
    e.content_after = REX_LOAD_U32(root + 112);
  }
  // Only small trees: the scenery's has thousands of entries.
  const uint32_t entries = REX_LOAD_U32(e.tree + 280), list = REX_LOAD_U32(e.tree + 264);
  if (root && list && entries && entries <= 64 && (e.kind == 'S' || e.kind == 'U' || e.kind == 'R')) {
    for (uint32_t i = 0; i < entries; ++i) {
      const uint32_t object = REX_LOAD_U32(list + i * 12), key = REX_LOAD_U32(list + i * 12 + 4);
      const uint32_t flags = object ? REX_LOAD_U32(object + 160) : 0;
      if ((flags & e.mask) == e.mask) ++e.matching;
      if (object) {
        e.detail += fmt::format(" {:x}:{:x}:{:x}:({:.1f},{:.1f},{:.1f})", object, key, flags,
                                LoadFloat(base, object + 144), LoadFloat(base, object + 148),
                                LoadFloat(base, object + 152));
      }
    }
    e.detail += " | slots";
    for (uint32_t i = 0; i < 8; ++i) {
      const uint32_t child = REX_LOAD_U32(root + 40 + i * 4);
      e.detail += child ? fmt::format(" node({:x},{:x})", REX_LOAD_U32(child + 104),
                                      REX_LOAD_U32(child + 112))
                        : fmt::format(" {:x}", REX_LOAD_U32(root + 72 + i * 4));
    }
  }
  std::lock_guard<std::mutex> lock(g_map_mutex);
  if (g_map_events[0].size() < 400) g_map_events[0].push_back(std::move(e));
}

// Two frames ago looked like this one and the frame between them did not: write out all three.
void CheckMapEvents(uint32_t models) {
  std::vector<MapEvent> frames[3];
  {
    std::lock_guard<std::mutex> lock(g_map_mutex);
    g_map_models[0] = models;
    const auto near = [](uint32_t a, uint32_t b) { return a > b ? a - b <= 2 : b - a <= 2; };
    if (near(g_map_models[0], g_map_models[2]) && !near(g_map_models[0], g_map_models[1]) &&
        g_map_models[1] && g_map_models[2] && MonotonicMs() - g_map_logged_ms > 4000) {
      g_map_logged_ms = MonotonicMs();
      for (int i = 0; i < 3; ++i) frames[i] = g_map_events[i];
    }
    g_map_events[2] = std::move(g_map_events[1]);
    g_map_events[1] = std::move(g_map_events[0]);
    g_map_events[0].clear();
    g_map_models[2] = g_map_models[1];
    g_map_models[1] = g_map_models[0];
  }
  for (int i = 2; i >= 0; --i) {
    if (frames[i].empty()) continue;
    REXLOG_WARN("trace map: frame -{}, lock {}", i, REXCVAR_GET(trace_map_lock));
    for (const MapEvent& e : frames[i]) {
      REXLOG_WARN(
          "trace map: -{} {} tree {:x} t{} {}..{} us, {} entries, mask {:x}: {} match, {} found; "
          "root flags {:x}>{:x} content {:x}>{:x} box ({:.1f},{:.1f},{:.1f})..({:.1f},{:.1f},{:.1f}){}",
          i, e.kind, e.tree, e.thread, e.start_us % 10000000, e.end_us % 10000000, e.entries, e.mask,
          e.matching, e.result, e.flags_before, e.flags_after, e.content_before, e.content_after,
          e.box[0], e.box[1], e.box[2], e.box[3], e.box[4], e.box[5], e.detail);
    }
  }
}

uint32_t ListSize(uint32_t tree, uint8_t* base) {
  return (REX_LOAD_U32(tree + 296 + 16) - REX_LOAD_U32(tree + 296 + 12)) / 4;
}

void TraceMapCall(char kind, uint32_t mask, bool count, PPCFunc* original, PPCContext& ctx,
                  uint8_t* base) {
  std::unique_lock<std::recursive_mutex> use(g_map_use, std::defer_lock);
  if (REXCVAR_GET(trace_map_lock)) use.lock();
  MapEvent e = BeginMapEvent(kind, ctx.r3.u32, mask, base);
  original(ctx, base);
  e.result = count ? ListSize(e.tree, base) : ctx.r3.u32;
  EndMapEvent(e, base);
}

}  // namespace

extern "C" REX_FUNC(sub_827ECFE8) { TraceMapCall('U', 0, false, __imp__sub_827ECFE8, ctx, base); }
extern "C" REX_FUNC(sub_827EE960) {
  TraceMapCall('S', ctx.r5.u32, true, __imp__sub_827EE960, ctx, base);
}
extern "C" REX_FUNC(sub_827EEB98) {
  TraceMapCall('L', ctx.r4.u32, true, __imp__sub_827EEB98, ctx, base);
}
extern "C" REX_FUNC(sub_827ECCB8) { TraceMapCall('I', 0, false, __imp__sub_827ECCB8, ctx, base); }
extern "C" REX_FUNC(sub_827ECDA0) { TraceMapCall('X', 0, false, __imp__sub_827ECDA0, ctx, base); }
extern "C" REX_FUNC(sub_827EE110) { TraceMapCall('R', 0, false, __imp__sub_827EE110, ctx, base); }

extern "C" REX_FUNC(sub_827E7BB8) {
  const uint32_t model = ctx.r3.u32;
  if (model) {
    const uint32_t count = REX_LOAD_U32(model + 128), list = REX_LOAD_U32(model + 132);
    ++g_models;
    for (uint32_t i = 0; i < count && i < 512; ++i) {
      const uint32_t part = REX_LOAD_U32(list + i * 4);
      if (!part) continue;
      ++g_parts;
      const uint32_t flags = REX_LOAD_U8(part + 358);
      if (!(REX_LOAD_U8(part + 25) & 0x80)) ++g_no_bit25;
      else if (!REX_LOAD_U32(part + 352)) ++g_no_352;
      else if (!REX_LOAD_U32(part + 144)) ++g_no_144;
      else if (!(flags & 0x40)) ++g_no_visible;
      else if (!(flags & 0x20)) ++g_no_enabled;
      else ++g_drawn;
    }
  }
  __imp__sub_827E7BB8(ctx, base);
}

extern "C" REX_FUNC(sub_826CF990) {
  CheckMapEvents(g_models);
  LogParts();
  g_last_frame_ms = MonotonicMs();
  ++g_frames;
  {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_sample_bytes) Sample();
  }
  __imp__sub_826CF990(ctx, base);
}

extern "C" void __sanitizer_cov_bool_flag_init(bool* begin, bool* end) {
  if (begin != end && !g_flags_begin) {
    g_flags_begin = begin;
    g_flags_end = end;
  }
}

extern "C" void __sanitizer_cov_pcs_init(const uintptr_t* begin, const uintptr_t* end) {
  if (begin != end && !g_pcs_begin) {
    g_pcs_begin = begin;
    g_pcs_end = end;
  }
}

namespace xiii {

void StartTrace() {
  const size_t flags = size_t(g_flags_end - g_flags_begin);
  // The table holds a (code address, flags) pair per branch.
  if (!flags || size_t(g_pcs_end - g_pcs_begin) != flags * 2) {
    REXLOG_ERROR("trace: {} flags but {} table entries, not tracing", flags,
                 size_t(g_pcs_end - g_pcs_begin) / 2);
    return;
  }
  std::lock_guard<std::mutex> lock(g_mutex);
  const uint32_t bytes = uint32_t((flags + 7) / 8);
  g_bits.resize(size_t(kSamples) * bytes);
  g_times.resize(kSamples);
  g_sample_bytes = bytes;
  REXLOG_WARN("trace: watching {} branches", flags);
  std::remove(kStallFile);
  std::thread(WatchForStalls).detach();
}

void DumpTrace() {
  if (!g_sample_bytes) return;
  Dl_info info;
  if (!dladdr(reinterpret_cast<const void*>(&LocalTimeOfDayMs), &info)) return;
  const uintptr_t base = reinterpret_cast<uintptr_t>(info.dli_fbase);
  std::FILE* file = std::fopen("/sdcard/Android/data/io.github.xiiidroid/files/trace.bin", "wb");
  if (!file) {
    REXLOG_ERROR("trace: cannot write trace.bin");
    return;
  }
  std::lock_guard<std::mutex> lock(g_mutex);
  const uint32_t branches = uint32_t(g_flags_end - g_flags_begin);
  const uint32_t header[] = {branches, g_count, g_sample_bytes};
  std::fwrite("XTRC", 1, 4, file);
  std::fwrite(header, sizeof(uint32_t), 3, file);
  for (uint32_t i = 0; i < branches; ++i) {
    const uint32_t offset = uint32_t(g_pcs_begin[size_t(i) * 2] - base);
    std::fwrite(&offset, sizeof offset, 1, file);
  }
  for (uint32_t i = 0; i < g_count; ++i) {
    const uint32_t at = (g_next + kSamples - g_count + i) % kSamples;
    std::fwrite(&g_times[at], sizeof(uint32_t), 1, file);
    std::fwrite(g_bits.data() + size_t(at) * g_sample_bytes, 1, g_sample_bytes, file);
  }
  std::fclose(file);
  REXLOG_WARN("trace: wrote {} samples", g_count);
}

}  // namespace xiii

#endif
