"""Rehearse the ZIP installer and offline probe in a disposable ARM64 Linux root."""
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile

catalog = Path('app/src/main/java/io/github/russianranger/exile4android/RuntimePack.java').read_text()
kind = sys.argv[1]
assert kind in ('server','windows')
release, expected, size, expanded = re.search(
    rf'new RuntimePack\("{kind}","([-\w]+)",\s*"([a-f0-9]{{64}})",(\d+)L,(\d+)L\)',catalog).groups()
url = 'https://github.com/Russianranger/Exile4Android/releases/download/' + release + '/exile-' + kind + '-arm64.zip'
proot = str(Path(sys.argv[2]).resolve())
assert os.uname().machine == 'aarch64'
with tempfile.TemporaryDirectory(prefix='e4-') as folder:
    work=Path(folder)
    archive=work/'pack.zip'
    subprocess.run(['curl','--retry','3','-fLsS',url,'-o',str(archive)],check=True)
    with archive.open('rb') as src:
        assert archive.stat().st_size==int(size) and hashlib.file_digest(src,'sha256').hexdigest()==expected
    root=work/('no_backup/packs/'+kind+'/'+expected+'-00000000-0000-4000-8000-000000000000')
    root.mkdir(parents=True)
    with zipfile.ZipFile(archive) as package:
        lines=package.read('layout.tsv').decode().splitlines()
        assert lines[0]==f'E4A1\t{kind}\t{expanded}'
        nbytes=0
        for entry in package.infolist():
            if entry.filename=='layout.tsv':
                continue
            assert entry.filename.startswith('root/')
            path=root/entry.filename[5:]
            assert path.resolve().is_relative_to(root)
            path.parent.mkdir(parents=True,exist_ok=True)
            with package.open(entry) as src, path.open('xb') as dest:
                shutil.copyfileobj(src,dest)
            nbytes+=entry.file_size
        assert nbytes==int(expanded)
        for line in lines[1:]:
            op,relative,*args=line.split('\t')
            path=root/relative
            assert path.resolve().is_relative_to(root)
            if op=='x':
                path.chmod(0o700)
            elif op=='d':
                path.mkdir(exist_ok=True,parents=True)
            else:
                assert op=='l' and (path.parent/args[0]).resolve().is_relative_to(root)
                path.parent.mkdir(exist_ok=True,parents=True)
                path.symlink_to(args[0])
    for name in ['dev','proc','sys','tmp','run','root','session','prefix','etc']:
        (root/name).mkdir(exist_ok=True)
    (root/'etc/hosts').write_text('127.0.0.1 localhost\n::1 localhost\n')
    (work/'session').mkdir()
    (work/'t').mkdir()
    command=[proot,'--kill-on-exit','-0','-r',str(root),'-b','/dev','-b','/proc','-b','/sys',
        '-b',str(work/'session')+':/session','-b',str(work/'t')+':/tmp','-w','/session',
        '/usr/bin/env','-i','USER=root','HOME=/root','PATH=/usr/local/bin:/usr/local/sbin:/usr/bin:/bin:/sbin',
        'LANG=C.UTF-8','TMPDIR=/tmp','/bin/bash','/opt/probe.sh','device']
    if kind=='windows':
        # There is no Adreno on a hosted runner. Stop after a real translated process.
        command.insert(1,'--sysvipc')
    if kind=='windows' and sys.argv[3:]!=['--template']:
        # Use the same guest script, args and immutable template as the upgraded APK.
        assets=Path('app/src/main/assets')
        for filename in ('windows_probe.py','wine-template.zip'):
            shutil.copyfile(assets/filename,work/'session'/filename)
        seed=hashlib.sha256((assets/'wine-template.zip').read_bytes()).hexdigest()
        command[-3:]=['/usr/bin/python3','-I','-B','-u','/session/windows_probe.py',expected,seed]
        command.insert(1,'--link2symlink')
        # An interrupted 0.1.1 prefix must be ignored and preserved.
        (root/'prefix'/'system.reg').write_bytes(b'legacy-probe')
        for attempt,marker in enumerate(['PREFIX_COPY','REUSE']):
            start=time.monotonic()
            result=subprocess.run(command,env=dict(os.environ,PROOT_TMP_DIR=str(work/'t'),PROOT_NO_SECCOMP='1'),
                                  timeout=460,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True)
            print('Attempt',attempt+1,'elapsed',round(time.monotonic()-start,2),'exit',result.returncode)
            print(result.stdout[-5500:],flush=True)
            assert (root/'prefix'/'system.reg').read_bytes()==b'legacy-probe'
            assert result.returncode==11 and 'E4A:FAIL:X64:NO_KGSL:11' in result.stdout
            for required in [marker, 'DISPLAY','CMD_OK','X64','PREFIX_SAVED']:
                assert ('E4A:'+required) in result.stdout.splitlines(),required
            shutil.rmtree(work/'t')
            (work/'t').mkdir()
        print('Fresh and reused Wine prefixes passed the x64 probe with no forced update')
        sys.exit(0)
    result=subprocess.run(command,env=dict(os.environ,PROOT_TMP_DIR=str(work/'t'),PROOT_NO_SECCOMP='1'),
                          timeout=480,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True)
    print(result.stdout[-3500:])
    if kind=='windows':
        assert result.returncode==11 and 'E4A:X64' in result.stdout and 'E4A:NO_KGSL' in result.stdout
    else:
        assert result.returncode==0 and 'E4A:SERVER_OK' in result.stdout
    print(f'Installed {kind} root, verified architecture and completed the supported offline tests')
    if kind=='windows' and sys.argv[3:]==['--template']:
        subprocess.run([sys.executable,'-B','tools/make_wine_seed.py',str(root),expected,'wine-template.zip'],check=True)
