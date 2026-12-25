// Fixes for Final Fantasy XIII's start-up and disc changes (media ID 602A3E5A).
//
// Guest addresses and the description of both flows come from fnxf_xiii by recomp-nx
// (https://github.com/recomp-nx/fnxf_xiii, GPL-3.0): app/src/cpu/fnxf_xiii_skip_boot_prompts.cpp
// and fnxf_xiii_disc_swap.cpp. Reduced and adapted for this project.

#include <atomic>
#include <cstdint>

#include <rex/cvar.h>
#include <rex/hook.h>
#include <rex/logging.h>
#include <rex/system/kernel_state.h>
#include <rex/system/xevent.h>

REXCVAR_DEFINE_BOOL(ffxiii_skip_boot_prompts, false, "Game",
                    "Answer \"Press any button\" as player 1 and accept the storage device notice")
    .lifecycle(rex::cvar::Lifecycle::kInitOnly);

REX_EXTERN(__imp__sub_82984A18);  // XInputGetKeystroke wrapper
REX_EXTERN(__imp__sub_8245FFE0);  // message dialog (name, text)
REX_EXTERN(__imp__sub_826E0010);  // XamSwapDisc wrapper (disc, event, texts)
REX_EXTERN(__imp__sub_8243FB80);  // reads the disc ID file (id[32], &disc), 0 on success

namespace {

void Store16(uint8_t* base, uint32_t address, uint16_t value) {
  *reinterpret_cast<uint16_t*>(base + address) = __builtin_bswap16(value);
}

std::atomic<uint32_t> g_requested_disc{0};  // 0 until the game asks for another disc

}  // namespace

extern "C" REX_FUNC(sub_82984A18) {
  const uint32_t caller = uint32_t(ctx.lr);
  // The three reads made by the start-up flow; other callers are left alone.
  if (REXCVAR_GET(ffxiii_skip_boot_prompts) && ctx.r5.u32 &&
      (caller == 0x82201200u || caller == 0x82201218u || caller == 0x82201238u)) {
    const uint32_t keystroke = ctx.r5.u32;  // XINPUT_KEYSTROKE
    Store16(base, keystroke + 0, 0x5800);   // VK_PAD_A
    Store16(base, keystroke + 2, 0);
    Store16(base, keystroke + 4, 0x0001);  // key down
    base[keystroke + 6] = 0;               // player 1
    base[keystroke + 7] = 0;
    ctx.r3.u64 = 0;
    REXLOG_INFO("[boot] \"Press any button\" answered for player 1");
    return;
  }
  __imp__sub_82984A18(ctx, base);
}

extern "C" REX_FUNC(sub_8245FFE0) {
  if (REXCVAR_GET(ffxiii_skip_boot_prompts) && uint32_t(ctx.lr) == 0x822013B0u) {
    ctx.r3.u64 = 0;  // OK
    REXLOG_INFO("[boot] storage device notice accepted");
    return;
  }
  __imp__sub_8245FFE0(ctx, base);
}

// All three discs are merged into one folder, and tools/discs.py keeps disc 1's img.key at the
// normal path. The three copies share their first 32 bytes and differ only in the disc number, so
// the _discs/ copies are not needed: note which disc the game asks for and report that one.
// The SDK's XamSwapDisc only returns success, so also signal the event the game then waits on.
extern "C" REX_FUNC(sub_826E0010) {
  const uint32_t disc = ctx.r3.u32;
  const uint32_t event_handle = ctx.r4.u32;
  if (disc >= 1 && disc <= 3) {
    g_requested_disc.store(disc, std::memory_order_relaxed);
    REXLOG_INFO("[disc] the game asks for disc {}", disc);
  }
  __imp__sub_826E0010(ctx, base);
  if (event_handle) {
    auto event = REX_KERNEL_OBJECTS()->LookupObject<rex::system::XEvent>(event_handle);
    if (event) {
      event->Set(0, false);
    }
  }
}

extern "C" REX_FUNC(sub_8243FB80) {
  const uint32_t disc_out = ctx.r4.u32;
  __imp__sub_8243FB80(ctx, base);
  const uint32_t disc = g_requested_disc.load(std::memory_order_relaxed);
  if (ctx.r3.u32 == 0 && disc && disc_out) {
    *reinterpret_cast<uint32_t*>(base + disc_out) = __builtin_bswap32(disc);
  }
}
