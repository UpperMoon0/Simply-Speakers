import queue
import threading
import unittest
from unittest.mock import Mock, patch
import live_join_test as live


def pump(lines, exit_code=None):
    result = live.OutputPump.__new__(live.OutputPump)
    result.prefix = "fixture"; result.history = lines
    result.process = Mock(); result.process.poll.return_value = exit_code
    result.thread = Mock(); result.lines = queue.Queue()
    return result


class LiveHarnessTest(unittest.TestCase):
    def test_join_marker_alone_cannot_certify_playback(self):
        client, _ = live.required_markers("forge-1.20.1")
        with self.assertRaisesRegex(RuntimeError, "exited before evidence"):
            pump([live.PASS_MARKER], 0).wait_for_all(client, 1)

    def test_every_phase_is_required_even_when_final_marker_exists(self):
        for target in live.TARGETS:
            client, server = live.required_markers(target)
            for markers in (client, server):
                pump(list(markers), 0).wait_for_all(markers, 1)
                for absent in markers:
                    with self.assertRaises(RuntimeError):
                        pump([marker for marker in markers if marker != absent], 0).wait_for_all(markers, 1)

    def test_block_playback_cannot_certify_portable_inventory_playback(self):
        portable = {"portable_started", "portable_moved", "portable_paused", "portable_resumed",
                    "portable_stopped", "portable_restarted", "portable_removed"}
        self.assertTrue(portable.issubset(live.PHASES))
        for target in live.TARGETS:
            for markers in live.required_markers(target):
                block_evidence = [marker for marker in markers if "portable_" not in marker]
                with self.assertRaisesRegex(RuntimeError, "exited before evidence"):
                    pump(block_evidence, 0).wait_for_all(markers, 1)

    def test_playback_markers_cannot_certify_actual_context_reload(self):
        self.assertEqual({"normal_playing", "normal_paused", "portable_playing", "portable_paused"}, set(live.RELOAD_CASES))
        for target in live.TARGETS:
            client, server = live.required_markers(target)
            for markers, prefix in ((client, "SIMPLYSPEAKERS_AUDIO_RELOAD_PASS"),
                                    (server, "SIMPLYSPEAKERS_SERVER_AUDIO_RELOAD_PASS")):
                for case in live.RELOAD_CASES:
                    self.assertIn(f"{prefix} {case}", markers)
                with self.assertRaisesRegex(RuntimeError, "exited before evidence"):
                    pump([marker for marker in markers if prefix not in marker], 0).wait_for_all(markers, 1)

    def test_failure_overrides_pass_evidence(self):
        with self.assertRaisesRegex(RuntimeError, live.FAIL_MARKER):
            pump(["PASS", live.FAIL_MARKER + " decoder failed"], 0).wait_for_all(("PASS",), 1)

    def test_no_evidence_times_out_without_retry(self):
        with self.assertRaisesRegex(RuntimeError, "timed out"):
            pump([]).wait_for_all(("PASS",), 0)

    def test_loader_crash_fails_immediately_even_if_supervising_gradle_is_alive(self):
        with self.assertRaisesRegex(RuntimeError, "Exception in thread"):
            pump(['Exception in thread "main" loader failure']).wait_for_all(("PASS",), 1)

    def test_peer_failure_cannot_leave_client_waiting_for_the_entire_timeout(self):
        with self.assertRaisesRegex(RuntimeError, "Build failed"):
            pump([]).wait_for_all(("PASS",), 1, peer=pump(["FAILURE: Build failed"]))

    def test_only_supported_targets_require_peripheral_evidence(self):
        for target in live.TARGETS:
            _, server = live.required_markers(target)
            self.assertEqual("SIMPLYSPEAKERS_PERIPHERAL_PASS" in server, target != "neoforge-26.1.2")

    def test_compile_and_live_commands_bound_gradle_workers(self):
        from pathlib import Path
        command = live.command(Path("fixture"), ":forge-1.20.1:classes")
        self.assertIn("--max-workers=4", command)

    def test_each_observer_phase_is_independently_required(self):
        markers = live.required_observer_markers()
        self.assertEqual(9, len(live.OBSERVER_PHASES))
        pump(list(markers), 0).wait_for_all(markers, 1)
        for absent in markers:
            with self.assertRaisesRegex(RuntimeError, "exited before evidence"):
                pump([marker for marker in markers if marker != absent], 0).wait_for_all(markers, 1)

    def test_carrier_evidence_cannot_certify_second_listener(self):
        client, server = live.required_markers("forge-1.20.1")
        with self.assertRaisesRegex(RuntimeError, "exited before evidence"):
            pump(list(client) + list(server), 0).wait_for_all(live.required_observer_markers(), 1)
        for phase in live.OBSERVER_PHASES:
            self.assertIn(f"SIMPLYSPEAKERS_SERVER_PHASE_PASS {phase}", server)

    def test_failure_of_either_peer_interrupts_the_wait(self):
        for failed in (0, 1):
            peers = [pump([]), pump([])]
            peers[failed].history.append(live.FAIL_MARKER + " peer failed")
            with self.assertRaisesRegex(RuntimeError, "peer failed"):
                pump([]).wait_for_all(("PASS",), 1, peers=peers)
        with self.assertRaisesRegex(RuntimeError, "game process exited"):
            pump([]).wait_for_all(("PASS",), 1, peers=(pump([]), pump([], 1)))

    def test_runtime_supervisors_have_lower_independent_heap_and_worker_limits(self):
        from pathlib import Path
        with patch.dict(live.os.environ, {}, clear=True):
            compiled = live.command(Path("fixture"), ":forge-1.20.1:classes")
            observer = live.command(Path("fixture"), ":forge-1.20.1:runLiveJoinTestObserver")
        self.assertIn("--max-workers=4", compiled)
        self.assertIn("-Dorg.gradle.jvmargs=-Xmx2048m", compiled)
        self.assertIn("--max-workers=2", observer)
        self.assertIn("-Dorg.gradle.jvmargs=-Xmx1024m", observer)

    def test_cc_server_and_supervisor_have_independent_runtime_limits(self):
        from cc_lua_test import TARGETS
        root = live.Path(__file__).resolve().parents[1]
        with patch.dict(live.os.environ, {}, clear=True):
            for target in TARGETS:
                with self.subTest(target=target):
                    args = live.command(root, f":{target}:runCcLuaTestServer")
                    self.assertIn("--max-workers=2", args)
                    self.assertIn("-Dorg.gradle.jvmargs=-Xmx1024m", args)
        server = (root / "build.gradle").read_text(encoding="utf-8").split(
            "if (name == 'runCcLuaTestServer') {", 1)[1].split("}", 1)[0]
        self.assertIn("maxHeapSize = '1G'", server)
        self.assertIn("-XX:ActiveProcessorCount=2", server)

    def test_software_raster_workers_share_effective_cpu_budget(self):
        with patch.object(live.os, "sched_getaffinity", return_value=set(range(12)), create=True), \
                patch.object(live.Path, "read_text", return_value="400000 100000\n"):
            self.assertEqual((4, 1), live.software_renderer_threads())
        with patch.object(live.os, "sched_getaffinity", return_value=set(range(12)), create=True), \
                patch.object(live.Path, "read_text", return_value="max 100000\n"):
            self.assertEqual((12, 4), live.software_renderer_threads())
        with patch.object(live.os, "sched_getaffinity", return_value={0, 1}, create=True), \
                patch.object(live.Path, "read_text", side_effect=OSError):
            self.assertEqual((2, 1), live.software_renderer_threads())

    def test_software_server_keeps_full_audio_range_without_default_worldgen(self):
        from pathlib import Path
        import tempfile
        with tempfile.TemporaryDirectory() as directory:
            module = Path(directory)
            props = module / "run/live-join/server/server.properties"
            with patch.object(live, "software_rendering", return_value=True):
                live.prepare_server(module)
                settings = dict(line.split("=", 1) for line in props.read_text().splitlines())
                self.assertEqual("5", settings["view-distance"])
                self.assertGreaterEqual(int(settings["simulation-distance"]) * 16, 64)
            with patch.object(live, "software_rendering", return_value=False):
                live.prepare_server(module)
                self.assertNotIn("view-distance=", props.read_text())
                self.assertNotIn("simulation-distance=", props.read_text())

    def test_software_render_budget_only_reaches_both_client_processes(self):
        from pathlib import Path
        processes = [Mock(), Mock(), Mock()]
        for process in processes:
            process.poll.return_value = None
        outputs = [Mock(), Mock(), Mock()]
        outputs[0].wait_for.return_value = "Done ("
        plans = {"client": (["carrier"], {"MOD_CLASSES": "carrier"}),
                 "observer": (["observer"], {"MOD_CLASSES": "observer"})}
        with patch.object(live, "prepare_server"), patch.object(live, "prepare_client"), \
                patch.object(live, "prepare_client_runtimes", return_value=plans), \
                patch.object(live, "software_rendering", return_value=True), \
                patch.object(live, "software_renderer_threads", return_value=(4, 1)), \
                patch.object(live, "with_display", side_effect=lambda argv, **kw: argv), \
                patch.object(live, "popen", side_effect=processes) as launch, \
                patch.object(live, "OutputPump", side_effect=outputs), patch.object(live, "stop_tree"):
            live.run_target(Path("fixture"), "forge-1.20.1", 30)
        self.assertEqual({}, launch.call_args_list[0].kwargs)
        self.assertEqual({"MOD_CLASSES": "carrier", "LP_NUM_THREADS": "1"},
                         launch.call_args_list[1].kwargs["client_env"])
        self.assertEqual({"MOD_CLASSES": "observer", "LP_NUM_THREADS": "1"},
                         launch.call_args_list[2].kwargs["client_env"])

    def test_clients_have_isolated_directories_and_audible_test_options(self):
        from pathlib import Path
        import tempfile
        with tempfile.TemporaryDirectory() as directory:
            module = Path(directory)
            live.prepare_client(module)
            live.prepare_client(module, "observer")
            for role in ("client", "observer"):
                options = module / "run" / "live-join" / role / "options.txt"
                self.assertIn("pauseOnLostFocus:false", options.read_text())
                for value in ("overrideWidth:480", "overrideHeight:270", "renderDistance:4", "enableVsync:false"):
                    self.assertIn(value, options.read_text().splitlines())
                self.assertIn("soundCategory_master:1.0", options.read_text())
                self.assertIn("soundCategory_record:1.0", options.read_text())
                self.assertTrue((options.parent / "tmp" / "lwjgl").is_dir())
            with self.assertRaises(ValueError):
                live.prepare_client(module, "../other")
            self.assertFalse((module / "run" / "other").exists())

    def test_native_extraction_and_temp_properties_target_each_game_not_gradle(self):
        from pathlib import Path
        root = Path(__file__).resolve().parents[1]
        config = (root / "build.gradle").read_text()
        isolated = config.split("if (name in ['runLiveJoinTestClient', 'runLiveJoinTestObserver']) {", 1)[1]
        isolated = isolated.split("tasks.register('testCore')", 1)[0]
        self.assertIn("name == 'runLiveJoinTestClient' ? 'client' : 'observer'", isolated)
        self.assertIn('project.file("run/live-join/${role}/tmp")', isolated)
        self.assertIn("systemProperty 'java.io.tmpdir', scratchDir.absolutePath", isolated)
        self.assertIn("systemProperty 'org.lwjgl.system.SharedLibraryExtractPath', nativeDir.absolutePath", isolated)
        self.assertIn("nativeDir.mkdirs()", isolated)
        self.assertIn("systemProperty 'org.lwjgl.util.DebugLoader', 'true'", isolated)
        for role in ("Client", "Observer"):
            supervisor = live.command(root, ":fabric-1.21.1:runLiveJoinTest" + role)
            self.assertFalse(any("SharedLibraryExtractPath" in argument or "java.io.tmpdir" in argument
                                 for argument in supervisor))

    def test_parallel_clients_start_display_search_at_different_numbers(self):
        with patch.object(live.os, "name", "posix"), patch.dict(live.os.environ, {"DISPLAY": ""}), \
             patch.object(live.shutil, "which", return_value="xvfb-run"):
            carrier = live.with_display(["java"])
            observer = live.with_display(["java"], observer=True)
        for cmd in (carrier, observer):
            self.assertIn("-a", cmd)
            self.assertEqual("java", cmd[-1])
        self.assertNotEqual(carrier[carrier.index("-n")+1], observer[observer.index("-n")+1])

    def test_observer_launch_uses_its_distinct_task(self):
        from pathlib import Path
        with patch.dict(live.os.environ, {"DISPLAY": ":test"}):
            self.assertIn(":forge-1.20.1:runLiveJoinTestObserver",
                          live.client_command(Path("fixture"), "forge-1.20.1", observer=True))

    def test_graphics_preflight_resolves_all_three_games_in_one_process(self):
        from pathlib import Path
        import tempfile
        with tempfile.TemporaryDirectory() as tmp, patch.object(live.sys, "platform", "win32"), patch.dict(
                live.os.environ, {"CI_GRAPHICS_AGENT": "1", "SPEAKER_ROLE": "modern", "JAVA_HOME": tmp}):
            root = Path(tmp).resolve()
            module = "fabric-1.20.1"
            def resolve(cmd, **kwargs):
                if "--init-script" not in cmd:
                    return
                for role in ("client", "observer", "server"):
                    task = "runLiveJoinTest" + role.title()
                    self.assertIn(f":{module}:{task}", cmd)
                    plan = Path(cmd[-1].split("=", 1)[1]) / task
                    fields = [str(root / module / "run/live-join" / role), "", live.sys.executable,
                              "-Xms500m", "-Xmx8G", "-cp", "classes", "Game", "--role", role, ""]
                    plan.write_bytes("\0".join(fields).encode())
            with patch.object(live.subprocess, "run", side_effect=resolve) as run:
                plans = live.prepare_client_runtimes(root, module, 30)
            self.assertEqual(2, run.call_count)
            for role in ("server", "client", "observer"):
                argv, env = plans[role]
                args = Path(argv[1][1:]).read_text().splitlines()
                self.assertEqual(['"-Xms64m"', '"-Xmx576m"' if role == "server" else '"-Xmx768m"'],
                                 [arg for arg in args if arg.startswith('"-Xm')])
                self.assertEqual(f'"{role}"', args[-1])

    def test_reviewed_larger_budgets_keep_all_three_game_heaps_bounded(self):
        from pathlib import Path
        import tempfile
        with tempfile.TemporaryDirectory() as tmp, patch.object(live.sys, "platform", "win32"), patch.dict(
                live.os.environ, {"CI_GRAPHICS_AGENT": "1"}):
            root = Path(tmp).resolve()
            for role in ("server", "client", "observer"):
                directory = root / role
                path = root / "plan"
                path.write_bytes("\0".join([str(directory), "", live.sys.executable,
                                    "-Xms500m", "-Xmx8G", "-cp", "classes", "Game", role, ""]).encode())
                for budget in ("5632", "6144"):
                    with self.subTest(role=role, budget=budget), patch.dict(
                            live.os.environ, {"CI_GRAPHICS_BUDGET_MIB": budget}):
                        argv, _ = live.read_client_plan(path, directory)
                        args = Path(argv[1][1:]).read_text().splitlines()
                        self.assertEqual(['"-Xms64m"', '"-Xmx1024m"'],
                                         [a for a in args if a.startswith('"-Xm')])
                for budget in ("6143", "6145", "8192", "invalid"):
                    with self.subTest(role=role, budget=budget), patch.dict(
                            live.os.environ, {"CI_GRAPHICS_BUDGET_MIB": budget}), self.assertRaisesRegex(RuntimeError, "Unreviewed"):
                        live.read_client_plan(path, directory)

    def test_both_client_runtime_graphs_share_one_gradle_invocation(self):
        from pathlib import Path
        for module in live.TARGETS:
            root = Path("fixture")
            with patch.object(live.subprocess, "run") as run:
                live.prepare_client_runtimes(root, module, 30)
            run.assert_called_once()
            cmd = run.call_args.args[0]
            self.assertEqual([f":{module}:runLiveJoinTestClient",
                              f":{module}:runLiveJoinTestObserver"], cmd[1:3])
            self.assertEqual(["--init-script", str(root / "tools/prepare_live_clients.gradle"),
                              "--no-parallel"], cmd[-3:])
            self.assertNotIn("--dry-run", cmd)
            self.assertNotIn("-x", cmd)
            self.assertEqual({"cwd": root, "check": True, "timeout": 30}, run.call_args.kwargs)

    def test_preflight_disables_only_launch_actions_not_dependency_tasks(self):
        from pathlib import Path
        root = Path(__file__).resolve().parents[1]
        script = (root / "tools" / "prepare_live_clients.gradle").read_text()
        self.assertIn("['runLiveJoinTestClient', 'runLiveJoinTestObserver']", script)
        self.assertIn("task.enabled = false", script)
        self.assertNotIn("excludeTask", script)
        with patch.dict(live.os.environ, {"DISPLAY": ":test"}):
            for observer in (False, True):
                self.assertNotIn("--init-script", live.client_command(root, "forge-1.20.1", observer))

    def test_linux_worker_resolves_two_launches_then_releases_gradle_before_joining(self):
        from pathlib import Path
        import tempfile
        module = "forge-1.20.1"
        for kind in ("modern", "requested"):
            with tempfile.TemporaryDirectory() as tmp:
                root = Path(tmp).resolve()
                base = root / module / "run/live-join"
                def prepare(cmd, **kwargs):
                    if cmd[-1].endswith("LiveClientPlan.java"):
                        return
                    self.assertEqual([f":{module}:runLiveJoinTestClient",
                                      f":{module}:runLiveJoinTestObserver"], cmd[1:3])
                    directory = Path(cmd[-1].split("=", 1)[1])
                    for role in ("client", "observer"):
                        plan = directory / ("runLiveJoinTest" + role.title())
                        fields = [str(base / role), "MOD_CLASSES=mods " + role, "", live.sys.executable,
                                  "-Drole=" + role, "-cp", "path with spaces", "Main", "two words", ""]
                        plan.write_bytes("\0".join(fields).encode())
                processes = [Mock(), Mock(), Mock()]
                for process in processes: process.poll.return_value = None
                outputs = [Mock(), Mock(), Mock()]
                with (
                    patch.object(live.sys, "platform", "linux"),
                    patch.dict(live.os.environ, {"DISPLAY": ":test", "SPEAKER_ROLE": kind, "JAVA_HOME": tmp}),
                    patch.object(live, "prepare_server"), patch.object(live, "prepare_client"),
                    patch.object(live.subprocess, "run", side_effect=prepare) as preflight,
                    patch.object(live, "popen", side_effect=processes) as launch,
                    patch.object(live, "OutputPump", side_effect=outputs), patch.object(live, "stop_tree"),
                ):
                    live.run_target(root, module, 30)
                self.assertEqual(2, preflight.call_count)
                self.assertFalse(Path(preflight.call_args.args[0][-1].split("=", 1)[1]).exists())
                self.assertEqual(3, launch.call_count)
                for index, role in enumerate(("client", "observer"), 1):
                    call = launch.call_args_list[index]
                    self.assertEqual(([live.sys.executable, "-Drole=" + role, "-cp",
                                       "path with spaces", "Main", "two words"], base / role), call.args)
                    self.assertEqual({"MOD_CLASSES": "mods " + role}, call.kwargs["client_env"])
                # The pre-resolved observer starts before waiting for carrier
                # evidence. Both joins remain mandatory in the final marker sets.
                outputs[1].wait_for_all.assert_called_once()
                self.assertEqual(live.required_markers(module)[0], outputs[1].wait_for_all.call_args.args[0])
                self.assertEqual((outputs[0], outputs[2]), outputs[1].wait_for_all.call_args.kwargs["peers"])
                self.assertEqual(live.required_observer_markers(), outputs[2].wait_for_all.call_args.args[0])

    def test_forge_userdev_client_and_observer_retain_only_resolved_loader_settings(self):
        from pathlib import Path
        import tempfile
        main = "net.minecraftforge.userdev.LaunchTesting"
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp).resolve()
            plan = root / "plan"
            for role in ("client", "observer"):
                env = dict(MOD_CLASSES="mod%%classes " + role, target="fmluserdevclient",
                           MC_VERSION="1.16.5", MCP_VERSION="20210115.111550", MCP_MAPPINGS="official",
                           FORGE_GROUP="net.minecraftforge", FORGE_VERSION="36.2.42", assetIndex="1.16",
                           assetDirectory="/cache/shared assets", nativesDirectory="/tmp/libs=" + role)
                def read(values, entrypoint=main, extra=()):
                    fields = [str(root / role), *(k + "=" + v for k, v in values.items()), *extra, "",
                              live.sys.executable, "-cp", "classes", entrypoint, "--username", role, ""]
                    plan.write_bytes("\0".join(fields).encode())
                    return live.read_client_plan(plan, root / role)
                argv, launch_env = read(env)
                self.assertEqual(env, launch_env)
                with patch.object(live.subprocess, "Popen") as process, patch.dict(live.os.environ, {"target": "wrong"}):
                    live.popen(argv, root / role, client_env=launch_env)
                    actual = process.call_args.kwargs["env"]
                    self.assertEqual(env, {key: actual[key] for key in env})
                    self.assertEqual(actual["ALSOFT_DRIVERS"], "null")
                for key in env:
                    with self.assertRaises(RuntimeError):
                        read({k: v for k, v in env.items() if k != key})
                with self.assertRaises(RuntimeError): read(dict(env, target="fmluserdevserver"))
                with self.assertRaises(RuntimeError): read(env, entrypoint="OtherMain")
                with self.assertRaises(RuntimeError): read(env, extra=["JAVA_TOOL_OPTIONS=-Dother"])
                with self.assertRaises(RuntimeError): read(env, extra=["MC_VERSION=1.16.5"])

    def test_native_launch_plan_rejects_swapped_roles_and_missing_game_entrypoint(self):
        from pathlib import Path
        import tempfile
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp).resolve()
            plan = root / "plan"
            for role, tail in (("observer", ["path", "Main", ""]), ("client", ["path", "Main"]),
                               ("client", ["path", ""]), ("client", ["path", "LiveClientPlan", ""])):
                fields = [str(root / role), "", live.sys.executable, "-cp", *tail]
                plan.write_bytes("\0".join(fields).encode())
                with self.assertRaises(RuntimeError):
                    live.read_client_plan(plan, root / "client")

    def test_preflight_failure_or_timeout_prevents_any_game_launch(self):
        from pathlib import Path
        for error in (live.subprocess.CalledProcessError(1, "preflight"),
                      live.subprocess.TimeoutExpired("preflight", 30)):
            with (
                patch.object(live, "prepare_server"),
                patch.object(live, "prepare_client"),
                patch.object(live.subprocess, "run", side_effect=error) as run,
                patch.object(live, "popen") as launch,
            ):
                with self.assertRaises(type(error)):
                    live.run_target(Path("fixture"), "forge-1.20.1", 30)
                run.assert_called_once()
                launch.assert_not_called()

    def test_preflight_finishes_before_server_and_two_real_clients_launch(self):
        from pathlib import Path
        events = []
        processes = [Mock(), Mock(), Mock()]
        for process in processes: process.poll.return_value = None
        outputs = [Mock(), Mock(), Mock()]
        outputs[0].wait_for.return_value = "Done ("
        def carrier_evidence(markers, *args, **kwargs):
            if markers == (live.PASS_MARKER,):
                events.append(("carrier_join", live.PASS_MARKER))
        outputs[1].wait_for_all.side_effect = carrier_evidence
        def prepare(cmd, **kwargs):
            events.append(("prepare", tuple(cmd[1:3])))
        def launch(cmd, root):
            events.append(("launch", cmd[1]))
            return processes[len([event for event in events if event[0] == "launch"]) - 1]
        with patch.object(live, "prepare_server"), patch.object(live, "prepare_client"), \
             patch.object(live.subprocess, "run", side_effect=prepare), \
             patch.dict(live.os.environ, {"DISPLAY": ":test"}), \
             patch.object(live, "popen", side_effect=launch), \
             patch.object(live, "OutputPump", side_effect=outputs), patch.object(live, "stop_tree"):
            live.run_target(Path("fixture"), "forge-1.20.1", 30)
        self.assertEqual([
            ("prepare", (":forge-1.20.1:runLiveJoinTestClient", ":forge-1.20.1:runLiveJoinTestObserver")),
            ("launch", ":forge-1.20.1:runLiveJoinTestServer"),
            ("launch", ":forge-1.20.1:runLiveJoinTestClient"),
            ("carrier_join", live.PASS_MARKER),
            ("launch", ":forge-1.20.1:runLiveJoinTestObserver"),
        ], events)
        outputs[0].wait_for_all.assert_called_once()
        self.assertEqual(2, outputs[1].wait_for_all.call_count)
        outputs[2].wait_for_all.assert_called_once()

    def test_carrier_join_failure_prevents_observer_launch_and_cleans_up(self):
        from pathlib import Path
        server, carrier = Mock(), Mock()
        server_output, carrier_output = Mock(), Mock()
        server_output.wait_for.return_value = "Done ("
        carrier_output.wait_for_all.side_effect = RuntimeError("carrier join failed")
        with patch.object(live, "prepare_server"), patch.object(live, "prepare_client"), \
             patch.object(live.subprocess, "run"), patch.object(live, "client_command", return_value=["client"]), \
             patch.object(live, "popen", side_effect=[server, carrier]) as launch, \
             patch.object(live, "OutputPump", side_effect=[server_output, carrier_output]), \
             patch.object(live, "stop_tree") as stop:
            with self.assertRaisesRegex(RuntimeError, "carrier join failed"):
                live.run_target(Path("fixture"), "forge-1.20.1", 30)
        self.assertEqual(2, launch.call_count)
        self.assertEqual([unittest.mock.call(carrier), unittest.mock.call(server, graceful_server=True)], stop.call_args_list)

    def test_three_process_cleanup_runs_after_carrier_failure(self):
        from pathlib import Path
        server, carrier, observer = Mock(), Mock(), Mock()
        for process in (server, carrier, observer): process.poll.return_value = None
        server_output, carrier_output, observer_output = Mock(), Mock(), Mock()
        server_output.wait_for.return_value = "Done ("
        carrier_output.wait_for_all.side_effect = [None, RuntimeError("fixture failure")]
        with patch.object(live, "prepare_server"), patch.object(live, "prepare_client"), \
             patch.object(live.subprocess, "run"), patch.object(live, "client_command", return_value=["client"]), \
             patch.object(live, "popen", side_effect=[server, carrier, observer]), \
             patch.object(live, "OutputPump", side_effect=[server_output, carrier_output, observer_output]), \
             patch.object(live, "stop_tree") as stop:
            with self.assertRaisesRegex(RuntimeError, "fixture failure"):
                live.run_target(Path("fixture"), "forge-1.20.1", 30)
            self.assertEqual([unittest.mock.call(observer), unittest.mock.call(carrier),
                              unittest.mock.call(server, graceful_server=True)], stop.call_args_list)
        self.assertEqual((server_output, observer_output), carrier_output.wait_for_all.call_args.kwargs["peers"])

    def test_failed_client_cleanup_does_not_skip_other_processes(self):
        from pathlib import Path
        server, carrier, observer = Mock(), Mock(), Mock()
        for process in (server, carrier, observer): process.poll.return_value = None
        server_output, carrier_output, observer_output = Mock(), Mock(), Mock()
        server_output.wait_for.return_value = "Done ("
        with patch.object(live, "prepare_server"), patch.object(live, "prepare_client"), \
             patch.object(live.subprocess, "run"), patch.object(live, "client_command", return_value=["client"]), \
             patch.object(live, "popen", side_effect=[server, carrier, observer]), \
             patch.object(live, "OutputPump", side_effect=[server_output, carrier_output, observer_output]), \
             patch.object(live, "stop_tree", side_effect=[RuntimeError("cleanup error"), None, None]) as stop:
            with self.assertRaisesRegex(RuntimeError, "cleanup failed"):
                live.run_target(Path("fixture"), "forge-1.20.1", 30)
            self.assertEqual(3, stop.call_count)
            self.assertEqual(unittest.mock.call(server, graceful_server=True), stop.call_args_list[-1])

    def test_cleanup_failure_cannot_be_classified_as_eligibility_only(self):
        from pathlib import Path
        from requested_live_join import NativeEligibilityUnavailable
        server, carrier = Mock(), Mock()
        server_output, carrier_output = Mock(), Mock()
        server_output.wait_for.return_value = "Done ("
        refusal = NativeEligibilityUnavailable("fixture native refusal")
        carrier_output.wait_for_all.side_effect = refusal
        with patch.object(live, "prepare_server"), patch.object(live, "prepare_client"), \
             patch.object(live.subprocess, "run"), patch.object(live, "client_command", return_value=["client"]), \
             patch.object(live, "popen", side_effect=[server, carrier]), \
             patch.object(live, "OutputPump", side_effect=[server_output, carrier_output]), \
             patch.object(live, "stop_tree", side_effect=[RuntimeError("cleanup error"), None]) as stop:
            with self.assertRaisesRegex(RuntimeError, "cleanup failed") as raised:
                live.run_target(Path("fixture"), "forge-1.20.1", 30)
            self.assertNotIsInstance(raised.exception, NativeEligibilityUnavailable)
            self.assertIs(raised.exception.__context__, refusal)
            self.assertEqual(2, stop.call_count)

    @unittest.skipIf(live.os.name == "nt", "POSIX process-group behavior")
    def test_exited_supervisor_still_terminates_its_game_process_group(self):
        process = Mock(); process.poll.return_value = 1; process.pid = 12345
        with patch.object(live.os, "killpg") as kill:
            live.stop_tree(process)
        self.assertEqual([unittest.mock.call(12345, live.signal.SIGTERM),
                          unittest.mock.call(12345, live.signal.SIGKILL)], kill.call_args_list)

    def test_all_five_loader_configs_keep_player_names_and_directories_distinct(self):
        from pathlib import Path
        root = Path(__file__).resolve().parents[1]
        for target in live.TARGETS:
            config = (root / target / "build.gradle").read_text()
            self.assertIn("liveJoinTestObserver", config)
            self.assertIn("SSCarrier", config)
            self.assertIn("SSObserver", config)
            self.assertIn("run/live-join/client", config)
            self.assertIn("run/live-join/observer", config)
            self.assertIn("simplyspeakers.livePlaybackRole", config)

    def test_server_preparation_resets_only_the_owned_fixture_world(self):
        from pathlib import Path
        import tempfile
        with tempfile.TemporaryDirectory() as directory:
            module = Path(directory)
            server = module / "run" / "live-join" / "server"
            world = server / "live-join-world"
            world.mkdir(parents=True)
            (world / "old-emitter").write_text("stale")
            other = server / "user-world"
            other.mkdir()
            live.prepare_server(module)
            self.assertFalse(world.exists())
            self.assertTrue(other.exists())
            properties = (server / "server.properties").read_text()
            self.assertIn("minecraft:flat", properties)
            for setting in ("difficulty=peaceful", "spawn-monsters=false", "spawn-animals=false"):
                self.assertIn(setting, properties)


class PacedFixtureContractTest(unittest.TestCase):
    def test_native_probes_share_exact_bounded_fixture_and_keep_decode_deadline(self):
        from pathlib import Path
        root = Path(__file__).resolve().parents[1]
        probes = root/'shared/runtime-verification/src/main/java/com/nstut/simplyspeakers'
        playback = (probes/'testing/LivePlaybackServerProbe.java').read_text(encoding='utf-8')
        upload = (probes/'client/LiveUploadClientProbe.java').read_text(encoding='utf-8')
        download = (probes/'client/LiveDownloadClientProbe.java').read_text(encoding='utf-8')
        client = (probes/'client/LivePlaybackClientProbe.java').read_text(encoding='utf-8')
        start = client.index('if (!LiveDownloadClientProbe.fixtureStarted()) return;')
        self.assertLess(start, client.index("LiveUploadClientProbe.tick(client)"))
        self.assertLess(start, client.index("verifyObserverPlayback(client)"))
        self.assertLess(start, client.index("++ticks > 2400"))
        self.assertIn("boolean fixtureStarted() { return requested != 0; }", download)
        self.assertIn("carrierCandidate == null || observerCandidate == null", playback)
        for guard in ("client.screen != null", "client.getOverlay() != null", "!ClientAudioPlayer.contextAvailable()"):
            self.assertLess(client.index(guard), client.index('sendCommand("simplyspeakers_verify_ready")'))
        self.assertLess(client.index('sendCommand("simplyspeakers_verify_ready")'), start)
        self.assertLess(playback.index("carrierCandidate != readyCarrier || observerCandidate != readyObserver"),
                        playback.index("initialDownloadDeadline = System.nanoTime()"))
        self.assertIn("server.getPlayerList().getPlayer(sender.getUUID()) == sender", playback)
        upload_server = (probes/'testing/LiveUploadServerProbe.java').read_text(encoding='utf-8')
        self.assertIn('WaveFixture.liveTransferTone()', playback)
        self.assertIn('WaveFixture.liveTransferTone()', upload)
        for source in (upload, download, upload_server):
            self.assertIn('WaveFixture.LIVE_TRANSFER_BYTES', source)
            self.assertNotIn('60L * 1024 * 1024', source)
        self.assertIn('TimeUnit.SECONDS.toNanos(30)', download)
        self.assertIn('snapshot.playing()', download)
        self.assertIn('snapshot.decodedBytes() <= 0', download)
        self.assertIn('snapshot.sources() != 1', download)
        self.assertLess(download.index('snapshot.sources() != 1'), download.index('sendCommand("simplyspeakers_verify_download '))
        self.assertIn('TimeUnit.SECONDS.toNanos(30)', playback)
        self.assertIn('sender == player || sender == observer', playback)
        self.assertIn('getPlayer(sender.getUUID()) == sender', playback)
        self.assertIn('audio.getUuid().equals(audioId)', playback)
        self.assertIn('initialDownloads.add(sender.getUUID())', playback)
        self.assertIn('initialStartedPending && initialDownloadsReady()', playback)


if __name__ == "__main__": unittest.main()
