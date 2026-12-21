"""Offline Wine smoke test for the pinned Foundation runtime. No player data."""
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import uuid
import struct
import subprocess
import sys
import time
import zipfile

WINE = Path('/opt/wine')
WORK = Path('/session')
STATE = Path('/e4a-foundation')
PREFIX = STATE / 'active'
READY = PREFIX / '.e4a-verified'
TEMP = Path('/tmp')
PHASE = 'LAUNCH'
DRIVES = {'dosdevices/c:': '../drive_c', 'dosdevices/z:': '/'}
HIVES = ('system.reg', 'user.reg', 'userdef.reg')


class Failure(Exception):
    def __init__(self, reason, code=1):
        super().__init__(reason)
        self.reason = reason
        self.code = code


def emit(code):
    print('E4A:' + code, flush=True)


def stage(name):
    global PHASE
    PHASE = name
    emit(name)


def safe(parent, name):
    if not name or name.startswith('/') or '\\' in name or set(name.split('/')) & {'', '.', '..'}:
        raise Failure('TEMPLATE')
    return parent / name


def digest(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def healthy(prefix):
    for name in HIVES:
        path = prefix / name
        if path.is_symlink() or not path.is_file() or not 0 < path.stat().st_size <= 64 << 20:
            return False
        data = path.read_bytes()
        if not data.startswith(b'WINE REGISTRY Version 2\n') or b'#arch=win64' not in data[:1024].splitlines():
            return False
        if b'\0' in data or not data.endswith(b'\n'):
            return False
    kernel = prefix / 'drive_c/windows/system32/kernel32.dll'
    return (kernel.is_file() and kernel.stat().st_size > 0 and
            all((prefix / path).is_symlink() and os.readlink(prefix / path) == link
                for path, link in DRIVES.items()))


def clean_stage(path):
    if path.is_symlink():
        raise Failure('TEMPLATE')
    if path.is_dir():
        shutil.rmtree(path)


def populate(archive, base, source, runtime):
    layout = json.loads(archive.read('layout.json'))
    if layout['format'] != 1 or layout['runtime'] != runtime or len(layout['records']) > 30000:
        raise Failure('TEMPLATE')
    expected = layout['total']
    if not 0 < expected <= 4 << 30:
        raise Failure('TEMPLATE')
    if shutil.disk_usage(base).free < expected + (128 << 20):
        raise Failure('SPACE')
    count, last, links = 0, 0, []
    for entry in layout['records']:
        kind, name, *rest = entry
        dest = safe(base, name)
        if kind == 'dir':
            dest.mkdir(exist_ok=True, parents=True)
        elif kind == 'link':
            links.append((dest, name, rest[0]))
        elif kind == 'file':
            ref, sha, mode, size = rest
            if mode not in (0o600, 0o700) or size < 0 or count + size > expected or not re.fullmatch('[0-9a-f]{64}', sha):
                raise Failure('TEMPLATE')
            dest.parent.mkdir(exist_ok=True, parents=True)
            if ref:
                src = safe(source, ref)
                if not src.is_file() or src.stat().st_size != size or src.is_symlink():
                    raise Failure('SOURCE')
                shutil.copyfile(src, dest)
            else:
                item = archive.getinfo('extra/'+sha)
                if item.file_size != size:
                    raise Failure('TEMPLATE')
                with archive.open(item) as src, dest.open('xb') as dst:
                    shutil.copyfileobj(src, dst, 256 * 1024)
            if digest(dest) != sha:
                raise Failure('SOURCE' if ref else 'TEMPLATE')
            dest.chmod(mode)
            count += size
            pct = count * 10 // expected
            if pct > last:
                last = pct
                emit('COPY_' + str(10*pct))
        else:
            raise Failure('TEMPLATE')
    if count != expected:
        raise Failure('TEMPLATE')
    for dest, name, target in links:
        if DRIVES.get(name) != target:
            raise Failure('TEMPLATE')
        dest.symlink_to(target)


def prepare(template, runtime, template_hash):
    stage('PREFIX_CHECK')
    if digest(template) != template_hash:
        raise Failure('TEMPLATE')
    STATE.mkdir(exist_ok=True)
    staging = STATE / 'staging'
    if STATE.is_symlink() or PREFIX.is_symlink():
        raise Failure('TEMPLATE')
    clean_stage(staging)
    if (READY.is_file() and not READY.is_symlink() and READY.read_text() == template_hash and healthy(PREFIX)):
        emit('REUSE')
    else:
        stage('PREFIX_COPY')
        staging.mkdir()
        with zipfile.ZipFile(template) as z:
            populate(z, staging, WINE, runtime)
        if not healthy(staging):
            raise Failure('HIVES')
        system = staging / 'system.reg'
        placeholder = b'"MachineGuid"="00000000-0000-0000-0000-000000000000"'
        data = system.read_bytes()
        if data.count(placeholder) != 1:
            raise Failure('TEMPLATE')
        system.write_bytes(data.replace(placeholder, b'"MachineGuid"="' + str(uuid.uuid4()).encode() + b'"'))
        # These directories are reserved for the diagnostic and never hold player files.
        clean_stage(PREFIX)
        staging.rename(PREFIX)
    READY.unlink(missing_ok=True)
    # A ZIP install changes wine.inf's mtime. Stamp the checked template with
    # the device's copy so Wine does not repeat the same installation.
    info = WINE / 'share/wine/wine.inf'
    (PREFIX / '.update-timestamp').write_text(str(int(info.stat().st_mtime)) + '\n')
    stage('PREFIX_READY')


def run(args, limit, expected=(0,), cwd=None):
    try:
        rc = subprocess.run(args, stdin=subprocess.DEVNULL, timeout=limit, cwd=cwd).returncode
    except subprocess.TimeoutExpired:
        raise Failure('TIMEOUT', 124)
    if rc not in expected:
        raise Failure('EXIT', rc)


def screen_ready(proc):
    import socket
    deadline = time.monotonic() + 18
    while time.monotonic() < deadline:
        if proc.poll() is not None:
            raise Failure('X_SERVER', proc.returncode)
        try:
            with socket.socket(socket.AF_UNIX) as client:
                client.settimeout(1)
                client.connect('/tmp/.X11-unix/X9')
                client.sendall(struct.pack('<BB5H', ord('l'), 0, 11, 0, 0, 0, 0))
                if client.recv(1) == b'\x01':
                    return
        except OSError:
            pass
        time.sleep(.25)
    raise Failure('X_SERVER', 124)


def verify_frame():
    frame = WORK/'screen.bin'
    if not frame.is_file() or frame.stat().st_size != 230432:
        raise Failure('FRAME')
    data = frame.read_bytes()
    seq, count, pad = struct.unpack_from('<3I', data)
    line = data[32+320*4*60:32+320*4*61]
    if seq != 960 or count != 480 or len(set(line[i:i+4] for i in range(0,len(line),4))) < 2:
        raise Failure('FRAME')
    if (WORK/'click.raw').stat().st_size != 3840:
        raise Failure('AUDIO')
    if pad:
        emit('PAD')
    for path in (WORK/'probe_dxgi.log', WORK/'probe_d3d11.log'):
        if path.is_file():
            with path.open('rb') as f:
                if re.search(b'adreno|turnip|fd740|fd830', f.read(512*1024), re.I):
                    emit('ADRENO')
                    return
    raise Failure('GPU')


def probe(runtime, template_hash):
    stage('WINE_VERSION')
    wine = str(WINE/'bin/wine')
    server = str(WINE/'bin/wineserver')
    os.environ.update(WINEARCH='win64', WINEPREFIX=str(PREFIX), DISPLAY=':9',
                      WINEDEBUG='-all,err+all', WINEESYNC='0', WINEFSYNC='0',
                      WINEDLLOVERRIDES='winemenubuilder,mshtml,mscoree=;d3d11,dxgi=b',
                      FEX_DISABLETELEMETRY='1', XDG_RUNTIME_DIR='/tmp/xrun', DXVK_LOG_PATH='/session')
    (TEMP/'xrun').mkdir(mode=0o700,exist_ok=True)
    run([wine, '--version'], 12)
    prepare(WORK/'wine-template.zip', runtime, template_hash)
    stage('X_START')
    screen = subprocess.Popen(['Xtigervnc', ':9', '-geometry', '640x360', '-depth', '24',
                               '-rfbport', '-1', '-SecurityTypes', 'None', '-nolisten', 'tcp', '-ac'],
                              stdin=subprocess.DEVNULL)
    translated = False
    try:
        screen_ready(screen)
        stage('DISPLAY')
        stage('WINE_CMD')
        # Starting a normal Wine program initializes the services. A forced
        # wineboot -u repeats prefix installation even when the registry is valid.
        run([wine, 'cmd.exe', '/d', '/c', 'exit', '0'], 120)
        stage('CMD_OK')
        stage('X64_START')
        run([wine, 'probe.exe', 'check'], 75, (37,), cwd='/opt/e4')
        translated = True
        stage('X64')
        gpu = Path('/dev/kgsl-3d0')
        if not gpu.is_char_device():
            raise Failure('NO_KGSL', 11)
        os.environ.update(VK_ICD_FILENAMES='/opt/renderer/turnip_icd.json', MESA_VK_WSI_DEBUG='sw',
                          WINEDLLOVERRIDES='d3d11,dxgi=n;winemenubuilder,mshtml,mscoree=')
        stage('D3D11')
        run([wine, 'probe.exe', 'normal'], 120, cwd='/opt/e4')
        verify_frame()
    finally:
        try:
            run([server, '-k'], 10, (0,1))
            run([server, '-w'], 12)
            if translated and healthy(PREFIX):
                READY.write_text(template_hash)
                emit('PREFIX_SAVED')
        except (OSError, Failure):
            emit('CLEANUP_WARNING')
        if screen.poll() is None:
            screen.terminate()
            try:
                screen.wait(timeout=3)
            except subprocess.TimeoutExpired:
                screen.kill()
                screen.wait(timeout=3)
    emit('WINDOWS_OK')


if __name__ == '__main__':
    try:
        probe(sys.argv[1], sys.argv[2])
    except Failure as fault:
        emit('FAIL:%s:%s:%d' % (PHASE, fault.reason, fault.code))
        sys.exit(fault.code if 0 < fault.code < 256 else 1)
    except OSError as fault:
        emit('FAIL:%s:OS:%d' % (PHASE, fault.errno or 0))
        sys.exit(1)
    except (ValueError, KeyError, IndexError, TypeError, zipfile.BadZipFile):
        emit('FAIL:%s:TEMPLATE:1' % PHASE)
        sys.exit(1)
