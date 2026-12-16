"""Prepare an isolated original-particle worktree with identical opt-in test hooks.

Never replaces DirectionalPreview or its geometry. Requires the pinned Fabric
PacketWeave jar from the staged public Maven repository.
"""
import argparse,json,re,shutil,subprocess
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]

def git(root,*args):return subprocess.check_output(['git',*args],cwd=root,text=True).strip()

def prepare(output: Path,ref: str,refresh: bool):
    output=output.resolve()
    if output==ROOT.resolve():raise ValueError('Baseline must be a separate worktree')
    from packetweave_binary import packetweave_binary
    packetweave_binary('fabric-1.20.1')
    commit=git(ROOT,'rev-parse','--verify',ref+'^{commit}')
    if output.exists():
        if not refresh:raise RuntimeError('Existing output requires explicit --refresh-fixture')
        if git(output,'rev-parse','HEAD')!=commit:raise RuntimeError('Existing baseline is at a different commit')
    else:
        subprocess.run(['git','init',str(output)],check=True)
        subprocess.run(['git','fetch','--depth=1','--no-tags',str(ROOT),commit],cwd=output,check=True)
        subprocess.run(['git','checkout','--detach',commit],cwd=output,check=True)
    # Both sides must resolve the same staged libraries on clean CI workers.
    props=output/'gradle.properties'
    text=props.read_text(encoding='utf-8')
    for key in ('openui_version','packetweave_version'):
        pattern=rf'^{key}\s*=.*$'
        pin=re.search(pattern,(ROOT/'gradle.properties').read_text(encoding='utf-8'),re.M).group()
        text,n=re.subn(pattern,pin,text,flags=re.M)
        if n!=1:raise RuntimeError('Missing baseline property '+key)
    props.write_text(text,encoding='utf-8')
    fixture=Path('shared/zone-verification/src/main/java')
    names=['com/nstut/simplyspeakers/client/ZonePreviewRuntimeProbe.java',
           'com/nstut/simplyspeakers/client/ZonePreviewScenario.java',
           'com/nstut/mixin/ZonePreviewFrameProbeMixin.java','com/nstut/mixin/ZonePreviewOffscreenMixin.java',
           'com/nstut/mixin/ZonePreviewParticleTimingMixin.java','com/nstut/mixin/ZonePreviewMixinPlugin.java']
    for name in names:
        source=ROOT/fixture/name
        old=output/'common-1.20.1/src/main/java'/name
        # Earlier local fixture revisions lived in the maintained source root.
        if old.exists():
            if not old.resolve().is_relative_to(output):raise RuntimeError('Fixture path escapes baseline')
            if old.read_text(encoding='utf-8')!=source.read_text(encoding='utf-8'):raise RuntimeError('Old fixture has separate edits: '+str(old))
            old.unlink()
        target=output/fixture/name;target.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(source,target)
    path=output/'common-1.20.1/build.gradle'
    text=path.read_text(encoding='utf-8');line="sourceSets.main.java.srcDir('../shared/zone-verification/src/main/java')"
    if line not in text:path.write_text(text+'\n'+line+'\n',encoding='utf-8')
    path=output/'common-1.20.1/src/main/java/com/nstut/simplyspeakers/client/ClientEvents.java'
    text=path.read_text(encoding='utf-8');anchor='        SpeakerUiPreviewProbe.tick(client);'
    if anchor not in text:raise RuntimeError('Baseline tick anchor changed')
    if 'ZonePreviewRuntimeProbe.tick' not in text:path.write_text(text.replace(anchor,anchor+'\n        ZonePreviewRuntimeProbe.tick(client);'),encoding='utf-8')
    path=output/'common-1.20.1/src/main/resources/simplyspeakers.mixins.json';data=json.loads(path.read_text())
    for name in ['ZonePreviewFrameProbeMixin','ZonePreviewOffscreenMixin','ZonePreviewParticleTimingMixin']:
        if name not in data['client']:data['client'].append(name)
    data['plugin']='com.nstut.mixin.ZonePreviewMixinPlugin'
    path.write_text(json.dumps(data,indent=2)+'\n',encoding='utf-8')
    shutil.copy2(ROOT/'fabric-1.20.1/build.gradle',output/'fabric-1.20.1/build.gradle')
    for name in ['gradle/packetweave.gradle','gradle/packetweave.lock.json']:
        (output/name).parent.mkdir(parents=True,exist_ok=True)
        shutil.copy2(ROOT/name,output/name)
    # Historical fixture projects depend on :packetweave-api. Expose the
    # reviewed binary through that empty Java library without compiling sources.
    path=output/'packetweave-api/build.gradle'
    if path.is_file():
        path.write_text("plugins { id 'java-library' }\napply from: file('../gradle/packetweave.gradle')\n"
                        "java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }\ndependencies { api files(packetweaveNative('core')) }\n", encoding='utf8')
    for name in ['common-1.20.1/src/main/java/com/nstut/simplyspeakers/client/DirectionalPreview.java',
                 'common/src/main/java/com/nstut/simplyspeakers/audio/DirectionalPreviewGeometry.java']:
        expected=subprocess.check_output(['git','show',commit+':'+name],cwd=ROOT).replace(b'\r\n',b'\n')
        if (output/name).read_bytes().replace(b'\r\n',b'\n')!=expected:raise RuntimeError('Baseline preview differs: '+name)
    print('Baseline ready: '+commit+'; preview and geometry are unchanged')

if __name__=='__main__':
    parser=argparse.ArgumentParser();parser.add_argument('--output',type=Path,required=True)
    parser.add_argument('--ref',default='fc75a98e5fa1c159d1f6a4bd8c4c28f1fddf5c4e');parser.add_argument('--refresh-fixture',action='store_true')
    args=parser.parse_args();prepare(args.output,args.ref,args.refresh_fixture)
