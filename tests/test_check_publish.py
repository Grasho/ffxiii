import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

TOOLS = Path(__file__).resolve().parent.parent / "tools"
# A surrounding git hook must not redirect the temporary repositories.
ENV = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}


def run(*args):
    return subprocess.run(args, capture_output=True, text=True, env=ENV)


class RepoCase(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory(ignore_cleanup_errors=True)
        self.addCleanup(tmp.cleanup)
        self.repo = Path(tmp.name) / "repo with (parentheses)"
        self.repo.mkdir()
        self.git("init", "-q")

    def git(self, *args):
        result = run("git", "-C", str(self.repo), "-c", "user.name=test",
                     "-c", "user.email=test@example.invalid",
                     "-c", "core.autocrlf=false", *args)
        self.assertEqual(result.returncode, 0, result.stderr)

    def write(self, name, data=b"x"):
        path = self.repo / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)

    def add(self, name, data=b"x"):
        self.write(name, data)
        self.git("add", "-f", "--", name)

    def commit(self):
        self.git("commit", "-q", "-m", "c")

    def check(self, repo=None):
        return run(sys.executable, "-I", str(TOOLS / "check_publish.py"),
                   str(repo or self.repo))

    def assertOffends(self, *names):
        result = self.check()
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        for name in names:
            self.assertIn(name, result.stdout)

    def assertClean(self):
        result = self.check()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


class CheckPublishTest(RepoCase):
    def test_clean_tree(self):
        self.add("README.md")
        self.add("tools/discs.py")
        self.commit()
        self.assertClean()

    def test_empty_repo(self):
        self.assertClean()

    def test_forbidden_suffixes(self):
        names = [f"a/file{s}" for s in
                 (".iso", ".xex", ".apk", ".bin", ".wmp", ".scd")]
        for name in names + ["DISC.ISO"]:
            self.add(name)
        self.assertOffends(*names, "DISC.ISO")

    def test_forbidden_directories(self):
        self.add("generated/default/a.cpp")
        self.add("game/data.txt")
        self.add("android/assets/game/b.txt")
        self.assertOffends("generated/default/a.cpp", "game/data.txt",
                           "android/assets/game/b.txt")

    def test_similar_names_allowed(self):
        self.add("docs/game.md")
        self.add("src/generated_notes.txt")
        self.add("game")
        self.assertClean()

    def test_over_10_mb(self):
        self.add("big.dat", bytes(10 * 1024 * 1024 + 1))
        self.assertOffends("big.dat")

    def test_exactly_10_mb_allowed(self):
        self.add("ok.dat", bytes(10 * 1024 * 1024))
        self.assertClean()

    def test_staged_size_counts_not_working_copy(self):
        self.add("big.dat", bytes(10 * 1024 * 1024 + 1))
        self.write("big.dat")
        self.assertOffends("big.dat")

    def test_untracked_ignored(self):
        self.write("disc.iso")
        self.assertClean()

    def test_non_ascii_name(self):
        self.add("Disc \u00e9 (1).iso")
        self.assertOffends("(1).iso")

    def test_removed_file_still_in_history(self):
        self.add("default.xex")
        self.commit()
        self.git("rm", "-q", "default.xex")
        self.commit()
        self.assertOffends("default.xex")

    def test_history_of_other_branch(self):
        self.add("README.md")
        self.commit()
        self.git("checkout", "-q", "-b", "side")
        self.add("x.apk")
        self.commit()
        self.git("checkout", "-q", "-")
        self.assertOffends("x.apk")

    def test_subdirectory_argument_checks_whole_repo(self):
        self.add("disc.iso")
        self.add("tools/a.py")
        self.assertEqual(self.check(self.repo / "tools").returncode, 1)

    def test_not_a_repository_fails(self):
        self.assertEqual(self.check(self.repo.parent).returncode, 2)


class InstallHooksTest(RepoCase):
    def install(self):
        return run(sys.executable, "-I", str(TOOLS / "install_hooks.py"),
                   str(self.repo))

    def test_hook_blocks_push_of_game_file(self):
        self.write("tools/check_publish.py",
                   (TOOLS / "check_publish.py").read_bytes())
        self.assertEqual(self.install().returncode, 0)
        self.add("disc.iso")
        self.commit()
        remote = self.repo.parent / "remote.git"
        self.git("init", "-q", "--bare", str(remote))
        result = run("git", "-C", str(self.repo), "push", str(remote), "HEAD")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("disc.iso", result.stdout + result.stderr)

    def test_existing_hook_kept(self):
        self.write(".git/hooks/pre-push", b"mine")
        self.assertNotEqual(self.install().returncode, 0)
        self.assertEqual((self.repo / ".git/hooks/pre-push").read_bytes(), b"mine")


if __name__ == "__main__":
    unittest.main()
