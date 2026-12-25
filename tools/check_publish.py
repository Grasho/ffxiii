"""Refuse to publish game content: python -I tools/check_publish.py [repo]

Looks at the index (tracked and staged files) and at every commit reachable
from any ref, because a push sends history too.
Exit status: 0 clean, 1 forbidden files listed, 2 the check could not run.
"""
import os
import subprocess
import sys

SUFFIXES = (".iso", ".xex", ".apk", ".bin", ".wmp", ".scd")
DIRECTORIES = {"generated", "game"}
MAX_BYTES = 10 * 1024 * 1024
SUBMODULE = "160000"


def git(repo, *args, stdin=None):
    env = dict(os.environ, GIT_NO_REPLACE_OBJECTS="1")
    return subprocess.run(["git", "-C", repo, *args], input=stdin, env=env,
                          capture_output=True, check=True).stdout


def text(raw):
    return raw.decode("utf-8", "surrogateescape")


def index_files(repo):
    """(path, blob) for every tracked or staged file."""
    for record in git(repo, "ls-files", "-s", "-z").split(b"\0"):
        if record:
            info, path = record.split(b"\t", 1)
            mode, blob, _stage = text(info).split()
            if mode != SUBMODULE:
                yield text(path), blob


def history_files(repo):
    """(path, blob) for every file added or changed by any commit."""
    fields = iter(git(repo, "log", "--all", "--root", "-m", "--raw", "-z",
                      "--no-abbrev", "--no-renames", "--format=").split(b"\0"))
    for field in fields:
        field = field.lstrip(b"\n")
        if field.startswith(b":"):
            _, mode, _, blob, status = text(field).split()
            path = text(next(fields))
            if status != "D" and mode != SUBMODULE:
                yield path, blob


def blob_sizes(repo, blobs):
    request = "".join(blob + "\n" for blob in blobs).encode()
    output = git(repo, "cat-file", "--batch-check=%(objectname) %(objectsize)",
                 stdin=request)
    return {name: int(size) for name, size in
            (line.split() for line in text(output).splitlines())}


def problems(path, size):
    lower = path.lower()
    if lower.endswith(SUFFIXES):
        yield "forbidden file type"
    if DIRECTORIES.intersection(lower.split("/")[:-1]):
        yield "forbidden directory"
    if size > MAX_BYTES:
        yield "over 10 MB"


def offenders(repo):
    repo = text(git(repo, "rev-parse", "--show-toplevel")).rstrip("\r\n")
    files = set(index_files(repo)) | set(history_files(repo))
    sizes = blob_sizes(repo, {blob for _, blob in files})
    found = {}
    for path, blob in files:
        for reason in problems(path, sizes[blob]):
            found.setdefault(path, set()).add(reason)
    return found


def main(argv):
    try:
        found = offenders(argv[1] if len(argv) > 1 else ".")
    except (OSError, subprocess.CalledProcessError) as error:
        detail = getattr(error, "stderr", None)
        print("check_publish could not run:",
              text(detail).strip() if detail else error, file=sys.stderr)
        return 2
    if not found:
        return 0
    sys.stdout.reconfigure(errors="backslashreplace")
    print("Not publishable (in the index or in commit history):")
    for path in sorted(found):
        print(f"  {path}: {', '.join(sorted(found[path]))}")
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
