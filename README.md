# xiii-droid

Play Final Fantasy XIII, the Xbox 360 version, on an Android handheld at 60 FPS. It runs as a
native app, not in an emulator. You bring your own three game discs.

**Early version.** The opening chapter works, with sound, movies, battles and saves. Nobody has
played further yet.

An unofficial project, not affiliated with or endorsed by Square Enix or Microsoft. Final Fantasy
and Xbox 360 are trademarks of their owners.

## What you need

- **An Android device with a Snapdragon chip**, Android 8 or newer. The AYN Thor (Snapdragon 8
  Gen 2) is the only one we have tested, but it is not a requirement. Tell us how yours does.
- **All three discs** of your own Xbox 360 copy, as `.iso` files on that device.
- **About 17 GB of free space** next to those files. You can delete them after the setup.

No PC needed, except perhaps to get the `.iso` files onto the device.

## Install

1. Download the newest `xiii-droid.apk` from the [releases page](https://github.com/Grasho/ffxiii/releases)
   and open it. Android asks once whether you allow installing apps from there.
2. Open **XIII Droid**, press **PRESS START**, then **Choose disc files**, and pick your three
   `.iso` files.
3. Wait. The app copies the game and builds it for your device, about 4 minutes on the Thor.
   Keep it plugged in; you can turn the screen off.
4. Press **PRESS START** and play.

The app contains nothing of the game. It makes the game on your device, from your own discs, and
that is why it asks for them.

**"Different release, will not work"?** Only one release works for now. These are its numbers:

| Disc | Title ID | Media ID |
|---|---|---|
| 1 | `535107E4` | `602A3E5A` |
| 2 | `535107E4` | `40E764B6` |
| 3 | `535107E4` | `0FE8E2F9` |

**Updating:** install the new version over the old one. Your saves stay, and the discs are not
needed again. The app may build the game once more.

## Playing

- Open **XIII Droid** and press **PRESS START**. The built-in controls work as labelled.
- **Frame rate:** 60 is the default. **Options** also has 30, the console's rate, which runs
  cooler and makes the battery last longer.
- **Heat:** this is a demanding game. At 60 the Thor's processor can pass 90 °C when nothing
  limits its clocks. On ours, [ClusterTune](https://github.com/AurelioB/ClusterTune) (a
  separate app) on its medium profile kept 60 FPS at about 75-80 °C. Playing unplugged is also
  cooler than playing on a charger or a PC cable. If it still gets too hot, choose 30.
- **Saves:** save inside the game as usual, then wait for it to finish before closing the app.
  Uninstalling the app can delete your saves and the game data. The saves are in
  `Android/data/io.github.xiiidroid/files/user`; copy that folder first, for example to a PC with
  a USB cable.

## Known problems

- Some moving props can flicker, seen on a rope and banners near a save point.
- Short frame drops, mostly when an area loads or a battle starts or ends.
- The prerendered movies run at 30 FPS and look softer than play: that is how they are on the
  disc (1024x576).
- Only the opening chapter has been played, so expect more.

## When something goes wrong

| Problem | Try |
|---|---|
| "... is not a disc of this game" | A `.zip`, `.7z` or `.rar` has to be unpacked first. The app needs the `.iso` files themselves. |
| The setup stops | Read the reason on the screen, then press **Try again**. It carries on where it stopped. |
| Android will not install the app over an older one | The old one was made on a PC, with another signature. Save your progress as described under **Saves**, uninstall it, then install the new one. |
| Too hot, or a short battery life | See **Heat** above, or choose 30 in Options. |
| Wrong graphics on a device other than the Thor | Options > Graphics driver: try the other one. |
| A crash or a freeze | Open an issue. Say which device you have and what you did. Options shows where the logs are; look through them for personal details first, and never attach game files. |

## Build it yourself

You do not need this to play. To change the app, or to make it on a Windows PC from the source, see
[docs/building.md](docs/building.md).

## What is not in this repository

No disc images, game executable, game assets, generated C++ or shader caches. Do not add them in
issues or pull requests either. An APK made with the `native` step holds the game's own program:
never share that one.

Before pushing, run the check (or install it as a pre-push hook):

    python -I tools/check_publish.py
    python -I tools/install_hooks.py

## Licence

GPL-3.0, see [LICENSE](LICENSE). Projects this one builds on, first of all
[ff13-lr-recomp](https://github.com/Lazaer-YZY/ff13-lr-recomp),
[fnxf_xiii](https://github.com/recomp-nx/fnxf_xiii) and
[ReXGlue](https://github.com/rexglue/rexglue-sdk), are listed in [CREDITS.md](CREDITS.md). The licence texts of everything inside the app are in the
APK itself, as `assets/licences.txt`.
