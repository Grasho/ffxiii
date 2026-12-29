# XIII Droid

Play **Final Fantasy XIII** (Xbox 360) on your Android handheld at **60 FPS**. It runs as a native
app, not in an emulator.

Other languages: [Español](docs/LEEME.es.md)

### [Download the app](https://github.com/Grasho/ffxiii/releases)

[![Available on Recompa](https://recompa.app/badge-en.svg)](https://recompa.app/port/ffxiii-droid/)

**No game files are included.** You need your own copy of all three discs.

## Install

1. Put your three disc files (`.iso`) on your device.
2. Download `xiii-droid.apk` from the link above and install it.
3. Open **XIII Droid**, press **Choose disc files** and pick all three.
4. Wait while it sets up the game. This takes about 4 minutes on the AYN Thor, plus the time to
   copy the discs. Keep the device plugged in.
5. Press **PRESS START** and play.

The setup happens once. No PC is needed.

## What you need

- A device with a **Snapdragon** chip and Android 8 or newer. Only the **AYN Thor** has been tested
  so far; other devices may or may not work.
- Your **three discs as `.iso` files**. Unpack `.zip`, `.7z` or `.rar` files first.
- About **17 GB of free space** besides the `.iso` files. You can delete those after the setup.

## Good to know

- **Game language:** choose English, French, German, Italian or Spanish under **Options > Game
  language**, for menus and subtitles. The voices stay in English.
- **Not on an AYN Thor?** **Options > Graphics** has a lighter picture for slower devices and sharper
  ones for faster devices. **Options > Graphics driver** can load your own Turnip driver (an
  AdrenoTools `.zip`). These are not tested on other devices yet: please tell us how it runs.
- **It is an early version.** Only the opening chapter has been played. Movies, battles and saves
  work there.
- **It can run hot.** Too hot, or the battery empties too fast? Choose 30 FPS in **Options**, or
  limit the processor with an app like [ClusterTune](https://github.com/AurelioB/ClusterTune).
- **Updates:** install the new version over the old one. Your saves stay.
- **Do not uninstall the app without a backup.** That can delete your saves. Back them up under
  **Options > Saves**.

## Known problems

- Short stutters can happen the first time you reach a new area.
- Some ropes and banners flicker.
- A short sound glitch has been heard, rarely. The cause is not found yet.
- Movies run at 30 FPS and look softer than the game. That is how they are on the disc.

## Coming soon

- **Bottom screen:** support for the second screen of dual-screen handhelds like the AYN Thor. It is
  planned, not in the app yet, and has no date.

## Help

| Problem | Try this |
|---|---|
| "... is not a disc of this game" | Pick the `.iso` files themselves, not a packed file. |
| "Different release, will not work" | Your discs are another release. See the numbers below. |
| The setup stops | Press **Try again**. It carries on where it stopped. |
| "The game could not be translated" | Install the newest version over the old one, then press **Try again**. |
| The picture looks wrong | **Options > Graphics driver**: try another one. |
| It crashes or freezes | [Open an issue](https://github.com/Grasho/ffxiii/issues). Say which device you have and what you did, and attach the file from **Options > Save the logs as a file**. Never attach game files. |

<details>
<summary>Which discs work?</summary>

Only this release works for now. All three discs have Title ID `535107E4`.

| Disc | Media ID |
|---|---|
| 1 | `602A3E5A` |
| 2 | `40E764B6` |
| 3 | `0FE8E2F9` |

</details>

## For developers

You do not need this to play. To build the app from source, see [docs/building.md](docs/building.md).
Never add game files, generated code, shader caches or an APK made with the `native` step to this
repository, an issue or a pull request. Run `python -I tools/check_publish.py` before every push.

## Credits and licence

GPL-3.0, see [LICENSE](LICENSE). Built on
[ReXGlue](https://github.com/rexglue/rexglue-sdk),
[ff13-lr-recomp](https://github.com/Lazaer-YZY/ff13-lr-recomp) and
[fnxf_xiii](https://github.com/recomp-nx/fnxf_xiii); everyone is listed in [CREDITS.md](CREDITS.md).
The licence texts of everything inside the app are in the APK, as `assets/licences.txt`.

This is an unofficial project, not affiliated with or endorsed by Square Enix or Microsoft. Final
Fantasy and Xbox 360 are trademarks of their owners.
