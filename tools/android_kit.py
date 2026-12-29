"""The parts that let the app build the game on the device: python -I tools/build_android.py kit

Stages into the APK
  jniLibs   the compiler (Termux's clang and lld), the code generator and the runtime libraries
  assets    kit.zip: headers, our prebuilt hooks, compiler settings and the project's manifest
and never anything made from the game. The player's device makes libmain.so from the player's disc.
"""
import hashlib
import io
import lzma
import os
import shutil
import struct
import subprocess
import tarfile
import urllib.request
import zipfile
from pathlib import Path

import build_android as b

# Termux packages (licences: CREDITS.md), pinned. Termux deletes old versions from its server:
# keep the downloaded files, or put them in XIII_TERMUX_CACHE.
MIRROR = "https://packages.termux.dev/apt/termux-main/"
CACHE = Path(os.environ.get("XIII_TERMUX_CACHE", b.REPO / "out" / "termux"))
PACKAGES = {
    "pool/main/c/clang/clang_21.1.8-3_aarch64.deb":
        "9fb565013b96ce10abd8f8f217aaebb48f72873f53acbf8886329bcea841a21c",
    "pool/main/libl/libllvm/libllvm_21.1.8-3_aarch64.deb":
        "5056a73f2645fc9c0759e6f94a1bd6edcf36305acaef58dc685211ced9cc2a02",
    "pool/main/l/lld/lld_21.1.8-3_aarch64.deb":
        "6299c8fdff59dcff972f6b444805bcdb211c2bd797a64d2ddb3875e699f30630",
    "pool/main/libc/libcompiler-rt/libcompiler-rt_21.1.8-3_aarch64.deb":
        "89de02f642e34fa6494ad16105bd08510bd1dbdbe4fdb2b297aaa4f4e8e534b6",
    "pool/main/libc/libc++/libc++_30_aarch64.deb":
        "53d0b84a7ba7459024257cb94d5b136fe13ef858567f65a8064b35950799f2ca",
    "pool/main/z/zlib/zlib_1.4_aarch64.deb":
        "e3027565ae50bcd8ba5113c988b589754ae192c9cc3e6afbe3e4ed7c06b2598e",
    "pool/main/z/zstd/zstd_1.6.0_aarch64.deb":
        "c487af7d68664585cc5187330acc7a7a054614cb742fcbb1d8a62e214bb3368a",
    "pool/main/libx/libxml2/libxml2_2.15.4-1_aarch64.deb":
        "d315861bbcf716cfb088f53cddab9fb6a96430cc66769f79774cc69c2f53bcff",
    "pool/main/libi/libiconv/libiconv_1.19.1_aarch64.deb":
        "a1c6323eff4f660e16ae6f5832356444b3269c19a4f61146355a49e7c4be5ed1",
    "pool/main/libf/libffi/libffi_3.8.3_aarch64.deb":
        "b02d4d1ce52c70c621f2c550d4b79b465b5ab4b89a0f29719657ccef946de73b",
}
# Library in the package -> name in the APK. Android only unpacks and finds lib*.so, and the
# runtime brings a libc++_shared.so of another version. No name may be longer than the old one.
RENAMED = {
    "libc++_shared.so": "libc++_termux.so",
    "libz.so.1": "libz1.so",
    "libzstd.so.1": "libzstd1.so",
    "libxml2.so.16": "libxml2x.so",
}
TOOLS = {  # in the packages -> in the APK
    "bin/clang-21": "libxclang.so", "bin/lld": "libxlld.so",
    "lib/libLLVM.so": "libLLVM.so", "lib/libclang-cpp.so": "libclang-cpp.so",
    "lib/libc++_shared.so": "libc++_termux.so", "lib/libz.so.1.4": "libz1.so",
    "lib/libzstd.so.1.6.0": "libzstd1.so", "lib/libxml2.so.16.1.4": "libxml2x.so",
    "lib/libiconv.so": "libiconv.so", "lib/libffi.so": "libffi.so",
}
RESOURCE = "lib/clang/21/"
ASSETS = b.REPO / "android" / "app" / "src" / "main" / "assets"
HOOK_SOURCES = ("main", "boot_fixes", "companion", "companion_state", "effect_sync", "frame_rate", "game_locks", "gpu_wait",
                "job_system", "shader_seed", "thread_cores", "trace")
STUBS = ("libandroid.so", "libc.so", "libdl.so", "liblog.so", "libm.so")
# SDK headers the generated code never reaches.
UNUSED_HEADERS = ("vulkan/", "SDL3/", "glslang/", "spirv", "vk_mem_alloc", "vk_video/",
                  "simde/wasm/", "simde/mips/")

# Kits that make the same game as an earlier one, file for file: {new id: earlier id}. They keep the
# earlier id, so that an update does not make every player build the game again.
SAME_GAME = {
    # 0.1.2: only the code generator's start changed (SDK patch 0151).
    "61d3a86b1e8cf5a4": "d7b4d2f1ac3ba8d0",
}

DEFINES = "-DREX_HAS_VULKAN=1 -DSPDLOG_COMPILED_LIB -DSPDLOG_FMT_EXTERNAL -DANDROID -DNDEBUG"
# As CMakeLists.txt builds ffxiii_recomp. Paths are relative to the folder the kit is unpacked in.
COMPILE = f"""--target=aarch64-none-linux-android26 --sysroot=sysroot -resource-dir=resource
{DEFINES} -Igenerated/default -isystem include -fdata-sections -ffunction-sections -funwind-tables
-fstack-protector-strong -D_FORTIFY_SOURCE=2 -O3 -std=gnu++23 -fPIC
-march=armv8.2-a+lse+rcpc+dotprod+fp16 -mtune=cortex-a715 -ffp-contract=off -fno-strict-aliasing
-pthread -w
"""
LIBDIR = "sysroot/usr/lib/aarch64-linux-android/26"
LINK = f"""-shared -EL -m aarch64linux -z now -z relro -z noexecstack -z max-page-size=16384
--hash-style=gnu --eh-frame-hdr --enable-new-dtags --build-id=sha1 --no-rosegment --no-undefined
--gc-sections -Bsymbolic-functions --strip-all --fix-cortex-a53-843419 -soname libmain.so
-L{LIBDIR} {LIBDIR}/crtbegin_so.o
"""
LINK_END = """link/libadrenotools.a link/libspdlog.a link/libfmt.a link/liblinkernsbypass.a
-lrexruntime -lSDL3 -landroid -llog -lc++_shared -lm -ldl
resource/lib/linux/libclang_rt.builtins-aarch64-android.a -l:libunwind.a -l:libatomic.a -lc
""" + f"{LIBDIR}/crtend_so.o\n"


def package(name, sha256):
    path = CACHE / name.rsplit("/", 1)[1]
    if not path.is_file():
        CACHE.mkdir(parents=True, exist_ok=True)
        print("downloading", path.name, flush=True)
        part = path.with_suffix(".part")
        with urllib.request.urlopen(MIRROR + name) as src, open(part, "wb") as dst:
            shutil.copyfileobj(src, dst)
        part.replace(path)
    data = path.read_bytes()
    if hashlib.sha256(data).hexdigest() != sha256:
        b.die(f"{path} is not the pinned package")
    return data


def deb_files(data):
    """{path under the prefix: bytes} of a .deb (an ar archive holding data.tar.xz)."""
    at = 8
    while at < len(data):
        name, size = data[at:at + 16].strip().rstrip(b"/"), int(data[at + 48:at + 58])
        body = data[at + 60:at + 60 + size]
        at += 60 + size + size % 2
        if name == b"data.tar.xz":
            with tarfile.open(fileobj=io.BytesIO(lzma.decompress(body))) as tar:
                return {m.name.split("/usr/", 1)[1]: tar.extractfile(m).read()
                        for m in tar if m.isfile() and "/usr/" in m.name}
    b.die("no data.tar.xz in the package")


def rename_libraries(elf):
    """Apply RENAMED to the library's own name and to the libraries it needs."""
    elf = bytearray(elf)
    if elf[:6] != b"\x7fELF\x02\x01":
        b.die("not a 64-bit ELF file")
    phoff, = struct.unpack_from("<Q", elf, 32)
    phentsize, phnum = struct.unpack_from("<HH", elf, 54)
    loads, dynamic = [], None
    for i in range(phnum):
        kind, _, offset, address, _, size = struct.unpack_from("<IIQQQQ", elf, phoff + i * phentsize)
        if kind == 1:
            loads.append((address, offset, size))
        elif kind == 2:
            dynamic = (offset, size)
    entries = [struct.unpack_from("<QQ", elf, dynamic[0] + i) for i in range(0, dynamic[1], 16)]
    address = dict(entries)[5]  # DT_STRTAB
    strings = next(address - a + o for a, o, s in loads if a <= address < a + s)
    for tag, value in entries:
        if tag in (1, 14):  # DT_NEEDED, DT_SONAME
            start = strings + value
            end = elf.index(0, start)
            new = RENAMED.get(elf[start:end].decode())
            if new:
                elf[start:end] = new.encode().ljust(end - start, b"\0")
    return bytes(elf)


def build_kit():
    toolchain = b.NDK / "toolchains/llvm/prebuilt/windows-x86_64"
    sysroot = toolchain / "sysroot/usr"
    b.configure_native()
    objects = [f"CMakeFiles/ffxiii.dir/src/{name}.cpp.o" for name in HOOK_SOURCES]
    share = b.PREFIX.as_posix().replace(":", "_") + "/share/rexglue"
    objects += [f"CMakeFiles/ffxiii.dir/{share}/{name}.cpp.o"
                for name in ("rex_app", "windowed_app_main_sdl")]
    objects.append("CMakeFiles/ffxiii.dir/android/native/driver_loader.cpp.o")
    b.run(b.tool("cmake"), "--build", b.BUILD, "--target", *objects, "adrenotools", *b.HOOKS)

    packages = {}
    for name, sha256 in PACKAGES.items():
        packages.update(deb_files(package(name, sha256)))

    b.stage_runtime()
    strip = toolchain / "bin/llvm-strip.exe"
    b.run(strip, "--strip-all", "-o", b.JNI / "libxrexglue.so",
          b.need(b.GENERATOR, "the code generator for Android (run the sdk step)"))
    for source, name in TOOLS.items():
        (b.JNI / name).write_bytes(rename_libraries(packages[source]))

    ASSETS.mkdir(parents=True, exist_ok=True)
    part = ASSETS / "kit.zip.part"
    with zipfile.ZipFile(part, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as kit:
        def add(name, data):
            # A fixed date, so the same parts make the same kit.
            info = zipfile.ZipInfo(name, (2020, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            kit.writestr(info, data if isinstance(data, (bytes, str)) else data.read_bytes())

        def add_tree(name, root, skip=()):
            for path in sorted(root.rglob("*")):
                relative = path.relative_to(root).as_posix()
                if path.is_file() and not relative.startswith(skip):
                    add(f"{name}/{relative}", path)

        for path, data in sorted(packages.items()):
            if path.startswith(RESOURCE + "include/"):
                add("resource/" + path[len(RESOURCE):], data)
        builtins = "lib/linux/libclang_rt.builtins-aarch64-android.a"
        add("resource/" + builtins, packages[RESOURCE + builtins])

        add_tree("sysroot/usr/include", sysroot / "include",
                 tuple(f"{arch}-linux-android" for arch in ("arm", "i686", "riscv64", "x86_64")))
        libraries = sysroot / "lib/aarch64-linux-android"
        for name in (*STUBS, "crtbegin_so.o", "crtend_so.o"):
            add(f"{LIBDIR}/{name}", libraries / "26" / name)
        add(f"{LIBDIR}/libc++_shared.so", libraries / "libc++_shared.so")
        for name in ("libunwind.a", "libatomic.a"):
            add(f"{LIBDIR}/{name}", b.find(name, *toolchain.glob("lib/clang/*/lib/linux/aarch64")))

        add_tree("include", b.PREFIX / "include", UNUSED_HEADERS)
        add("ffxiii_manifest.toml", b.REPO / "ffxiii_manifest.toml")
        add("config/overrides.toml", b.REPO / "config/overrides.toml")

        scratch = b.BUILD / "kit-stripped"
        scratch.mkdir(exist_ok=True)
        for item in objects:
            source = b.BUILD / item
            b.run(strip, "--strip-debug", "-o", scratch / source.name, source)
            add(f"link/{source.name}", scratch / source.name)
        for name, root in (("libadrenotools.a", b.BUILD), ("liblinkernsbypass.a", b.BUILD),
                           ("libspdlog.a", b.PREFIX), ("libfmt.a", b.PREFIX)):
            b.run(strip, "--strip-debug", "-o", scratch / name, b.find(name, root))
            add(f"link/{name}", scratch / name)
        add("compile.rsp", COMPILE)
        add("link.rsp", LINK + "".join(f"link/{Path(o).name}\n" for o in objects))
        add("link_end.rsp", LINK_END)
    part.replace(ASSETS / "kit.zip")
    # The device unpacks the kit again when this changes.
    digest = hashlib.sha256((ASSETS / "kit.zip").read_bytes())
    for library in ("libxclang.so", "libxrexglue.so", "libclang-cpp.so", "libLLVM.so"):
        digest.update((b.JNI / library).read_bytes())
    kit_id = digest.hexdigest()[:16]
    (ASSETS / "kit.id").write_text(SAME_GAME.get(kit_id, kit_id))
    print(f"kit: {(ASSETS / 'kit.zip').stat().st_size / 1e6:.0f} MB, "
          f"libraries {sum(f.stat().st_size for f in b.JNI.iterdir()) / 1e6:.0f} MB")
