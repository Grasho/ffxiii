"""Which code ran while something was on screen and not while it was gone, or the reverse.

For something that comes and goes on alternate frames:

    python -I tools/read_trace.py trace.bin libmain.so --alternate 11:30:00-11:30:03 --steady 11:30:20-11:30:23

    python -I tools/read_trace.py trace.bin libmain.so --shown 11:30:00-11:30:04 --gone 11:30:05-11:30:09

trace.bin comes from a XIII_TRACE build (src/trace.cpp), libmain.so is that build's unstripped
library, and the windows are device local time, as in the game's log. Either option may repeat.
"""
import argparse
import collections
import os
import struct
import subprocess
from pathlib import Path

NDK = Path(os.environ.get("ANDROID_HOME", r"C:\dev\android-sdk")) / "ndk" / "28.2.13676358"
SYMBOLIZER = NDK / "toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-symbolizer.exe"


def milliseconds(text):
    hours, minutes, seconds = text.split(":")
    return int((int(hours) * 3600 + int(minutes) * 60 + float(seconds)) * 1000)


def read(path):
    data = Path(path).read_bytes()
    if data[:4] != b"XTRC":
        raise SystemExit(f"{path} is not a trace")
    branches, samples, width = struct.unpack_from("<3I", data, 4)
    offsets = struct.unpack_from(f"<{branches}I", data, 16)
    at = 16 + 4 * branches
    taken = []
    for _ in range(samples):
        (when,) = struct.unpack_from("<I", data, at)
        taken.append((when, int.from_bytes(data[at + 4:at + 4 + width], "little")))
        at += 4 + width
    return offsets, taken


def counts(bitsets, branches):
    """In how many of the samples each branch ran."""
    planes = []  # bit k of every branch's count, one integer per k
    for carry in bitsets:
        for k in range(len(planes)):
            planes[k], carry = planes[k] ^ carry, planes[k] & carry
            if not carry:
                break
        if carry:
            planes.append(carry)
    total = [0] * branches
    for k, plane in enumerate(planes):
        for i, bit in enumerate(reversed(bin(plane)[2:])):
            if bit == "1":
                total[i] += 1 << k
    return total


def symbolize(library, offsets):
    if not offsets:
        return []
    out = subprocess.run([str(SYMBOLIZER), f"--obj={library}", "--no-inlines"],
                         input="".join(f"0x{o:x}\n" for o in offsets),
                         capture_output=True, text=True, check=True).stdout
    places = []
    for block in out.strip().split("\n\n"):
        function, location = block.split("\n")[:2]
        file, line, _column = location.rsplit(":", 2)
        places.append((function, Path(file).name, int(line)))
    return places


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("trace")
    parser.add_argument("library")
    parser.add_argument("--shown", action="append", metavar="FROM-TO")
    parser.add_argument("--gone", action="append", metavar="FROM-TO")
    parser.add_argument("--alternate", metavar="FROM-TO", help="compare every other sample in here")
    parser.add_argument("--steady", metavar="FROM-TO",
                        help="drop branches that also differ between every other sample in here")
    parser.add_argument("--differ", type=float, default=0.8,
                        help="report branches whose share of samples differs by at least this")
    args = parser.parse_args()

    offsets, taken = read(args.trace)
    print(f"{len(offsets)} branches, {len(taken)} samples, "
          f"{taken[0][0] / 1000:.1f} to {taken[-1][0] / 1000:.1f} s of the day")
    def window(*texts):
        spans = [tuple(map(milliseconds, w.split("-"))) for w in texts]
        chosen = [bits for when, bits in taken if any(a <= when <= b for a, b in spans)]
        if not chosen:
            raise SystemExit(f"no samples in {texts}")
        return chosen

    def share(chosen):
        return [c / len(chosen) for c in counts(chosen, len(offsets))]

    if args.alternate:
        chosen = window(args.alternate)
        first, second = "one frame", "the next"
        sets = chosen[0::2], chosen[1::2]
    elif args.shown and args.gone:
        first, second = "shown", "gone"
        sets = window(*args.shown), window(*args.gone)
    else:
        parser.error("give --alternate, or --shown and --gone")
    print(f"{first}: {len(sets[0])} samples, {second}: {len(sets[1])} samples")
    a, b = share(sets[0]), share(sets[1])
    ignore = set()
    if args.steady:
        steady = window(args.steady)
        x, y = share(steady[0::2]), share(steady[1::2])
        ignore = {i for i in range(len(offsets)) if abs(x[i] - y[i]) >= 0.2}

    for title, sign in ((f"ran in {first}, not in {second}", 1), (f"ran in {second}, not in {first}", -1)):
        found = [i for i in range(len(offsets)) if sign * (a[i] - b[i]) >= args.differ and i not in ignore]
        functions = collections.defaultdict(list)
        for i, (function, file, line) in zip(found, symbolize(args.library, [offsets[i] for i in found])):
            functions[function].append((line, file, a[i], b[i]))
        print(f"\n== {title}: {len(found)} branches in {len(functions)} functions")
        for function, rows in sorted(functions.items(), key=lambda item: len(item[1])):
            print(function)
            for line, file, in_first, in_second in sorted(rows)[:12]:
                print(f"    {file}:{line}  {in_first:.0%} / {in_second:.0%}")


if __name__ == "__main__":
    main()
