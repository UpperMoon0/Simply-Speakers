"""Lock scenario equivalence, independent scheduling and fail-closed dependency reuse."""
import json
from pathlib import Path
import re
import unittest

import cc_lua_test as cc
import live_join_test as live
import openui_cache
import verify

ROOT = Path(__file__).resolve().parents[1]
COVERAGE = json.loads((ROOT / "tools/ci_coverage_manifest.json").read_text())


class CiWorkflowTest(unittest.TestCase):
    def test_native_sessions_and_all_required_markers_unchanged(self):
        self.assertEqual(list(COVERAGE["targets"]), list(verify.TARGETS))
        self.assertEqual(list(live.TARGETS), list(verify.TARGETS))
        self.assertEqual(list(openui_cache.TARGETS), list(verify.TARGETS))
        self.assertEqual(list(verify.ADAPTER_TASKS), COVERAGE["adapter_tasks"])
        self.assertEqual(live.DEFAULT_TIMEOUT, COVERAGE["live_timeout_seconds"])
        for target, expected in COVERAGE["targets"].items():
            with self.subTest(target=target):
                self.assertEqual(expected["layers"], ["build", "live"] + (["cc"] if target in cc.TARGETS else []))
                self.assertEqual(expected["live_processes"], ["server", "carrier", "observer"])
                self.assertEqual(list(live.required_markers(target)[0]), expected["required_carrier_markers"])
                self.assertEqual(list(live.required_markers(target)[1]), expected["required_server_markers"])
                self.assertEqual(list(live.required_observer_markers()), expected["required_observer_markers"])
                plan = verify.layer_plan("full", [target])
                self.assertEqual([name for name, _ in plan], COVERAGE["common_layers"] + ["build", f"live-{target}"] + ([f"cc-{target}"] if target in cc.TARGETS else []))

    def test_ci_entrypoint_delegates_to_pinned_central_matrix(self):
        from check_release_metadata import validate_jenkins
        source = (ROOT / "Jenkinsfile").read_text()
        validate_jenkins(source)
        self.assertIn("load 'control/jenkins/migration/simply-speakers/matrix.groovy'", source)
        self.assertIn("git merge-base --is-ancestor HEAD refs/remotes/origin/main", source)
        for changed in (source.replace("timeout(time: 48,", "timeout(time: 480,"),
                        re.sub(r"[a-f0-9]{40}", "main", source),
                        source.replace("control/jenkins", "candidate/jenkins"),
                        source.replace("readonly-mod-app-central-library-1353850365", "readonly-central-ci-library"),
                        source.replace("https://github.com/", "ssh://git@ssh.github.com:443/")):
            with self.assertRaisesRegex(ValueError, "central Jenkins"):
                validate_jenkins(changed)
        self.assertFalse((ROOT / ".github/workflows").exists())

    def test_cache_contract_tracks_central_entrypoint_and_source_tools(self):
        self.assertIn("Jenkinsfile", openui_cache.INPUTS)
        self.assertIn("tools/check_release_metadata.py", openui_cache.INPUTS)
        self.assertRegex(openui_cache.SOURCE_PIN, r"^[0-9a-f]{40}$")
        self.assertIn("docs/ci-openui-dependency.json", openui_cache.INPUTS)
        lock = json.loads((ROOT / "docs/ci-openui-dependency.json").read_text())
        port_lock = json.loads((ROOT / "docs/requested-port-dependencies.json").read_text())["openui"]
        self.assertEqual(lock, port_lock)
        self.assertEqual(lock["commit"], openui_cache.SOURCE_PIN)
        self.assertEqual(lock["version"], openui_cache.property_value(ROOT / "gradle.properties", "openui_version"))


if __name__ == "__main__":
    unittest.main()
