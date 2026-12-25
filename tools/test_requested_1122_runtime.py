import tempfile
import os
import signal
import subprocess
import sys
import time
import unittest
from pathlib import Path
from unittest.mock import patch
import requested_1122_runtime as native
from test_requested_process_cleanup import running

class Requested1122RuntimeTest(unittest.TestCase):
    def test_contract_requires_real_client_and_server_evidence(self):
        for phase in native.PHASES:
            self.assertTrue(any('CLIENT_PHASE_PASS ' + phase in marker for marker in native.CLIENT_MARKERS))
            self.assertTrue(any('SERVER_PHASE_PASS ' + phase in marker for marker in native.SERVER_MARKERS))
        for case in ('paused', 'playing'):
            self.assertTrue(any('AUDIO_RELOAD_PASS ' + case in marker for marker in native.CLIENT_MARKERS))
        self.assertTrue(any('AUDIO_UNLOAD_PASS' in marker for marker in native.CLIENT_MARKERS))
        self.assertTrue(any('UI_PASS' in marker for marker in native.CLIENT_MARKERS))
        self.assertTrue(any('major=8 ' in marker for marker in native.CLIENT_MARKERS))
        self.assertTrue(any('PLACED_MODEL_PASS missingModel=false missingSprite=false quads=' in marker for marker in native.CLIENT_MARKERS))
    def test_missing_evidence_or_failure_is_rejected(self):
        with self.assertRaises(RuntimeError): native.validate_log('', native.CLIENT_MARKERS)
        complete = '\n'.join(native.CLIENT_MARKERS)
        native.validate_log(complete, native.CLIENT_MARKERS)
        with self.assertRaises(RuntimeError): native.validate_log(complete + '\nSIMPLYSPEAKERS_VERIFY_FAIL fault', native.CLIENT_MARKERS)
    def test_never_accepts_minecraft_eula(self):
        with tempfile.TemporaryDirectory() as root:
            module = Path(root)
            with self.assertRaisesRegex(RuntimeError, 'EULA'): native.prepare(module)
            self.assertFalse((module / 'run/legacy-runtime/server/eula.txt').exists())
    def test_fixture_stays_on_loopback_and_preserves_existing_eula(self):
        with tempfile.TemporaryDirectory() as root:
            module = Path(root); server = module / 'run/legacy-runtime/server'; server.mkdir(parents=True)
            eula = server / 'eula.txt'; eula.write_text('# accepted previously\neula=true\n')
            native.prepare(module)
            self.assertEqual('# accepted previously\neula=true\n', eula.read_text())
            config = (server / 'server.properties').read_text()
            self.assertIn('server-ip=127.0.0.1', config)
            self.assertIn('server-port=25576', config)
            self.assertIn('max-players=1', config)
            capture = module / 'run/legacy-runtime/client/screenshots/placed-speaker-1122.png'
            capture.parent.mkdir()
            capture.write_bytes(b'prior run')
            native.prepare(module)
            self.assertFalse(capture.exists())
            self.assertEqual([p.read_bytes() for p in capture.parent.glob('placed-speaker-1122-*.png')], [b'prior run'])
    def test_run_tasks_and_heap_are_bounded(self):
        command = native.command(Path('/fixture'), 'runLegacyRuntimeClient', Path('/openui.jar'), Path('/packetweave.jar'))
        self.assertIn('--max-workers=2', command)
        self.assertIn('-Dorg.gradle.jvmargs=-Xmx256m -XX:ActiveProcessorCount=2', command)
        self.assertIn('-PopenuiJar='+str(Path('/openui.jar').resolve()), command)
        self.assertIn('-PpacketweaveJar='+str(Path('/packetweave.jar').resolve()), command)
        with self.assertRaises(ValueError): native.command(Path('/fixture'), 'publish', Path('/a'), Path('/b'))

    def completion_fixture(self, client_exit=0, undrained=False, cleanup_error=False, server_exit=0, late_fatal=False, pause_failure=False):
        import contextlib, io, json
        from types import SimpleNamespace
        from unittest.mock import Mock
        with tempfile.TemporaryDirectory() as directory:
            root=Path(directory);server,client=Mock(),Mock()
            server.history=[marker+'\n' for marker in native.SERVER_MARKERS]
            client.history=[marker+'\n' for marker in native.CLIENT_MARKERS]
            server.thread.is_alive.return_value=False;client.thread.is_alive.return_value=undrained
            client.process.wait.return_value=client_exit;client.process.poll.return_value=client_exit
            server.process.poll.return_value=None
            calls=[]
            def stop(process,graceful_server=False):
                calls.append((process,graceful_server))
                if process is client.process and cleanup_error:raise RuntimeError('fixture cleanup error')
                process.poll.return_value=server_exit if process is server.process else 0
                if late_fatal and process is client.process:client.history.append('SIMPLYSPEAKERS_VERIFY_FAIL late native error\n')
            args=SimpleNamespace(openui_jar=Path('/openui.jar'),packetweave_jar=Path('/pw.jar'),timeout=1)
            with patch.object(native,'ROOT',root),patch.object(native,'artifact',return_value={}), \
                 patch.dict(os.environ,{'JAVA_HOME':'/jdk8','GRADLE_USER_HOME':str(root / '.gradle')}), \
                 patch.object(native.subprocess,'check_output',side_effect=['version "1.8.fixture"','fixture-head','']), \
                 patch.object(native,'client_command',return_value=['client']),patch.object(native,'prepare'), \
                 patch.object(native,'run_preparation'),patch.object(native.assets,'run') as prime,patch.object(native.live,'popen'), \
                 patch.object(native,'run_game_pause',side_effect=RuntimeError('pause witness failed') if pause_failure else None) as pause, \
                 patch.object(native.live,'OutputPump',side_effect=[server,client]),patch.object(native.live,'stop_tree',side_effect=stop), \
                 contextlib.redirect_stdout(io.StringIO()):
                if client_exit or undrained or cleanup_error or server_exit or late_fatal or pause_failure:
                    with self.assertRaises(RuntimeError):native.run(args)
                else:native.run(args)
                prime.assert_called_once_with(root / '.gradle/caches/forge_gradle/assets')
            receipt=json.loads((root/'forge-1.12.2/run/legacy-runtime/receipts/receipt.json').read_text())
            self.assertEqual('not-completed' if client_exit or undrained or cleanup_error or server_exit or late_fatal or pause_failure else 'passed',receipt['result'])
            self.assertEqual(2,len(calls));self.assertEqual((server.process,True),calls[-1])
            self.assertEqual(not(client_exit or undrained or cleanup_error or server_exit or late_fatal),pause.called)
            self.assertEqual(receipt['result']=='passed',receipt.get('game_pause_verified',False))
            self.assertEqual(receipt['result']=='passed',receipt.get('game_pause_vbr_verified',False))
            self.assertEqual(receipt['result']=='passed',receipt.get('game_pause_edges_verified',False))
            if receipt['result']=='passed': self.assertEqual(3,pause.call_count)

    def test_pass_requires_clean_client_exit_and_drained_owned_outputs(self):self.completion_fixture()
    def test_failed_client_wrapper_cannot_qualify_from_markers(self):self.completion_fixture(client_exit=1)
    def test_undrained_output_cannot_leave_pass_receipt(self):self.completion_fixture(undrained=True)
    def test_client_cleanup_failure_still_retires_server_and_rejects_pass(self):self.completion_fixture(cleanup_error=True)
    def test_nonzero_server_shutdown_rejects_pass(self):self.completion_fixture(server_exit=7)
    def test_late_fatal_log_after_all_markers_rejects_pass(self):self.completion_fixture(late_fatal=True)
    def test_failed_native_game_pause_cannot_leave_pass_receipt(self):self.completion_fixture(pause_failure=True)

    def test_game_pause_requires_both_holds_and_no_failure(self):
        witness='\n'.join(marker+' evidence' for marker in native.GAME_PAUSE_MARKERS)
        witness+='\nSS_GAMEPAUSE_START second\nSS_GAMEPAUSE_HELD second'
        native.validate_game_pause(witness)
        with self.assertRaises(RuntimeError):native.validate_game_pause(witness+'\nSS_GAMEPAUSE_FAIL')
        with self.assertRaises(RuntimeError):native.validate_game_pause(witness.replace('SS_GAMEPAUSE_HELD second','missing hold'))


    @patch.object(native.sys, 'platform', 'linux')
    def test_missing_xrandr_is_rejected_even_with_existing_display(self):
        with patch.dict(os.environ, {'DISPLAY': ':fixture'}), patch.object(native.shutil, 'which', return_value=None):
            with self.assertRaisesRegex(RuntimeError, 'xrandr executable'):
                native.client_command(Path('/fixture'), Path('/a'), Path('/b'))

    @patch.object(native.sys, 'platform', 'linux')
    def test_missing_virtual_display_runner_is_rejected(self):
        with patch.dict(os.environ, {'DISPLAY': ''}), patch.object(native.shutil, 'which', side_effect=lambda name: '/usr/bin/xrandr' if name == 'xrandr' else None):
            with self.assertRaisesRegex(RuntimeError, 'xvfb-run is unavailable'):
                native.client_command(Path('/fixture'), Path('/a'), Path('/b'))

    @patch.object(native.sys, 'platform', 'linux')
    def test_display_query_is_inside_same_virtual_session_as_client(self):
        with patch.dict(os.environ, {'DISPLAY': ''}), patch.object(native.shutil, 'which', side_effect=lambda name: '/usr/bin/' + name):
            launch = native.client_command(Path('/fixture'), Path('/a'), Path('/b'))
        self.assertEqual(['/usr/bin/xvfb-run', '-a', 'sh', '-c'], launch[:4])
        self.assertIn('xrandr --query', launch[4])
        self.assertIn('exec "$@"', launch[4])
        self.assertEqual(native.command(Path('/fixture'), 'runLegacyRuntimeClient', Path('/a'), Path('/b')), launch[6:])

    @patch.object(native.sys, 'platform', 'linux')
    def test_existing_display_is_preserved_without_second_xvfb(self):
        with patch.dict(os.environ, {'DISPLAY': ':fixture'}), patch.object(native.shutil, 'which', return_value='/usr/bin/xrandr') as which:
            launch = native.client_command(Path('/fixture'), Path('/a'), Path('/b'))
        which.assert_called_once_with('xrandr')
        self.assertEqual(['sh', '-c'], launch[:2])

    def display_query_fixture(self, query_exit):
        # These executables only exercise shell supervision/argv. They do not
        # connect to a display or provide fabricated game acceptance evidence.
        # The worker's system temp directory may be mounted noexec.
        with tempfile.TemporaryDirectory(dir=Path.cwd()) as directory:
            root = Path(directory)
            query = root / 'xrandr'
            query.write_text('#!/bin/sh\n[ "$1" = "--query" ] || exit 99\nprintf "%s" "$DISPLAY" > query-display\nexit ' + str(query_exit) + '\n')
            query.chmod(0o755)
            game = [sys.executable, '-c',
                    'import json,os,sys;from pathlib import Path;Path("client-args").write_text(json.dumps([os.environ["DISPLAY"],sys.argv[1:]]))',
                    'argument with spaces', 'literal;not-a-command']
            with patch.dict(os.environ, {'DISPLAY': ':fixture-only', 'PATH': str(root) + os.pathsep + os.environ.get('PATH', '')}), patch.object(native, 'command', return_value=game):
                launch = native.client_command(root, Path('/a'), Path('/b'))
                if query_exit:
                    with self.assertRaises(subprocess.CalledProcessError):
                        native.run_preparation(launch, root, 3, 'display-query-failure-fixture')
                    self.assertFalse((root / 'client-args').exists())
                else:
                    native.run_preparation(launch, root, 3, 'display-query-success-fixture')
                    import json
                    self.assertEqual([':fixture-only', game[3:]], json.loads((root / 'client-args').read_text()))
            self.assertEqual(':fixture-only', (root / 'query-display').read_text())

    @unittest.skipUnless(os.name == 'posix', 'Owned display command uses a POSIX shell')
    def test_failed_query_prevents_client_execution(self):
        self.display_query_fixture(1)

    @unittest.skipUnless(os.name == 'posix', 'Owned display command uses a POSIX shell')
    def test_successful_query_preserves_display_and_literal_client_arguments(self):
        self.display_query_fixture(0)

    def test_game_pause_edge_witness_requires_each_unique_native_phase(self):
        witness='\n'.join(marker+' evidence' for marker in native.EDGE_MARKERS)
        native.validate_game_pause_edges(witness)
        for marker in native.EDGE_MARKERS:
            with self.assertRaises(RuntimeError):native.validate_game_pause_edges(witness.replace(marker+' evidence','missing'))
        with self.assertRaises(RuntimeError):native.validate_game_pause_edges(witness+'\nSS_GAMEPAUSE_EDGE_FAIL')
        with self.assertRaises(RuntimeError):native.validate_game_pause_edges(witness+'\nSS_GAMEPAUSE_EDGE_REPEAT_PASS duplicate')

    def test_lwjgl_diagnostics_are_scoped_to_opt_in_client_without_disabling_xrandr(self):
        build = (native.ROOT / 'forge-1.12.2/build.gradle').read_text()
        client = build.split('legacyRuntimeClient {', 1)[1].split('legacyRuntimeServer {', 1)[0]
        self.assertIn("property 'org.lwjgl.util.Debug','true'", client)
        self.assertEqual(1, build.count("property 'org.lwjgl.util.Debug'"))
        self.assertNotIn('LWJGL_DISABLE_XRANDR', build)

    def test_preflight_disables_both_real_game_tasks(self):
        script = (native.ROOT / 'tools/prepare_requested_1122_runtime.gradle').read_text()
        for task in ('runLegacyRuntimeClient', 'runLegacyRuntimeServer','runGamePauseAcceptance'): self.assertIn(task, script)
        self.assertIn('task.enabled = false', script)
        self.assertIn('tasks.configureEach', script)
        self.assertNotIn('tasks.all', script)
        fixture = native.ROOT / 'tools/fixtures/requested-1122-preparation/build.gradle'
        self.assertIn('mappingCaptured', fixture.read_text())
        self.assertIn('task.enabled', fixture.read_text())

    def assert_processes_stopped(self, pids):
        deadline = time.monotonic() + 3
        while time.monotonic() < deadline and any(running(pid) for pid in pids):
            time.sleep(.02)
        self.assertFalse([pid for pid in pids if running(pid)], 'Preparation descendants still executing')

    def preparation_process_fixture(self, root, exit_parent):
        child = root / 'child.py'
        child.write_text("import os,signal,time\nfrom pathlib import Path\n"
                         "signal.signal(signal.SIGTERM, signal.SIG_IGN)\n"
                         "Path('child.pid').write_text(str(os.getpid()))\n"
                         "while True: time.sleep(1)\n")
        parent = root / 'parent.py'
        parent.write_text("import os,subprocess,sys,time\nfrom pathlib import Path\n"
                          "Path('parent.pid').write_text(str(os.getpid()))\n"
                          "subprocess.Popen([sys.executable, 'child.py'])\n"
                          "while not Path('child.pid').is_file(): time.sleep(.01)\n" +
                          ("sys.exit(0)\n" if exit_parent else "while True: time.sleep(1)\n"))
        return [sys.executable, str(parent)]

    def run_process_cleanup_case(self, exit_parent):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            command = self.preparation_process_fixture(root, exit_parent)
            pids = []
            try:
                if exit_parent:
                    native.run_preparation(command, root, 2, 'fixture-exited-parent')
                else:
                    with self.assertRaises(subprocess.TimeoutExpired):
                        native.run_preparation(command, root, 1, 'fixture-timeout')
                pids = [int((root / name).read_text()) for name in ('parent.pid', 'child.pid')]
                self.assert_processes_stopped(pids)
            finally:
                # Only these fixture-owned PIDs are eligible for test cleanup.
                for name in ('parent.pid', 'child.pid'):
                    path = root / name
                    if path.is_file():
                        pid = int(path.read_text())
                        if running(pid):
                            try: os.kill(pid, signal.SIGKILL)
                            except ProcessLookupError: pass

    @unittest.skipUnless(sys.platform.startswith('linux'), 'Real session cleanup contract uses Linux process state')
    def test_preparation_timeout_kills_parent_and_term_ignoring_child(self):
        self.run_process_cleanup_case(exit_parent=False)

    @unittest.skipUnless(sys.platform.startswith('linux'), 'Real session cleanup contract uses Linux process state')
    def test_completed_preparation_cleans_outliving_child(self):
        self.run_process_cleanup_case(exit_parent=True)

    def test_windows_gradle_uses_interactive_desktop(self):
        with patch.object(native.sys, 'platform', 'win32'), patch.object(native.shutil, 'which') as which:
            args=native.client_command(Path('/fixture'), Path('/a'), Path('/b'))
            self.assertTrue(args[0].endswith('gradlew.bat'))
            self.assertIn('runLegacyRuntimeClient',args)
            which.assert_not_called()

    @patch.object(native.sys, 'platform', 'unsupported')
    def test_unsupported_process_tree_backend_rejected_before_spawn(self):
        from unittest.mock import patch
        with patch.object(native.os, 'name', 'nt'), patch.object(native.live, 'popen') as popen:
            with self.assertRaisesRegex(RuntimeError, 'POSIX'):
                native.run_preparation(['unused'], native.ROOT, 1, 'unsupported')
            popen.assert_not_called()

    def test_every_gradle_preparation_uses_bounded_session_helper(self):
        import inspect
        source = inspect.getsource(native.run)
        self.assertNotIn('subprocess.run(', source)
        self.assertEqual(2, source.count('run_preparation('))

if __name__ == '__main__': unittest.main()
