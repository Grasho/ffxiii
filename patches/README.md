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

## Ours (0119-0145)

Each file explains itself at the top. By subject:

| Patches | What |
|---|---|
| 0119, 0125, 0128, 0129, 0134 | Translation: console-exact rounding and NaN handling, faster register use. |
| 0120 | Windows build with Vulkan on: no `dlfcn.h`, `dllimport` for two shared globals. |
| 0121, 0122, 0127, 0130, 0140, 0143, 0145 | Locks, waits and timers: fewer freezes, less processor work. |
| 0123, 0124, 0131, 0132, 0141, 0142 | Pause in the background; sound without gaps or needless wake-ups. |
| 0126, 0135, 0137-0139, 0144, 0145 | Graphics: fewer copies and less work per frame. |
| 0133, 0136 | FidelityFX CAS and FSR 1, and changing picture settings while playing. |

SDL3, FFmpeg and the other submodules are not patched.
