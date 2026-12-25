# FFXIII (Xbox 360) on Android: design

Status: waiting for your approval.

## Intent
Play your own copy of the original Final Fantasy XIII (Xbox 360) natively on an AYN Thor Pro/Max, and publish the project on GitHub so others can build it from their own copy.

## Goals, in order
1. The game code recompiles and builds for Android arm64.
2. It boots to the title screen on the Thor.
3. The opening battles and first walkable area are playable with video, sound and saves, at 30 fps.
4. Chapter 1 can be finished. This is the first public release.

After that: the rest of the game, 60 fps, second-screen features, other devices.

**Not in the first release:** second screen, 60 fps, touch controls, installing without a PC, other game regions.

**Failure even if it runs:** game content ends up in the repo or a release, or others cannot reproduce the build.

## Approaches considered
| Approach | Trade-off | Result |
|---|---|---|
| ReXGlue with its Xenia-derived Vulkan renderer | Already shown to run a related game on a Thor. May run hotter than a native renderer. | **Chosen** |
| Port fnxf_xiii's native renderer to Android | Possibly faster. Its graphics code is written for Switch, so much more work before first picture. | Not now |
| WhiteRecomp with the Steam version | Already targets Android, but early alpha and does not use your discs. | Rejected |

## What we build from
- **SDK:** ReXGlue 0.10.1, plus the general Android and graphics patches from ff13-lr-recomp. Leave out its Lightning Returns patches. Do not move to ReXGlue 0.16 yet (its Android support needs a newer Android version than 0.10.1 with these patches).
- **Android app:** adapted from ff13-lr-recomp (app shell, bundled Turnip GPU driver, controller input, build scripts).
- **FFXIII knowledge:** fnxf_xiii's function boundary list (`overrides.toml`) first, then only the game fixes we need (disc swapping, load fade, start-up prompts).
- **Does not carry over:** fnxf_xiii's renderer, shader lists, and the code generation speed options that exist only in its SDK fork. One of those options (`fcti_inline`) also corrects number rounding on arm64, so we must check whether 0.10.1 has that error.

## How it fits together
On your PC: read the three discs, merge them into one data folder (about 16 GB), recompile `default.xex` from Disc 1 to C++, build the APK. Then install the APK and copy the data to the Thor over USB.

Video is expected to need no extra decoder, because the Bink player is part of the game's own code. Audio (XMA2) is decoded by ReXGlue. Both are to be confirmed on the device.

## Publishing rules
- License GPL-3.0, crediting ff13-lr-recomp, fnxf_xiii, ReXGlue and Xenia.
- The repo holds source, patches, address lists and scripts. Never discs, the XEX, game assets, generated C++, shader caches or APKs.
- README states it is unofficial and not affiliated with Square Enix or Microsoft, and that users need their own copy.
- A script checks for forbidden files before anything is pushed.
- These rules lower takedown risk but do not remove it.

## Constraints
- Supported game: Title ID `535107E4`, Media ID `602A3E5A` (your Disc 1). The build refuses anything else.
- Build tools go in `C:\dev` and the project in `C:\dev\ffxiii`, outside OneDrive. Your discs stay where they are and are only read. About 60 GB of disk is a working allowance; 334 GB is free.
- Testing needs your Thor connected by USB with USB debugging on. Without it, work stops after goal 1.
- Downloads (compiler, CMake, Ninja, JDK 17, Android SDK and NDK, Windows headers, source repositories) are listed with sources for your OK before any of them starts.

## How the work is split
Separate agents for: toolchain and SDK build, recompiling the game code, Android app, disc and data tooling, repo and publishing checks. Toolchain comes first; recompiling depends on it. Boot and gameplay debugging on the device is done one problem at a time.

## Testing and passing bar
- **Assumed:** you have a Thor (Pro or Max) and do the playtesting. I hand you test builds at each goal; the app saves crash logs you can send back.
- **Passing (my call):** mostly steady 30 fps, with occasional dips in heavy fights accepted. Lowering resolution or effects to get there is fine. A 30-minute session should not crash or force the device to throttle below that.
- **Early check:** performance is measured at the first battle. If it is far short, we stop and decide whether to port fnxf_xiii's renderer instead.
- **Build machines (my call):** Windows 10 or 11 only for the first release, stated in the README.

## Licences
GitHub reports both ff13-lr-recomp and fnxf_xiii as GPL-3.0; fnxf_xiii's SDK fork states BSD-3-Clause. Licences of individual bundled parts are checked before the first push. Anything incompatible is replaced or left out.

## Left to the builder
Repo layout, script language, which SDK patches count as general, test details, and a project name that does not use the game's trademark as its own.

## Main risks
1. Graphics errors or poor speed on Adreno.
2. Missing functions found only while playing, especially late in the game.
3. Heat: the related port averaged over 90 °C at 60 fps.
4. The three projects we reuse are only weeks old and are mostly self-reported. Nothing has been tested by us.
