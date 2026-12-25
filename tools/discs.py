"""Read the three FFXIII Xbox 360 discs and merge them into one data folder.

    python -I tools/discs.py info ISO...
    python -I tools/discs.py extract --out DIR ISO ISO ISO

Disc contents are untrusted: names are checked before anything is written and
nothing from a disc is ever run.

Merged layout: a path found on several discs is written once. Where its content
differs between discs (img.key), the lowest disc's copy is at the normal path
and every disc's copy is also saved as _discs/<disc>/<path>, for disc swapping.
default.xex is disc 1's only.
"""
import argparse
import os
import struct
import sys
from pathlib import Path

SEC = 2048
PARTITION_OFFSETS = (0, 0xFD90000, 0x2080000, 0x18300000)
MAGIC = b"MICROSOFT*XBOX*MEDIA"
TITLE_ID = 0x535107E4
MEDIA_IDS = {1: 0x602A3E5A, 2: 0x40E764B6, 3: 0x0FE8E2F9}
EXECUTION_INFO = 0x40006
VARIANT_DIR = "_discs"
CHUNK = 4 << 20
RESERVED = {"CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$",
            *(f"{p}{n}" for p in ("COM", "LPT") for n in "0123456789")}


class DiscError(Exception):
    pass


def iso_length(f):
    return os.fstat(f.fileno()).st_size


def read_at(f, offset, size):
    f.seek(offset)
    data = f.read(size)
    if len(data) != size:
        raise DiscError("disc image is truncated")
    return data


def check_name(name):
    if (name in ("", ".", "..") or name[-1] in ". "
            or any(c < " " or c in '<>:"/\\|?*' for c in name)
            or name.split(".")[0].rstrip().upper() in RESERVED
            or name.lower() == VARIANT_DIR):
        raise DiscError(f"unsafe file name on disc: {name!r}")


def list_files(f):
    """Return {path: (absolute offset, size)} for every file on the disc."""
    end = iso_length(f)
    for partition in PARTITION_OFFSETS:
        if partition + 33 * SEC <= end:
            head = read_at(f, partition + 32 * SEC, 28)
            if head.startswith(MAGIC):
                break
    else:
        raise DiscError("not an Xbox 360 disc image (no XDVDFS volume)")

    def extent(sector, size):
        offset = partition + sector * SEC
        if offset + size > end:
            raise DiscError("disc image is truncated")
        return offset

    files, seen_dirs, seen_paths = {}, set(), set()
    pending = [(*struct.unpack_from("<II", head, 20), "")]
    while pending:
        sector, size, prefix = pending.pop()
        if not size:
            continue
        if sector in seen_dirs or size > 16 << 20:
            raise DiscError("corrupt directory tree")
        seen_dirs.add(sector)
        table = read_at(f, extent(sector, size), size)
        nodes, visited = [0], set()
        while nodes:
            at = nodes.pop()
            if at in visited or at + 14 > len(table):
                continue
            visited.add(at)
            left, right, start, length, attr, n = struct.unpack_from("<HHIIBB", table, at)
            if left == 0xFFFF:
                continue
            nodes += [c * 4 for c in (left, right) if c and c != 0xFFFF]
            name = table[at + 14:at + 14 + n].decode("latin-1")
            check_name(name)
            path = prefix + name
            if path.lower() in seen_paths:
                raise DiscError(f"unsafe duplicate file name on disc: {path!r}")
            seen_paths.add(path.lower())
            if attr & 0x10:
                pending.append((start, length, path + "/"))
            else:
                files[path] = (extent(start, length), length)
    return files


def read_xex_info(f, offset, size):
    """Return (title_id, media_id, disc_number, disc_count) of a XEX2 file."""
    bad = DiscError("default.xex is not a readable XEX2 file")
    if size < 24:
        raise bad
    head = read_at(f, offset, 24)
    header_size = struct.unpack_from(">I", head, 8)[0]
    if head[:4] != b"XEX2" or not 24 <= header_size <= min(size, 1 << 20):
        raise bad
    head = read_at(f, offset, header_size)
    count = struct.unpack_from(">I", head, 20)[0]
    if 24 + 8 * count > header_size:
        raise bad
    for i in range(count):
        key, value = struct.unpack_from(">II", head, 24 + 8 * i)
        if key == EXECUTION_INFO and value + 20 <= header_size:
            media, _, _, title, _, _, disc, discs = struct.unpack_from(
                ">IIIIBBBB", head, value)
            return title, media, disc, discs
    raise bad


class Disc:
    def __init__(self, path):
        self.path = Path(path)
        try:
            with open(self.path, "rb") as f:
                self.files = list_files(f)
                xex = next((v for k, v in self.files.items()
                            if k.lower() == "default.xex"), None)
                if xex is None:
                    raise DiscError("no default.xex on this disc")
                self.title, self.media, self.number, self.count = read_xex_info(f, *xex)
        except DiscError as e:
            raise DiscError(f"{self.path}: {e}") from None

    def describe(self):
        return (f"title ID {self.title:08X}, media ID {self.media:08X}, "
                f"disc {self.number} of {self.count}")


def open_supported(paths):
    """Open the ISOs and return them in disc order, or explain what is wrong."""
    found = {}
    for path in paths:
        disc = Disc(path)
        if disc.title != TITLE_ID or MEDIA_IDS.get(disc.number) != disc.media:
            supported = ", ".join(f"disc {n} {m:08X}" for n, m in MEDIA_IDS.items())
            raise DiscError(
                f"{disc.path}: unsupported disc ({disc.describe()}). Supported: "
                f"title ID {TITLE_ID:08X}, media IDs {supported}")
        if disc.number in found:
            raise DiscError(f"disc {disc.number} given twice: {disc.path}")
        found[disc.number] = disc
    missing = [f"missing disc {n} (media ID {m:08X})"
               for n, m in MEDIA_IDS.items() if n not in found]
    if missing:
        raise DiscError("; ".join(missing))
    return [found[n] for n in sorted(found)]


def same_content(a, b):
    """Compare two (Disc, offset, size) sources."""
    if a[2] != b[2]:
        return False
    with open(a[0].path, "rb") as fa, open(b[0].path, "rb") as fb:
        for done in range(0, a[2], CHUNK):
            n = min(CHUNK, a[2] - done)
            if read_at(fa, a[1] + done, n) != read_at(fb, b[1] + done, n):
                return False
    return True


def plan_merge(discs):
    """Return ([(output path, (Disc, offset, size))], [differing paths])."""
    merged = {}  # lower-case path -> (path, [sources in disc order])
    for disc in discs:
        for path, (offset, size) in disc.files.items():
            if path.lower().split("/")[0] == "$systemupdate":
                continue
            merged.setdefault(path.lower(), (path, []))[1].append((disc, offset, size))
    plan, differing = [], []
    for key, (path, sources) in sorted(merged.items()):
        plan.append((path, sources[0]))
        if key != "default.xex" and not all(
                same_content(sources[0], other) for other in sources[1:]):
            differing.append(path)
            plan += [(f"{VARIANT_DIR}/{s[0].number}/{path}", s) for s in sources]
    # default.xex goes last: a folder that has it is a finished extraction.
    plan.sort(key=lambda item: item[0].lower() == "default.xex")
    return plan, differing


def copy_range(src, dst, offset, size):
    for done in range(0, size, CHUNK):
        dst.write(read_at(src, offset + done, min(CHUNK, size - done)))


def write_file(target, source):
    """Write via a .part file, so a file under its real name is always complete."""
    disc, offset, size = source
    target.parent.mkdir(parents=True, exist_ok=True)
    part = target.with_name(target.name + ".part")
    with open(disc.path, "rb") as src, open(part, "wb") as dst:
        copy_range(src, dst, offset, size)
        dst.flush()
        os.fsync(dst.fileno())
    os.replace(part, target)


def extract(paths, out):
    discs = open_supported(paths)  # all checks happen before the first write
    plan, differing = plan_merge(discs)
    out = Path(out)
    total = sum(source[2] for _, source in plan)
    print(f"{len(plan)} files, {total:,} bytes -> {out}", flush=True)
    for path in differing:
        print(f"differs between discs: {path} (kept disc 1's; all copies in "
              f"{VARIANT_DIR}/<disc>/)")
    written = skipped = 0
    for i, (path, source) in enumerate(plan, 1):
        target = out / path
        if target.is_file() and target.stat().st_size == source[2]:
            skipped += 1
            continue
        print(f"[{i}/{len(plan)}] disc {source[0].number}: {path} "
              f"({source[2]:,} bytes)", flush=True)
        write_file(target, source)
        written += 1
    print(f"done: written {written} files, skipped {skipped} already complete")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)
    info = commands.add_parser("info", help="print title ID, media ID, disc number")
    info.add_argument("iso", nargs="+")
    ex = commands.add_parser("extract", help="merge the three discs into one folder")
    ex.add_argument("--out", required=True)
    ex.add_argument("iso", nargs="+")
    args = parser.parse_args(argv)
    try:
        if args.command == "info":
            for path in args.iso:
                print(f"{path}: {Disc(path).describe()}")
        else:
            extract(args.iso, args.out)
    except (DiscError, OSError) as e:
        print(f"error: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
