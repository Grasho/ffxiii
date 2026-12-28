# xiii-droid

An unofficial project to recompile the Xbox 360 release of the original Final
Fantasy XIII into a native arm64 Android app, built by you from your own discs.
The target device is the AYN Thor Pro/Max.

**Status: early development.** The opening chapter plays on an AYN Thor at a mostly
steady 30 FPS, with sound and saves. 60 FPS is an experimental option and runs hotter. There is nothing to download and install: you
build it yourself.

This project is not affiliated with or endorsed by Square Enix or Microsoft.
Final Fantasy and Xbox 360 are trademarks of their owners.

## What you will need

- Your own copy of the game, as images of all three discs.
- The supported release only: Title ID `535107E4`, Media ID `602A3E5A`.
  Anything else is refused.
- A Windows 10 or 11 PC to build on.
- An arm64 Android device (Android 8.0 or newer is the build minimum; this says
  nothing about which devices can run the game well).

[docs/building.md](docs/building.md) describes the build. It has been
followed on one PC only.

## What is not in this repository

No disc images, game executable, game assets, generated C++, shader caches or
APKs. Do not add them in issues or pull requests either.

Before pushing, run the check (or install it as a pre-push hook):

    python -I tools/check_publish.py
    python -I tools/install_hooks.py

## Known problems

- Short frame drops, mostly when an area loads or a battle starts or ends.
- The prerendered movies stay at 30 FPS and look softer than play: on the disc they are
  1024x576 at 30 FPS.
- Only the opening chapter has been played so far, so expect more.

## Licence

GPL-3.0, see [LICENSE](LICENSE). Projects this one builds on are listed in
[CREDITS.md](CREDITS.md).
