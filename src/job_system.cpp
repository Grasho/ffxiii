// The game's job system on the thread that starts the jobs. sub_82794E90 deals the jobs of a phase
// into lists, one shared, one for itself and three for worker threads, wakes the workers and spins
// until they are done. The jobs are small: on a phone, waking three threads and waiting for the
// last of them costs more than running the jobs. Here the workers are not woken, and the starting
// thread empties their lists too.
//
// Adapted from ff13-lr-recomp (GPL-3.0), src/lr_hooks.cpp, which found and measured this in
// Lightning Returns. Its sub_829E8B50 / sub_829E8A90 are sub_82794C28 / sub_82794B68 here.

#include <cstdint>

#include <rex/cvar.h>
#include <rex/hook.h>

REXCVAR_DEFINE_BOOL(ffxiii_jobs_inline, true, "Game",
                    "Run the game's small jobs on the thread that starts them");

REX_EXTERN(__imp__sub_82794C28);
REX_EXTERN(__imp__sub_82794B68);

namespace {

// Return addresses of the two calls in sub_82794E90. Workers fetch through sub_82794B68 as well.
constexpr uint32_t kDealReturn = 0x82794ED4;
constexpr uint32_t kFetchReturn = 0x82794F5C;
constexpr uint32_t kSharedList = 0xFFFFFFFF;
constexpr uint32_t kWorkers = 3;

// The choice made when the phase was dealt: switching between the two calls would lose jobs.
thread_local bool t_inline = false;

}  // namespace

// Deals the jobs of a phase. Returns the threads needed: bit 0 the caller, bits 1-3 the workers.
REX_HOOK_RAW(sub_82794C28) {
  const auto caller = static_cast<uint32_t>(ctx.lr);
  __imp__sub_82794C28(ctx, base);
  if (caller != kDealReturn) {
    return;
  }
  t_inline = REXCVAR_GET(ffxiii_jobs_inline);
  if (t_inline && ctx.r3.u32 > 1) {
    ctx.r3.u64 = 1;
  }
}

// Takes a job (queue, phase, thread), or returns 0. The caller asks for the shared list last.
REX_HOOK_RAW(sub_82794B68) {
  const auto caller = static_cast<uint32_t>(ctx.lr);
  const uint64_t queue = ctx.r3.u64, phase = ctx.r4.u64;
  const uint32_t list = ctx.r5.u32;
  __imp__sub_82794B68(ctx, base);
  if (!t_inline || ctx.r3.u32 || caller != kFetchReturn || list != kSharedList) {
    return;
  }
  for (uint32_t worker = 1; worker <= kWorkers && !ctx.r3.u32; ++worker) {
    ctx.r3.u64 = queue;
    ctx.r4.u64 = phase;
    ctx.r5.u64 = worker;
    __imp__sub_82794B68(ctx, base);
  }
}
