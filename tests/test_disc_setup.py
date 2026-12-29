"""Runs the app's disc reader (plain Java) on the images of test_discs.py: same result as tools/discs.py."""
import subprocess
import tempfile
import unittest
from pathlib import Path

from test_discs import Base, disc_files, make_xex
from test_game_check import SOURCE, jdk_tool

HARNESS = """
package io.github.xiiidroid;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
public class Main {
    public static void main(String[] args) throws Exception {
        DiscImage[] discs = new DiscImage[3];
        try {
            for (int i = 1; i < args.length; ++i) {
                DiscImage disc = new DiscImage(FileChannel.open(Paths.get(args[i])));
                System.out.println(disc.number + " " + disc.isTheGame() + " " + disc.isSupported());
                if (disc.isSupported()) discs[disc.number - 1] = disc;
            }
        } catch (IOException e) {
            System.out.println(e.getMessage());
            return;
        }
        if (args[0].equals("info")) return;
        DiscCopy copy = new DiscCopy(discs, new File(args[0]));
        System.out.println("missing " + copy.missing());
        long[] last = new long[2];
        copy.run((done, total) -> { last[0] = done; last[1] = total; });
        System.out.println(last[0] == last[1] ? "complete" : "wrong count");
        System.out.println("missing " + copy.missing());
    }
}
"""


@unittest.skipUnless(jdk_tool("javac"), "no JDK")
class DiscSetupTest(Base):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        root = Path(cls.temp.name)
        (root / "Main.java").write_text(HARNESS)
        subprocess.run([jdk_tool("javac"), "-d", str(root / "classes"), str(root / "Main.java"),
                        str(SOURCE.with_name("DiscImage.java")), str(SOURCE.with_name("DiscCopy.java"))],
                       check=True)
        cls.classes = str(root / "classes")

    @classmethod
    def tearDownClass(cls):
        cls.temp.cleanup()

    def java(self, *args):
        return subprocess.run([jdk_tool("java"), "-cp", self.classes, "io.github.xiiidroid.Main",
                               *map(str, args)], capture_output=True, text=True, check=True).stdout

    def test_same_folder_as_the_pc_tool(self):
        isos = self.all_isos()
        self.assertEqual(self.extract(isos)[0], 0)
        expected = self.tree()
        self.out = self.tmp / "app"
        out = self.java(self.out, *reversed(isos))
        self.assertIn("complete", out)
        self.assertTrue(out.rstrip().endswith("missing 0"), out)
        self.assertEqual(self.tree(), expected)

    def test_carries_on_after_a_stop(self):
        isos = self.all_isos()
        self.java(self.out, *isos)
        expected = self.tree()
        (self.out / "default.xex").unlink()
        (self.out / "white_data/sys/shared.bin").write_bytes(b"cut")
        (self.out / "white_data/sys/shared.bin.part").write_bytes(b"left over")
        self.assertIn("missing %d" % (5000 + len(make_xex(1))), self.java(self.out, *isos))
        self.assertEqual(self.tree(), expected)

    def test_offset_partition(self):
        self.assertIn("2 true true", self.java("info", self.iso(2, partition=0x2080000)))

    def test_other_release_and_other_game(self):
        other = self.iso(2, {"default.xex": make_xex(2, media=0x12345678)}, name="a.iso")
        self.assertIn("2 true false", self.java("info", other))
        game = self.iso(1, {"default.xex": make_xex(1, title=1)}, name="b.iso")
        self.assertIn("1 false false", self.java("info", game))

    def test_bad_images_are_refused(self):
        text = self.tmp / "text.iso"
        text.write_bytes(bytes(100000))
        self.assertIn("not an Xbox 360 disc", self.java("info", text))
        cut = Path(self.iso(1))
        cut.write_bytes(cut.read_bytes()[:36 * 2048])
        self.assertIn("cut short", self.java("info", cut))
        for name in ("..", "a:b", "nul.txt", "_discs"):
            files = dict(disc_files(1), **{name: b"x"})
            self.assertIn("unsafe", self.java("info", self.iso(1, files, name="bad.iso")), name)


del Base  # or its tests would run here too

if __name__ == "__main__":
    unittest.main()
