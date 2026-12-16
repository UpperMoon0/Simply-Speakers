"""Run the Fabric zone comparison and Iris checks in a fresh CI workspace."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import urllib.request
import zipfile
from urllib.parse import unquote

import prepare_zone_baseline
import zone_runtime_report
import zone_runtime_test

BASELINE = 'fc75a98e5fa1c159d1f6a4bd8c4c28f1fddf5c4e'
ASSETS = {
    'YL57xq9U/versions/s5eFLITc/iris-1.7.6%2Bmc1.20.1.jar':
        'f1337b0441c31269bd3bfcb28647d521326a83e73128c1ac8d065615f8a5a4ca1e8c96a468b356584236ece5b164ec8d8a52b1878064f4e391ecf4f32885e301',
    'AANobbMI/versions/ryOMVRuG/sodium-fabric-0.5.12-beta.2%2Bmc1.20.1.jar':
        'e6906b77e709c17bfe445d065353010853cad58a65252f70f9e7e06113156f21c85e91a71e5ccebb4ea0f0168280737bb12ae407e115a9f1df3b5e8d21b87ec5',
    'HVnmMxH1/versions/Bqen1mJX/ComplementaryReimagined_r5.9.3.zip':
        '45304b1d7862afdb2177b7e6226fc9c6737911d17a4ad46cc9c519ca4deb935f05072cd337cd8b19a15bb8062b57b54eceec7bdee4cd572d94858e2946d37d85',
}
ORDER = ['shader', 'particles', 'particles', 'shader', 'compatibility-off', 'compatibility']


def fetch_assets(directory):
    directory.mkdir(parents=True, exist_ok=True)
    paths = []
    for key, digest in ASSETS.items():
        path = directory / unquote(key.split('/')[-1])
        with urllib.request.urlopen('https://cdn.modrinth.com/data/' + key, timeout=90) as response:
            payload = response.read(32 * 1024 * 1024)
        if hashlib.sha512(payload).hexdigest() != digest:
            raise RuntimeError('Unexpected graphics dependency ' + path.name)
        path.write_bytes(payload)
        paths.append(path)
    return paths


def iris_libraries(iris):
    # Loom development runs do not automatically expose these nested libraries.
    libraries = []
    with zipfile.ZipFile(iris) as archive:
        for name in ('antlr4-runtime-4.13.1.jar', 'glsl-transformer-2.0.1.jar', 'jcpp-1.4.14.jar'):
            target = iris.parent / name
            target.write_bytes(archive.read('META-INF/jars/' + name))
            libraries.append(target)
    return libraries


def main():
    if os.environ.get('CI_GRAPHICS_AGENT') != '1':
        raise RuntimeError('A qualified graphics worker is required')
    root = zone_runtime_test.ROOT
    output = root.parent / 'ci-evidence/speakers/zone-preview/runtime'
    output.mkdir(parents=True, exist_ok=False)
    iris, sodium, pack = fetch_assets(root / 'build/zone-dependencies')
    baseline = root.parent / 'particle-baseline'
    subprocess.run(['git', 'fetch', '--no-tags', '--depth=1', 'origin', BASELINE], cwd=root, check=True)
    prepare_zone_baseline.prepare(baseline, BASELINE, False)
    zone_runtime_test.run(baseline, Path(os.environ['JAVA_HOME']), ORDER, 300, output, [iris, sodium, *iris_libraries(iris)], pack)
    zone_runtime_report.report(output)
    (output / 'inputs.json').write_text(json.dumps(dict(baseline=BASELINE, assets=ASSETS,
        source=os.environ['SPEAKER_SOURCE']), indent=2) + '\n', encoding='utf-8')


if __name__ == '__main__':
    main()
