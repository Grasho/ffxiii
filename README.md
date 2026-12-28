# xiii-droid

Play the Xbox 360 version of the original Final Fantasy XIII as a native Android app at
60 FPS, built by you from your own discs. Made for and tested on the AYN Thor.

It is not an emulator: a PC translates the game's program into C++ once and compiles it for
the handheld. An unofficial project, not affiliated with or endorsed by Square Enix or
Microsoft. Final Fantasy and Xbox 360 are trademarks of their owners.

**Status: early.** The opening chapter has been played on an AYN Thor at 60 FPS, with sound,
movies, battles and saves. Later chapters are untested.

## Install

There is no APK to download: it would contain the game's own code. You build it on a
Windows PC, one time, and copy it to the handheld.

**You need**

- Images (`.iso`) of all three discs of your own copy. Only one release works: Title ID
  `535107E4`, Media ID `602A3E5A` (disc 1). The guide shows how to check yours.
- A 64-bit Windows 11 PC with about 60 GB free, and a USB cable.
- An AYN Thor with about 17 GB free. Other arm64 devices with a Snapdragon GPU may work but
  are untested.

**The steps**, each explained in the **[install guide](docs/building.md)**:

1. Install the build tools.
2. Download this project.
3. Prepare the recompiler.
4. Unpack your discs.
5. Translate the game.
6. Build, install and copy the game to the handheld.

## Playing

- Open **XIII Droid** and press **PRESS START**. The built-in controls work as labelled.
- **Frame rate:** 60 is the default. **Options** also has 30, the console's rate, which runs
  cooler and makes the battery last longer.
- **Heat:** this is a demanding game. At 60 the Thor's processor can pass 90 °C when nothing
  limits its clocks. On ours, [ClusterTune](https://github.com/AurelioB/ClusterTune) (a
  separate app) on its medium profile kept 60 FPS at about 75-80 °C. Playing unplugged is also
  cooler than playing on a charger or a PC cable. If it still gets too hot, choose 30.
- **Saves:** save inside the game as usual, then wait for it to finish before closing the app.
  Uninstalling the app can delete your saves and the game data; [back them
  up](docs/building.md#back-up-your-saves) first.

## Known problems

- Some moving props can flicker, seen on a rope and banners near a save point.
- Short frame drops, mostly when an area loads or a battle starts or ends.
- The prerendered movies run at 30 FPS and look softer than play: that is how they are on the
  disc (1024x576).
- Only the opening chapter has been played, so expect more.

Something wrong? See [Troubleshooting](docs/building.md#troubleshooting), then open an issue.

## What is not in this repository

No disc images, game executable, game assets, generated C++, shader caches or APKs. Do not
add them in issues or pull requests either, and do not share the APK you build.

Before pushing, run the check (or install it as a pre-push hook):

    python -I tools/check_publish.py
    python -I tools/install_hooks.py

## Licence

GPL-3.0, see [LICENSE](LICENSE). Projects this one builds on, first of all
[ff13-lr-recomp](https://github.com/Lazaer-YZY/ff13-lr-recomp),
[fnxf_xiii](https://github.com/recomp-nx/fnxf_xiii) and
[ReXGlue](https://github.com/rexglue/rexglue-sdk), are listed in [CREDITS.md](CREDITS.md).
