# Credits

This project builds on, or plans to build on, the work of others.

| Project | Used for | Licence |
|---|---|---|
| [ff13-lr-recomp](https://github.com/Lazaer-YZY/ff13-lr-recomp) by Lazaer-YZY | Android and graphics patches, Android app shell, effect-thread waits (src/effect_sync.cpp), jobs on the starting thread (src/job_system.cpp), 60 FPS pacing (src/frame_rate.cpp), thread placement (src/thread_cores.cpp), preparing shaders found on the disc (tools/shader_list.py, src/shader_seed.cpp), the second screen (SecondScreen.java, reading the game in src/companion.cpp) | GPL-3.0 |
| [fnxf_xiii](https://github.com/recomp-nx/fnxf_xiii) by recomp-nx | Final Fantasy XIII function boundaries and game fixes; VMX dot product rounding; registers kept in the context (codegen); 60 FPS (src/frame_rate.cpp); the game's mutexes (src/game_locks.cpp); how the texts are packed (src/companion_state.cpp) | GPL-3.0 |
| [ReXGlue](https://github.com/rexglue/rexglue-sdk) | Recompiler and runtime SDK | BSD-3-Clause |
| [SDL3](https://github.com/libsdl-org/SDL) | Window, input, audio and the Android activity | zlib |
| [Xenia](https://github.com/xenia-project/xenia) | Xbox 360 research and the renderer ReXGlue derives from | BSD-3-Clause |
| [libadrenotools](https://github.com/bylaws/libadrenotools), with liblinkernsbypass | Loading a custom GPU driver on Android | BSD-2-Clause |
| [Turnip / Mesa](https://gitlab.freedesktop.org/mesa/mesa), packaged by [whitebelyash](https://github.com/whitebelyash/AdrenoToolsDrivers) | Vulkan driver for Adreno GPUs, downloaded at build time | MIT |
| [Termux](https://github.com/termux/termux-packages) packages | The compiler inside the app, which builds the game on the device (tools/android_kit.py): the programs below as Termux builds them, with some library names changed | each its own |
| [LLVM](https://github.com/llvm/llvm-project): clang, lld, compiler-rt, libc++, libunwind | Compiler, linker and their libraries | Apache-2.0 with LLVM exceptions |
| [zlib](https://github.com/madler/zlib), [Zstandard](https://github.com/facebook/zstd), [libxml2](https://gitlab.gnome.org/GNOME/libxml2), [libffi](https://github.com/libffi/libffi) | Libraries the compiler needs | zlib, BSD-3-Clause, MIT, MIT |
| [GNU libiconv](https://www.gnu.org/software/libiconv/) | Library the compiler needs, unchanged and as a separate file | LGPL-2.1-or-later |
| [Android NDK](https://developer.android.com/ndk) | Android headers and link libraries, for building on the device | Apache-2.0 and others, see its NOTICE files |
| [Gradle](https://github.com/gradle/gradle) wrapper (`android/gradlew*`, `android/gradle/`) | Building the APK | Apache-2.0 |

## Reached through ff13-lr-recomp

Its Android app and SDK patches, which this project adapts, build on these. Some patch
descriptions name them.

| Project | Contribution | Licence, as ff13-lr-recomp states it |
|---|---|---|
| [Lost Odyssey Recomp](https://github.com/freefrank/LostOdysseyRecomp) | Android app layer | GPL-3.0 |
| [lr-ffxiii-port](https://github.com/leftisthominid/lr-ffxiii-port) by leftisthominid | Android behaviour and runtime fixes | GPL-3.0 |
| [Lighthing-Recomp](https://github.com/naubasurq/Lighthing-Recomp) | Texture `exp_adjust` fix | MIT |
| [The Simpsons Game recomp](https://github.com/YesterMester/TheSimpsonsGameRecomp) | Vertex memory export as compute dispatches | GPL-3.0 |

Each project remains under its own licence and copyright.
