#!/usr/bin/env python3
"""Verify requested dependency identities before generating ports."""
import argparse
import hashlib
import json
import re
from packetweave_binary import packetweave_binary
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
    if not openui_receipt:
        raise ValueError('Missing OpenUI receipt')
    verify_openui_receipt(root, pins, target, openui_receipt)
    packetweave_binary('core')
    packetweave_binary(target)
    print('Pinned requested-generation dependency identities verified')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--target')
    parser.add_argument('--openui-receipt', type=Path)
    args = parser.parse_args()
    verify(target=args.target, openui_receipt=args.openui_receipt)
