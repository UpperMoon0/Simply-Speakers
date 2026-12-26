import struct
import unittest
from pathlib import Path

class IconAssets(unittest.TestCase):
    def test_both_palettes_and_hit_bounds(self):
        root = Path(__file__).resolve().parents[1]
        sources = list((root / "artwork/playlist").glob("*.svg"))
        self.assertEqual(20, len(sources))
        for svg in sources:
            for prefix in ("", "dark_"):
                png = root / "common/src/main/resources/assets/simplyspeakers/textures/gui/playlist" / (prefix + svg.stem + ".png")
                self.assertEqual((64, 64), struct.unpack(">II", png.read_bytes()[16:24]))
                self.assertTrue(Path(str(png) + ".mcmeta").exists())
        buttons = list(root.glob("*/src/main/java/**/*IconButton.java"))
        self.assertGreaterEqual(len(buttons), 3)
        for button in buttons:
            code = button.read_text()
            self.assertIn(".size(16)", code)
            self.assertIn("width(24); height(24)", code)
            self.assertIn("extends SpeakerButtonBase", code)
            self.assertNotIn("pointerPress", code)
            self.assertIn("paint.fill()", code)
