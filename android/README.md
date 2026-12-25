# XIII Droid Android app

Adapted from the `android/` folder of ff13-lr-recomp (GPL-3.0), which in turn adapts
Lost Odyssey Recomp. arm64-v8a only, minSdk 26, target 35, NDK 28.2.13676358, JDK 17.
**Not yet built: the Android SDK and NDK were not available when it was written.**

Build instructions: `docs/building.md`.

## Native contract

The native side must provide the following.

- CMake target `ffxiii`, a SHARED library with output name `main` (`libmain.so`), exporting
  `SDL_main` (ReXGlue's SDL entry point, SDK patch 0011).
- The root `CMakeLists.txt` must add, after creating that target:

      if(ANDROID)
          add_subdirectory(android/native)
      endif()

  It adds `android/native/driver_loader.cpp` and libadrenotools to `libmain.so`. It needs
  `rex/ui/vulkan/loader_override.h` (SDK patch 0013). Without it the app still runs, on the
  system GPU driver.
- Shared libraries next to it: `libSDL3.so`, `librexruntime.so`, `librexgpu-xenos.so`,
  `libc++_shared.so`.

### argv

    --game_data_root=<files>/game     default.xex, white_data/, _discs/<n>/
    --user_data_root=<files>/user     saves
    --cache_root=<files>/cache
    --metadata_root=<files>/metadata
    --log_file=<files>/logs/xiii.log
    --gpu_plugin=xenos

`<files>` is `/sdcard/Android/data/io.github.xiiidroid/files`.

### Environment

Set before `SDL_main`: `REX_ANDROID_APP_DIR` (`<files>/`, SDK patch 0026),
`MESA_SHADER_CACHE_DIR`, `MESA_SHADER_CACHE_MAX_SIZE`, `REX_VULKAN_SPARSE_SHARED_MEMORY`,
`REX_VULKAN_ALLOW_PRESENT_MODE_{MAILBOX,IMMEDIATE,FIFO_RELAXED}`, `REX_PRESENT_MAX_HEIGHT`
(SDK patch 0033).

### JNI

`Java_io_github_xiiidroid_RuntimeActivity_nativeLoadDriver(hookDir, driverDir, library)`,
called on SDL's thread before `SDL_main`. No other JNI.

## GPU driver

`app/build.gradle` downloads Stable Turnip v2 (whitebelyash, Mesa, MIT) at build time and
checks its SHA-256. It is never committed. The URL and hash are the ones ff13-lr-recomp pins.

## SDL Java sources

Compiled directly from the SDK source (`REXGLUE_SDK_SOURCE`, default `C:/dev/rexglue-sdk`).
