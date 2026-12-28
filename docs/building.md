# Building and running

**Status:** built this way on one Windows 11 PC and played on one AYN Thor. The steps have
not been repeated on a clean PC, so something may be missing.

Windows 10 or 11. Keep your disc images and the game data outside the repository.
Commands are run from the repository root in a Command Prompt.

## Once

1. Install Git, Python 3 and the Visual Studio Build Tools with the C++ workload and CMake.
2. Unpack LLVM 22.1.8 to `C:\dev\llvm` (or set `XIII_LLVM`) and a JDK 17 to `C:\dev\jdk17`
   (or set `XIII_JDK` and `JAVA_HOME`).
3. Install the Android SDK with NDK 28.2.13676358, platform 35 and build-tools 35.0.0, and
   read and accept Google's licences yourself. `tools/setup_android.ps1` does this if your
   PC allows PowerShell scripts; otherwise use Android Studio's SDK Manager. Set
   `ANDROID_HOME` if it is not `C:\dev\android-sdk`.
4. Get the submodules (or clone with `--recursive`):

       git submodule update --init --recursive

5. Fetch, patch and build the ReXGlue SDK for the PC:

       tools\setup_sdk.cmd

   The source goes to `C:\dev\rexglue-sdk` (`REXGLUE_SDK_SOURCE`) and the PC tools to
   `C:\dev\rexglue` (`REXGLUE_PREFIX`). See `patches/README.md`.

## Game data and code generation

    python -I tools/discs.py extract --out C:\dev\ffxiii-gamedata "disc1.iso" "disc2.iso" "disc3.iso"
    tools\codegen.cmd C:\dev\ffxiii-gamedata

`codegen.cmd` links the folder to `game\` and recompiles `default.xex` into `generated\`.
Both are ignored by git. Never commit or share them.

## APK

    python -I tools/build_android.py

This builds the Android SDK libraries (installed to `C:\dev\rexglue-android`, or
`REXGLUE_ANDROID_PREFIX`), `libmain.so` and the APK
(`android/app/build/outputs/apk/debug/app-debug.apk`). It downloads Gradle, the Android
Gradle plugin and the Turnip driver. The steps `sdk`, `native`, `apk` and `install` can be
run one at a time.

The APK contains code recompiled from your copy of the game. Do not share it.

## Device

Turn on USB debugging on the Thor and accept the prompt.

    python -I tools/build_android.py install

Open XIII Droid once (it creates its folders), close it, then copy the data (about 16 GB).
Run the same command again if it stops; finished files are skipped.

    python -I tools/push_game_data.py C:\dev\ffxiii-gamedata

Open the app and press **Start game**. After a problem:

    python -I tools/logs.py

This saves logcat and the app's logs under `out/device-logs/`. Check them for personal
details before attaching them to an issue.

## Device check

| Check | Result |
|---|---|
| Title screen appears | yes (AYN Thor) |
| First battle, frame rate | 30, or close to 60 with the 60 option (AYN Thor) |
