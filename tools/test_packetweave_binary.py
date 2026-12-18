import json
from pathlib import Path
import tempfile
import unittest

from packetweave_binary import ROOT, packetweave_binary


class PacketWeaveBinaryTests(unittest.TestCase):
    def test_release_identity_and_compile_only_api(self):
        pins = json.loads((ROOT / "docs/requested-port-dependencies.json").read_text())
        pin = pins.get("dependencies", pins)["packetweave"]
        data = json.loads((ROOT / "gradle/packetweave.lock.json").read_text())
        self.assertEqual(pin["commit"], data["source_sha"])
        self.assertEqual(pin["version"], data["version"])
        self.assertFalse((ROOT / ".gitmodules").exists())
        self.assertFalse((ROOT / "packetweave-api/build.gradle").exists())
        gradle = (ROOT / "gradle/packetweave.gradle").read_text()
        self.assertIn("compileOnly coordinate", gradle)
        self.assertIn("com.nstut:packetweave-core:", gradle)
        self.assertNotIn("implementation coordinate", gradle)

    def test_rejects_missing_or_renamed_binary_and_unknown_target(self):
        with tempfile.TemporaryDirectory() as directory:
            repo = Path(directory)
            for target in ("core", "forge-1.20.1"):
                with self.assertRaisesRegex(ValueError, "Missing or corrupt"):
                    packetweave_binary(target, repo=repo)
                artifact = "packetweave-" + target
                jar = repo / "com/nstut" / artifact / "0.1.7" / (artifact + "-0.1.7.jar")
                jar.parent.mkdir(parents=True)
                jar.write_bytes(b"wrong target")
                with self.assertRaisesRegex(ValueError, "Missing or corrupt"):
                    packetweave_binary(target, repo=repo)
            with self.assertRaises(ValueError):
                packetweave_binary("../unknown", repo=repo)
