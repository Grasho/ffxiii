"""Compiles Backup.java (plain Java) with a JDK: saves go into a .zip and come back unchanged."""
import subprocess
import tempfile
import unittest
import zipfile
from pathlib import Path

from test_game_check import SOURCE, jdk_tool

HARNESS = """
package io.github.xiiidroid;
import java.io.*;
public class Main {
    public static void main(String[] a) throws Exception {
        try {
            if (a[0].equals("saves")) Backup.saves(new File(a[1]), new FileOutputStream(a[2]));
            else if (a[0].equals("logs")) Backup.logs(new File(a[1]), "a device", new FileOutputStream(a[2]));
            else if (a[0].equals("has")) System.out.print(Backup.hasSaves(new File(a[1])));
            else Backup.restore(new FileInputStream(a[2]), new File(a[1]), new File(a[3]));
        } catch (Backup.BadBackup e) {
            System.out.print("bad: " + e.getMessage());
        } catch (IOException e) {
            System.out.print("io: " + e.getMessage());
        }
    }
}
"""
SAVE = "B13EBABEBABEBABE/535107E4/00000001/ff13-00.dat/ff13-00.dat"


def tree(folder):
    return {p.relative_to(folder).as_posix(): p.read_bytes() for p in folder.rglob("*") if p.is_file()}


@unittest.skipUnless(jdk_tool("javac"), "no JDK")
class BackupTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.build = tempfile.TemporaryDirectory()
        root = Path(cls.build.name)
        (root / "Main.java").write_text(HARNESS)
        subprocess.run([jdk_tool("javac"), "--release", "17", "-d", str(root / "classes"), str(root / "Main.java"),
                        str(SOURCE.with_name("Backup.java"))], check=True)
        cls.classes = str(root / "classes")

    @classmethod
    def tearDownClass(cls):
        cls.build.cleanup()

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.user, self.zip, self.before = self.root / "user", self.root / "b.zip", self.root / "user.before"
        self.write(self.user, {SAVE: b"old save" * 20000, "achievements/535107E4.toml": b"x = 1", "empty": b""})

    def write(self, folder, files):
        for name, data in files.items():
            (folder / name).parent.mkdir(parents=True, exist_ok=True)
            (folder / name).write_bytes(data)

    def java(self, *args):
        return subprocess.run([jdk_tool("java"), "-cp", self.classes, "io.github.xiiidroid.Main",
                               *map(str, args)], capture_output=True, text=True, check=True).stdout

    def restore(self):
        return self.java("restore", self.user, self.zip, self.before)

    def refused(self, why):
        """A bad file changes nothing and leaves nothing behind."""
        now = tree(self.user)
        self.assertIn(why, self.restore())
        self.assertEqual(tree(self.user), now)
        self.assertEqual(sorted(p.name for p in self.root.iterdir()), ["b.zip", "user"])

    def test_there_and_back(self):
        old = tree(self.user)
        self.assertEqual(self.java("saves", self.user, self.zip), "")
        (self.user / SAVE).write_bytes(b"newer save")
        newer = tree(self.user)
        self.assertEqual(self.restore(), "")
        self.assertEqual(tree(self.user), old)
        self.assertEqual(tree(self.before), newer)
        self.assertFalse((self.root / "user.new").exists())

    def test_into_a_new_installation(self):
        old = tree(self.user)
        self.java("saves", self.user, self.zip)
        self.user.rename(self.root / "elsewhere")
        self.assertEqual(self.restore(), "")
        self.assertEqual(tree(self.user), old)
        self.assertFalse(self.before.exists())

    def test_cut_short_anywhere(self):
        self.java("saves", self.user, self.zip)
        whole = self.zip.read_bytes()
        end = whole.index(b"xiii-droid-saves.txt") - 30
        for length in (0, 10, end // 2, end - 1, end, end + 20):
            with self.subTest(length=length):
                self.zip.write_bytes(whole[:length])
                self.refused("bad: ")

    def test_changed_byte(self):
        self.write(self.user, {SAVE: bytes(range(256)) * 40})
        self.java("saves", self.user, self.zip)
        data = bytearray(self.zip.read_bytes())
        data[data.index(SAVE.encode()) + len(SAVE) + 40] ^= 0xFF
        self.zip.write_bytes(data)
        self.refused("bad: ")

    def test_other_files(self):
        for files in ({"photo.jpg": "x"}, {"saves/../../outside": "x", "xiii-droid-saves.txt": "1"},
                      {"saves/readme": "x", "xiii-droid-saves.txt": "1"},
                      {"saves/" + SAVE: "x", "xiii-droid-saves.txt": "2"}):
            with self.subTest(files=files):
                with zipfile.ZipFile(self.zip, "w") as out:
                    for name, value in files.items():
                        out.writestr(name, value)
                self.refused("bad: ")
        self.zip.write_bytes(b"not a zip file at all")
        self.refused("bad: ")

    def test_never_overwrites_kept_saves(self):
        self.java("saves", self.user, self.zip)
        self.write(self.before, {"kept": b"1"})
        now = tree(self.user)
        self.assertIn("io: ", self.restore())
        self.assertEqual((tree(self.user), tree(self.before)), (now, {"kept": b"1"}))

    def test_has_saves(self):
        self.assertEqual(self.java("has", self.user), "true")
        (self.user / SAVE).unlink()
        self.assertEqual(self.java("has", self.user), "false")
        self.assertEqual(self.java("has", self.root / "nothing"), "false")

    def test_logs(self):
        self.java("logs", self.user, self.zip)
        with zipfile.ZipFile(self.zip) as made:
            self.assertIsNone(made.testzip())
            self.assertEqual(made.read("device.txt"), b"a device")
            self.assertIn("logs/achievements/535107E4.toml", made.namelist())


if __name__ == "__main__":
    unittest.main()
