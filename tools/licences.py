"""Collects the licence texts of everything in the APK in one file: assets/licences.txt.

Called by tools/build_android.py for every APK. CREDITS.md says what each project is used for.
"""
from pathlib import Path

import build_android as b

SOURCES = """The source code of XIII Droid, with the patches to ReXGlue and the scripts that build this
app, is at https://github.com/Grasho/ffxiii under the GPL-3.0, whose text follows.

The compiler inside the app and its libraries come from Termux, unchanged except for some library
names. Their sources and build scripts: https://github.com/termux/termux-packages. The exact
packages are listed in tools/android_kit.py. GNU libiconv 1.19.1 (LGPL-2.1-or-later) is the separate
file libiconv.so: https://ftp.gnu.org/gnu/libiconv/. Its licence is the LGPL-2.1 text printed under
FFmpeg. FFmpeg (LGPL-2.1-or-later) and libmspack (LGPL-2.1) are built from the sources that
tools/setup_sdk.cmd downloads.
"""
# In the SDK's thirdparty folder, but not in the APK.
NOT_USED = {"catch2", "moltenvk", "tracy"}
NAMES = ("LICENSE", "LICENCE", "COPYING")


def texts(root):
    """Licence files directly in root."""
    return [p for p in sorted(root.iterdir())
            if p.is_file() and p.suffix != ".cfg" and p.name.upper().startswith(NAMES) and "GPLV3" not in p.name.upper()
            and "COPYING.GPL" not in p.name.upper()]


def collect():
    """[(title, text)] for everything the APK holds."""
    found = [("XIII Droid", b.REPO / "LICENSE"), ("What it builds on", b.REPO / "CREDITS.md"),
             ("ReXGlue and Xenia", b.need(b.SDK_SOURCE / "LICENSE", "ReXGlue's licence"))]
    for project in sorted((b.SDK_SOURCE / "thirdparty").iterdir()):
        if project.is_dir() and project.name not in NOT_USED:
            inner = {"crypto": project / "des", "libmspack": project / "libmspack"}.get(project.name)
            found += [(project.name, p) for p in texts(inner or project)]
    adrenotools = b.REPO / "thirdparty" / "libadrenotools"
    found += [("libadrenotools", adrenotools / "LICENSE"),
              ("liblinkernsbypass", adrenotools / "lib" / "linkernsbypass" / "LICENSE")]
    found += [(p.stem, p) for p in sorted((b.REPO / "android" / "licences").glob("*.txt"))]
    found += [("Android NDK", b.NDK / "NOTICE"),
              ("Android NDK's compiler libraries, and LLVM", b.NDK / "NOTICE.toolchain")]
    result = [(title, b.need(p, f"licence of {title}").read_text("utf-8", "replace")) for title, p in found]
    missing = {"FFmpeg", "sdl3", "libmspack", "glslang", "fmt", "spdlog", "zstd", "mesa",
               "zlib", "libxml2", "libffi"} - {title for title, _ in result}
    if missing:
        b.die(f"no licence text for {', '.join(sorted(missing))}")
    return result


def write(path):
    parts = collect()
    line = "=" * 78
    out = [SOURCES, "Contents:\n" + "".join(f"  {title}\n" for title, _ in parts)]
    out += [f"{line}\n{title}\n{line}\n\n{text.strip()}\n" for title, text in parts]
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("\n".join(out), "utf-8", newline="\n")
    print(f"licences: {len(parts)} texts, {path.stat().st_size / 1e6:.1f} MB")
