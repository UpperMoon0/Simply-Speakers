import hashlib
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import build_requested_release as release


class RequestedBuildRepositoryTest(unittest.TestCase):
    def test_only_consumer_builds_and_only_forge_1165_uses_init_script(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'docs').mkdir()
            pins = {'targets': ['forge-1.16.5', 'fabric-1.16.5'],
                    'openui': {'version': '0.0.20'}, 'packetweave': {'version': '0.1.7'}}
            (root / 'docs/requested-port-dependencies.json').write_text(json.dumps(pins))
            # Restoring os.environ with patch.dict drops empty native variables on
            # Windows, including Git's deliberately empty command-line config values.
            with patch.object(release.os, 'environ', {**os.environ, 'JAVA_HOME_17_X64': '/jdk17', 'JAVA_HOME_25_X64': '/jdk25'}):
                for target in pins['targets']:
                    with self.subTest(target=target), patch.object(release, 'verify'), \
                            patch.object(release, 'verify_jar'), patch.object(release.subprocess, 'run') as run:
                        with self.assertRaisesRegex(ValueError, "receipt"):
                            release.build(target, root)
                        run.assert_not_called()
                        jar = root / '.port-deps/OpenUI-MC' / target / 'build/libs' / f'openui-mc-{target}-0.0.20.jar'
                        jar.parent.mkdir(parents=True)
                        jar.write_bytes(b'jar')
                        release.build(target, root, hashlib.sha256(b'jar').hexdigest(), 'receipt')
                        self.assertEqual(run.call_count, 1)
                        self.assertEqual(run.call_args.kwargs['cwd'], root / target)
                        for call in run.call_args_list:
                            command = call.args[0]
                            self.assertEqual('--init-script' in command, target == 'forge-1.16.5')
                            if target == 'forge-1.16.5':
                                self.assertEqual(command[command.index('--init-script') + 1],
                                                 str(root / 'tools/forge_1165_repositories.gradle'))
                            self.assertTrue(call.kwargs['check'])
                            self.assertIn('--no-parallel', command)

    def test_public_receipt_needs_no_openui_checkout_and_checks_identity_and_bytes(self):
        from verify_port_dependencies import verify
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            target = 'forge-1.12.2'
            pin = 'a' * 40
            version = '0.0.20'
            pins = {'targets': [target], 'openui': {'repository': 'UpperMoon0/OpenUI-MC',
                    'version': version, 'commit': pin},
                    'packetweave': {'version': '0.1.7', 'commit': pin}}
            (root / 'docs').mkdir()
            (root / 'docs/requested-port-dependencies.json').write_text(json.dumps(pins))
            artifact = f'openui-mc-{target}'
            name = f'{artifact}-{version}.jar'
            jar = root / '.port-deps/OpenUI-MC' / target / 'build/libs' / name
            jar.parent.mkdir(parents=True)
            jar.write_bytes(b'public jar')
            digest = hashlib.sha256(jar.read_bytes()).hexdigest()
            receipt = root / 'receipt.json'
            data = {'schema': 1, 'origin': 'public-maven', 'source_sha': pin, 'version': version,
                    'targets': [target], 'openui_compile_seconds': 0,
                    'files': {f'{artifact}/{version}/{name}': digest}}
            receipt.write_text(json.dumps(data))
            with patch('verify_port_dependencies.packetweave_binary') as binary:
                verify(root, target=target, openui_receipt=receipt)
                binary.assert_any_call('core')
                binary.assert_any_call(target)
                for changed in ({'source_sha': 'b' * 40}, {'targets': ['fabric-26.2']},
                                {'origin': 'exact-source'}, {'openui_compile_seconds': 1}):
                    receipt.write_text(json.dumps({**data, **changed}))
                    with self.assertRaises(ValueError):
                        verify(root, target=target, openui_receipt=receipt)
                receipt.write_text(json.dumps(data))
                jar.write_bytes(b'tampered')
                with self.assertRaises(ValueError):
                    verify(root, target=target, openui_receipt=receipt)


if __name__ == '__main__':
    unittest.main()
