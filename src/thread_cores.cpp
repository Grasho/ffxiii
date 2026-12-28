// Which processor cores the game runs on. A Snapdragon 8 Gen 2 has three slow, four middle and one
// prime core. Left to Android, small jobs the main thread waits for land on slow cores, and the prime
// core runs at high clocks, where it needs the most power for its work and gets hottest.
//
// The placement, its gains (less processor time, about 4 degrees less) and pinning again once a second,
// because Android resets the masks when it moves an app between cpusets, come from ff13-lr-recomp
// (GPL-3.0): src/android/android_glue.cpp (PinThreadsToFastCores, LrPlaceMainOnPrime) and
// lr_affinity.cpp. Rewritten for this project so that it can be switched while the game runs.

#include "thread_cores.h"

#include <rex/cvar.h>

REXCVAR_DEFINE_INT32(ffxiii_cores, 1, "Game",
                     "Cores for the game's threads: 0 any, 1 the middle ones, 2 the middle ones and "
                     "for the main thread the prime core too")
    .range(0, 2);

#if defined(__ANDROID__)

#include <dirent.h>
#include <pthread.h>
#include <sched.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <string>
#include <thread>
#include <vector>

#include <rex/logging.h>

namespace xiii {
namespace {

std::atomic<int> g_main_thread{0};

uint64_t MaskOf(int tid) {
  cpu_set_t set;
  CPU_ZERO(&set);
  if (sched_getaffinity(tid, sizeof(set), &set) != 0) return 0;
  uint64_t mask = 0;
  for (int cpu = 0; cpu < 64; ++cpu) mask |= uint64_t(CPU_ISSET(cpu, &set) ? 1 : 0) << cpu;
  return mask;
}

bool SetMask(int tid, uint64_t mask) {
  cpu_set_t set;
  CPU_ZERO(&set);
  for (int cpu = 0; cpu < 64; ++cpu) {
    if ((mask >> cpu) & 1) CPU_SET(cpu, &set);
  }
  return sched_setaffinity(tid, sizeof(set), &set) == 0;
}

// Android's own threads, and the shader compilers, which choose their cores themselves.
bool LeaveAlone(int tid) {
  if (tid == getpid()) return true;
  char name[32] = {};
  if (FILE* file = std::fopen(("/proc/self/task/" + std::to_string(tid) + "/comm").c_str(), "r")) {
    if (!std::fgets(name, sizeof(name), file)) name[0] = 0;
    std::fclose(file);
  }
  const std::string comm = name;
  for (const char* prefix :
       {"binder:", "Binder:", "HwBinder:", "RenderThread", "hwuiTask", "Jit thread", "HeapTaskDaemon",
        "FinalizerDaemon", "FinalizerWatchd", "ReferenceQueueD", "Signal Catcher", "perfetto",
        "ADB-JDWP", "Profile Saver", "queued-work", "android.", "Vulkan "}) {
    if (comm.rfind(prefix, 0) == 0) return true;
  }
  return false;
}

struct Cores {
  uint64_t all = 0, middle = 0, prime = 0;
};

Cores ReadCores() {
  std::vector<long> khz;
  for (int cpu = 0; cpu < 64; ++cpu) {
    FILE* file = std::fopen(("/sys/devices/system/cpu/cpu" + std::to_string(cpu) +
                             "/cpufreq/cpuinfo_max_freq")
                                .c_str(),
                            "r");
    if (!file) break;
    long value = 0;
    if (std::fscanf(file, "%ld", &value) != 1) value = 0;
    std::fclose(file);
    khz.push_back(value);
  }
  Cores cores;
  if (khz.empty()) return cores;
  const auto [slowest, fastest] = std::minmax_element(khz.begin(), khz.end());
  for (size_t cpu = 0; cpu < khz.size(); ++cpu) {
    const uint64_t bit = uint64_t(1) << cpu;
    cores.all |= bit;
    if (khz[cpu] == *fastest) {
      cores.prime |= bit;
    } else if (khz[cpu] > *slowest) {
      cores.middle |= bit;
    }
  }
  return cores;
}

void KeepCores(Cores cores) {
  pthread_setname_np(pthread_self(), "Core keeper");
  int applied = 0;  // the threads start on any core
  for (;; std::this_thread::sleep_for(std::chrono::seconds(1))) {
    const int choice = REXCVAR_GET(ffxiii_cores);
    if (choice == 0 && applied == 0) continue;
    const int main_thread = g_main_thread.load(std::memory_order_relaxed);
    int moved = 0, refused = 0;
    DIR* tasks = opendir("/proc/self/task");
    if (!tasks) continue;
    while (const dirent* entry = readdir(tasks)) {
      const int tid = std::atoi(entry->d_name);
      if (tid <= 0) continue;
      uint64_t want = choice == 0 ? cores.all : cores.middle;
      if (choice == 2 && tid == main_thread) want |= cores.prime;
      const uint64_t now = MaskOf(tid);
      if (!now || now == want || LeaveAlone(tid)) continue;
      ++(SetMask(tid, want) ? moved : refused);
    }
    closedir(tasks);
    if (choice != applied) {
      REXLOG_WARN("[cores] {}: {} threads moved, {} refused (middle {:#x}, prime {:#x})", choice, moved,
                  refused, cores.middle, cores.prime);
    }
    applied = choice;
  }
}

}  // namespace

void StartCoreKeeper() {
  const Cores cores = ReadCores();
  // Fewer middle cores could not carry the main, GPU and job threads together.
  if (__builtin_popcountll(cores.middle) < 4) return;
  std::thread(KeepCores, cores).detach();
}

void NoteMainThread() {
  thread_local const bool noted = [] {
    g_main_thread.store(gettid(), std::memory_order_relaxed);
    return true;
  }();
  (void)noted;
}

}  // namespace xiii

#else

namespace xiii {
void StartCoreKeeper() {}
void NoteMainThread() {}
}  // namespace xiii

#endif
