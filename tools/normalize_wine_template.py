"""Remove build-host identity and serial mappings from a disposable Wine template."""
import json
import re
import sys
import hashlib
import zipfile
from pathlib import Path

DUMMY = b'00000000-0000-0000-0000-000000000000'


def normalize(src, dst):
    with zipfile.ZipFile(src) as z, zipfile.ZipFile(dst, 'x') as out:
        def write(name, data):
            meta = zipfile.ZipInfo(name)
            out.writestr(meta, data, compress_type=zipfile.ZIP_DEFLATED, compresslevel=8)

        layout = json.loads(z.read('layout.json'))
        sysrec = next(t for t in layout['records'] if t[1]=='system.reg')
        system = z.read('extra/'+sysrec[3])
        host = re.search(br'(?m)^"ComputerName"="([A-Za-z0-9_.-]{2,64})"$', system)[1]
        guid = re.search(br'(?m)^"MachineGuid"="([a-fA-F0-9-]{36})"$', system)[1]
        layout['records'] = [t for t in layout['records'] if not t[1].startswith('dosdevices/com')]
        assert sorted((t[1], t[2]) for t in layout['records'] if t[0]=='link') == [
            ('dosdevices/c:', '../drive_c'), ('dosdevices/z:', '/')]
        added = set()
        for t in layout['records']:
            if t[0] != 'file' or t[2]:
                continue
            data = z.read('extra/'+t[3])
            assert hashlib.sha256(data).hexdigest() == t[3] and len(data) == t[5]
            if t[1] in ('system.reg', 'user.reg', 'userdef.reg'):
                data = re.sub(re.escape(host), b'E4A-LOCAL', data, flags=re.I)
                data = data.replace(guid, DUMMY)
                assert not re.search(br'/home/runner|/github/workspace|GITHUB_TOKEN|RUNNERVM',data,re.I)
            assert host.lower() not in data.lower() and guid not in data
            t[3] = hashlib.sha256(data).hexdigest()
            t[5] = len(data)
            if t[3] not in added:
                write('extra/'+t[3],data)
                added.add(t[3])
        layout['total'] = sum(t[5] for t in layout['records'] if t[0]=='file')
        write('layout.json',json.dumps(layout,separators=(',',':')).encode())
    print('Template SHA-256',hashlib.sha256(dst.read_bytes()).hexdigest())


if __name__ == '__main__':
    normalize(Path(sys.argv[1]), Path(sys.argv[2]))
