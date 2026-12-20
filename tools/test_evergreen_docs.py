"""Keep release-specific dependency pins out of evergreen documentation."""
import json
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]
EVERGREEN = (
    "README.md",
    "curseforge.md",
    "docs/packetweave-integration.md",
    "docs/listener_audio.md",
    "docs/requested-generations.md",
    "TESTING.md",
    "docs/ui_audit.md",
    "docs/ci-optimization.md",
    "docs/cc_api.md",
    "docs/technical_design.md",
    "docs/portable_speaker.md",
    "docs/settings.md",
)
PINNED_RELEASE = re.compile(r"(?<![0-9])(?:[0-9]+\.){2}[0-9]+(?![0-9])")


FABRIC_SERVER_OPENUI_REQUIREMENT = re.compile(
    r"\bfabric (?:dedicated )?servers? (?:must (?:also )?(?:have|install|load|include|run)|"
    r"(?:may (?:also )?)?requires?) (?:\*\*)?openui\b", re.IGNORECASE
)


def dependency_pattern(name, version):
    # Allow sentence punctuation but reject longer versions and SemVer suffixes.
    return rf"\b{re.escape(name)} {re.escape(version)}(?![\w+-]|\.\w)"


class EvergreenDocumentationTest(unittest.TestCase):
    def test_version_pattern_actually_rejects_real_release_numbers(self):
        self.assertIsNotNone(PINNED_RELEASE.search("PacketWeave 0.1.5"))
        self.assertIsNotNone(PINNED_RELEASE.search("Minecraft 1.20.1"))
        self.assertIsNone(PINNED_RELEASE.search("Minecraft version and loader"))

    def test_user_facing_guides_have_no_pinned_releases(self):
        for path in EVERGREEN:
            with self.subTest(path=path):
                content = (ROOT / path).read_text(encoding="utf-8")
                self.assertIsNone(PINNED_RELEASE.search(content),
                    f"{path}: keep exact releases in changelog/ or loader metadata")

    def test_dependency_requirements_remain_actionable(self):
        for path in ("README.md", "curseforge.md", "docs/packetweave-integration.md"):
            with self.subTest(path=path):
                content = (ROOT / path).read_text(encoding="utf-8").lower()
                for expected in ("packetweave", "client", "server", "loader"):
                    self.assertIn(expected, content)

    def test_installation_guides_agree_on_server_requirements(self):
        for path in ("README.md", "curseforge.md"):
            with self.subTest(path=path):
                guide = " ".join((ROOT / path).read_text(encoding="utf-8").lower().split())
                self.assertIn("standalone legacy forge build does not require architectury", guide)
                self.assertIn("only the standalone legacy forge build also requires it on the server", guide)
                self.assertIn("fabric dedicated servers can run without openui", guide)
                self.assertNotRegex(guide, FABRIC_SERVER_OPENUI_REQUIREMENT)

    def test_fabric_server_rule_only_rejects_openui_requirements(self):
        for text in ("Fabric servers must install PacketWeave.",
                     "Fabric servers must have PacketWeave. OpenUI is optional.",
                     "Fabric dedicated servers can run without OpenUI."):
            self.assertNotRegex(text, FABRIC_SERVER_OPENUI_REQUIREMENT)
        for text in ("Fabric dedicated servers must also have OpenUI installed.",
                     "Fabric servers must install **OpenUI MC**.",
                     "Fabric servers may also require OpenUI."):
            self.assertRegex(text, FABRIC_SERVER_OPENUI_REQUIREMENT)

    def test_0104_includes_unpublished_transfer_changes(self):
        notes = (ROOT / "changelog/0.10.4.md").read_text(encoding="utf-8")
        for phrase in ("Upgrading from 0.10.2", "server and all clients together",
                       "protocol changed", "completed caches", "4 KiB", "write receipt",
                       "two active sends per authenticated connection", "other media mods",
                       "64 distinct requests", "Forge 1.12.2", "36b4c6d"):
            self.assertIn(phrase, notes)

    def test_current_notes_match_dependency_lock(self):
        properties = (ROOT / "gradle.properties").read_text(encoding="utf-8")
        version = re.search(r"^mod_version *= *([0-9.]+)", properties, re.M).group(1)
        notes = (ROOT / "changelog" / f"{version}.md").read_text(encoding="utf-8")
        lock = json.loads((ROOT / "docs/requested-port-dependencies.json").read_text(encoding="utf-8"))
        for key, name in (("openui", "OpenUI MC"), ("packetweave", "PacketWeave")):
            pin = lock[key]["version"]
            self.assertRegex(properties, rf"(?m)^{key}_version *= *{re.escape(pin)}$")
            self.assertRegex(notes, dependency_pattern(name, pin))

    def test_map_examples_follow_the_emitter_csv_schema(self):
        guide = (ROOT / "docs/media-and-emitters.md").read_text(encoding="utf-8")
        rows = guide.split("```csv", 1)[1].split("```", 1)[0].strip().splitlines()
        self.assertGreater(len(rows), 1)
        for row in rows[1:]:
            dimension, x, y, z, ox, oy, oz, restart = row.split(",")
            self.assertTrue(dimension)
            for coordinate in (x, y, z):
                int(coordinate)
            if any((ox, oy, oz)):
                for coordinate in (ox, oy, oz):
                    int(coordinate)
            self.assertIn(restart, ("true", "false"))

    def test_dependency_version_must_match_in_full(self):
        pattern = dependency_pattern("PacketWeave", "0.1.7")
        self.assertRegex("Install PacketWeave 0.1.7 or newer.", pattern)
        self.assertRegex("Requires PacketWeave 0.1.7.", pattern)
        for version in ("0.1.70", "0.1.7.1", "0.1.7-rc.1", "0.1.7+build", "0x1x7"):
            with self.subTest(version=version):
                self.assertNotRegex(f"Install PacketWeave {version} or newer.", pattern)

    def test_versioned_acceptance_snapshot_preserves_source_pins(self):
        content = (ROOT / "changelog/0.10.3-requested-generations.md").read_text(encoding="utf-8")
        self.assertRegex(content, dependency_pattern("PacketWeave", "0.1.5"))
        self.assertRegex(content, dependency_pattern("OpenUI MC", "0.0.15"))
        self.assertIn("../docs/requested-port-dependencies.json", content)


if __name__ == "__main__":
    unittest.main()
