"""Copy the merged game folder to the device, resuming where it stopped.

    python -I tools/push_game_data.py GAME_DIR [--serial S]

Adapted from ff13-lr-recomp's tools/push_game_data.sh (GPL-3.0). A file is sent as
<name>.part and renamed once its size matches, so an interrupted copy is sent again.
Install the app and open it once first, so that it owns its folders.
"""
import argparse
import posixpath
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # -I leaves it out
from adb import FILES, Adb, AdbError  # noqa: E402

TARGET = f"{FILES}/game"
ATTEMPTS = 3


def local_files(game):
    """{relative path: size}; default.xex goes last so an unfinished copy cannot start."""
    files = {p.relative_to(game).as_posix(): p.stat().st_size
             for p in sorted(game.rglob("*")) if p.is_file() and p.suffix != ".part"}
    if "default.xex" not in files:
        raise AdbError(f"{game} has no default.xex (make it with tools/discs.py extract)")
    files["default.xex"] = files.pop("default.xex")
    return files


def remote_sizes(adb):
    adb.shell("mkdir", "-p", TARGET)
    sizes = {}
    for line in adb.shell("find", TARGET, "-type", "f", "-exec", "stat", "-c", "%s %n",
                          "{}", "+").splitlines():
        size, _, path = line.strip().partition(" ")
        if size.isdigit() and path.startswith(TARGET + "/"):
            sizes[path[len(TARGET) + 1:]] = int(size)
    return sizes


def push_file(adb, source, target, size):
    part = target + ".part"
    error = None
    for _ in range(ATTEMPTS):
        try:
            adb.shell("input", "keyevent", "KEYCODE_WAKEUP")  # USB stalls when asleep
            adb.shell("mkdir", "-p", posixpath.dirname(target))
            adb.run("push", source, part)
            sent = adb.shell("stat", "-c", "%s", part).strip()
            if sent != str(size):
                raise AdbError(f"size on the device is {sent}, expected {size}")
            adb.shell("mv", "-f", part, target)
            return
        except AdbError as e:
            error = e
    raise AdbError(f"{target}: {error}")


def push(adb, game):
    files = local_files(game)
    adb.run("get-state")
    there = remote_sizes(adb)
    todo = {name: size for name, size in files.items() if there.get(name) != size}
    print(f"{len(files) - len(todo)} files already on the device, {len(todo)} to copy "
          f"({sum(todo.values()):,} bytes)", flush=True)
    for i, (name, size) in enumerate(todo.items(), 1):
        print(f"[{i}/{len(todo)}] {name} ({size:,} bytes)", flush=True)
        push_file(adb, game / name, f"{TARGET}/{name}", size)
    print("push complete")


def main(argv=None, adb=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("game")
    parser.add_argument("--serial")
    args = parser.parse_args(argv)
    try:
        push(adb or Adb(args.serial), Path(args.game))
    except (AdbError, OSError) as e:
        print(f"error: {e}\nRun the same command again to resume.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
