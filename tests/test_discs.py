"""Tests for tools/discs.py, on tiny synthetic XDVDFS images."""
import contextlib
import io
import shutil
import struct
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import discs  # noqa: E402

SEC = 2048
TITLE = 0x535107E4
MEDIA = {1: 0x602A3E5A, 2: 0x40E764B6, 3: 0x0FE8E2F9}


def make_xex(disc, title=TITLE, media=None):
    head = bytearray(0x100)
    head[:4] = b"XEX2"
    struct.pack_into(">I", head, 8, len(head))       # header size
    struct.pack_into(">I", head, 20, 1)              # optional header count
    struct.pack_into(">II", head, 24, 0x40006, 0x40)  # execution info
    media = MEDIA.get(disc, 0) if media is None else media
    struct.pack_into(">IIIIBBBB", head, 0x40, media, 0, 0, title, 2, 0, disc, 3)
    return bytes(head) + b"code of disc %d" % disc


def make_iso(path, files, partition=0):
    """files: {"dir/name": bytes}. Every directory is one right-leaning tree."""
    tree = {}
    for name, data in files.items():
        node = tree
        *dirs, leaf = name.split("/")
        for d in dirs:
            node = node.setdefault(d, {})
        node[leaf] = data
    sectors = {}
    next_sector = [33]

    def alloc(data):
        start = next_sector[0]
        sectors[start] = data
        next_sector[0] += max(1, (len(data) + SEC - 1) // SEC)
        return start

    def build(node):
        entries = []
        for name, value in node.items():
            if isinstance(value, dict):
                start, size = build(value)
                entries.append((name, start, size, 0x10))
            else:
                entries.append((name, alloc(value), len(value), 0x80))
        table = bytearray()
        for i, (name, start, size, attr) in enumerate(entries):
            raw = name.encode("latin-1")
            length = (14 + len(raw) + 3) // 4 * 4
            right = (len(table) + length) // 4 if i + 1 < len(entries) else 0
            entry = struct.pack("<HHIIBB", 0, right, start, size, attr, len(raw)) + raw
            table += entry.ljust(length, b"\xff")
        return alloc(bytes(table)), len(table)

    root, size = build(tree)
    with open(path, "wb") as f:
        f.seek(partition + 32 * SEC)
        f.write(b"MICROSOFT*XBOX*MEDIA" + struct.pack("<II", root, size))
        for start, data in sectors.items():
            f.seek(partition + start * SEC)
            f.write(data)
        f.seek(partition + next_sector[0] * SEC)
        f.write(b"\0")


def disc_files(n):
    return {
        "default.xex": make_xex(n),
        "$SystemUpdate/su_file": b"update",
        "white_data/img.key": b"key:%02d" % (n - 1),
        "white_data/sys/shared.bin": b"S" * 5000,
        f"white_data/movie/only{n}.wmp": b"%d" % n * 3000,
    }


class Base(unittest.TestCase):
    def setUp(self):
        # Spaces and parentheses, like the real ISO names.
        self.tmp = Path(tempfile.mkdtemp(prefix="discs (test) "))
        self.addCleanup(shutil.rmtree, self.tmp)
        self.out = self.tmp / "game data"

    def iso(self, n, files=None, name=None, **kw):
        path = self.tmp / (name or f"Game (USA) (Disc {n}).iso")
        make_iso(path, disc_files(n) if files is None else files, **kw)
        return str(path)

    def all_isos(self):
        return [self.iso(n) for n in (1, 2, 3)]

    def run_main(self, *argv):
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = discs.main(list(argv))
        return code, out.getvalue(), err.getvalue()

    def extract(self, isos):
        return self.run_main("extract", "--out", str(self.out), *isos)

    def tree(self):
        return {p.relative_to(self.out).as_posix(): p.read_bytes()
                for p in self.out.rglob("*") if p.is_file()}


class InfoTests(Base):
    def test_prints_ids_and_disc_number(self):
        code, out, _ = self.run_main("info", self.iso(2))
        self.assertEqual(code, 0)
        for text in ("535107E4", "40E764B6", "disc 2 of 3"):
            self.assertIn(text, out)

    def test_finds_partition_at_a_nonzero_offset(self):
        with mock.patch.object(discs, "PARTITION_OFFSETS", (0, 0x20000)):
            code, out, _ = self.run_main("info", self.iso(1, partition=0x20000))
        self.assertEqual(code, 0)
        self.assertIn("602A3E5A", out)

    def test_not_an_xbox_disc(self):
        bad = self.tmp / "junk.iso"
        bad.write_bytes(b"\0" * 100000)
        code, _, err = self.run_main("info", str(bad))
        self.assertNotEqual(code, 0)
        self.assertIn("junk.iso", err)


class ExtractTests(Base):
    def test_merges_discs_given_in_any_order(self):
        one, two, three = self.all_isos()
        code, _, err = self.extract([three, one, two])
        self.assertEqual(code, 0, err)
        tree = self.tree()
        self.assertEqual(tree["default.xex"], make_xex(1))
        self.assertEqual(tree["white_data/sys/shared.bin"], b"S" * 5000)
        for n in (1, 2, 3):
            self.assertEqual(tree[f"white_data/movie/only{n}.wmp"], b"%d" % n * 3000)
        self.assertFalse([p for p in tree if "systemupdate" in p.lower()])
        self.assertFalse([p for p in tree if p.endswith(".part")])

    def test_differing_files_keep_disc1_and_save_every_variant(self):
        isos = self.all_isos()
        code, out, _ = self.extract(isos[::-1])
        self.assertEqual(code, 0)
        tree = self.tree()
        self.assertEqual(tree["white_data/img.key"], b"key:00")
        for n in (1, 2, 3):
            self.assertEqual(tree[f"_discs/{n}/white_data/img.key"], b"key:%02d" % (n - 1))
        self.assertIn("differs between discs: white_data/img.key", out)
        self.assertNotIn("_discs/1/white_data/sys/shared.bin", tree)
        self.assertNotIn("_discs/2/default.xex", tree)

    def test_resume_skips_done_and_redoes_truncated(self):
        isos = self.all_isos()
        self.assertEqual(self.extract(isos)[0], 0)
        before = self.tree()
        code, out, _ = self.extract(isos)
        self.assertEqual(code, 0)
        self.assertIn("written 0 ", out)
        (self.out / "white_data/sys/shared.bin").write_bytes(b"S" * 10)
        (self.out / "white_data/movie/only2.wmp").unlink()
        (self.out / "white_data/movie/only2.wmp.part").write_bytes(b"2")
        code, out, _ = self.extract(isos)
        self.assertEqual(code, 0)
        self.assertIn("written 2 ", out)
        self.assertEqual(self.tree(), before)

    def test_interrupted_copy_leaves_no_file_counted_as_done(self):
        isos = self.all_isos()
        real = discs.copy_range

        def broken(src, dst, offset, size):
            if size == 5000:
                dst.write(b"S" * 100)
                raise KeyboardInterrupt
            real(src, dst, offset, size)

        with mock.patch.object(discs, "copy_range", broken):
            with self.assertRaises(KeyboardInterrupt):
                self.extract(isos)
        self.assertFalse((self.out / "white_data/sys/shared.bin").exists())
        self.assertEqual(self.extract(isos)[0], 0)
        self.assertEqual(self.tree()["white_data/sys/shared.bin"], b"S" * 5000)

    def test_default_xex_is_written_last(self):
        # default.xex is what marks a game folder as usable, so a partial
        # extraction must not have it.
        isos = self.all_isos()
        written = []
        real = discs.write_file

        def record(target, source):
            written.append(target.name)
            real(target, source)

        with mock.patch.object(discs, "write_file", record):
            self.assertEqual(self.extract(isos)[0], 0)
        self.assertEqual(written[-1], "default.xex")

    def assert_refused(self, isos, *texts):
        code, _, err = self.extract(isos)
        self.assertNotEqual(code, 0)
        for text in texts:
            self.assertIn(text, err)
        self.assertFalse(self.out.exists(), "nothing may be written")

    def test_wrong_media_id_is_refused_with_ids(self):
        files = disc_files(2)
        files["default.xex"] = make_xex(2, media=0x11112222)
        self.assert_refused([self.iso(1), self.iso(2, files), self.iso(3)],
                            "11112222", "535107E4")

    def test_wrong_title_is_refused(self):
        files = disc_files(1)
        files["default.xex"] = make_xex(1, title=0xAABBCCDD)
        self.assert_refused([self.iso(1, files), self.iso(2), self.iso(3)],
                            "AABBCCDD", "602A3E5A")

    def test_disc_number_must_match_media_id(self):
        files = disc_files(2)
        files["default.xex"] = make_xex(2, media=MEDIA[3])
        self.assert_refused([self.iso(1), self.iso(2, files), self.iso(3)], "0FE8E2F9")

    def test_missing_disc_is_named(self):
        self.assert_refused([self.iso(3), self.iso(1)], "missing disc 2", "40E764B6")

    def test_same_disc_twice_is_refused(self):
        one = self.iso(1)
        self.assert_refused([one, one, self.iso(2), self.iso(3)], "disc 1")

    def test_names_that_escape_are_refused(self):
        for bad in ("..", ".", "..\\evil", "C:evil", "a\x01b", "CON", "nul.txt",
                    "trail.", "trail ", "_discs"):
            with self.subTest(bad=bad):
                files = disc_files(3)
                files[bad] = b"x"
                self.assert_refused([self.iso(1), self.iso(2), self.iso(3, files)],
                                    "unsafe")

    def test_truncated_iso_is_refused_before_writing(self):
        isos = self.all_isos()
        data = disc_files(3)
        data["zz.bin"] = b"z" * 100000
        short = self.iso(3, data)
        # Cut inside zz.bin; its directory entry stays readable.
        with mock.patch.object(discs, "iso_length", lambda f: 40 * SEC):
            self.assert_refused([isos[0], isos[1], short], "truncated")


if __name__ == "__main__":
    unittest.main()
