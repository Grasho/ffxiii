// Effect-worker waits. The four "vfx-qix-effect" threads meet through two spin loops. On the Xbox
// 360 each had its own hardware thread; on a phone a spinning worker can hold the core the late one
// is queued for, and the frame misses 30 fps. These replacements do the same atomics on the same
// guest words, but a wait spins briefly, yields, then sleeps.
//
// Adapted from ff13-lr-recomp (GPL-3.0), src/lr_hooks.cpp, which found and solved this in
// Lightning Returns. Its sub_82C45EE0 / sub_82C45F58 are sub_8274AFC0 / sub_8274B028 here.

#include <atomic>
#include <chrono>
#include <cstdint>
#include <thread>

#include <rex/cvar.h>
#include <rex/hook.h>

#if defined(__linux__)
#include <linux/futex.h>
#include <sys/syscall.h>
#include <unistd.h>
#include <ctime>
#endif

// Off runs the game's own spin loops. Both work on the same guest words the same way, so it can
// be switched while the game runs.
REXCVAR_DEFINE_BOOL(ffxiii_effect_sync, true, "Game", "Use the sleeping waits for the effect workers");

// Yielding keeps the core busy at full clock; sleeping sooner saves power and may add latency.
REXCVAR_DEFINE_UINT32(ffxiii_effect_yield_us, 50, "Game",
                      "How long an effect worker yields before it sleeps, in microseconds");

REX_EXTERN(__imp__sub_8274AFC0);
REX_EXTERN(__imp__sub_8274B028);

namespace {

std::atomic<int> g_sleepers{0};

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

// Returns the old value.
uint32_t FetchAdd(uint8_t* base, uint32_t address, uint32_t delta) {
  auto* word = GuestWord(base, address);
  uint32_t raw = word->load(std::memory_order_relaxed);
  while (!word->compare_exchange_weak(raw, __builtin_bswap32(__builtin_bswap32(raw) + delta),
                                      std::memory_order_acq_rel, std::memory_order_relaxed)) {
  }
  return __builtin_bswap32(raw);
}

// Call after a write that may complete a wait on the word.
void Wake(uint8_t* base, uint32_t address) {
#if defined(__linux__)
  std::atomic_thread_fence(std::memory_order_seq_cst);
  if (g_sleepers.load(std::memory_order_seq_cst) > 0) {
    syscall(SYS_futex, reinterpret_cast<uint32_t*>(GuestWord(base, address)), FUTEX_WAKE_PRIVATE,
            INT32_MAX, nullptr, nullptr, 0);
  }
#endif
}

// Waits until the guest word is zero (want_zero) or non-zero.
void Wait(uint8_t* base, uint32_t address, bool want_zero) {
  auto* word = GuestWord(base, address);
  // Zero is the same in either byte order.
  const auto done = [&] { return (word->load(std::memory_order_acquire) == 0) == want_zero; };
  if (done()) return;
  const auto start = std::chrono::steady_clock::now();
  const std::chrono::microseconds yield_time(REXCVAR_GET(ffxiii_effect_yield_us));
  for (uint32_t i = 0; !done(); ++i) {
    if (i < 64) {
#if defined(__aarch64__)
      __asm__ __volatile__("yield");
#endif
    } else if (std::chrono::steady_clock::now() - start < yield_time) {
      std::this_thread::yield();
    } else {
#if defined(__linux__)
      g_sleepers.fetch_add(1, std::memory_order_seq_cst);
      const uint32_t seen = word->load(std::memory_order_seq_cst);
      if (!done()) {
        timespec timeout{0, 1000000};  // 1 ms cap, in case a wake is missed
        syscall(SYS_futex, reinterpret_cast<uint32_t*>(word), FUTEX_WAIT_PRIVATE, seen, &timeout,
                nullptr, 0);
      }
      g_sleepers.fetch_sub(1, std::memory_order_seq_cst);
#else
      std::this_thread::sleep_for(std::chrono::microseconds(50));
#endif
    }
  }
}

}  // namespace

// Run-once election: the first caller claims this+48 and stores its value at +32; the others wait
// for that value. Returns 1 to the first caller only.
extern "C" REX_FUNC(sub_8274AFC0) {
  if (!REXCVAR_GET(ffxiii_effect_sync)) {
    __imp__sub_8274AFC0(ctx, base);
    return;
  }
  const uint32_t self = ctx.r3.u32, value = ctx.r4.u32;
  uint32_t expected = 0;
  const bool first = GuestWord(base, self + 48)->compare_exchange_strong(
      expected, __builtin_bswap32(1u), std::memory_order_acq_rel);
  if (first) {
    Store(base, self + 32, value);
    Wake(base, self + 32);
  } else {
    Wait(base, self + 32, false);
  }
  ctx.r3.u64 = first ? 1 : 0;
}

// Barrier for n threads: arrivals count +32 down; the last one adds n-1 to +36, waits for the
// others to leave, then clears +48. The others wait for +32 to reach 0 and count +36 down.
extern "C" REX_FUNC(sub_8274B028) {
  if (!REXCVAR_GET(ffxiii_effect_sync)) {
    __imp__sub_8274B028(ctx, base);
    return;
  }
  const uint32_t self = ctx.r3.u32, n = ctx.r4.u32;
  if (FetchAdd(base, self + 32, 0xFFFFFFFFu) == 1) {
    Wake(base, self + 32);
    FetchAdd(base, self + 36, n - 1);
    Wait(base, self + 36, true);
    Store(base, self + 48, 0);
  } else {
    Wait(base, self + 32, true);
    if (FetchAdd(base, self + 36, 0xFFFFFFFFu) == 1) {
      Wake(base, self + 36);
    }
  }
}
