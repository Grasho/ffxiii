// The game's wait for the graphics chip. sub_826CE730 is one round of D3D's wait loop
// (CBlocker_Check): a short delay made for the Xbox 360, then a check for a hung GPU. Its callers
// repeat it until the fence they need is reached. The delay does nothing in recompiled code, so
// the main thread spins at full clock, about a tenth of a core at 60 fps. Sleeping before each
// round gives that time back; the game's own checks still run after it.

#include <chrono>
#include <thread>

#include <rex/cvar.h>
#include <rex/hook.h>

REXCVAR_DEFINE_UINT32(ffxiii_gpu_wait_sleep_us, 50, "Game",
                      "Sleep this long, in microseconds, each time the game checks whether the "
                      "graphics chip is done (0: spin like the game)");

REX_EXTERN(__imp__sub_826CE730);

// (blocker) -> 0 to stop waiting
REX_HOOK_RAW(sub_826CE730) {
  if (const uint32_t sleep_us = REXCVAR_GET(ffxiii_gpu_wait_sleep_us)) {
    std::this_thread::sleep_for(std::chrono::microseconds(sleep_us < 1000 ? sleep_us : 1000));
  }
  __imp__sub_826CE730(ctx, base);
}
