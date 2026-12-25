# Building and running

**Status: the Android steps below have not been run yet** (no Android SDK or NDK on the
build PC, no device check). Treat them as untested.

Windows 10 or 11. Keep the game data outside the repository.

## Once

1. Install Python 3, JDK 17 (`C:\dev\jdk17`, or set `JAVA_HOME`) and the Visual Studio
   Build Tools with the C++ workload and CMake.
2. Install the Android SDK with NDK 28.2.13676358, platform 35 and build-tools 35.0.0, and
   read and accept Google's licences yourself. `tools/setup_android.ps1` does this if your
   PC allows PowerShell scripts; otherwise use Android Studio's SDK Manager. Set
   `ANDROID_HOME` if it is not `C:\dev\android-sdk`.
3. `git submodule update --init --recursive`
4. Get the patched ReXGlue SDK source (`patches/`) and set `REXGLUE_SDK_SOURCE`
   (default `C:\dev\rexglue-sdk`).

## Game data

    python -I tools/discs.py extract --out C:\dev\ffxiii-gamedata "disc1.iso" "disc2.iso" "disc3.iso"

Then generate the C++ on the PC (the host code generation step), which fills `generated/`.

## APK

    python -I tools/build_android.py

This builds the Android SDK libraries, `libmain.so` and the APK
(`android/app/build/outputs/apk/debug/app-debug.apk`). It downloads Gradle, the Android
Gradle plugin and the Turnip driver. The steps `sdk`, `native`, `apk` and `install` can be
run one at a time.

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
| Title screen appears | not tested |
| First battle, frame rate | not tested |
