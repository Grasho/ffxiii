"""Small adb wrapper shared by push_game_data.py and logs.py."""
import os
import shlex
import shutil
import subprocess
from pathlib import Path

PACKAGE = "io.github.xiiidroid"
FILES = f"/sdcard/Android/data/{PACKAGE}/files"


class AdbError(Exception):
    pass


class Adb:
    def __init__(self, serial=None):
        sdk = Path(os.environ.get("ANDROID_HOME", r"C:\dev\android-sdk"))
        bundled = sdk / "platform-tools" / "adb.exe"
        program = str(bundled) if bundled.is_file() else shutil.which("adb")
        if not program:
            raise AdbError("adb not found: install the Android platform-tools")
        self.command = [program] + (["-s", serial] if serial else [])

    def run(self, *args):
        """Run adb and return its output; AdbError when it fails."""
        done = subprocess.run(self.command + [str(a) for a in args], capture_output=True)
        output = done.stdout.decode("utf-8", "replace")
        if done.returncode:
            detail = done.stderr.decode("utf-8", "replace").strip() or output.strip()
            raise AdbError(f"adb {args[0]} failed: {detail}")
        return output

    def shell(self, *args):
        """A device command; every argument is quoted for the device's shell."""
        return self.run("shell", " ".join(shlex.quote(str(a)) for a in args))
