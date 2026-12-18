import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import zone_ci
import zone_runtime_test as runtime


class ZoneAcceptance(unittest.TestCase):
    def test_native_renderer_required_for_each_backend(self):
        for backend in zone_ci.ORDER:
            prefix = f'ZONE_PREVIEW_RUNTIME_GPU backend={backend} hidden=true renderer='
            runtime.verify_native_log(prefix + 'NVIDIA GeForce GTX 1050 Ti version=4.6', backend)
            for invalid in ('', prefix + 'llvmpipe', prefix + 'GDI Generic', prefix + 'Software Renderer'):
                with self.assertRaises(RuntimeError):
                    runtime.verify_native_log(invalid, backend)

    def test_gradle_exits_before_native_launch(self):
        with tempfile.TemporaryDirectory() as folder, patch.object(runtime.subprocess, 'run') as prepare, \
                patch.object(runtime.subprocess, 'CREATE_NO_WINDOW', 0, create=True), \
                patch.object(runtime, 'read_client_plan', return_value=(['java', '@plan'], {})) as read:
            root = Path(folder)
            for role in ('Client', 'Server'):
                task = 'runZonePreview' + role
                argv, cwd, env = runtime.prepare_launch(['gradlew', task], root, task,
                                                       {'JAVA_HOME': folder}, root / 'prepare.log')
                self.assertEqual(argv, ['java', '@plan'])
                self.assertEqual(cwd, root / 'fabric-1.20.1/run/zone-preview' / role.lower())
                self.assertEqual(read.call_args.args[0].name, task)
                self.assertIn('--init-script', prepare.call_args.args[0])
                self.assertTrue(prepare.call_args.kwargs['check'])
                self.assertEqual(env['JAVA_HOME'], folder)

    def test_iris_requires_graphics_and_pack(self):
        with tempfile.TemporaryDirectory() as folder, patch.object(runtime, 'start_process') as launch:
            for backend in ('compatibility', 'compatibility-off'):
                with self.assertRaises(ValueError):
                    runtime.run(None, Path(folder), [backend], 300, Path(folder), [], None)
            launch.assert_not_called()

    def test_bad_download_is_never_installed(self):
        with tempfile.TemporaryDirectory() as folder, patch('urllib.request.urlopen', return_value=io.BytesIO(b'bad')):
            with self.assertRaises(RuntimeError):
                zone_ci.fetch_assets(Path(folder))
            self.assertFalse(list(Path(folder).iterdir()))

    def test_nested_iris_libraries_exclude_fabric(self):
        with tempfile.TemporaryDirectory() as folder:
            iris = Path(folder) / 'iris.jar'
            with zipfile.ZipFile(iris, 'w') as jar:
                for name in ('antlr4-runtime-4.13.1.jar', 'glsl-transformer-2.0.1.jar', 'jcpp-1.4.14.jar', 'fabric-api-base.jar'):
                    jar.writestr('META-INF/jars/' + name, name.encode())
            files = zone_ci.iris_libraries(iris)
            self.assertEqual(len(files), 3)
            for file in files:
                self.assertEqual(file.read_bytes(), file.name.encode())
            self.assertFalse((iris.parent / 'fabric-api-base.jar').exists())
