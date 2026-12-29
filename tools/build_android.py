"""Build the APK. Adapted from ff13-lr-recomp's tools/build_android.sh (GPL-3.0).

    python -I tools/build_android.py [sdk] [native] [kit] [apk] [install] [release]

native puts the game code made on this PC in the APK: only for yourself, never to be shared.
kit puts the compiler in instead, and the app makes the game code from the player's discs.
release makes the APK for everyone, from the kit only. XIII_SIGNING names a properties file outside
this repository with storeFile, storePassword, keyAlias and keyPassword; without it the APK stays
unsigned and cannot be installed.
No step means: sdk kit apk. Host code generation (generated/) must be done first.
Paths come from ANDROID_HOME, JAVA_HOME, REXGLUE_SDK_SOURCE and REXGLUE_ANDROID_PREFIX.
XIII_APP_ID=another.name builds a second app that is installed beside the first.
"""
import importlib
import os
import shutil
import subprocess
import sys
import zipfile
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
GENERATOR = PREFIX / "device" / "rexglue"
JNI = REPO / "android" / "app" / "src" / "main" / "jniLibs" / "arm64-v8a"
APK = REPO / "android" / "app" / "build" / "outputs" / "apk" / "debug" / "app-debug.apk"
RELEASE = REPO / "android" / "app" / "build" / "outputs" / "apk" / "release"
HOOKS = ("hook_impl", "main_hook", "file_redirect_hook", "gsl_alloc_hook")
STEPS = ("sdk", "native", "kit", "apk", "install", "release")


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
    options = ["-DREXGLUE_USE_VULKAN=ON", "-DREXGLUE_ENABLE_TRACY=OFF",
               "-DREXGLUE_BUILD_TESTS=OFF", f"-DCMAKE_INSTALL_PREFIX={PREFIX.as_posix()}",
               # As the game code (CMakeLists.txt): inline atomics instead of calls that test the CPU.
               *(f"-DCMAKE_{c}_FLAGS=-march=armv8.2-a+lse+rcpc+dotprod+fp16 -mtune=cortex-a715"
                 for c in ("C", "CXX"))]
    # The code generator that runs on the device. Not installed with the rest: the game's build on
    # this PC would then try to run it.
    configure(SDK_SOURCE, SDK_BUILD, "-DREXGLUE_BUILD_TOOLS=ON", *options)
    run(tool("cmake"), "--build", SDK_BUILD, "--target", "rexglue")
    configure(SDK_SOURCE, SDK_BUILD, "-DREXGLUE_BUILD_TOOLS=OFF", *options)
    run(tool("cmake"), "--build", SDK_BUILD, "--target", "install")
    GENERATOR.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(need(SDK_SOURCE / "out" / "android-arm64" / "rexglue", "the code generator"), GENERATOR)


def find(name, *roots):
    for root in roots:
        for path in sorted(Path(root).rglob(name)):
            return path
    die(f"{name} not found under {', '.join(map(str, roots))}")


def configure_native():
    need(REPO / "generated" / "default" / "sources.cmake", "generated code (run host codegen)")
    need(PREFIX / "lib" / "cmake" / "rexglue", "Android ReXGlue SDK (run the sdk step)")
    prefix = PREFIX.as_posix()
    configure(REPO, BUILD, f"-DCMAKE_PREFIX_PATH={prefix}", f"-DCMAKE_FIND_ROOT_PATH={prefix}",
              "-DCMAKE_FIND_ROOT_PATH_MODE_PACKAGE=BOTH", f"-Drexglue_DIR={prefix}/lib/cmake/rexglue",
              f"-DXIII_TRACE={'ON' if TRACE else 'OFF'}")


def stage_runtime(**extra):
    """The libraries both kinds of APK need, stripped, as the only content of jniLibs."""
    toolchain = NDK / "toolchains/llvm/prebuilt/windows-x86_64"
    libraries = {name: find(name, PREFIX) for name in
                 ("libSDL3.so", "librexruntime.so", "librexgpu-xenos.so")}
    libraries.update(extra)
    libraries["libc++_shared.so"] = need(
        toolchain / "sysroot/usr/lib/aarch64-linux-android/libc++_shared.so", "libc++_shared.so")
    for hook in HOOKS:
        libraries[f"lib{hook}.so"] = find(f"lib{hook}.so", BUILD)
    shutil.rmtree(JNI, ignore_errors=True)
    JNI.mkdir(parents=True)
    for name, source in libraries.items():
        run(toolchain / "bin/llvm-strip.exe", "--strip-unneeded", "-o", JNI / name, source)


def build_native():
    configure_native()
    run(tool("cmake"), "--build", BUILD, "--target", "ffxiii")
    stage_runtime(**{"libmain.so": find("libmain.so", BUILD)})
    for name in ("kit.zip", "kit.id"):
        (REPO / "android/app/src/main/assets" / name).unlink(missing_ok=True)


def helper(name):
    """A module beside this one that uses this one."""
    sys.path.insert(0, str(REPO / "tools"))
    sys.modules["build_android"] = sys.modules[__name__]
    return importlib.import_module(name)


def build_kit():
    helper("android_kit").build_kit()


def gradle(task, apk):
    """Runs one Gradle task; the names of the files in the APK it made."""
    need(SDK / "platforms" / "android-35", "Android platform 35")
    android = REPO / "android"
    (android / "local.properties").write_text(f"sdk.dir={SDK.as_posix()}\n")
    helper("licences").write(android / "app/src/main/assets/licences.txt")
    apk.unlink(missing_ok=True)  # never leave a stale APK behind a failed build
    env = dict(os.environ, JAVA_HOME=str(need(JDK, "JDK 17")), REXGLUE_SDK_SOURCE=str(SDK_SOURCE))
    run("cmd", "/c", android / "gradlew.bat", "--no-daemon", "--console=plain",
        task, *(f"-PxiiiAppId={i}" for i in [os.environ.get("XIII_APP_ID")] if i), cwd=android, env=env)
    return zipfile.ZipFile(need(apk, "APK")).namelist()


def build_apk():
    names = gradle(":app:assembleDebug", APK)
    own_code = "lib/arm64-v8a/libmain.so" in names
    if own_code == ("assets/kit.zip" in names):
        die("the APK must hold either the game code or the kit")
    print(f"APK: {APK}" + (" (holds game code: never share it)" if own_code else ""))


def build_release():
    signing = os.environ.get("XIII_SIGNING")
    if signing:
        need(Path(signing), "signing properties (XIII_SIGNING)")
    apk = RELEASE / ("app-release.apk" if signing else "app-release-unsigned.apk")
    names = gradle(":app:assembleRelease", apk)
    if "lib/arm64-v8a/libmain.so" in names or "assets/kit.zip" not in names:
        die("a release must hold the kit and never the game code: run the kit step")
    print(f"release APK: {apk}" + ("" if signing else " (not signed: XIII_SIGNING is not set)"))


def install():
    run(need(SDK / "platform-tools" / "adb.exe", "adb"), "install", "-r", need(APK, "APK"))


def main(argv):
    steps = argv or ["sdk", "kit", "apk"]
    unknown = [s for s in steps if s not in STEPS]
    if unknown:
        print(__doc__)
        return 0 if unknown[0] in ("-h", "--help") else 2
    actions = dict(sdk=build_sdk, native=build_native, kit=build_kit, apk=build_apk, install=install,
                   release=build_release)
    for step in steps:
        actions[step]()
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
