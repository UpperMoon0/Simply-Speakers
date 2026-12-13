"""Check required publication relations and the pinned OpenUI dependency contract."""
from pathlib import Path
import argparse
import hashlib
import json
import re
import release_artifacts

ROOT = Path(__file__).resolve().parents[1]
TARGETS = {
    "fabric-1.20.1": "src/main/resources/fabric.mod.json",
    "forge-1.20.1": "src/main/resources/META-INF/mods.toml",
    "fabric-1.21.1": "src/main/resources/fabric.mod.json",
    "neoforge-1.21.1": "src/main/resources/META-INF/neoforge.mods.toml",
    "neoforge-26.1.2": "src/main/templates/META-INF/neoforge.mods.toml",
}
BUILTINS = {"minecraft", "java", "fabricloader", "forge", "neoforge"}
SLUGS = {"architectury": "architectury-api", "fabric-api": "fabric-api", "openui_mc": "openui-mc", "patchouli": "patchouli", "packetweave": "packetweave"}

def property_value(path, name):
    match = re.search(r"^" + re.escape(name) + r"\s*=\s*(\S+)", path.read_text(encoding="utf-8"), re.M)
    if not match: raise ValueError(f"Missing {name} in {path}")
    return match[1]

def required_mods(path):
    if path.suffix == ".json": return set(json.loads(path.read_text())["depends"]) - BUILTINS
    required = set()
    for block in re.split(r"\[\[dependencies\.[^\]]+\]\]", path.read_text())[1:]:
        if not re.search(r'(?:mandatory\s*=\s*true|type\s*=\s*"required")', block): continue
        match = re.search(r'modId\s*=\s*"([^"\n]+)"', block)
        if match and match[1] not in BUILTINS: required.add(match[1])
    return required

def validate(root=ROOT):
    for target, path in TARGETS.items():
        relations = release_artifacts.relations(target, root)["projects"]
        published = {item["slug"] for item in relations if item["type"] == "requiredDependency"}
        metadata = root / target / path
        required = required_mods(metadata)
        if "patchouli" in required:
            raise ValueError(f"patchouli must be optional on {target}")
        if metadata.suffix == ".json":
            optional = "patchouli" in json.loads(metadata.read_text()).get("suggests", {})
        else:
            optional = bool(re.search(r'modId\s*=\s*"patchouli"\s*\n(?:mandatory\s*=\s*false|type\s*=\s*"optional")', metadata.read_text()))
        if not optional:
            raise ValueError(f"Missing optional patchouli declaration on {target}")
        if [item["type"] for item in relations if item["slug"] == "patchouli"] != ["optionalDependency"]:
            raise ValueError(f"patchouli publication relation must be optional on {target}")
        unknown = required - SLUGS.keys()
        if unknown: raise ValueError(f"Unmapped required mods on {target}: {sorted(unknown)}")
        missing = {SLUGS[mod] for mod in required} - published
        if missing: raise ValueError(f"Missing required publication dependencies on {target}: {sorted(missing)}")
    helper = (root / "tools/openui_cache.py").read_text()
    pins = re.findall(r'SOURCE_PIN = "([0-9a-f]{40})"', helper)
    lock = json.loads((root / "docs/ci-openui-dependency.json").read_text())
    properties = dict(
        line.split("=", 1)
        for line in (root / "gradle.properties").read_text().splitlines()
        if "=" in line and not line.lstrip().startswith("#")
    )
    if (
        lock.get("repository") != "UpperMoon0/OpenUI-MC"
        or len(pins) != 1
        or pins[0] != lock.get("commit")
        or lock.get("version") not in [v.strip() for k, v in properties.items() if "openui" in k.lower()]
    ):
        raise ValueError("OpenUI pin/cache keys or version differ from dependency lock")
    validate_jenkins((root / "Jenkinsfile").read_text())


def validate_jenkins(source):
    # Updates may pin another reviewed central main commit without changing
    # the canonical job guard, read-only checkout or matrix entry point.
    template, pins = re.subn(r"(?m)^                    String revision = '[0-9a-f]{40}'$",
                             "                    String revision = 'CONTROL_PIN'", source)
    if pins != 1 or hashlib.sha256(template.encode()).hexdigest() != "184c46af4867cd11547f80944e60a1801a91bd49a4207d1a2a11c03113bca7a1":
        raise ValueError("CI must delegate to the pinned central Jenkins matrix")


def validate_openui(checkout, root=ROOT):
    required = property_value(root / "gradle.properties", "openui_version")
    actual = property_value(checkout / "gradle.properties", "mod_version")
    if actual != required: raise ValueError(f"OpenUI checkout version {actual} does not match required {required}")

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--openui-checkout", type=Path)
    args = parser.parse_args()
    validate()
    if args.openui_checkout: validate_openui(args.openui_checkout)
    print("Release dependencies and OpenUI contract validated")
