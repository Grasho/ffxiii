# xiii-droid

Play Final Fantasy XIII, the Xbox 360 version, on an Android handheld at 60 FPS. It runs as a
native app, not in an emulator. You bring your own three game discs.

**Early version.** The opening chapter works, with sound, movies, battles and saves. Nobody has
played further yet.

An unofficial project, not affiliated with or endorsed by Square Enix or Microsoft. Final Fantasy
and Xbox 360 are trademarks of their owners.

## What you need

- **An Android device with a Snapdragon chip** and about 17 GB free. The AYN Thor (Snapdragon 8
  Gen 2) is the only one we have tested, but it is not a requirement. Tell us how yours does.
- **All three discs** of your own Xbox 360 copy, as `.iso` files. It has to be this release:

  | Disc | Title ID | Media ID |
  |---|---|---|
  | 1 | `535107E4` | `602A3E5A` |
  | 2 | `535107E4` | `40E764B6` |
  | 3 | `535107E4` | `0FE8E2F9` |

- **For now, a Windows 11 PC** with about 60 GB free, and a USB cable. You need it once, to make
  the app. After that the game runs on the handheld alone.

## Install

**What we are working on:** install the app, choose your three discs, wait while it sets itself
up, play. No PC. This is not ready, and we do not know yet whether it will work out.

**What works today:** you make the app on a PC, following the **[install
guide](docs/building.md)**. You copy and paste commands; no programming.

Why is there no ready-made app to download? The finished app contains the game's own program,
which is not ours to share. So everyone makes theirs from their own discs.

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
