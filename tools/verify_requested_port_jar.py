#!/usr/bin/env python3
"""Check production artifact contents, bytecode floor and external API isolation."""
import json,struct,sys,zipfile,re
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
def verify_1122_dependencies(archive, properties):
    expected='required-after:openui_mc@['+properties['openui_version']+',);required-after:packetweave@['+properties['packetweave_version']+',)'
    # Inspect the actual compiled @Mod annotation using the class file's UTF-8
    # constants; this also catches unresolved generation tokens in production.
    import subprocess
    import tempfile
    name='com/nstut/simplyspeakers/forge/SimplySpeakersForge.class'
    with tempfile.TemporaryDirectory() as tmp:
        path=Path(tmp)/'SimplySpeakersForge.class'
        path.write_bytes(archive.read(name))
        output=subprocess.check_output(['javap','-v',str(path)],text=True)
    annotation=output.split('RuntimeVisibleAnnotations:',1)[-1]
    if not re.search(r'(?m)^\s*dependencies="'+re.escape(expected)+r'"\s*
    pins=json.loads((ROOT/'docs/requested-port-dependencies.json').read_text())
    if target not in pins['targets']:raise ValueError(target)
    version=re.search(r'^mod_version\s*=\s*(\S+)',(ROOT/'gradle.properties').read_text(),re.M)[1]
    path=ROOT/target/'build/libs'/f'simplyspeakers-{target}-{version}.jar'
    with zipfile.ZipFile(path) as archive:
        names=set(archive.namelist())
        for name in ['com/nstut/simplyspeakers/SpeakerState.class','com/nstut/simplyspeakers/client/ClientAudioPlayer.class','com/nstut/simplyspeakers/network/SpeakerPacketSecurity.class','com/nstut/simplyspeakers/audio/AudioFileManager.class','com/nstut/simplyspeakers/client/screens/SpeakerScreen.class']:
            if name not in names:raise ValueError(f'Missing runtime class {name}')
        if any(name.startswith(('com/nstut/packetweave/','com/nstut/openui/')) for name in names):raise ValueError('Dependency API accidentally embedded')
        maximum=69 if target.endswith('26.2') else 52
        for name in names:
            if name.endswith('.class') and not name.startswith('META-INF/'):
                major=struct.unpack('>H',archive.read(name)[6:8])[0]
                if major>maximum:raise ValueError(f'{name} requires class version {major}, expected <= {maximum}')
        if target=='forge-1.12.2':
            from forge_1122_sources import dependency_properties
            verify_1122_dependencies(archive, dependency_properties())
        if target=='forge-1.16.5' and 'simplyspeakers.refmap.json' not in names:raise ValueError('Missing production audio lifecycle mixin refmap')
        if target in ('forge-1.12.2','forge-1.16.5'):
            expected=3 if target.endswith('1.12.2') else 6
            if 'pack.mcmeta' not in names or json.loads(archive.read('pack.mcmeta'))['pack']['pack_format']!=expected:
                raise ValueError('Missing or incompatible native Forge resource-pack metadata')
    print(f'Validated production port: {path.name}')
if __name__=='__main__':verify(sys.argv[1])
,annotation):
        raise ValueError('Incorrect Forge 1.12.2 @Mod dependency ranges')
    metadata=json.loads(archive.read('mcmod.info'))
    entry=next(item for item in metadata if item['modid']=='simplyspeakers')
    if entry.get('useDependencyInformation',False) or entry.get('dependencies')!=[
        'openui_mc@['+properties['openui_version']+',)',
        'packetweave@['+properties['packetweave_version']+',)']:
        raise ValueError('Forge 1.12.2 metadata disagrees with annotation dependency floors')

def verify(target):
    pins=json.loads((ROOT/'docs/requested-port-dependencies.json').read_text())
    if target not in pins['targets']:raise ValueError(target)
    version=re.search(r'^mod_version\s*=\s*(\S+)',(ROOT/'gradle.properties').read_text(),re.M)[1]
    path=ROOT/target/'build/libs'/f'simplyspeakers-{target}-{version}.jar'
    with zipfile.ZipFile(path) as archive:
        names=set(archive.namelist())
        for name in ['com/nstut/simplyspeakers/SpeakerState.class','com/nstut/simplyspeakers/client/ClientAudioPlayer.class','com/nstut/simplyspeakers/network/SpeakerPacketSecurity.class','com/nstut/simplyspeakers/audio/AudioFileManager.class','com/nstut/simplyspeakers/client/screens/SpeakerScreen.class']:
            if name not in names:raise ValueError(f'Missing runtime class {name}')
        if any(name.startswith(('com/nstut/packetweave/','com/nstut/openui/')) for name in names):raise ValueError('Dependency API accidentally embedded')
        maximum=69 if target.endswith('26.2') else 52
        for name in names:
            if name.endswith('.class') and not name.startswith('META-INF/'):
                major=struct.unpack('>H',archive.read(name)[6:8])[0]
                if major>maximum:raise ValueError(f'{name} requires class version {major}, expected <= {maximum}')
        if target=='forge-1.16.5' and 'simplyspeakers.refmap.json' not in names:raise ValueError('Missing production audio lifecycle mixin refmap')
        if target in ('forge-1.12.2','forge-1.16.5'):
            expected=3 if target.endswith('1.12.2') else 6
            if 'pack.mcmeta' not in names or json.loads(archive.read('pack.mcmeta'))['pack']['pack_format']!=expected:
                raise ValueError('Missing or incompatible native Forge resource-pack metadata')
    print(f'Validated production port: {path.name}')
if __name__=='__main__':verify(sys.argv[1])
