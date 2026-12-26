# xiii-droid

An unofficial project to recompile the Xbox 360 release of the original Final
Fantasy XIII into a native arm64 Android app, built by you from your own discs.
The target device is the AYN Thor Pro/Max.

**Status: early development. Nothing has run on a device yet.** There is no
playable build, and there is nothing to download and install.

This project is not affiliated with or endorsed by Square Enix or Microsoft.
Final Fantasy and Xbox 360 are trademarks of their owners.

## What you will need

- Your own copy of the game, as images of all three discs.
- The supported release only: Title ID `535107E4`, Media ID `602A3E5A`.
  Anything else is refused.
- A Windows 10 or 11 PC to build on.
- An arm64 Android device (Android 8.0 or newer is the build minimum; this says
  nothing about which devices can run the game well).

[docs/building.md](docs/building.md) describes the build. Parts of it are still untested
and are marked there.

## What is not in this repository

No disc images, game executable, game assets, generated C++, shader caches or
APKs. Do not add them in issues or pull requests either.

Before pushing, run the check (or install it as a pre-push hook):

    python -I tools/check_publish.py
    python -I tools/install_hooks.py

## Known problems

- A side character (Sazh) is not drawn in places. Not yet explained. To test, put
  `vmx_dot_console_rounding=false` (the old maths) or
  `guest_interrupts_take_global_lock=false` (the old locking) in
  `Android/data/io.github.xiiidroid/files/live.txt` before starting the game.
- Character models still flicker in places. Not yet solved.
- Some places pause for one to three seconds.

## Licence

GPL-3.0, see [LICENSE](LICENSE). Projects this one builds on are listed in
[CREDITS.md](CREDITS.md).
