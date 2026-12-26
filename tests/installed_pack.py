"""Unpack a pinned runtime on ARM64 Linux like the installer does, then run the app's own test code against it."""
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
game = kind=='game'  # the server runtime again, with the player's whole path through setup and play
if game:
    kind = 'server'
assert kind in ('server','windows')
release, expected, size, expanded = re.search(
    rf'new RuntimePack\("{kind}","([-\w]+)",\s*"([a-f0-9]{{64}})",(\d+)L,(\d+)L\)',catalog).groups()
url = 'https://github.com/Russianranger/Exile4Android/releases/download/' + release + '/exile-' + kind + '-arm64.zip'
proot = str(Path(sys.argv[2]).resolve())
assert os.uname().machine == 'aarch64'
with tempfile.TemporaryDirectory(prefix='e4-') as folder:
    work=Path(folder)
    # E4_PACK names a build that is not released yet. Its checksum still has to match the app's pin.
    archive=Path(os.environ.get('E4_PACK') or work/'pack.zip')
    if not os.environ.get('E4_PACK'):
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
    if sys.argv[3:]==['--template']:
        # Builds the Wine environment that the app ships, with the package's own full setup. Needs no Adreno.
        (work/'session').mkdir()
        (work/'t').mkdir()
        command=[proot,'--sysvipc','--kill-on-exit','-0','-r',str(root),'-b','/dev','-b','/proc','-b','/sys',
            '-b',str(work/'session')+':/session','-b',str(work/'t')+':/tmp','-w','/session',
            '/usr/bin/env','-i','USER=root','HOME=/root','PATH=/usr/local/bin:/usr/bin:/bin:/sbin',
            'LANG=C.UTF-8','TMPDIR=/tmp','/bin/bash','/opt/probe.sh','device']
        result=subprocess.run(command,env=dict(os.environ,PROOT_TMP_DIR=str(work/'t'),PROOT_NO_SECCOMP='1'),
                              timeout=480,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True)
        print(result.stdout[-3500:])
        assert result.returncode==11 and 'E4A:X64' in result.stdout and 'E4A:NO_KGSL' in result.stdout
        subprocess.run([sys.executable,'-B','tools/make_wine_seed.py',str(root),expected,'wine-template.zip'],check=True)
        sys.exit(0)

    classes=work/'classes'
    classes.mkdir()
    subprocess.run(['bash','tests/compile.sh',str(classes)],check=True)
    java=['java','-Dstdout.encoding=UTF-8','-cp',str(classes)]
    package='io.github.russianranger.exile4android.'
    subprocess.run(java+[package+'GuestTest'],env=dict(os.environ,E4A_PROOT=proot),check=True)

    if game:
        mask,=set(re.findall('[0-9A-F]{128}',''.join(f.read_text() for f in (root/'opt/exile/sql/updates/client').glob('*client_constants.sql'))))
        for layout in ('standalone','steam'):
            made=subprocess.run([sys.executable,'-I','tests/make_client.py',str(work/layout),layout,'--mask',mask,'--files','60000'],
                                check=True,stdout=subprocess.PIPE,text=True).stdout.split()
        subprocess.run(['bash','tests/build-test-server.sh',str(root),made[1],made[3]],check=True)
        for layout,mode in (('standalone','fast'),('steam','compatibility')):
            print(f'--- {layout}, {mode}',flush=True)
            command=java+[package+'GameRehearsal',proot,str(root),str(work/'run'),str(work/layout),mode]
            try:
                ended=subprocess.run(command,timeout=600).returncode
            except subprocess.TimeoutExpired:
                ended='timeout'
                subprocess.run(['ps','-eo','pid,ppid,stat,wchan:20,etimes,args'])
            if ended!=0:
                for log in sorted((work/'run').glob('logs/*/*.log'))[-12:]+sorted((work/'run/session').glob('*.log'))+sorted((work/'run/profile/logs').glob('*.log')):
                    print('==',log.name,'\n'+log.read_text(errors='replace')[-2500:])
                raise SystemExit(f'The player\'s path failed: {ended}')
        # The same folder at the size of the real one, for the time and the memory. Its archive is almost all holes.
        print('--- as large as the real game',flush=True)
        subprocess.run(['g++','-O2','-o',str(work/'archive'),'tests/make_full_client.cpp'],check=True)
        subprocess.run([sys.executable,'-I','tests/make_client.py',str(work/'full'),'standalone','--mask',mask,'--archive',str(work/'archive')],check=True)
        checksum=lambda: subprocess.run([sys.executable,'-I','tests/archive_sum.py',str(work/'full/Content.ggpk')],check=True,stdout=subprocess.PIPE).stdout
        before=checksum()
        shutil.rmtree(work/'run')
        subprocess.run(java+[package+'FullSizeRehearsal',proot,str(root),str(work/'run'),str(work/'full'),'fast','0'],check=True,timeout=900)
        assert checksum()==before
        print('LocalExile\'s real setup worked in the game folder itself, and the servers played, saved and came back')
        sys.exit(0)

    def rehearse(mode,result,cancel=0):
        start=time.monotonic()
        print(f'--- {kind}, {mode}, cancel after {cancel}',flush=True)
        done=subprocess.run(java+[package+'RuntimeRehearsal',kind,proot,str(root),str(work/'run'),mode,expected,str(cancel)],
                            timeout=1800,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True)
        print(done.stdout,'Seconds:',round(time.monotonic()-start,1),flush=True)
        if done.returncode or 'Result: '+result not in done.stdout.splitlines():
            for log in sorted((work/'run/logs').glob('*/*.log'))[-9:]:
                print('==',log.name,'\n'+log.read_text(errors='replace')[-3000:])
            raise SystemExit(f'Expected {result}')
        assert 'Programs left running: 0' in done.stdout
        return done.stdout

    if kind=='server':
        fast=rehearse('fast','passed')
        assert 'Summary: Fast mode' in fast and 'Repeat start' in fast
        # The 13th note is the first server that is up, while the others still build the game database.
        rehearse('fast','cancelled',13)
        rehearse('compatibility','passed')
        print('The app started, measured, saved and stopped the real servers in both PRoot modes')
    else:
        # There is no Adreno on a hosted runner. Stop after a real translated process.
        outcome='Wine and x64 passed. Adreno device unavailable.'
        # An interrupted 0.1.1 prefix must be ignored and preserved.
        (root/'prefix'/'system.reg').write_bytes(b'legacy-probe')
        assert 'PREFIX_COPY' in rehearse('fast',outcome)
        assert 'Reusing verified Wine environment' in rehearse('fast',outcome)
        assert 'Reusing verified Wine environment' in rehearse('compatibility',outcome)
        assert (root/'prefix'/'system.reg').read_bytes()==b'legacy-probe'
        rehearse('fast','cancelled',6)
        print('Fresh and reused Wine environments passed the x64 test in both PRoot modes')
