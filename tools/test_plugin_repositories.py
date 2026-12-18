"""Keep common plugin dependencies independent of loader-specific Maven mirrors."""
from pathlib import Path
import unittest


class PluginRepositoryTest(unittest.TestCase):
    def test_central_precedes_minecraft_plugin_repositories(self):
        root = Path(__file__).resolve().parents[1]
        paths = [root / 'settings.gradle', root / 'forge-1.12.2/build.gradle']
        paths.extend(root.glob('*-*/settings.gradle*'))
        for path in paths:
            with self.subTest(path=path.relative_to(root)):
                script = path.read_text(encoding='utf-8')
                if path.name.startswith('settings') and 'pluginManagement' not in script:
                    continue
                uncommented = " ".join(line for line in script.splitlines() if not line.strip().startswith("//"))
                self.assertRegex(uncommented, r'repositories\s*\{\s*mavenCentral\(\)')
                plugin_block = script.split('rootProject.name', 1)[0].split('apply plugin:', 1)[0]
                self.assertNotIn('files.minecraftforge.net', plugin_block)
                self.assertNotIn('maven.minecraftforge.net', plugin_block)
                if path.parent == root:
                    self.assertIn('https://maven.neoforged.net/releases/', plugin_block)
                    self.assertIn("includeGroupAndSubgroups 'net.minecraftforge'", plugin_block)
                    self.assertIn("includeGroup 'de.oceanlabs.mcp'", plugin_block)
                elif path.parent.name.startswith('forge-'):
                    self.assertIn('https://repo.spongepowered.org/repository/maven-public/', plugin_block)
                    self.assertIn("includeGroupByRegex 'net[.]minecraftforge([.].+)?'", plugin_block)
