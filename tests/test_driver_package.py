"""Compiles DriverPackage.java and GraphicsQuality.java (plain Java) with a JDK."""
import io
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
        if (a[0].equals("flags")) { System.out.print(DriverPackage.turnipFlags(a[1])); return; }
        if (a[0].equals("quality")) { System.out.print(GraphicsQuality.of(a[1]).settings()); return; }
        try {
            File directory = new File(a[1]);
            System.out.print(DriverPackage.unpack(new FileInputStream(a[2]), directory));
            DriverPackage.checkLibrary(directory, "driver.so");
        } catch (DriverPackage.BadPackage e) {
            System.out.print("bad: " + e.getMessage());
        }
    }
}
"""
ELF = b"\x7fELF\x02\x01\x01" + bytes(9) + b"\x03\x00\xb7\x00" + bytes(100)


@unittest.skipUnless(jdk_tool("javac"), "no JDK")
class DriverPackageTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.build = tempfile.TemporaryDirectory()
        root = Path(cls.build.name)
        (root / "Main.java").write_text(HARNESS)
        subprocess.run([jdk_tool("javac"), "--release", "17", "-d", str(root / "classes"), str(root / "Main.java"),
                        str(SOURCE.with_name("DriverPackage.java")), str(SOURCE.with_name("GraphicsQuality.java"))],
                       check=True)
        cls.classes = str(root / "classes")

    @classmethod
    def tearDownClass(cls):
        cls.build.cleanup()

    def run_java(self, *arguments):
        return subprocess.run([jdk_tool("java"), "-cp", self.classes, "io.github.xiiidroid.Main", *map(str, arguments)],
                              capture_output=True, text=True, check=True).stdout

    def unpack(self, files):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        data = io.BytesIO()
        with zipfile.ZipFile(data, "w", zipfile.ZIP_DEFLATED) as archive:
            for name, content in files.items():
                archive.writestr(name, content)
        (self.root / "d.zip").write_bytes(data.getvalue() if files else b"not a zip")
        out = self.run_java("unpack", self.root / "driver", self.root / "d.zip")
        self.files = sorted(p.relative_to(self.root).as_posix() for p in self.root.rglob("*") if p.is_file())
        return out

    def test_a_package_is_unpacked(self):
        self.assertEqual(self.unpack({"meta.json": "{}", "driver.so": ELF}), "{}")
        self.assertEqual((self.root / "driver/driver.so").read_bytes(), ELF)

    def test_a_package_in_a_folder_is_unpacked_flat(self):
        self.assertEqual(self.unpack({"turnip/meta.json": "{}", "turnip/._driver.so": b"x", "turnip/driver.so": ELF}), "{}")
        self.assertEqual(self.files, ["d.zip", "driver/driver.so"])

    def test_no_entry_leaves_the_folder(self):
        self.unpack({"../../evil.so": ELF, "..\\evil2.so": ELF, "/abs.so": ELF, "meta.json": "{}"})
        self.assertEqual(self.files, ["d.zip", "driver/abs.so", "driver/evil.so", "driver/evil2.so"])

    def test_other_files_are_refused(self):
        for files in ({}, {"readme.txt": "x"}, {"driver.so": ELF}):
            self.assertEqual(self.unpack(files), "bad: no meta.json")
        self.assertIn("bad: no driver.so", self.unpack({"meta.json": "{}"}))
        self.assertIn("bad: driver.so is not", self.unpack({"meta.json": "{}", "driver.so": b"MZ" + bytes(200)}))
        x86 = ELF[:18] + b"\x3e" + ELF[19:]
        self.assertIn("bad: driver.so is not", self.unpack({"meta.json": "{}", "driver.so": x86}))
        self.assertIn("bad: too large", self.unpack({"meta.json": "x" * 600_000}))

    def test_turnip_flags(self):
        for model, flags in {"Adreno740v2": "null", "Adreno750v1": "null", "": "null", "Mali-G715": "null",
                             "Adreno650v2": "syncdraw", "Adreno (TM) 830": "sysmem", "Adreno710": "sysmem"}.items():
            self.assertEqual(self.run_java("flags", model), flags, model)

    def test_standard_is_what_the_thor_was_tuned_with(self):
        thor = ("{REX_PRESENT_MAX_HEIGHT=1080, REX_SWAP_POST_EFFECT=fxaa, REX_PRESENT_EFFECT=fsr, "
                "REX_ANISOTROPIC_OVERRIDE=-1}")
        self.assertEqual(self.run_java("quality", "STANDARD"), thor)
        self.assertEqual(self.run_java("quality", "unknown"), thor)
        self.assertIn("REX_RESOLUTION_SCALE=2", self.run_java("quality", "DOUBLE"))


if __name__ == "__main__":
    unittest.main()
