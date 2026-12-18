"""Exercise the CI preflight with real Git worktrees and checkout rules."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import check_ci_tree
from verify import checkout_identity


class CheckoutPreflight(unittest.TestCase):
    def test_cross_platform_checkout_and_real_changes(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            repo = root / "producer"

            def git(folder, *args):
                subprocess.run(["git", *args], cwd=folder, check=True, capture_output=True)

            git(root, "init", "-q", str(repo))
            shutil.copyfile(Path(__file__).resolve().parents[1] / ".gitattributes", repo / ".gitattributes")
            (repo / "text.java").write_bytes(b"one\ntwo\n")
            (repo / "start.bat").write_bytes(b"one\r\ntwo\r\n")
            binary = b"\x00ab\r\n"
            (repo / "binary.jar").write_bytes(binary)
            git(repo, "-c", "core.autocrlf=false", "add", ".")
            git(repo, "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                "-c", "commit.gpgSign=false", "commit", "-qm", "fixture")
            hashes = set()
            for policy in ("true", "false"):
                worker = root / policy
                git(root, "clone", "--no-checkout", str(repo), str(worker))
                git(worker, "config", "core.autocrlf", policy)
                git(worker, "-c", "core.autocrlf=false", "-c", "core.eol=lf", "checkout", "HEAD")
                git(worker, "config", "core.autocrlf", "false")
                git(worker, "config", "core.eol", "lf")
                self.assertEqual((worker / "binary.jar").read_bytes(), binary)
                self.assertEqual((worker / "start.bat").read_bytes(), b"one\r\ntwo\r\n")
                self.assertEqual((worker / "text.java").read_bytes(), b"one\ntwo\n")
                with patch.object(check_ci_tree, "checkout_identity", lambda: checkout_identity(worker)):
                    hashes.add(check_ci_tree.clean_tree())
                    (worker / "text.java").write_bytes(b"changed\n")
                    with self.assertRaisesRegex(SystemExit, "dirty"):
                        check_ci_tree.clean_tree()
            self.assertEqual(len(hashes), 1)
