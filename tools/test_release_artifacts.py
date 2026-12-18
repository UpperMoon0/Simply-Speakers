import copy
import json
import os
import re
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import build_requested_release as build
import release_artifacts as release


def make_jar(directory, target, version=None, **changes):
    version = version or release.version()
    path = directory / release.jar_name(target, version)
    loader, mc = target.split('-', 1)
    with zipfile.ZipFile(path, 'w') as archive:
        major = changes.get('major', 52)
        archive.writestr('com/nstut/simplyspeakers/SpeakerState.class', b'\xca\xfe\xba\xbe' + struct.pack('>HH', 0, major))
        if changes.get('shaded'):
            archive.writestr('com/nstut/openui/Bad.class', b'bad')
        metadata_version = changes.get('metadata_version', version)
        mc = changes.get('minecraft', mc)
        if loader == 'fabric':
            archive.writestr('fabric.mod.json', json.dumps(dict(id='simplyspeakers', version=metadata_version, depends={'minecraft': mc})))
        elif target == 'forge-1.12.2':
            archive.writestr('mcmod.info', json.dumps([dict(modid='simplyspeakers', version=metadata_version, mcversion=mc)]))
        else:
            name = 'META-INF/neoforge.mods.toml' if loader == 'neoforge' else 'META-INF/mods.toml'
            archive.writestr(name, f'[[mods]]\nmodId="simplyspeakers"\nversion="{metadata_version}"\n[[dependencies.simplyspeakers]]\nmodId="minecraft"\nversionRange="[{mc}]"\n')
    return path


class ReleaseArtifactsTest(unittest.TestCase):
    def test_all_ten_native_targets_and_relations(self):
        self.assertEqual(10, len(set(release.TARGETS)))
        for target in release.TARGETS:
            with self.subTest(target=target):
                deps = {d['slug']: d['type'] for d in release.relations(target)['projects']}
                self.assertEqual('requiredDependency', deps['openui-mc'])
                self.assertEqual('requiredDependency', deps['packetweave'])
                self.assertEqual(target != 'forge-1.12.2', 'architectury-api' in deps)
                self.assertEqual(target.startswith('fabric-'), 'fabric-api' in deps)
                if 'patchouli' in deps: self.assertEqual('optionalDependency', deps['patchouli'])
                if target in ('forge-1.12.2', 'forge-1.16.5', 'fabric-1.16.5'):
                    self.assertNotIn('patchouli', deps)

    def test_legacy_relations_require_versioned_dependency_templates(self):
        with tempfile.TemporaryDirectory() as raw:
            root = Path(raw)
            path = root / 'forge-1.12.2/src/main/resources/mcmod.info'
            path.parent.mkdir(parents=True)
            good = ['openui_mc@[${openuiMin},)', 'packetweave@[${packetweaveMin},)']
            for deps in (good, ['openui_mc', good[1]], [good[0], 'packetweave@[${packetweaveMin},9.0.0)'],
                         [good[0], good[0]], [*good, 'unknown']):
                with self.subTest(deps=deps):
                    path.write_text(json.dumps([{'dependencies': deps}]))
                    if deps == good:
                        self.assertEqual({'openui-mc', 'packetweave'},
                                         {item['slug'] for item in release.relations('forge-1.12.2', root)['projects']})
                    else:
                        with self.assertRaisesRegex(ValueError, 'dependency floor templates'):
                            release.relations('forge-1.12.2', root)

    def test_complete_bundle_with_checksums(self):
        with tempfile.TemporaryDirectory() as raw:
            directory = Path(raw)
            for target in release.TARGETS: make_jar(directory, target)
            entries = release.bundle(directory)
            self.assertEqual(10, len(entries))
            self.assertEqual(10, len((directory / 'SHA256SUMS').read_text().splitlines()))

    def test_missing_wrong_version_and_unexpected_artifacts_rejected(self):
        with tempfile.TemporaryDirectory() as raw:
            directory = Path(raw)
            for target in release.TARGETS: make_jar(directory, target)
            path = directory / release.jar_name('forge-1.12.2', release.version())
            path.unlink()
            with self.assertRaisesRegex(ValueError, 'missing='): release.bundle(directory)
            make_jar(directory, 'forge-1.12.2', '9.9.9')
            with self.assertRaisesRegex(ValueError, 'extra='): release.bundle(directory)
            make_jar(directory, 'forge-1.12.2')
            with self.assertRaisesRegex(ValueError, 'extra='): release.bundle(directory)

    def test_native_artifact_identity_bytecode_and_shading_fail_closed(self):
        for change in ({'metadata_version': '0.10.1'}, {'minecraft': '1.20.1'}, {'major': 61}, {'shaded': True}):
            with self.subTest(change=change), tempfile.TemporaryDirectory() as raw:
                path = make_jar(Path(raw), 'forge-1.12.2', **change)
                with self.assertRaises(ValueError): release.verify_jar(path, 'forge-1.12.2', release.version())

    def test_dependency_release_requires_complete_assets_and_reviewed_tree(self):
        pins = json.loads((release.ROOT / 'docs/requested-port-dependencies.json').read_text())
        def fetch(path):
            if '/commits/' in path: return {'commit': {'tree': {'sha': 'same-reviewed-tree'}}}
            key = 'openui' if path.startswith('UpperMoon0/OpenUI-MC/') else 'packetweave'
            prefix = 'openui-mc' if key == 'openui' else key
            return dict(draft=False, prerelease=False, published_at='2026-10-21T17:00:00Z',
                        assets=[dict(name=f'{prefix}-{target}-{pins[key]["version"]}.jar', size=100, state='uploaded') for target in pins['targets']])
        release.verify_dependency_releases(fetch=fetch)
        for failure in ('missing', 'draft', 'tree'):
            def broken(path):
                data = copy.deepcopy(fetch(path))
                if '/releases/' in path and failure == 'missing': data['assets'].pop()
                if '/releases/' in path and failure == 'draft': data['draft'] = True
                if '/commits/v' in path and failure == 'tree': data['commit']['tree']['sha'] = 'different'
                return data
            with self.subTest(failure=failure), self.assertRaises(ValueError):
                release.verify_dependency_releases(fetch=broken)

    def test_release_dependency_lockfile_is_immutable(self):
        pins = json.loads((release.ROOT / 'docs/requested-port-dependencies.json').read_text())
        for key, repo in (('openui', 'OpenUI-MC'), ('packetweave', 'PacketWeave')):
            self.assertEqual(pins[key]['repository'], 'UpperMoon0/' + repo)
            self.assertRegex(pins[key]['commit'], r'^[a-f0-9]{40}$')

    def test_native_ci_and_release_target_sets_are_complete(self):
        import verify
        requested = json.loads((release.ROOT / 'docs/requested-port-dependencies.json').read_text())['targets']
        self.assertEqual(set(release.TARGETS), set(verify.TARGETS) | set(requested))
        self.assertEqual(len(release.TARGETS), 10)

    def test_build_uses_target_toolchain_and_native_verification(self):
        pins = json.loads((release.ROOT / 'docs/requested-port-dependencies.json').read_text())
        java = {'JAVA_HOME_8_X64': '/jdk8', 'JAVA_HOME_17_X64': '/jdk17', 'JAVA_HOME_25_X64': '/jdk25', 'PATH': '/bin'}
        for target in pins['targets']:
            with self.subTest(target=target), patch.dict(os.environ, java), patch.object(build, 'verify') as verify, patch.object(build, 'verify_jar') as jar, patch.object(build.subprocess, 'run') as run:
                import hashlib
                with tempfile.TemporaryDirectory() as directory:
                    root = Path(directory)
                    (root / "docs").mkdir()
                    (root / "docs/requested-port-dependencies.json").write_text(json.dumps(pins))
                    native = root / ".port-deps/OpenUI-MC" / target / "build/libs"
                    native.mkdir(parents=True)
                    (native / f'openui-mc-{target}-{pins["openui"]["version"]}.jar').write_bytes(b"openui")
                    build.build(target, root, hashlib.sha256(b"openui").hexdigest(), "receipt")
                self.assertEqual(1, run.call_count)
                self.assertEqual(root / target, run.call_args.kwargs["cwd"])
                verify.assert_called_once_with(root, target=target, openui_receipt="receipt")
                jar.assert_called_once_with(target)
                expected = '/jdk8' if target == 'forge-1.12.2' else '/jdk17' if target == 'forge-1.16.5' else '/jdk25'
                for call in run.call_args_list:
                    self.assertEqual(expected, call.kwargs['env']['JAVA_HOME'])
                    self.assertEqual('/jdk17', call.kwargs['env']['JAVA17_HOME'])
                    self.assertTrue(call.kwargs['check'])
                    self.assertIn('build', call.args[0])
                self.assertNotIn('-PpacketweaveSource=', ' '.join(run.call_args.args[0]))

if __name__ == '__main__': unittest.main()
