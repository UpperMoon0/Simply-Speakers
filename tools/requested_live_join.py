#!/usr/bin/env python3
"""Real standalone-port server/two-client acceptance; never a unit-test surrogate.

Requires native OpenAL source/context evidence, four sound-engine reload cases,
spatial/portable playback, real upload packets and UI ownership interactions.
ALSOFT_DRIVERS=null deliberately does not prove physical audible output.
"""
from __future__ import annotations
import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import time
import live_join_test as live
from verify import checkout_lock
TARGETS=('fabric-1.16.5','forge-1.16.5','fabric-26.2','neoforge-26.2')
ROOT=Path(__file__).resolve().parents[1]
ORIGINAL_MARKERS=live.required_markers
ORIGINAL_PREPARE_SERVER=live.prepare_server
ORIGINAL_PREPARE_CLIENT_RUNTIMES=live.prepare_client_runtimes
ORIGINAL_REJECT_FAILURE=live.reject_failure

def required_markers(target):
    client,server=ORIGINAL_MARKERS(target)
    return (tuple(marker for marker in client if marker!='SIMPLYSPEAKERS_GUIDE_PASS')+
            ('SIMPLYSPEAKERS_OPTIONAL_GUIDE_NOT_INCLUDED',f'SIMPLYSPEAKERS_RUNTIME_JVM role=client major={8 if target.endswith("1.16.5") else 25}'),
            tuple(marker for marker in server if marker!='SIMPLYSPEAKERS_PERIPHERAL_PASS')+
            (f'SIMPLYSPEAKERS_RUNTIME_JVM role=server major={8 if target.endswith("1.16.5") else 25}',))

class NativeEligibilityUnavailable(RuntimeError):
    """Observed native refusal; never a successful dedicated qualification."""

def reject_failure(prefix, line):
    ORIGINAL_REJECT_FAILURE(prefix, line)
    # Read-only native diagnostics prove startup did not enter the requested
    # connection. Report the boundary instead of waiting 900 seconds or forcing
    # a connection past Minecraft's own eligibility check. This is never success.
    labels = {target + '/' + role for target in ('fabric-1.16.5', 'forge-1.16.5')
              for role in ('carrier', 'observer')}
    titles = ('net.minecraft.client.gui.screens.TitleScreen',
              'net.minecraft.client.gui.screen.MainMenuScreen')
    if prefix in labels and any(line.rstrip().endswith(
            'SIMPLYSPEAKERS_PREJOIN_WAIT screen=' + title +
            ', overlay=none, multiplayerAllowed=false') for title in titles):
        raise NativeEligibilityUnavailable(prefix + ': native Minecraft multiplayer eligibility is false after loading; '
                           'no join acceptance is claimed and no connection override is attempted')

def dependency_arguments(root,target):
    checkout=root/'.port-deps'
    openui=checkout/'OpenUI-MC' if checkout.is_dir() else root.parent/'OpenUI-MC'
    version = json.loads((ROOT/'docs/requested-port-dependencies.json').read_text(encoding='utf-8'))['openui']['version']
    return [f'-PopenuiJar={openui/target/"build/libs"/f"openui-mc-{target}-{version}.jar"}']


def command(root,task,*additional_tasks):
    target=task.strip(':').split(':')[0]
    names=[]
    for path in (task,*additional_tasks):
        parts=path.strip(':').split(':')
        if (len(parts)!=2 or target not in TARGETS or parts[0]!=target
                or parts[1] not in ('runLiveJoinTestServer','runLiveJoinTestClient','runLiveJoinTestObserver','downloadAssets')):
            raise ValueError(f'Not a standalone port task: {path}')
        names.append(parts[1])
    module=root/target
    wrapper = [str(module/'gradlew.bat')] if os.name == 'nt' else ['bash',str(module/'gradlew')]
    return [*wrapper,'--project-dir',str(module),*names,
            '--no-daemon','--no-parallel','--console=plain','--max-workers=2',
            '-Dorg.gradle.jvmargs=-Xmx768m -XX:ActiveProcessorCount=2',*dependency_arguments(root,target)]

def prepare_server(module):
    ORIGINAL_PREPARE_SERVER(module)
    properties=module/'run/live-join/server/server.properties'
    properties.write_text(properties.read_text()+'server-ip=127.0.0.1\n',encoding='utf-8')
    if module.name.endswith('1.16.5'):
        path=module/'run/live-join/server/server.properties'
        path.write_text(path.read_text().replace('level-type=minecraft:flat','level-type=flat'),encoding='utf-8')

def prepare_client_runtimes(root, target, timeout):
    # Fabric Loom's downloadAssets is an external Mojang/CDN dependency.
    # Prepare it separately so an intermittent network error can be retried
    # without rerunning or masking Minecraft acceptance, builds, or test code.
    if target == 'fabric-1.16.5':
        cmd = command(root, ':' + target + ':downloadAssets') + ['--stacktrace']
        for attempt in range(1, 4):
            outcome = subprocess.run(cmd, cwd=root, capture_output=True, text=True, timeout=timeout)
            if outcome.returncode == 0:
                break
            output = (outcome.stdout or '') + '\\n' + (outcome.stderr or '')
            # Include the nested cause and URL on failure; the plain Loom
            # message "Failed to download" hides the actionable network error.
            print('Fabric 1.16.5 asset preflight attempt %d/3 failed (exit %d):\\n%s' %
                  (attempt, outcome.returncode, output[-12000:]), flush=True)
            # Configuration, Java, or plugin failures are not CDN failures.
            if (':downloadAssets FAILED' not in output or
                    'net.fabricmc.loom.util.download.DownloadException' not in output):
                raise subprocess.CalledProcessError(outcome.returncode, cmd, output=output)
            if attempt == 3:
                raise subprocess.CalledProcessError(outcome.returncode, cmd, output=output)
            time.sleep(attempt * 5)
    return ORIGINAL_PREPARE_CLIENT_RUNTIMES(root, target, timeout)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--target',choices=TARGETS,required=True)
    parser.add_argument('--timeout',type=int,default=900)
    parser.add_argument('--accept-unqualified-legacy',action='store_true',
                        help='CI only: allow a precisely observed 1.16.5 native permission refusal, requiring separate integrated acceptance')
    args=parser.parse_args()
    if args.accept_unqualified_legacy and not args.target.endswith('1.16.5'):
        parser.error('--accept-unqualified-legacy applies only to the two 1.16.5 loaders')
    # Reuse the maintained fail-closed process supervision and per-role markers.
    # Only module invocation and two explicitly unsupported OPTIONAL integrations differ.
    live.TARGETS={target:target for target in TARGETS}
    live.command=command;live.required_markers=required_markers;live.prepare_server=prepare_server
    live.reject_failure=reject_failure
    live.prepare_client_runtimes=prepare_client_runtimes
    with checkout_lock(ROOT,'requested-live-join.lock'):
        receipt_path=ROOT/args.target/'build/runtime-evidence/dedicated-qualification.json'
        receipt_path.parent.mkdir(parents=True,exist_ok=True)
        receipt={'target':args.target,'source_commit':subprocess.check_output(['git','rev-parse','HEAD'],cwd=ROOT,text=True).strip(),
                 'mode':'dedicated-two-client','result':'not-completed','runtime_qualified':False}
        receipt_path.write_text(json.dumps(receipt,indent=2)+'\n')
        try:
            live.run_target(ROOT,args.target,args.timeout)
            receipt.update(result='passed',runtime_qualified=True)
        except NativeEligibilityUnavailable:
            receipt.update(result='blocked-native-multiplayer',native_multiplayer_allowed=False)
            if args.accept_unqualified_legacy:
                print('SIMPLYSPEAKERS_NATIVE_UNQUALIFIED nativeMultiplayer=false; '
                      'dedicated/two-client acceptance NOT passed; separate integrated evidence required',flush=True)
                return 0
            raise
        finally:
            receipt_path.write_text(json.dumps(receipt,indent=2)+'\n')
    return 0

if __name__=='__main__':
    try:raise SystemExit(main())
    except (RuntimeError,subprocess.CalledProcessError,subprocess.TimeoutExpired) as error:
        print(f'REQUESTED PORT LIVE ACCEPTANCE FAILED: {error}',file=sys.stderr);raise SystemExit(1)
