import hashlib
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import build_requested_release as release


class RequestedBuildRepositoryTest(unittest.TestCase):
    def test_forge_fallback_reaches_dependencies_and_consumer_only_on_1165(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'docs').mkdir()
            pins = {'targets': ['forge-1.16.5', 'fabric-1.16.5'],
                    'openui': {'version': '0.0.15'}, 'packetweave': {'version': '0.1.4'}}
            (root / 'docs/requested-port-dependencies.json').write_text(json.dumps(pins))
            with patch.dict(os.environ, {'JAVA_HOME_17_X64': '/jdk17', 'JAVA_HOME_25_X64': '/jdk25'}):
                for target in pins['targets']:
                    with self.subTest(target=target), patch.object(release, 'verify'), \
                            patch.object(release, 'verify_jar'), patch.object(release.subprocess, 'run') as run:
                        release.build(target, root)
                        self.assertEqual(run.call_count, 3)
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
                    'packetweave': {'version': '0.1.5', 'commit': pin}}
            (root / 'docs').mkdir()
            (root / 'docs/requested-port-dependencies.json').write_text(json.dumps(pins))
            packet = root / '.port-deps/PacketWeave'
            packet.mkdir(parents=True)
            (packet / 'gradle.properties').write_text('mod_version=0.1.5\n')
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
            with patch('verify_port_dependencies.subprocess.check_output', return_value=pin) as git:
                verify(root, target=target, openui_receipt=receipt)
                self.assertEqual(git.call_count, 1)
                self.assertEqual(git.call_args.kwargs['cwd'], packet)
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
