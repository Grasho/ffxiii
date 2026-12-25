import posixpath
import shlex
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "tools"))
import logs  # noqa: E402
import push_game_data as push  # noqa: E402
from adb import Adb, AdbError  # noqa: E402


class FakeAdb(Adb):
    """A device held in a dict; shell() still goes through Adb's real quoting."""

    def __init__(self, truncate=()):
        self.files = {}          # device path -> bytes
        self.pushed = []         # device paths, in order
        self.truncate = list(truncate)  # names whose next push arrives short

    def run(self, *args):
        command = args[0]
        if command == "get-state":
            return "device\n"
        if command == "push":
            data = Path(args[1]).read_bytes()
            name = posixpath.basename(args[2])[:-len(".part")]
            if name in self.truncate:
                self.truncate.remove(name)
                data = data[:-1]
            self.files[args[2]] = data
            self.pushed.append(args[2])
            return ""
        if command == "logcat":
            return "a log line\n"
        if command == "pull":
            raise AdbError("no such folder")
        words = shlex.split(args[1])
        if words[0] == "find":
            return "".join(f"{len(d)} {p}\n" for p, d in self.files.items()
                           if p.startswith(words[1] + "/"))
        if words[0] == "stat":
            return f"{len(self.files[words[-1]])}\n"
        if words[0] == "mv":
            self.files[words[-1]] = self.files.pop(words[-2])
        return ""


class PushTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.game = Path(temp.name) / "game data (1)"
        for name, size in (("default.xex", 8), ("white_data/a file (x).bin", 5),
                           ("_discs/2/white_data/img.key", 3), ("white_data/b.part", 1)):
            path = self.game / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b"x" * size)

    def sent(self, adb):
        return [p[len(push.TARGET) + 1:-len(".part")] for p in adb.pushed]

    def test_copies_everything_with_default_xex_last(self):
        adb = FakeAdb()
        self.assertEqual(push.main([str(self.game)], adb), 0)
        self.assertEqual(self.sent(adb)[-1], "default.xex")
        self.assertEqual(sorted(adb.files), sorted(f"{push.TARGET}/{n}" for n in (
            "default.xex", "white_data/a file (x).bin", "_discs/2/white_data/img.key")))

    def test_second_run_copies_only_what_differs(self):
        adb = FakeAdb()
        push.main([str(self.game)], adb)
        adb.pushed.clear()
        adb.files[f"{push.TARGET}/white_data/a file (x).bin"] = b"xx"  # truncated
        self.assertEqual(push.main([str(self.game)], adb), 0)
        self.assertEqual(self.sent(adb), ["white_data/a file (x).bin"])

    def test_short_transfer_is_retried(self):
        adb = FakeAdb(truncate=["img.key"])
        self.assertEqual(push.main([str(self.game)], adb), 0)
        self.assertEqual(self.sent(adb).count("_discs/2/white_data/img.key"), 2)

    def test_short_file_never_takes_the_real_name(self):
        adb = FakeAdb(truncate=["img.key"] * push.ATTEMPTS)
        self.assertEqual(push.main([str(self.game)], adb), 1)
        self.assertNotIn(f"{push.TARGET}/_discs/2/white_data/img.key", adb.files)
        self.assertNotIn(f"{push.TARGET}/default.xex", adb.files)

    def test_folder_without_default_xex_is_refused(self):
        (self.game / "default.xex").unlink()
        adb = FakeAdb()
        self.assertEqual(push.main([str(self.game)], adb), 1)
        self.assertEqual(adb.pushed, [])

    def test_logs_survive_a_missing_app_folder(self):
        out = self.game.parent / "out"
        self.assertEqual(logs.main([], FakeAdb(), out), 0)
        self.assertEqual(next(out.rglob("logcat.txt")).read_text(), "a log line\n")


if __name__ == "__main__":
    unittest.main()
