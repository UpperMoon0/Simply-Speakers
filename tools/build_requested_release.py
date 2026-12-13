#!/usr/bin/env python3
"""Build the pinned standalone ports identically in native CI and release CI."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess

from verify_port_dependencies import verify
from verify_requested_port_jar import verify as verify_jar

ROOT = Path(__file__).resolve().parents[1]


def build(target, root=ROOT, openui_sha256=None, openui_receipt=None):
    pins = json.loads((root / 'docs/requested-port-dependencies.json').read_text())
    if target not in pins['targets']:
        raise ValueError(f'Unknown requested port: {target}')
    if not openui_receipt or not openui_sha256:
        raise ValueError('A verified public OpenUI receipt and JAR digest are required')
    verify(root, target=target, openui_receipt=openui_receipt)
    java = '8' if target == 'forge-1.12.2' else '17' if target == 'forge-1.16.5' else '25'
    env = dict(os.environ)
    env['JAVA_HOME'] = os.environ[f'JAVA_HOME_{java}_X64']
    env['JAVA17_HOME'] = os.environ['JAVA_HOME_17_X64']
    env['PATH'] = str(Path(env['JAVA_HOME']) / 'bin') + os.pathsep + env['PATH']
    options = ['build', '--no-daemon', '--no-parallel', '--max-workers=2']
    if target == 'forge-1.16.5':
        options += ['--init-script', str(root / 'tools/forge_1165_repositories.gradle')]
    ui_project = root / '.port-deps/OpenUI-MC' / target
    ui_jar = ui_project / 'build/libs' / f'openui-mc-{target}-{pins["openui"]["version"]}.jar'
    if (not ui_jar.is_file() or ui_jar.is_symlink()
            or hashlib.sha256(ui_jar.read_bytes()).hexdigest() != openui_sha256):
        raise ValueError('Prebuilt OpenUI JAR differs from verified receipt')
    wrapper = [str(root / target / 'gradlew.bat')] if os.name == 'nt' else ['bash', 'gradlew']
    subprocess.run([*wrapper, *options, f'-PopenuiJar={ui_jar}'],
        cwd=root / target, env=env, check=True)
    verify_jar(target)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('target')
    parser.add_argument('--openui-sha256', help='SHA-256 of exact prebuilt dependency verified by central CI')
    parser.add_argument('--openui-receipt', type=Path, help='Protected public Maven receipt')
    args = parser.parse_args()
    build(args.target, openui_sha256=args.openui_sha256, openui_receipt=args.openui_receipt)
