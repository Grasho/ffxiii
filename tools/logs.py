"""Collect logcat and the app's log folder into out/device-logs/<time>/.

    python -I tools/logs.py [--serial S]
"""
import argparse
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # -I leaves it out
from adb import FILES, Adb, AdbError  # noqa: E402

OUT = Path(__file__).resolve().parent.parent / "out" / "device-logs"


def collect(adb, folder):
    folder.mkdir(parents=True, exist_ok=True)
    (folder / "logcat.txt").write_text(adb.run("logcat", "-d"), encoding="utf-8")
    try:
        adb.run("pull", f"{FILES}/logs", folder)
    except AdbError as e:
        print(f"warning: no app logs ({e})", file=sys.stderr)


def main(argv=None, adb=None, out=OUT):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--serial")
    args = parser.parse_args(argv)
    folder = out / time.strftime("%Y%m%d-%H%M%S")
    try:
        collect(adb or Adb(args.serial), folder)
    except (AdbError, OSError) as e:
        print(f"error: {e}", file=sys.stderr)
        return 1
    print(f"logs: {folder}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
