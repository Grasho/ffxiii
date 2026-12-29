// The second screen's way into the running game; companion_state.cpp works out what to show. The Java side
// (SecondScreen, CompanionState) asks about ten times a second, on a thread of its own as far as
// the game is concerned: nothing here takes a lock of the game or of the runtime, and nothing is
// written to the game's memory.
//
// The way to read without faulting (process_vm_readv on our own process) and the snapshots are
// adapted from ff13-lr-recomp's src/lr_companion.inc (GPL-3.0). The addresses are FFXIII's own.

#include "companion.h"
#include "companion_state.h"

#include <jni.h>
#include <sys/uio.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cctype>
#include <cstdio>
#include <cstdlib>
#include <filesystem>
#include <string>
#include <vector>

#include <rex/logging.h>
#include <rex/system/kernel_state.h>
#include <rex/system/xmemory.h>

namespace xiii {
namespace {

std::atomic<uint8_t*> g_base{nullptr};

// The kernel copies what is mapped and refuses the rest, so a pointer that went stale between two
// reads cannot crash the game.
bool Copy(uint32_t address, void* out, size_t size) {
  uint8_t* base = g_base.load(std::memory_order_acquire);
  if (!base || address < 0x10000 || uint64_t(address) + size > 0x100000000ull) return false;
  iovec local{out, size};
  iovec remote{base + address, size};
  return process_vm_readv(getpid(), &local, 1, &remote, 1, 0) == ssize_t(size);
}

}  // namespace

void SetCompanionMemory(uint8_t* base) { g_base.store(base, std::memory_order_release); }

void DumpGameMemory(const std::string& label) {
  auto* kernel_state = REX_KERNEL_STATE();
  auto* memory = kernel_state ? kernel_state->memory() : nullptr;
  uint8_t* base = g_base.load(std::memory_order_acquire);
  const char* folder = std::getenv("REX_ANDROID_APP_DIR");
  if (!memory || !base || !folder) return;
  std::string name;
  for (char c : label) {
    if (std::isalnum(uint8_t(c)) || c == '_' || c == '-') name += c;
  }
  if (name.empty()) return;
  std::error_code error;
  std::filesystem::create_directories(std::string(folder) + "dumps", error);
  const std::string path = std::string(folder) + "dumps/" + name + ".gmem";
  FILE* file = std::fopen((path + ".part").c_str(), "wb");
  if (!file) {
    REXLOG_WARN("memory snapshot: cannot write {}", path);
    return;
  }
  std::vector<uint8_t> block(1 << 20);
  uint64_t total = 0;
  bool complete = true;
  // 0xC0000000 and up show the same physical memory as 0xA0000000 again.
  for (uint64_t at = 0x10000; at < 0xC0000000ull;) {
    auto* heap = memory->LookupHeap(uint32_t(at));
    rex::memory::HeapAllocationInfo info{};
    if (!heap || !heap->QueryRegionInfo(uint32_t(at), &info) || !info.region_size) {
      at = (at + 0x10000) & ~0xFFFFull;
      continue;
    }
    const uint64_t end = std::max<uint64_t>(uint64_t(info.base_address) + info.region_size, at + 0x1000);
    if (info.state & rex::memory::kMemoryAllocationCommit) {
      for (uint64_t from = at; from < end; from += block.size()) {
        const uint32_t size = uint32_t(std::min<uint64_t>(block.size(), end - from));
        if (!Copy(uint32_t(from), block.data(), size)) continue;
        const uint32_t header[2] = {__builtin_bswap32(uint32_t(from)), __builtin_bswap32(size)};
        complete &= std::fwrite(header, sizeof(header), 1, file) == 1;
        complete &= std::fwrite(block.data(), size, 1, file) == 1;
        total += size;
      }
    }
    at = end;
  }
  complete &= std::fclose(file) == 0;
  if (complete) std::filesystem::rename(path + ".part", path, error);
  REXLOG_WARN("memory snapshot {}: {} MB{}", name, total >> 20, complete ? "" : ", INCOMPLETE");
}

}  // namespace xiii

extern "C" JNIEXPORT jstring JNICALL Java_io_github_xiiidroid_RuntimeActivity_nativeCompanionState(JNIEnv* env,
                                                                                                  jclass) {
  return env->NewStringUTF(xiii::CompanionStateText(xiii::Copy).c_str());
}
