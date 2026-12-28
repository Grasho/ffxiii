"""Build the APK. Adapted from ff13-lr-recomp's tools/build_android.sh (GPL-3.0).

    python -I tools/build_android.py [sdk] [native] [apk] [install]

No step means: sdk native apk. Host code generation (generated/) must be done first.
Paths come from ANDROID_HOME, JAVA_HOME, REXGLUE_SDK_SOURCE and REXGLUE_ANDROID_PREFIX.
"""
import os
import shutil
import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
SDK = Path(os.environ.get("ANDROID_HOME", r"C:\dev\android-sdk"))
JDK = Path(os.environ.get("JAVA_HOME", r"C:\dev\jdk17"))
SDK_SOURCE = Path(os.environ.get("REXGLUE_SDK_SOURCE", r"C:\dev\rexglue-sdk"))
PREFIX = Path(os.environ.get("REXGLUE_ANDROID_PREFIX", r"C:\dev\rexglue-android"))
NDK = SDK / "ndk" / "28.2.13676358"
# XIII_TRACE=1 makes the diagnostic build (CMakeLists.txt), in a directory of its own.
TRACE = os.environ.get("XIII_TRACE") == "1"
BUILD = REPO / "out" / "build" / ("android-arm64-trace" if TRACE else "android-arm64")
SDK_BUILD = REPO / "out" / "build" / "rexglue-android"
JNI = REPO / "android" / "app" / "src" / "main" / "jniLibs" / "arm64-v8a"
APK = REPO / "android" / "app" / "build" / "outputs" / "apk" / "debug" / "app-debug.apk"
HOOKS = ("hook_impl", "main_hook", "file_redirect_hook", "gsl_alloc_hook")
STEPS = ("sdk", "native", "apk", "install")


def die(message):
    sys.exit(f"build_android: {message}")


def need(path, what):
    if not path.exists():
        die(f"{what} not found at {path}")
    return path


def run(*command, **kwargs):
    print(">", subprocess.list2cmdline([str(c) for c in command]), flush=True)
    if subprocess.run([str(c) for c in command], **kwargs).returncode:
        die("the command above failed")


def tool(name):
    """CMake or Ninja: from PATH, else the copy inside Visual Studio."""
    found = shutil.which(name)
    if found:
        return found
    vswhere = Path(os.environ.get("ProgramFiles(x86)", ""), "Microsoft Visual Studio",
                   "Installer", "vswhere.exe")
    if vswhere.is_file():
        vs = subprocess.run([str(vswhere), "-latest", "-products", "*", "-property",
                             "installationPath"], capture_output=True, text=True).stdout.strip()
        folder = "CMake/bin" if name == "cmake" else "Ninja"
        candidate = Path(vs, "Common7/IDE/CommonExtensions/Microsoft/CMake", folder, name + ".exe")
        if vs and candidate.is_file():
            return str(candidate)
    die(f"{name} not found")


def configure(source, build, *extra):
    toolchain = need(NDK / "build/cmake/android.toolchain.cmake", "NDK 28.2.13676358")
    run(tool("cmake"), "-S", source, "-B", build, "-G", "Ninja",
        f"-DCMAKE_MAKE_PROGRAM={tool('ninja')}", f"-DCMAKE_TOOLCHAIN_FILE={toolchain.as_posix()}",
        "-DANDROID_ABI=arm64-v8a", "-DANDROID_PLATFORM=android-26",
        "-DANDROID_STL=c++_shared", "-DCMAKE_BUILD_TYPE=Release", *extra)


def build_sdk():
    need(SDK_SOURCE / "CMakeLists.txt", "patched ReXGlue SDK source (REXGLUE_SDK_SOURCE)")
    # Options from SDK patch 0005 (scripts/configure_android.sh).
    configure(SDK_SOURCE, SDK_BUILD, "-DREXGLUE_USE_VULKAN=ON", "-DREXGLUE_ENABLE_TRACY=OFF",
              "-DREXGLUE_BUILD_TESTS=OFF", f"-DCMAKE_INSTALL_PREFIX={PREFIX.as_posix()}",
              # As the game code (CMakeLists.txt): inline atomics instead of calls that test the CPU.
              *(f"-DCMAKE_{c}_FLAGS=-march=armv8.2-a+lse+rcpc+dotprod+fp16 -mtune=cortex-a715"
                for c in ("C", "CXX")))
    run(tool("cmake"), "--build", SDK_BUILD, "--target", "install")


def find(name, *roots):
    for root in roots:
        for path in sorted(Path(root).rglob(name)):
            return path
    die(f"{name} not found under {', '.join(map(str, roots))}")


def build_native():
    need(REPO / "generated" / "default" / "sources.cmake", "generated code (run host codegen)")
    need(PREFIX / "lib" / "cmake" / "rexglue", "Android ReXGlue SDK (run the sdk step)")
    prefix = PREFIX.as_posix()
    configure(REPO, BUILD, f"-DCMAKE_PREFIX_PATH={prefix}", f"-DCMAKE_FIND_ROOT_PATH={prefix}",
              "-DCMAKE_FIND_ROOT_PATH_MODE_PACKAGE=BOTH", f"-Drexglue_DIR={prefix}/lib/cmake/rexglue",
              f"-DXIII_TRACE={'ON' if TRACE else 'OFF'}")
    run(tool("cmake"), "--build", BUILD, "--target", "ffxiii")

    toolchain = NDK / "toolchains/llvm/prebuilt/windows-x86_64"
    libraries = {name: find(name, PREFIX) for name in
                 ("libSDL3.so", "librexruntime.so", "librexgpu-xenos.so")}
    libraries["libmain.so"] = find("libmain.so", BUILD)
    libraries["libc++_shared.so"] = need(
        toolchain / "sysroot/usr/lib/aarch64-linux-android/libc++_shared.so", "libc++_shared.so")
    for hook in HOOKS:
        libraries[f"lib{hook}.so"] = find(f"lib{hook}.so", BUILD)
    shutil.rmtree(JNI, ignore_errors=True)
    JNI.mkdir(parents=True)
    for name, source in libraries.items():
        run(toolchain / "bin/llvm-strip.exe", "--strip-unneeded", "-o", JNI / name, source)


def build_apk():
    need(SDK / "platforms" / "android-35", "Android platform 35")
    android = REPO / "android"
    (android / "local.properties").write_text(f"sdk.dir={SDK.as_posix()}\n")
    APK.unlink(missing_ok=True)  # never leave a stale APK behind a failed build
    env = dict(os.environ, JAVA_HOME=str(need(JDK, "JDK 17")), REXGLUE_SDK_SOURCE=str(SDK_SOURCE))
    run("cmd", "/c", android / "gradlew.bat", "--no-daemon", "--console=plain",
        ":app:assembleDebug", cwd=android, env=env)
    print(f"APK: {need(APK, 'APK')}")


def install():
    run(need(SDK / "platform-tools" / "adb.exe", "adb"), "install", "-r", need(APK, "APK"))


def main(argv):
    steps = argv or ["sdk", "native", "apk"]
    unknown = [s for s in steps if s not in STEPS]
    if unknown:
        print(__doc__)
        return 0 if unknown[0] in ("-h", "--help") else 2
    actions = dict(sdk=build_sdk, native=build_native, apk=build_apk, install=install)
    for step in steps:
        actions[step]()
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
