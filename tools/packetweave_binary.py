"""Locate a verified standalone PacketWeave distribution without building a dependency."""
import hashlib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MANIFEST_SHA256 = "56aba0a604c6abed34ed97bac119f0cfc36dffe1e768ff5350cfef8c022f2720"


def packetweave_binary(target, *, repo=None):
    raw = (ROOT / "gradle/packetweave.lock.json").read_bytes()
    if hashlib.sha256(raw).hexdigest() != MANIFEST_SHA256:
        raise ValueError("Unreviewed PacketWeave release manifest")
    manifest = json.loads(raw)
    entry, = [asset for asset in manifest["assets"] if asset["target"] == target]
    repo = repo or Path.home() / ".packetweave-maven"
    jar = repo / "com/nstut" / ("packetweave-" + target) / manifest["version"] / entry["file"]
    if not jar.is_file() or jar.is_symlink() or hashlib.sha256(jar.read_bytes()).hexdigest() != entry["sha256"]:
        raise ValueError(f"Missing or corrupt PacketWeave Maven binary {jar}. See docs/requested-generations.md")
    return jar
