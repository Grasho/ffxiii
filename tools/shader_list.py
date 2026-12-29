"""Makes src/shader_list.dat: which of the game's shaders are used in play, and where the player's
own disc files hold them. No shader is in the list: only positions, sizes, hashes, drawing states
and, for vertex shaders, the vertex format words the console's Direct3D fills in when it loads them.
src/shader_seed.cpp reads the shaders from the player's files with it.

  python -I tools/shader_list.py GAME IMAGE CACHE [CACHE ...]

  GAME   folder with default.xex and white_data
  IMAGE  decompressed executable image (rexglue codegen MANIFEST --dump-image IMAGE)
  CACHE  shader caches from play, without extension: CACHE.xsh and CACHE.fbo.vk.xpso.
         Shaders of the first cache are prepared first, in the order the game used them.

Reading the archives and shader containers follows ff13-lr-recomp's tools/lr_shader_scan.py
(GPL-3.0, Lazaer-YZY), changed to this game's file lists.
"""

import collections
import multiprocessing
import re
import struct
import sys
import zlib
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "src" / "shader_list.dat"
MAGIC = b"XSL1"
SYSTEM, IMAGE = 0xFFFE, 0xFFFF  # sources other than a zone number
CONTAINER = re.compile(rb"\x10\x2a\x11[\x00-\xff]", re.S)
PIPELINE_HEADER, PIPELINE_SIZE = 12, 68


def filelist(raw):
    """(sector, size, packed size, path) of every file in an archive."""
    chunk_table, chunk_data, count = struct.unpack_from("<3I", raw)
    chunks = []
    for at in range(chunk_table, chunk_data - 11, 12):
        _, packed, offset = struct.unpack_from("<3I", raw, at)
        chunks.append(zlib.decompress(raw[chunk_data + offset:chunk_data + offset + packed]))
    result = []
    for i in range(count):
        _, chunk, start = struct.unpack_from("<IHH", raw, 12 + i * 8)
        text = chunks[chunk][start:chunks[chunk].index(b"\0", start)].decode("ascii", "replace")
        sector, size, packed, path = text.split(":", 3)
        result.append((int(sector, 16), int(size, 16), int(packed, 16), path.strip()))
    return result


def read_file(archive, sector, size, packed):
    archive.seek(sector * 2048)
    data = archive.read(packed)
    return data if packed == size else zlib.decompress(data)


def shaders(data):
    """(is pixel, offset of the code, code, header word 3) of every shader container."""
    for match in CONTAINER.finditer(data):
        at = match.start()
        if at & 3 or at + 36 > len(data):
            continue
        flags, virtual, physical, _, _, _, header, zero1, zero2 = struct.unpack_from(">9I", data, at)
        if zero1 or zero2 or virtual + physical > len(data) - at or header + 16 > virtual:
            continue
        offset, size, _, word3 = struct.unpack_from(">4I", data, at + header)
        for length in (size, size * 4):
            start = at + virtual + offset
            if length and length % 4 == 0 and offset + length <= physical:
                yield not flags & 1, start, data[start:start + length], word3
                break


def scan(job):
    """[(source, sector, size, packed, [shader ...])] for one archive."""
    source, path, files = job
    result = []
    with open(path, "rb") as archive:
        for sector, size, packed, _ in files:
            try:
                found = list(shaders(read_file(archive, sector, size, packed)))
            except zlib.error:
                continue
            if found:
                result.append(((source, sector, size, packed), found))
    return result


def read_cache(path):
    data = Path(f"{path}.xsh").read_bytes()
    result, at = {}, 8
    while at + 12 <= len(data):
        key, packed = struct.unpack_from("<QI", data, at)
        end = at + 12 + (packed & 0x7FFFFFFF) * 4
        result[key] = (bool(packed >> 31), data[at + 12:end])
        at = end
    states = Path(f"{path}.fbo.vk.xpso").read_bytes()
    assert (len(states) - PIPELINE_HEADER) % PIPELINE_SIZE == 0, "pipeline record size changed"
    records = [states[i:i + PIPELINE_SIZE]
               for i in range(PIPELINE_HEADER, len(states), PIPELINE_SIZE)]
    return result, states[:PIPELINE_HEADER], records


def words(code):
    return struct.unpack(f">{len(code) // 4}I", code)


def main():
    game, image, *caches = map(Path, sys.argv[1:])
    used, records, header = {}, {}, None
    for cache in caches:
        found, head, states = read_cache(cache)
        assert header in (None, head), "caches from different versions"
        header = head
        used |= found
        records |= dict.fromkeys(states)

    data = game / "white_data"
    system = data / "sys" / "white_imgu.x360.bin"
    files = filelist((data / "sys" / "filelistu.x360.bin").read_bytes())
    jobs = [(SYSTEM, system, files[i::4]) for i in range(4)]
    with open(system, "rb") as archive:
        for sector, size, packed, path in files:
            zone = re.search(r"filelist_z(\d+)u?\.", path)
            target = zone and data / "zone" / f"white_z{zone[1]}u_img.x360.bin"
            if target and target.exists():
                jobs.append((int(zone[1]), target,
                             filelist(read_file(archive, sector, size, packed))))
    with multiprocessing.Pool(8) as pool:
        found = [file for part in pool.imap_unordered(scan, jobs, 1) for file in part]
    found.append(((IMAGE, 0, 0, 0), list(shaders(image.read_bytes()))))

    # Where each used shader can come from: {shader: {file: (offset, header word 3, patches)}}.
    wanted = {code: key for key, (pixel, code) in used.items() if pixel}
    vertex = collections.defaultdict(list)
    for file, items in found:
        for pixel, offset, code, _ in items:
            if not pixel:
                vertex[len(code)].append((file, offset, code))
    places = collections.defaultdict(dict)
    for file, items in found:
        for pixel, offset, code, word3 in items:
            if pixel and code in wanted:
                places[wanted[code]].setdefault(file, (offset, word3, ()))
    for key, (pixel, code) in used.items():
        if pixel:
            continue
        target, unique = words(code), {}
        for file, offset, other in vertex[len(code)]:
            unique.setdefault(other, []).append((file, offset))
        options = []
        for other, where in unique.items():
            patches = tuple((i, new) for i, (old, new) in enumerate(zip(words(other), target))
                            if old != new)
            options.append((len(patches), patches, where))
        if options:
            count, patches, where = min(options, key=lambda option: option[0])
            if count <= 48 and count * 2 <= len(target):
                for file, offset in where:
                    places[key].setdefault(file, (offset, 0, patches))

    # The fewest files that hold them all, the executable first (it is already in memory).
    left, chosen = set(places), []
    by_file = collections.defaultdict(set)
    for key, where in places.items():
        for file in where:
            by_file[file].add(key)
    file = (IMAGE, 0, 0, 0)
    while left:
        keys = by_file[file] & left
        if keys:
            chosen.append((file, sorted(keys)))
            left -= keys
        file = min(by_file, key=lambda f: (-len(by_file[f] & left), f[3], f))
    chosen.sort()

    out = bytearray(MAGIC + struct.pack("<2I", len(chosen), len(records)) + header)
    out += b"".join(records)
    for (source, sector, size, packed), keys in chosen:
        out += struct.pack("<2H3I", source, len(keys), sector, size, packed)
        for key in keys:
            offset, word3, patches = places[key][(source, sector, size, packed)]
            pixel, code = used[key]
            out += struct.pack("<Q4I", key, offset, len(code) // 4 | pixel << 31, word3, len(patches))
            for index, value in patches:
                out += struct.pack("<2I", index, value)
    OUT.write_bytes(out)
    print(f"{len(places)} of {len(used)} shaders, {len(records)} pipeline states, "
          f"{len(chosen)} files ({sum(f[3] for f, _ in chosen) / 1e6:.1f} MB to read), "
          f"{sum(len(where[next(iter(where))][2]) for where in places.values())} format words, "
          f"{len(out)} bytes")
    for key in used.keys() - places.keys():
        print(f"  not found: {key:016X} {'pixel' if used[key][0] else 'vertex'} "
              f"{len(used[key][1]) // 4} words")


if __name__ == "__main__":
    main()
