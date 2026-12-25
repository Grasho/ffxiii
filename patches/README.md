# SDK patches

Applied by `tools\setup_sdk.cmd` on top of
[rexglue-sdk](https://github.com/rexglue/rexglue-sdk) commit `546a082` (release v0.10.1),
with `git am`, in file-name order.

## From ff13-lr-recomp (0001-0118)

Taken from [ff13-lr-recomp](https://github.com/Lazaer-YZY/ff13-lr-recomp)
(`patches/rexglue-sdk`, GPL-3.0), authorship kept in each file. That project has 120 patches.

Dropped:

| Upstream patch | Reason |
|---|---|
| 0054 `gpu-vulkan-Lightning-Returns-leave-out-the-battle-ex` | Skips one Lightning Returns pixel shader, selected by hash. |
| 0055 `gpu-vulkan-battle-exit-grey-filter-skip-is-a-diagnos` | Only turns 0054 into a diagnostic switch. |

Upstream 0056-0120 are therefore 0054-0118 here. A few hunks were re-fitted where the
dropped patches had changed the surrounding lines.

Kept although they mention Lightning Returns: they are general mechanisms. Some of their
Android defaults (for example 0062: resolve feed on, dead-transfer skip, no mid-frame
submits, and the later precompile settings) were tuned on that game on the Adreno 740 and
have not been checked with Final Fantasy XIII. If graphics are wrong, check them first.

## Ours (0119-0120)

| Patch | What |
|---|---|
| 0119 | `fctid` / `fctiw` round in the current FPSCR mode. The portable SIMDe fallback used on AArch64 rounds halves away from zero (2.5 -> 3; PowerPC gives 2). |
| 0120 | Windows build with Vulkan on: no `dlfcn.h`, `dllimport` for two shared globals. |

SDL3, FFmpeg and the other submodules are not patched.
