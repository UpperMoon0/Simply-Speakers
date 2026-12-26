"""Run from repository root with resvg-py installed. Exports are checked in for offline builds."""
from pathlib import Path
import resvg_py

output = Path("common/src/main/resources/assets/simplyspeakers/textures/gui/playlist")
for source in sorted(Path("artwork/playlist").glob("*.svg")):
    for prefix, ink in [("", "#f5f7fa"), ("dark_", "#192334")]:
        texture = output / (prefix + source.stem + ".png")
        texture.write_bytes(resvg_py.svg_to_bytes(svg_string=source.read_text().replace("currentColor", ink)))
        if prefix:
            meta = output / (source.stem + ".png.mcmeta")
            Path(str(texture) + ".mcmeta").write_bytes(meta.read_bytes())
