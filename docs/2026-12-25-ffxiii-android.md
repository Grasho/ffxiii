# FFXIII Android Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task by task.

**Goal:** Build the Xbox 360 release of Final Fantasy XIII as a native arm64 Android app from the user's own discs.

**Architecture:** ReXGlue 0.10.1 recompiles `default.xex` to C++; its Vulkan renderer, patched with ff13-lr-recomp's general Android patches, runs it. An Android shell adapted from ff13-lr-recomp loads it.

**Tech Stack:** ReXGlue 0.10.1 (commit 546a082), LLVM 22.1.8, MSVC 14.52 Build Tools, CMake, Ninja, JDK 17, NDK 28.2.13676358, Python 3 (standard library only).

**Spec:** `docs/2026-12-25-ffxiii-android-design.md`

## Global Constraints

- Project: `C:\dev\ffxiii` (git). Tools: `C:\dev`. Read-only references: `C:\dev\refs`. Discs: read only.
- Supported game: Title ID `535107E4`, Media ID `602A3E5A`; anything else is refused.
- Android: arm64-v8a only, minSdk 26, targetSdk 35. Build host: Windows 10/11.
- Licence GPL-3.0 with credits. Never in git: discs, XEX, assets, generated C++, shader caches, APKs, app icons made from game art.
- Package id `io.github.xiiidroid`; project name `xiii-droid`. README states it is unofficial and unaffiliated.
- Python scripts that read disc data run with `-I`.
- Nobody accepts a licence agreement for the user.

## Review Focus

- A wrong region or title disc: refused with its IDs named, nothing written.
- Interrupted extraction or push: re-running resumes and does not leave a truncated file counted as done.
- Discs given in any order, or one missing: order is detected from the XEX header; a missing disc is named.
- Paths with spaces and parentheses (the real ISO names): all scripts quote them.
- A game file or generated source staged for commit: the pre-push check fails.

## Tasks

### Task 1: Repository and publishing guard
**Files:** Create `.gitignore`, `LICENSE`, `README.md`, `CREDITS.md`, `tools/check_publish.py`, `tests/test_check_publish.py`.
**Produces:** `python -I tools/check_publish.py [repo]` exits 1 and lists offenders for tracked or staged `*.iso, *.xex, *.apk, *.bin, *.wmp, *.scd`, anything under `generated/`, `game/`, or files over 10 MB.
- [ ] Failing tests for each pattern and for a clean tree; implement; pass; commit.

### Task 2: Disc tooling
**Files:** Create `tools/discs.py`, `tests/test_discs.py`.
**Produces:** `python -I tools/discs.py extract --out game ISO...` merges three discs into `game/` (skips `$SystemUpdate`, keeps the first of same-named identical files, writes `default.xex` from disc 1); `info ISO` prints title ID, media ID, disc number. XDVDFS partition offsets 0, 0xFD90000, 0x2080000, 0x18300000.
- [ ] Tests on a tiny synthetic XDVDFS image (order, resume, wrong media ID, missing disc); implement; run on the real discs; commit.

### Task 3: Toolchain scripts
**Files:** Create `tools/env.ps1`, `tools/setup_android.ps1`.
**Produces:** `env.ps1` puts LLVM, CMake, Ninja, JDK 17 and MSVC on the path. `setup_android.ps1` downloads Google's command-line tools and runs `sdkmanager --licenses` interactively, then installs `platform-tools platforms;android-35 build-tools;35.0.0 ndk;28.2.13676358 cmake;3.22.1`.
- [ ] Write; check each tool reports its version; commit.

### Task 4: SDK with patches, host recompiler
**Files:** Create `patches/rexglue-sdk/*.patch` (general subset), `patches/README.md`, `tools/setup_sdk.ps1`.
**Consumes:** `env.ps1`. **Produces:** `C:\dev\rexglue\bin\rexglue.exe`.
- [ ] Review patches and SDK build scripts for unexpected network or process use.
- [ ] Apply ff13-lr-recomp patches to 546a082; drop those naming Lightning Returns (0054, 0055, others found by review), listing each dropped one with its reason.
- [ ] Configure, build, install; `rexglue --version` prints 0.10.1; commit.

### Task 5: Recompile the game
**Files:** Create `ffxiii_manifest.toml`, `config/overrides.toml`, `src/main.cpp`, `src/ffxiii_app.h`, `CMakeLists.txt`, `tools/codegen.ps1`.
**Consumes:** Tasks 2 and 4. **Produces:** `generated/default/` (ignored by git) and a CMake target `ffxiii` (`libmain.so` on Android).
- [ ] Manifest without fork-only options; overrides from fnxf_xiii with attribution.
- [ ] Run codegen until it reports no unresolved calls or branches.
- [ ] Check whether 0.10.1 rounds `fctiw` correctly on arm64 (nearest-even: 2.5 -> 2); patch if not.
- [ ] Compile every generated file for the Windows host with clang as a syntax check; commit.

### Task 6: Android app
**Files:** Create `android/**`, `tools/build_android.ps1`.
**Consumes:** target `ffxiii`. **Produces:** `android/app/build/outputs/apk/debug/app-debug.apk`; game folder `<external files>/game`; logs in `<external files>/logs`.
- [ ] Adapt ff13-lr-recomp's app: package `io.github.xiiidroid`, placeholder icon, no second screen, companion or touch features, bundled Turnip pinned by SHA-256.
- [ ] Build check needs the NDK; until the user runs `setup_android.ps1`, review only and say so.

### Task 7: Deploy and device check
**Files:** Create `tools/push_game_data.ps1`, `tools/logs.ps1`, `docs/building.md`.
- [ ] Push `game/` with size-checked resume; collect logcat and app logs; document the whole build.
- [ ] On the Thor: title screen, then first battle with frame rate recorded.

**Order:** 1-3 together, then 4, then 5, then 6 and 7.
