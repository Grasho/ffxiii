// The game's own mutexes without the kernel. Its engine mutex is a 12-byte object whose first word is
// a mutant handle; sub_8243DA20 locks, sub_8243D8C0 tries and sub_8243DA78 unlocks, and nothing else
// uses the handle but the constructor (sub_8243D960) and the destructor. Each call went through the
// object table, a host mutex and a condition variable, and the main thread makes about 750 of them a
// frame, nearly all uncontended. Here an uncontended lock or unlock is one atomic operation, and a
// contended one sleeps on a futex. The mutant stays, always free.
//
// That these are the only users, the lock without a hand-over and its guard against starvation come
// from fnxf_xiii by recomp-nx (https://github.com/recomp-nx/fnxf_xiii, GPL-3.0):
// app/src/cpu/fnxf_xiii_native_locks.cpp and fnxf_xiii_barging_lock.h. Without the guard the main
// thread, which takes the loader's lock again right after each release, starved the loader there.
//
// One difference to a mutant: a thread that ends while holding a lock leaves it held.

#if defined(__ANDROID__)

#include <linux/futex.h>
#include <sys/syscall.h>
#include <unistd.h>

#include <atomic>
#include <chrono>
#include <cstdint>
#include <ctime>

#include <rex/cvar.h>
#include <rex/hook.h>

REXCVAR_DEFINE_BOOL(ffxiii_native_locks, true, "Game",
                    "The game's mutexes as atomic operations instead of kernel objects")
    .lifecycle(rex::cvar::Lifecycle::kInitOnly);  // a lock must not change sides while held

REX_EXTERN(__imp__sub_8243D960);  // constructor (lock)
REX_EXTERN(__imp__sub_8243DA20);  // lock (lock), returns 0
REX_EXTERN(__imp__sub_8243D8C0);  // try to lock (lock), returns 1 when taken
REX_EXTERN(__imp__sub_8243DA78);  // unlock (lock), returns 1, or 0 when it is not the caller's

namespace {

using Clock = std::chrono::steady_clock;
constexpr auto kSpin = std::chrono::microseconds(5);  // most are held 1-8 us, a sleep costs more
constexpr auto kStarving = std::chrono::milliseconds(1);
constexpr timespec kStarvingPoll{0, 1000000};

struct alignas(64) Lock {
  std::atomic<uint32_t> address{0};
  std::atomic<uint32_t> state{0};    // 0 free, 1 held, 2 held and maybe sleepers
  std::atomic<uint32_t> starver{0};  // the thread the next release hands the lock to
  std::atomic<uint32_t> granted{0};  // 1: it was handed over
  std::atomic<uint32_t> owner{0};
  uint32_t depth = 0;  // the owner's
};

constexpr uint32_t kLocks = 8192;
Lock g_locks[kLocks];

uint32_t Self() {
  static std::atomic<uint32_t> next{1};
  thread_local const uint32_t id = next.fetch_add(1, std::memory_order_relaxed);
  return id;
}

// The lock's entry, made on first use and kept. Null when the table is full: since entries are never
// removed, such a lock then always takes the original path.
Lock* Find(uint32_t address) {
  const uint32_t start = (address * 0x9E3779B1u) >> 19;
  for (uint32_t i = 0; i < kLocks; ++i) {
    Lock& lock = g_locks[(start + i) & (kLocks - 1)];
    uint32_t have = lock.address.load(std::memory_order_acquire);
    if (have == 0 &&
        lock.address.compare_exchange_strong(have, address, std::memory_order_acq_rel)) {
      return &lock;
    }
    if (have == address) return &lock;
  }
  return nullptr;
}

void Sleep(std::atomic<uint32_t>& word, uint32_t value, const timespec* timeout) {
  syscall(SYS_futex, reinterpret_cast<uint32_t*>(&word), FUTEX_WAIT_PRIVATE, value, timeout, nullptr,
          0);
}

void WakeOne(std::atomic<uint32_t>& word) {
  syscall(SYS_futex, reinterpret_cast<uint32_t*>(&word), FUTEX_WAKE_PRIVATE, 1, nullptr, nullptr, 0);
}

bool TryAcquire(Lock& lock) {
  uint32_t expected = 0;
  return lock.state.compare_exchange_strong(expected, 1, std::memory_order_acquire,
                                            std::memory_order_relaxed);
}

void AcquireContended(Lock& lock, uint32_t self) {
  const auto start = Clock::now();
  do {
    for (int i = 0; i < 16; ++i) {
      if (lock.state.load(std::memory_order_relaxed) == 0 && TryAcquire(lock)) return;
#if defined(__aarch64__)
      __asm__ volatile("isb");
#endif
    }
  } while (Clock::now() - start < kSpin);

  bool starving = false;
  for (;;) {
    if (starving && lock.granted.exchange(0, std::memory_order_acquire) == 1) {
      lock.starver.store(0, std::memory_order_relaxed);  // the word stayed held, now by this thread
      return;
    }
    if (lock.state.exchange(2, std::memory_order_acquire) == 0) {
      // Only the holder hands the lock over, and that is this thread now.
      if (starving) lock.starver.store(0, std::memory_order_relaxed);
      return;
    }
    if (!starving && Clock::now() - start >= kStarving) {
      uint32_t none = 0;
      starving = lock.starver.compare_exchange_strong(none, self, std::memory_order_seq_cst);
    }
    // A release that ran just before this thread registered did not see it: hence the timeout.
    if (starving) {
      Sleep(lock.granted, 0, &kStarvingPoll);
    } else {
      Sleep(lock.state, 2, nullptr);
    }
  }
}

void Release(Lock& lock) {
  if (lock.starver.load(std::memory_order_seq_cst) != 0) {
    lock.state.store(2, std::memory_order_relaxed);
    lock.granted.store(1, std::memory_order_release);
    WakeOne(lock.granted);
  } else if (lock.state.exchange(0, std::memory_order_release) == 2) {
    WakeOne(lock.state);
  }
}

// Locks the mutex; false when it is held by another thread and `wait` is false.
bool Acquire(Lock& lock, bool wait) {
  const uint32_t self = Self();
  if (lock.owner.load(std::memory_order_relaxed) == self) {
    ++lock.depth;
    return true;
  }
  if (!TryAcquire(lock)) {
    if (!wait) return false;
    AcquireContended(lock, self);
  }
  lock.owner.store(self, std::memory_order_relaxed);
  lock.depth = 1;
  return true;
}

// Null: the original path (switched off, or a mutex whose handle could not be made).
Lock* Pick(uint8_t* base, uint32_t address) {
  static const bool on = REXCVAR_GET(ffxiii_native_locks);
  // From 0xE0000000 on, guest and host addresses can differ. No mutex is there.
  if (!on || address < 0x10000 || address >= 0xE0000000 ||
      !*reinterpret_cast<const volatile uint32_t*>(base + address)) {
    return nullptr;
  }
  return Find(address);
}

}  // namespace

// A new mutex is free, also where one was destroyed while held.
REX_HOOK_RAW(sub_8243D960) {
  const uint32_t address = ctx.r3.u32;
  __imp__sub_8243D960(ctx, base);
  if (Lock* lock = Pick(base, address)) {
    lock->owner.store(0, std::memory_order_relaxed);
    lock->depth = 0;
    lock->starver.store(0, std::memory_order_relaxed);
    lock->granted.store(0, std::memory_order_relaxed);
    lock->state.store(0, std::memory_order_release);
  }
}

REX_HOOK_RAW(sub_8243DA20) {
  if (Lock* lock = Pick(base, ctx.r3.u32)) {
    Acquire(*lock, true);
    ctx.r3.u64 = 0;
    return;
  }
  __imp__sub_8243DA20(ctx, base);
}

REX_HOOK_RAW(sub_8243D8C0) {
  if (Lock* lock = Pick(base, ctx.r3.u32)) {
    ctx.r3.u64 = Acquire(*lock, false) ? 1 : 0;
    return;
  }
  __imp__sub_8243D8C0(ctx, base);
}

REX_HOOK_RAW(sub_8243DA78) {
  if (Lock* lock = Pick(base, ctx.r3.u32)) {
    if (lock->owner.load(std::memory_order_relaxed) != Self()) {
      ctx.r3.u64 = 0;
      return;
    }
    if (--lock->depth == 0) {
      lock->owner.store(0, std::memory_order_relaxed);
      Release(*lock);
    }
    ctx.r3.u64 = 1;
    return;
  }
  __imp__sub_8243DA78(ctx, base);
}

#endif
