# Building it yourself on a PC

**You do not need this to play.** The app sets itself up from your discs; see the
[README](../README.md#install). This page is for changing the app, or for making everything from the
source yourself.

There are two kinds of app. Steps 1 to 6 make one with the game's program already inside, only for
your own use. [An app for everyone](#an-app-for-everyone) has a compiler inside instead, and builds
the game on the device.

**Tested on** one Windows 11 PC (16 threads, 32 GB of memory) and one AYN Thor. Steps 2, 3, 5 and the
build in step 6 were repeated on a fresh copy of the project: about 9 minutes for step 3, 20 seconds
for step 5 and 3 minutes for the build. Installing the tools (step 1) has not been repeated on a
new PC, so tell us if something is missing.

**Space on the PC:** about 15 GB for the game data, 12 GB for tools and build files, plus Visual
Studio and your disc images.

Type the commands in a **Command Prompt** (Start, type `cmd`, Enter), not PowerShell. Use the
folders shown here (`C:\dev\...`): the tools look there by default and avoid problems with
spaces or OneDrive. [Other folders](#other-folders) are possible.

## 1. Install the build tools

**Git, Python and Visual Studio Build Tools** (C++ compiler, CMake, Windows SDK):

    winget install -e --id Git.Git
    winget install -e --id Python.Python.3.13
    winget install -e --id Microsoft.VisualStudio.BuildTools --override "--wait --passive --add Microsoft.VisualStudio.Workload.VCTools --includeRecommended"

Close the Command Prompt and open a new one, so that it finds them. `python --version` should
print a version; if the Microsoft Store opens instead, turn off the `python.exe` entry under
Settings > Apps > Advanced app settings > App execution aliases.

**LLVM 22.1.8** (862 MB) and **Java 17**:

    mkdir C:\dev\dl C:\dev\llvm C:\dev\jdk17
    curl -L -o C:\dev\dl\llvm.tar.xz "https://github.com/llvm/llvm-project/releases/download/llvmorg-22.1.8/clang+llvm-22.1.8-x86_64-pc-windows-msvc.tar.xz"
    curl -L -o C:\dev\dl\jdk17.zip "https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse"
    tar -xf C:\dev\dl\llvm.tar.xz -C C:\dev\llvm --strip-components=1
    tar -xf C:\dev\dl\jdk17.zip -C C:\dev\jdk17 --strip-components=1

Check: both of these print a version.

    C:\dev\llvm\bin\clang.exe --version
    C:\dev\jdk17\bin\java.exe -version

## 2. Download this project

    cd /d C:\dev
    git clone --recursive https://github.com/Grasho/ffxiii
    cd ffxiii

All later commands are typed in `C:\dev\ffxiii`.

Now the **Android tools**. Google shows its licences; read them and answer each one with `y` if
you agree:

    powershell -ExecutionPolicy Bypass -File tools\setup_android.ps1

## 3. Prepare the recompiler

    tools\setup_sdk.cmd

This downloads ReXGlue, adds our patches and builds it. It is ready when the last line shows a
version.

## 4. Unpack your discs

First check that you have the supported release. Put in the paths of your own files:

    python -I tools\discs.py info "D:\disc1.iso" "D:\disc2.iso" "D:\disc3.iso"

| Disc | Title ID | Media ID |
|---|---|---|
| 1 | `535107E4` | `602A3E5A` |
| 2 | `535107E4` | `40E764B6` |
| 3 | `535107E4` | `0FE8E2F9` |

Other releases are refused. If yours match, unpack all three into one folder:

    python -I tools\discs.py extract --out C:\dev\ffxiii-gamedata "D:\disc1.iso" "D:\disc2.iso" "D:\disc3.iso"

## 5. Translate the game

    tools\codegen.cmd C:\dev\ffxiii-gamedata

This turns the game's program into C++ in the folder `generated`. Never share that folder.

## 6. Build, install and copy

On the Thor:

1. Settings > About: tap the build number seven times.
2. Settings > System > Developer options: turn on **USB debugging**.
3. Connect it to the PC, unlock it and accept the question on its screen.

Then, on the PC:

    tools\build_and_install.cmd C:\dev\ffxiii-gamedata

It builds the app, installs it, opens it once and copies the game (about 16 GB). Keep the Thor
connected. If the copy stops, run the same command again: finished files are skipped.

When it says DONE, unplug the Thor, open **XIII Droid** and press **PRESS START**.

---

## Update to a newer version

Your saves and the game data on the Thor stay.

    cd /d C:\dev\ffxiii
    git pull --recurse-submodules
    rmdir /s /q C:\dev\rexglue-sdk
    tools\setup_sdk.cmd
    tools\codegen.cmd C:\dev\ffxiii-gamedata
    tools\build_and_install.cmd C:\dev\ffxiii-gamedata

The `rmdir` line removes the old patched ReXGlue, which `setup_sdk.cmd` would otherwise keep. Leave
out that line and the next one only if nothing under `patches` changed.

Always update from the PC you first installed from. Android refuses an app built on another PC, or
the one from the releases page, until the old one is uninstalled, and that can delete your saves.

## Back up your saves

With the game closed and the Thor connected:

    C:\dev\android-sdk\platform-tools\adb.exe pull /sdcard/Android/data/io.github.xiiidroid/files/user C:\dev\ffxiii-saves

## Troubleshooting

| Problem | Try |
|---|---|
| `tar` cannot open `llvm.tar.xz` | An older Windows. Unpack it with [7-Zip](https://www.7-zip.org) (twice: `.xz`, then `.tar`) so that `C:\dev\llvm\bin\clang.exe` exists. |
| "Visual Studio Build Tools ... were not found", "cmake or ninja not found" | Open the Visual Studio Installer, choose Modify and tick **Desktop development with C++** with its CMake tools. |
| "... is at ..., expected ..." from `setup_sdk.cmd` | An unfinished download. Delete `C:\dev\rexglue-sdk` and run it again. |
| "no devices/emulators found" or "unauthorized" | Unlock the Thor, accept the USB debugging question, try another cable or port. |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | The installed app came from another PC or from the releases page. Back up your saves, uninstall it, install again. |
| "The game data is missing" in the app | The copy did not finish. Run step 6 again. |
| "Unsupported default.xex" | Another release of the game. Only the one in step 4 works. |
| The build stops | Read the end of `out\android_build.log`. |
| Too hot, or a short battery life | See **Heat** in the [README](../README.md#playing), or choose 30 in Options. |
| Wrong graphics on a device other than the Thor | Options > Graphics driver: try the other one. |
| The game crashes or freezes | Collect the logs (below) and open an issue. |

Logs, with the Thor connected, right after the problem:

    python -I tools\logs.py

They land in `out\device-logs`. Look through them for personal details before you attach them.
Never attach game files or the APK.

## Other folders

Set these before running the tools, for example `set ANDROID_HOME=D:\android-sdk`:

| Variable | Default |
|---|---|
| `XIII_LLVM` | `C:\dev\llvm` |
| `XIII_JDK` (`tools\*.cmd`) and `JAVA_HOME` (`build_android.py`) | `C:\dev\jdk17` |
| `ANDROID_HOME` | `C:\dev\android-sdk` |
| `REXGLUE_SDK_SOURCE` | `C:\dev\rexglue-sdk` |
| `REXGLUE_PREFIX` | `C:\dev\rexglue` |
| `REXGLUE_ANDROID_PREFIX` | `C:\dev\rexglue-android` |

`setup_android.ps1` does not read them: it always uses `C:\dev\jdk17` and `C:\dev\android-sdk`.

## Step by step instead of `build_and_install.cmd`

    python -I tools\build_android.py sdk native apk
    python -I tools\build_android.py install
    python -I tools\push_game_data.py C:\dev\ffxiii-gamedata

Open the app once between the last two, so that it creates its folders, and close it again.
The APK is `android\app\build\outputs\apk\debug\app-debug.apk`; Gradle, the Android plugin and the
Turnip driver are downloaded during the build.

## An app for everyone

After steps 1 to 5:

    python -I tools\build_android.py sdk kit release

This downloads the compiler (pinned Termux packages) and makes an APK without any game code in
`android\app\build\outputs\apk\release`. To sign it, set `XIII_SIGNING` to a properties file with
`storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Keep that file and the key outside this
repository, and keep a copy: updates only install over the old app when they are signed with the
same key.

For trying it out, `python -I tools\build_android.py sdk kit apk` makes a debug version. With
`XIII_APP_ID` set to another name, it installs beside the normal app.

## Publishing a version

Name the release after its main change, for example "XIII Droid 0.2.0: Dual Screen update", and start
the notes with what is new. Recompa shows both in the app. Add a line to "What changed in each
version" in the README and the Spanish guide.

Attach two files to the GitHub release: the signed app, named exactly `xiii-droid.apk`, and
[`recompa.json`](../recompa.json). [Recompa](https://recompa.app) reads its description and install
steps from the `recompa.json` of the newest release, so keep that file in English and in step with
the README. When the README changes, change the [Spanish guide](LEEME.es.md) too.
