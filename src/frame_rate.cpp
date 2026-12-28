// 60 frames a second (ffxiii_fps=60, which the app sets unless 30 is chosen). At 30, the game's own
// rate, every function here behaves as it was.
//
// The game paces itself. Its main loop (sub_827287C0) writes the frame rate it wants, always 29.97,
// into its frame pacer, and sub_827256D0 turns that into vertical blanks per frame:
// int(refresh / wanted + 0.5) = 2. The swap callback (sub_827B1060) sets the blank to wait for, and
// the vertical blank callback (sub_827B10E0) wakes the main thread there. The step the game then
// takes is measured between the last two wakes (sub_82725970), so it follows the real frame rate.
// Asking for 59.94 in the pacer alone lifts the lock; the game's own setting stays at 29.97, which
// scripts and the movie player also read.
//
// Where the limiter is, that the step is measured, that movies stay at 30, and the
// loading budget come from fnxf_xiii by recomp-nx (https://github.com/recomp-nx/fnxf_xiii, GPL-3.0):
// app/src/renut_engine/frame_interval.cpp, gpu/d3d/hooks/device.cpp
// (sub_82725970) and fnxf_xiii_slot_wait_diag.cpp (sub_821F1FE0). Raising the pacer's request and the
// guard against a step of 0 come from ff13-lr-recomp (GPL-3.0), src/lr_hooks.cpp, whose
// sub_82ABCF38 / sub_82ABD218 do the same job in Lightning Returns. Rewritten for this project.

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstring>
#include <functional>
#include <utility>

#include <rex/cvar.h>
#include <rex/hook.h>
#include <rex/logging.h>

#include "movies.h"
#include "thread_cores.h"

REXCVAR_DEFINE_INT32(ffxiii_fps, 30, "Game", "Frame rate: 30 (the game's own) or 60")
    .range(30, 60);
REXCVAR_DEFINE_INT32(ffxiii_fps_load_budget_us, 3000, "Game",
                     "At 60: loading may use this many microseconds of a frame that is already "
                     "late (0: none, as in the game)")
    .range(0, 16000);
REXCVAR_DEFINE_BOOL(ffxiii_fps_ik_step, true, "Game",
                    "At 60: step the characters' look-at and foot placement by the real frame time");
// The movies are 1024x576 and compressed. Sharpening after the upscale brings out the compression too.
REXCVAR_DEFINE_DOUBLE(ffxiii_movie_sharpness_reduction, 2.0, "Game",
                      "While a prerendered movie plays: FSR sharpness reduction in stops, 0 (sharpest) "
                      "to 2 (-1: as in play)")
    .range(-1.0, 2.0);
REXCVAR_DEFINE_BOOL(ffxiii_fps_log, false, "Game", "Log the game's frame steps every 10 s");

REX_EXTERN(__imp__sub_827256D0);  // sets vertical blanks per frame, then swaps (pacer)
REX_EXTERN(__imp__sub_82725970);  // waits for the frame's vertical blank, returns the step (out, pacer)
REX_EXTERN(__imp__sub_821F63B8);  // loading, called just before the wait
REX_EXTERN(__imp__sub_821F1FE0);  // "may loading go on?"
REX_EXTERN(__imp__sub_828D7F90);  // IK update (object, seconds)
REX_EXTERN(__imp__sub_826AC9D0);  // opens a movie/*.wmp file (file object, name)
REX_EXTERN(__imp__sub_826AC6F8);  // closes it (file object, handle)
REX_EXTERN(sub_828D7DC8);         // IK update (object, seconds, seconds per step)

namespace {

constexpr float kFps60 = 60000.0f / 1001.0f;
constexpr double kTicksPerSecond = 300000.0;  // the unit of the game's frame step

std::atomic<int> g_open_movies{0};
std::function<void()> g_movie_callback;
thread_local uint64_t t_loading_since_us = 0;

std::atomic<uint32_t>* GuestWord(uint8_t* base, uint32_t address) {
#ifdef REX_RAW_ADDR
  return reinterpret_cast<std::atomic<uint32_t>*>(REX_RAW_ADDR(address));
#else
  return reinterpret_cast<std::atomic<uint32_t>*>(base + address);
#endif
}

uint32_t Load(uint8_t* base, uint32_t address) {
  return __builtin_bswap32(GuestWord(base, address)->load(std::memory_order_acquire));
}

void Store(uint8_t* base, uint32_t address, uint32_t value) {
  GuestWord(base, address)->store(__builtin_bswap32(value), std::memory_order_release);
}

float LoadFloat(uint8_t* base, uint32_t address) {
  const uint32_t bits = Load(base, address);
  float value;
  std::memcpy(&value, &bits, sizeof(value));
  return value;
}

void StoreFloat(uint8_t* base, uint32_t address, float value) {
  uint32_t bits;
  std::memcpy(&bits, &value, sizeof(bits));
  Store(base, address, bits);
}

uint64_t NowUs() {
  return uint64_t(std::chrono::duration_cast<std::chrono::microseconds>(
                      std::chrono::steady_clock::now().time_since_epoch())
                      .count());
}

// Prerendered movies are 30 a second and keep the game's lock.
bool Sixty() {
  return REXCVAR_GET(ffxiii_fps) == 60 && g_open_movies.load(std::memory_order_relaxed) == 0;
}

}  // namespace

namespace xiii {

double MovieSharpnessReduction() {
  return g_open_movies.load(std::memory_order_relaxed) ? REXCVAR_GET(ffxiii_movie_sharpness_reduction)
                                                       : -1.0;
}

void SetMovieCallback(std::function<void()> callback) { g_movie_callback = std::move(callback); }

}  // namespace xiii

REX_HOOK_RAW(sub_827256D0) {
  const uint32_t pacer = ctx.r3.u32;  // +4 wanted frame rate
  // The main loop writes the wanted rate again every frame, so nothing needs putting back.
  if (Sixty()) StoreFloat(base, pacer + 4, kFps60);
  __imp__sub_827256D0(ctx, base);
}

// The step is the time between the last two wakes in 1/300000 s, rounded to whole blanks. Blanks
// delivered late come bunched, and with one blank per frame the rounding can then give 0, which the
// game divides by. A frame always lasts at least one blank.
REX_HOOK_RAW(sub_82725970) {
  const uint32_t out = ctx.r3.u32, pacer = ctx.r4.u32;
  xiii::NoteMainThread();
  __imp__sub_82725970(ctx, base);

  const float refresh = LoadFloat(base, pacer + 0);
  const int32_t blank = refresh > 1.0f ? int32_t(float(kTicksPerSecond) / refresh) : 0;
  if (blank <= 0) return;
  int32_t step = int32_t(Load(base, out));

  if (Sixty() && step < blank) {
    step = blank;
    Store(base, out, uint32_t(step));
  }

  if (REXCVAR_GET(ffxiii_fps_log)) {
    static uint64_t since = NowUs();
    static uint32_t frames = 0, blanks[4] = {};
    ++frames;
    ++blanks[std::clamp((step + blank / 2) / blank, 1, 4) - 1];
    if (const uint64_t now = NowUs(); now - since >= 10000000) {
      REXLOG_WARN("[fps] {:.1f} a second; frames of 1/2/3/4+ blanks: {}/{}/{}/{}{}",
                  frames * 1e6 / double(now - since), blanks[0], blanks[1], blanks[2], blanks[3],
                  g_open_movies.load() ? "; a movie is open" : "");
      since = now;
      frames = 0;
      std::fill(std::begin(blanks), std::end(blanks), 0u);
    }
  }
}

// Loading runs just before the main thread's wait, until the next blank. When a frame's work already
// passed a blank, which at 60 is any frame over 16.7 ms, the game loads one item per frame and
// loading crawls. Let it have a few milliseconds.
REX_HOOK_RAW(sub_821F63B8) {
  t_loading_since_us = NowUs();
  __imp__sub_821F63B8(ctx, base);
  t_loading_since_us = 0;
}

REX_HOOK_RAW(sub_821F1FE0) {
  __imp__sub_821F1FE0(ctx, base);
  if ((ctx.r3.u32 & 0xFF) || !t_loading_since_us || !Sixty()) return;
  if (NowUs() - t_loading_since_us < uint64_t(REXCVAR_GET(ffxiii_fps_load_budget_us))) {
    ctx.r3.u64 = 1;
  }
}

// The IK objects (look-at, foot placement, hip) advance in int(0.95 + dt * 30) steps of a fixed 1/30 s:
// one whole step for a frame of 1/60 s too, twice the speed. Use one step of the frame's own length.
// Longer frames keep the game's steps. Not in fnxf_xiii; read from the code, not yet seen in play.
REX_HOOK_RAW(sub_828D7F90) {
  const double dt = ctx.f1.f64;
  if (REXCVAR_GET(ffxiii_fps_ik_step) && dt > 0.001 && dt < 0.025 && Sixty()) {
    ctx.f2.f64 = dt;
    sub_828D7DC8(ctx, base);
    return;
  }
  __imp__sub_828D7F90(ctx, base);
}

REX_HOOK_RAW(sub_826AC9D0) {
  __imp__sub_826AC9D0(ctx, base);
  if (ctx.r3.u32 == 0xFFFFFFFFu) return;
  if (g_open_movies.fetch_add(1, std::memory_order_relaxed) == 0 && g_movie_callback) {
    g_movie_callback();
  }
}

REX_HOOK_RAW(sub_826AC6F8) {
  const bool open = ctx.r4.u32 != 0xFFFFFFFFu;
  __imp__sub_826AC6F8(ctx, base);
  if (!open) return;
  int count = g_open_movies.load(std::memory_order_relaxed);
  while (count > 0 && !g_open_movies.compare_exchange_weak(count, count - 1)) {
  }
  if (count == 1 && g_movie_callback) g_movie_callback();
}
