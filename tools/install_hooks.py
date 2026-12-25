"""Install a pre-push hook that runs check_publish: python -I tools/install_hooks.py [repo]"""
import subprocess
import sys
from pathlib import Path

HOOK = '#!/bin/sh\nexec "{}" -I tools/check_publish.py\n'


def main(argv):
    repo = Path(argv[1] if len(argv) > 1 else ".")
    hooks = subprocess.run(
        ["git", "-C", str(repo), "rev-parse", "--git-path", "hooks"],
        capture_output=True, text=True, encoding="utf-8", check=True).stdout.strip()
    hook = repo / hooks / "pre-push"
    content = HOOK.format(Path(sys.executable).as_posix()).encode()
    if hook.exists() and hook.read_bytes() != content:
        print(f"{hook} already exists; not overwritten.", file=sys.stderr)
        return 1
    hook.parent.mkdir(parents=True, exist_ok=True)
    hook.write_bytes(content)
    hook.chmod(0o755)
    print(f"Installed {hook}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
