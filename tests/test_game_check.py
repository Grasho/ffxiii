"""Compiles GameCheck.java (plain Java) with a JDK and runs it on synthetic game folders."""
import os
import shutil
import struct
import subprocess
import tempfile
import unittest
import xml.etree.ElementTree as ElementTree
from pathlib import Path

ANDROID = Path(__file__).resolve().parent.parent / "android"
SOURCE = ANDROID / "app/src/main/java/io/github/xiiidroid/GameCheck.java"
HARNESS = """
package io.github.xiiidroid;
public class Main {
    public static void main(String[] args) {
        System.out.print(String.valueOf(GameCheck.problem(new java.io.File(args[0]))));
    }
}
"""


def jdk_tool(name):
    home = Path(os.environ.get("JAVA_HOME", r"C:\dev\jdk17"))
    bundled = home / "bin" / (name + ".exe")
    return str(bundled) if bundled.is_file() else shutil.which(name)


def xex(title=0x535107E4, media=0x602A3E5A):
    header = struct.pack(">4sIIIII", b"XEX2", 0, 64, 0, 0, 1) + struct.pack(">II", 0x40006, 32)
    info = struct.pack(">IIIIBBBB", media, 0, 0, title, 0, 0, 1, 3)
    return header + info + bytes(64)


@unittest.skipUnless(jdk_tool("javac"), "no JDK")
class GameCheckTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        root = Path(cls.temp.name)
        (root / "Main.java").write_text(HARNESS)
        subprocess.run([jdk_tool("javac"), "-d", str(root / "classes"), str(SOURCE),
                        str(root / "Main.java")], check=True)
        cls.classes = str(root / "classes")

    @classmethod
    def tearDownClass(cls):
        cls.temp.cleanup()

    def check(self, data, folders=("white_data", "_discs/1", "_discs/2", "_discs/3")):
        with tempfile.TemporaryDirectory() as temp:
            game = Path(temp)
            if data is not None:
                (game / "default.xex").write_bytes(data)
            for folder in folders:
                (game / folder).mkdir(parents=True)
                (game / folder / "file").write_bytes(b"x")
            return subprocess.run([jdk_tool("java"), "-cp", self.classes, "io.github.xiiidroid.Main",
                                   temp], capture_output=True, text=True, check=True).stdout

    def test_supported_game_is_accepted(self):
        self.assertEqual(self.check(xex()), "null")

    def test_other_release_is_refused_with_its_ids(self):
        message = self.check(xex(media=0x40E764B6))
        self.assertIn("Unsupported default.xex", message)
        self.assertIn("40E764B6", message)

    def test_missing_and_damaged_files(self):
        self.assertIn("missing", self.check(None))
        self.assertIn("cannot be read", self.check(b"not an executable at all, not one"))
        self.assertIn("_discs/3", self.check(xex(), ("white_data", "_discs/1", "_discs/2")))


class XmlTest(unittest.TestCase):
    def test_every_xml_file_parses(self):
        files = list((ANDROID / "app/src/main").rglob("*.xml"))
        self.assertTrue(files)
        for path in files:
            ElementTree.parse(path)


if __name__ == "__main__":
    unittest.main()
