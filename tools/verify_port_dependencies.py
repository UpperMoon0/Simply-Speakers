#!/usr/bin/env python3
"""Verify requested dependency identities before generating ports."""
import argparse
import hashlib
import json
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def verify_openui_receipt(root, pins, target, receipt):
    pin = pins['openui']
    if target not in pins['targets'] or pin['repository'] != 'UpperMoon0/OpenUI-MC':
        raise ValueError('Unexpected OpenUI target or repository')
    receipt = Path(receipt)
    if not receipt.is_file() or receipt.is_symlink() or receipt.stat().st_size >= 65536:
        raise ValueError('Missing OpenUI public Maven receipt')
    data = json.loads(receipt.read_text())
    if (data.get('schema') != 1 or data.get('origin') != 'public-maven'
            or data.get('version') != pin['version'] or data.get('source_sha') != pin['commit']
            or data.get('targets') != [target] or type(data.get('openui_compile_seconds')) is not int
            or data['openui_compile_seconds'] != 0
            or not re.fullmatch(r'[0-9a-f]{40}', pin['commit'])):
        raise ValueError('OpenUI public Maven provenance differs from the reviewed dependency')
    artifact = f'openui-mc-{target}'
    name = f'{artifact}-{pin["version"]}.jar'
    digest = data['files'].get(f'{artifact}/{pin["version"]}/{name}')
    jar = root / '.port-deps/OpenUI-MC' / target / 'build/libs' / name
    if (not isinstance(digest, str) or not re.fullmatch(r'[0-9a-f]{64}', digest)
            or not jar.is_file() or jar.is_symlink()
            or hashlib.sha256(jar.read_bytes()).hexdigest() != digest):
        raise ValueError('OpenUI JAR differs from the verified public Maven receipt')
    return digest


def verify(root=ROOT, *, target=None, openui_receipt=None):
    pins = json.loads((root / 'docs/requested-port-dependencies.json').read_text())
    if openui_receipt is not None:
        verify_openui_receipt(root, pins, target, openui_receipt)
    for key, folder in [('openui', 'OpenUI-MC'), ('packetweave', 'PacketWeave')]:
        if key == 'openui' and openui_receipt is not None:
            continue
        pin = pins[key]
        checkout = root / '.port-deps' / folder
        actual = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=checkout, text=True).strip()
        if actual != pin['commit']:
            raise ValueError(f'{folder} commit differs from the reviewed pin')
        version = re.search(r'^mod_version\s*=\s*(\S+)', (checkout / 'gradle.properties').read_text(), re.M)[1]
        if version != pin['version']:
            raise ValueError(f'{folder} version differs from the dependency contract')
    print('Pinned requested-generation dependency identities verified')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--target')
    parser.add_argument('--openui-receipt', type=Path)
    args = parser.parse_args()
    verify(target=args.target, openui_receipt=args.openui_receipt)
