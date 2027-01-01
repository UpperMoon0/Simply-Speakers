#!/usr/bin/env python3
"""One dedicated server and two real clients verify join safety and spatial playback."""

from __future__ import annotations

import argparse
import os
import queue
import shutil
import signal
import subprocess
import sys
import tempfile
import threading
import time
from pathlib import Path
from verify import checkout_lock


PASS_MARKER = "SIMPLYSPEAKERS_LIVE_JOIN_TEST_PASS"
SERVER_READY_MARKERS = ("Done (", "For help, type \"help\"")
DEFAULT_TIMEOUT = 600
TARGETS = {
    "fabric-1.20.1": "fabric-1.20.1",
    "forge-1.20.1": "forge-1.20.1",
    "fabric-1.21.1": "fabric-1.21.1",
    "neoforge-1.21.1": "neoforge-1.21.1",
    "neoforge-26.1.2": "neoforge-26.1.2",
}
PHASES = ("started", "paused", "resumed", "seeked", "restarted", "stopped", "redstone",
          "portable_started", "portable_moved", "portable_paused", "portable_resumed",
          "portable_stopped", "portable_restarted", "portable_removed")
RELOAD_CASES = ("normal_playing", "normal_paused", "portable_playing", "portable_paused")
OBSERVER_PHASES = ("observer_started", "observer_farther", "observer_out_of_range", "observer_reentered",
                   "observer_paused", "observer_resumed", "observer_stopped", "observer_restarted", "observer_removed")
FAIL_MARKER = "SIMPLYSPEAKERS_VERIFY_FAIL"
CRASH_MARKERS = ("Exception in thread", "FAILURE: Build failed", "Minecraft has crashed", "Unsupported installed optional dependencies:")


def reject_failure(prefix: str, line: str) -> None:
    if FAIL_MARKER in line or any(marker in line for marker in CRASH_MARKERS):
        raise RuntimeError(f"{prefix}: {line.strip()}")


def required_markers(target: str) -> tuple[tuple[str, ...], tuple[str, ...]]:
    client = (PASS_MARKER, "SIMPLYSPEAKERS_DOWNLOAD_PLAY_PASS", "SIMPLYSPEAKERS_CLIENT_UPLOAD_PASS", "SIMPLYSPEAKERS_CONTINUOUS_DRAG_PASS", "SIMPLYSPEAKERS_GUIDE_PASS", "SIMPLYSPEAKERS_CLIENT_PLAYBACK_PASS", *(
        f"SIMPLYSPEAKERS_CLIENT_PHASE_PASS {phase}" for phase in PHASES))
    server = ("SIMPLYSPEAKERS_SERVER_UPLOAD_PASS", "SIMPLYSPEAKERS_CONTROLLER_COOPERATION_PASS", "SIMPLYSPEAKERS_CONTROLLER_PASS", "SIMPLYSPEAKERS_SERVER_PLAYBACK_PASS", *(
        f"SIMPLYSPEAKERS_SERVER_PHASE_PASS {phase}" for phase in PHASES))
    client += tuple(f"SIMPLYSPEAKERS_AUDIO_RELOAD_PASS {case}" for case in RELOAD_CASES)
    server += tuple(f"SIMPLYSPEAKERS_SERVER_AUDIO_RELOAD_PASS {case}" for case in RELOAD_CASES)
    server += tuple(f"SIMPLYSPEAKERS_SERVER_PHASE_PASS {phase}" for phase in OBSERVER_PHASES)
    if target != "neoforge-26.1.2": server += ("SIMPLYSPEAKERS_PERIPHERAL_PASS",)
    return client, server


def required_observer_markers() -> tuple[str, ...]:
    return (PASS_MARKER, "SIMPLYSPEAKERS_DOWNLOAD_PLAY_PASS", "SIMPLYSPEAKERS_OBSERVER_PLAYBACK_PASS", *(
        f"SIMPLYSPEAKERS_OBSERVER_PHASE_PASS {phase}" for phase in OBSERVER_PHASES))


class OutputPump:
    def __init__(self, process: subprocess.Popen[str], prefix: str) -> None:
        self.process = process
        self.prefix = prefix
        self.lines: queue.Queue[str] = queue.Queue()
        self.history: list[str] = []
        self.thread = threading.Thread(target=self._read, daemon=True)
        self.thread.start()

    def _read(self) -> None:
        assert self.process.stdout is not None
        with self.process.stdout:
            for line in self.process.stdout:
                print(f"[{self.prefix}] {line}", end="", flush=True)
                self.history.append(line)
                self.lines.put(line)

    def wait_for(self, markers: tuple[str, ...], timeout: int) -> str | None:
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            if self.process.poll() is not None and self.lines.empty():
                return None
            try:
                line = self.lines.get(timeout=min(1.0, deadline - time.monotonic()))
            except queue.Empty:
                continue
            reject_failure(self.prefix, line)
            if any(marker in line for marker in markers):
                return line
        return None

    def wait_for_all(self, markers: tuple[str, ...], timeout: float, peer=None, peers=()) -> None:
        deadline = time.monotonic() + timeout
        missing = set(markers)
        watched_peers = tuple(peers) + ((peer,) if peer is not None else ())
        peer_indexes = [0] * len(watched_peers)
        index = 0
        while missing:
            batch = self.history[index:]
            for line in batch:
                reject_failure(self.prefix, line)
                missing.difference_update(marker for marker in tuple(missing) if marker in line)
            index += len(batch)
            for peer_index, watched in enumerate(watched_peers):
                peer_batch = watched.history[peer_indexes[peer_index]:]
                for line in peer_batch:
                    reject_failure(watched.prefix, line)
                peer_indexes[peer_index] += len(peer_batch)
                if watched.process.poll() is not None:
                    raise RuntimeError(f"{watched.prefix}: game process exited during verification")
            if not missing: return
            if self.process.poll() is not None:
                self.thread.join(timeout=1)
                # Drain final buffered output before treating an exit as failure.
                for line in self.history[index:]:
                    reject_failure(self.prefix, line)
                    missing.difference_update(marker for marker in tuple(missing) if marker in line)
                if not missing: return
                raise RuntimeError(f"{self.prefix}: exited before evidence: {sorted(missing)}")
            if time.monotonic() >= deadline:
                raise RuntimeError(f"{self.prefix}: timed out waiting for evidence: {sorted(missing)}")
            time.sleep(0.05)


def command(root: Path, task: str, *additional_tasks: str) -> list[str]:
    wrapper = root / ("gradlew.bat" if os.name == "nt" else "gradlew")
    # Compile once at the original budget. Runtime supervisors still configure
    # loaders, but use a smaller independent budget while three game JVMs run.
    running_game = ":runLiveJoinTest" in task or task.endswith(":runCcLuaTestServer")
    heap = os.environ.get("SIMPLYSPEAKERS_LIVE_RUN_GRADLE_HEAP", "1024m") if running_game else os.environ.get("SIMPLYSPEAKERS_LIVE_GRADLE_HEAP", "2048m")
    return [
        str(wrapper),
        task,
        *additional_tasks,
        "--no-daemon",
        "--console=plain",
        "--max-workers=2" if running_game else "--max-workers=4",
        "-Dorg.gradle.jvmargs=-Xmx" + heap,
    ]


def popen(cmd: list[str], root: Path, *, client_env: dict[str, str] | None = None) -> subprocess.Popen[str]:
    kwargs: dict[str, object] = {
        "cwd": root,
        "stdin": subprocess.PIPE,
        "stdout": subprocess.PIPE,
        "stderr": subprocess.STDOUT,
        "text": True,
        "bufsize": 1,
        "env": {**os.environ, "ALSOFT_DRIVERS": "null", **(client_env or {})},
    }
    if os.name == "nt":
        kwargs["creationflags"] = subprocess.CREATE_NEW_PROCESS_GROUP
    else:
        kwargs["start_new_session"] = True
    return subprocess.Popen(cmd, **kwargs)  # type: ignore[arg-type]


def stop_tree(process: subprocess.Popen[str], graceful_server: bool = False) -> None:
    """Retire the owned group created by popen, even after its leader exits."""
    try:
        if os.name == "nt":
            # Windows CREATE_NEW_PROCESS_GROUP is not a POSIX session. Do not
            # target an already-exited (and potentially reused) PID with taskkill.
            if process.poll() is not None:
                return
            if graceful_server and process.stdin is not None:
                try:
                    process.stdin.write("stop\n")
                    process.stdin.flush()
                    process.wait(timeout=15)
                    return
                except (BrokenPipeError, subprocess.TimeoutExpired):
                    pass
            subprocess.run(
                ["taskkill", "/PID", str(process.pid), "/T", "/F"],
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                check=False, timeout=10,
            )
            process.wait(timeout=10)
            return

        def signal_group(value: int) -> None:
            try:
                os.killpg(process.pid, value)
            except ProcessLookupError:
                pass

        try:
            if process.poll() is None and graceful_server and process.stdin is not None:
                try:
                    process.stdin.write("stop\n")
                    process.stdin.flush()
                    process.wait(timeout=15)
                except (BrokenPipeError, subprocess.TimeoutExpired):
                    pass
            # A completed graceful shutdown or failed supervisor says nothing
            # about its surviving Gradle/tool/game descendants.
            signal_group(signal.SIGTERM)
            try:
                process.wait(timeout=10)
            except subprocess.TimeoutExpired:
                pass
        finally:
            # Reap resistant descendants even if TERM killed only the parent.
            # This is our dedicated group, never the harness's process group.
            signal_group(signal.SIGKILL)
            process.wait(timeout=10)
    finally:
        if process.stdin is not None:
            try:
                process.stdin.close()
            except BrokenPipeError:
                pass


def software_rendering() -> bool:
    return (sys.platform == "linux" and os.environ.get("LIBGL_ALWAYS_SOFTWARE") == "1"
            and os.environ.get("GALLIUM_DRIVER") == "llvmpipe")


def software_renderer_threads() -> tuple[int, int]:
    """Split the effective CPU budget between two Mesa clients and the server.

    Reserve one execution slot for each game main thread; Mesa's default per
    client uses the entire worker affinity and competes with the receipt-paced
    server. This is a per-client raster worker limit, not a host/cgroup change.
    """
    available = len(os.sched_getaffinity(0))
    try:
        quota, period = Path("/sys/fs/cgroup/cpu.max").read_text().split()
        if quota != "max":
            available = min(available, max(1, int(quota) // int(period)))
    except (OSError, ValueError, ZeroDivisionError):
        pass
    return available, max(1, (available - 3) // 2)


def prepare_server(module_dir: Path) -> None:
    server_dir = module_dir / "run" / "live-join" / "server"
    server_dir.mkdir(parents=True, exist_ok=True)
    # The fixture owns this exact world. Reusing it can retain extra emitters
    # and turn a correct linked-speaker count into an order-dependent failure.
    world = (server_dir / "live-join-world").resolve()
    if world.parent != server_dir.resolve():
        raise RuntimeError("Verification world escaped the dedicated run directory")
    if world.exists():
        shutil.rmtree(world)
    (server_dir / "eula.txt").write_text("eula=true\n", encoding="utf-8")
    (server_dir / "server.properties").write_text(
        "online-mode=false\n"
        "server-ip=127.0.0.1\n"
        "server-port=25575\n"
        "level-name=live-join-world\n"
        "difficulty=peaceful\n"
        "spawn-monsters=false\n"
        "spawn-animals=false\n"
        "level-type=minecraft:flat\n"
        'generator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}],"structure_overrides":[]}\n'
        "motd=Simply Speakers live join test\n"
        "spawn-protection=0\n"
        # Clients already render four chunks. Keep five server chunks (80
        # blocks) available for the full 64-block audio range and all portable
        # positions, instead of generating the default ten-chunk world radius
        # while both CPU-rendered clients boot and exchange real file receipts.
        + ("view-distance=5\nsimulation-distance=5\n" if software_rendering() else ""),
        encoding="utf-8",
    )


def prepare_client(module_dir: Path, role: str = "client") -> None:
    if role not in ("client", "observer"):
        raise ValueError("Unknown live client role")
    client_dir = module_dir / "run" / "live-join" / role
    client_dir.mkdir(parents=True, exist_ok=True)
    # Match the per-game JavaExec properties: no native extraction or general
    # Java temporary files are shared between the carrier and observer JVMs.
    (client_dir / "tmp" / "lwjgl").mkdir(parents=True, exist_ok=True)
    # A fresh Minecraft directory otherwise opens the accessibility/narrator
    # onboarding screen, which blocks quick-play and makes the test interactive.
    (client_dir / "options.txt").write_text(
        "narrator:0\n"
        "narratorHotkey:false\n"
        "onboardAccessibility:false\n"
        "skipMultiplayerWarning:true\n"
        "pauseOnLostFocus:false\n"
        # Both software-rendered clients share the worker with a dedicated
        # server. Limit raster work without shortening the spatial test range.
        "overrideWidth:480\n"
        "overrideHeight:270\n"
        "enableVsync:false\n"
        "renderDistance:4\n"
        "simulationDistance:5\n"
        "maxFps:30\n"
        "soundCategory_master:1.0\n"
        "soundCategory_record:1.0\n",
        encoding="utf-8",
    )


def client_command(root: Path, module: str, observer: bool = False) -> list[str]:
    task = "runLiveJoinTestObserver" if observer else "runLiveJoinTestClient"
    return with_display(command(root, f":{module}:{task}"))


def with_display(cmd: list[str], *, observer: bool = False) -> list[str]:
    if os.name != "nt" and not os.environ.get("DISPLAY"):
        xvfb = shutil.which("xvfb-run")
        if xvfb is None:
            raise RuntimeError("DISPLAY is unset and xvfb-run is not installed")
        # Give simultaneous client boots distinct starting display numbers.
        cmd = [xvfb, "-a", "-n", "199" if observer else "99", *cmd]
    return cmd


FORGE_USERDEV_ENV = {"MOD_CLASSES", "target", "MC_VERSION", "MCP_VERSION", "MCP_MAPPINGS",
                     "FORGE_GROUP", "FORGE_VERSION", "assetIndex", "assetDirectory", "nativesDirectory"}



def windows_java_args(argv, directory):
    """Keep long native Minecraft classpaths out of the Windows command line (Java 9+)."""
    path = directory / ".jvm-tmp" / "minecraft.args"
    path.parent.mkdir(parents=True, exist_ok=True)
    if any("\r" in arg or "\n" in arg for arg in argv):
        raise RuntimeError("Unexpected newline in native launch plan")
    quoted = ['"' + arg.replace("\\", "\\\\").replace('"', '\\"') + '"' for arg in argv[1:]]
    path.write_text("\n".join(quoted) + "\n", encoding="utf-8")
    return [argv[0], "@" + str(path.resolve())]


def read_client_plan(path: Path, expected: Path) -> tuple[list[str], dict[str, str]]:
    # Null-delimited argv avoids shell parsing, even for paths containing spaces.
    fields = path.read_bytes().decode("utf-8").split("\0")
    if len(fields) < 7 or fields[-1] != "" or Path(fields[0]) != expected.resolve():
        raise RuntimeError("Invalid native launch plan for " + str(expected))
    # The empty field separates loader environment entries from the Java argv.
    separator = fields.index("", 1)
    client_env = {}
    for entry in fields[1:separator]:
        key, _, value = entry.partition("=")
        if not value or key in client_env or key not in FORGE_USERDEV_ENV:
            raise RuntimeError("Invalid loader environment in native launch plan")
        client_env[key] = value
    argv = fields[separator + 1:-1]
    if not argv:
        raise RuntimeError("Missing native Java launcher")
    if not Path(argv[0]).is_absolute() or not os.access(argv[0], os.X_OK) or "-cp" not in argv:
        raise RuntimeError("Missing native Java launcher or classpath")
    cp = argv.index("-cp")
    if len(argv) <= cp + 2 or not argv[cp + 1] or argv[cp + 2] in ("", "LiveClientPlan"):
        raise RuntimeError("Missing game classpath or main class")
    if argv[cp + 2] == "net.minecraftforge.userdev.LaunchTesting":
        if client_env.keys() != FORGE_USERDEV_ENV or client_env["target"] != "fmluserdevclient":
            raise RuntimeError("Invalid Forge userdev client environment")
    elif client_env.keys() - {"MOD_CLASSES"}:
        raise RuntimeError("Unexpected Forge userdev environment for another launcher")
    if sys.platform == "win32":
        if os.environ.get("CI_GRAPHICS_AGENT") == "1":
            # The Windows Job limit is shared by the server and both clients.
            budget = os.environ.get("CI_GRAPHICS_BUDGET_MIB") or "4096"
            # The 6 GiB envelope adds native headroom without larger Java heaps.
            heaps = {"4096": {"server": 576, "client": 768, "observer": 768},
                     "5632": {"server": 1024, "client": 1024, "observer": 1024},
                     "6144": {"server": 1024, "client": 1024, "observer": 1024}}
            if budget not in heaps:
                raise RuntimeError("Unreviewed graphics Job Object budget")
            heap = heaps[budget][expected.name]
            sizes = ("-Xms", "-Xmx", "-XX:InitialHeapSize=", "-XX:MaxHeapSize=",
                     "-XX:ActiveProcessorCount=", "-XX:ReservedCodeCacheSize=")
            argv[1:cp] = [a for a in argv[1:cp] if not a.startswith(sizes)] + [
                "-Xms64m", f"-Xmx{heap}m", "-XX:ActiveProcessorCount=2", "-XX:ReservedCodeCacheSize=96m"]
        argv = windows_java_args(argv, expected)
    return argv, client_env


def prepare_client_runtimes(root: Path, module: str, timeout: int) -> dict[str, tuple[list[str], dict[str, str]]] | None:
    # Both clients use the same loader and share prerequisites. One task graph
    # prepares both run directories without launching either client.
    init_script = root / "tools" / "prepare_live_clients.gradle"
    print(f"Preparing {module} carrier and observer runtime dependencies", flush=True)
    direct_server = (sys.platform == "win32" and os.environ.get("CI_GRAPHICS_AGENT") == "1"
                     and os.environ.get("SPEAKER_ROLE") in ("modern", "requested")
                     and not module.endswith("1.16.5"))
    roles = ("client", "observer", "server") if direct_server else ("client", "observer")
    cmd = command(root, *(f":{module}:runLiveJoinTest{role.title()}" for role in roles))
    cmd += ["--init-script", str(init_script)]
    if "--no-parallel" not in cmd:
        cmd.append("--no-parallel")
    if (sys.platform != "linux" and not direct_server) or os.environ.get("SPEAKER_ROLE") not in ("modern", "requested"):
        subprocess.run(cmd, cwd=root, check=True, timeout=timeout)
        return None
    # Two idle Gradle launchers and their daemons would exhaust the 512 PID
    # worker while the server, carrier and observer overlap. Resolve both game
    # JVMs here, then start them directly under the usual process supervision.
    with tempfile.TemporaryDirectory(prefix="speakers-clients-") as directory:
        javac = Path(os.environ["JAVA_HOME"]) / "bin" / ("javac.exe" if direct_server else "javac")
        subprocess.run([str(javac), "--release", "8", "-d", directory,
                        str(root / "tools/LiveClientPlan.java")], cwd=root, check=True, timeout=timeout)
        subprocess.run(cmd + ["-PspeakersClientPlans=" + directory], cwd=root, check=True, timeout=timeout)
        return {role: read_client_plan(Path(directory) / ("runLiveJoinTest" + role.title()),
                                       root / module / "run/live-join" / role)
                for role in roles}


def run_target(root: Path, target: str, timeout: int) -> None:
    module = TARGETS[target]
    print(f"Preparing {target} live join test", flush=True)
    prepare_server(root / module)
    prepare_client(root / module)
    prepare_client(root / module, "observer")

    plans = prepare_client_runtimes(root, module, timeout)
    raster_env = {}
    if software_rendering():
        cpus, threads = software_renderer_threads()
        raster_env = {"LP_NUM_THREADS": str(threads)}
        print(f"SIMPLYSPEAKERS_SOFTWARE_CPU_BUDGET effective_cpus={cpus} raster_threads_per_client={threads} "
              "server_view_distance=5 server_simulation_distance=5", flush=True)

    def start_client(role: str):
        if plans is None:
            cmd = client_command(root, module, observer=role == "observer")
            return popen(cmd, root, client_env=raster_env) if raster_env else popen(cmd, root)
        argv, client_env = plans[role]
        return popen(with_display(argv, observer=role == "observer"), root / module / "run/live-join" / role,
                     client_env={**client_env, **raster_env})

    if plans and "server" in plans:
        server_argv, server_env = plans["server"]
        server = popen(server_argv, root / module / "run/live-join/server", client_env=server_env)
    else:
        server = popen(command(root, f":{module}:runLiveJoinTestServer"), root)
    server_output = OutputPump(server, f"{target}/server")
    clients: list[subprocess.Popen[str]] = []
    try:
        if server_output.wait_for(SERVER_READY_MARKERS, timeout) is None:
            raise RuntimeError(f"{target}: server did not become ready")

        carrier = start_client("client")
        clients.append(carrier)
        carrier_output = OutputPump(carrier, f"{target}/carrier")
        # Gradle launches must serialize Loom's writes to shared mapping POMs.
        # Pre-resolved JVMs have independent run directories and can boot together.
        if plans is None:
            carrier_output.wait_for_all((PASS_MARKER,), timeout, peers=(server_output,))
        observer = start_client("observer")
        clients.append(observer)
        observer_output = OutputPump(observer, f"{target}/observer")
        client_markers, server_markers = required_markers(target)
        deadline = time.monotonic() + timeout
        # Each role has independent evidence. One client's markers cannot certify
        # another listener, and either client crashing fails every wait promptly.
        carrier_output.wait_for_all(client_markers, max(0, deadline - time.monotonic()),
                                    peers=(server_output, observer_output))
        observer_output.wait_for_all(required_observer_markers(), max(0, deadline - time.monotonic()),
                                     peers=(server_output, carrier_output))
        server_output.wait_for_all(server_markers, max(0, deadline - time.monotonic()),
                                   peers=(carrier_output, observer_output))
        if any(process.poll() is not None for process in (*clients, server)):
            raise RuntimeError(f"{target}: a game process exited before the harness completed verification")
        print(f"{target}: PASS", flush=True)
    finally:
        cleanup_errors = []
        for process in reversed(clients):
            try:
                stop_tree(process)
            except Exception as error:
                cleanup_errors.append(str(error))
        try:
            stop_tree(server, graceful_server=True)
        except Exception as error:
            cleanup_errors.append(str(error))
        if cleanup_errors:
            message = f"{target}: cleanup failed: " + "; ".join(cleanup_errors)
            # Cleanup failure is an additional failure, not an eligibility-only
            # refusal that could authorize a separate isolated acceptance lane.
            # Python preserves an in-flight game exception as this error's context.
            raise RuntimeError(message)



def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--target", choices=TARGETS, action="append")
    parser.add_argument("--timeout", type=int, default=DEFAULT_TIMEOUT)
    args = parser.parse_args()

    root = Path(__file__).resolve().parents[1]
    targets = args.target or list(TARGETS)
    with checkout_lock(root, "live-join.lock"):
        for target in targets:
            run_target(root, target, args.timeout)
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (RuntimeError, subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
        print(f"LIVE JOIN TEST FAILED: {error}", file=sys.stderr)
        raise SystemExit(1)
