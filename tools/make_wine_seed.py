"""Build a compact Wine template from a fresh, disposable, offline ARM64 test root."""
from pathlib import Path
import collections
import hashlib
import json
import os
import sys
import zipfile


def digest(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()


def make(root, runtime, target):
    prefix = root / 'prefix'
    candidates = collections.defaultdict(list)
    for path in sorted((root/'opt/wine').rglob('*')):
        if not path.is_symlink() and path.is_file():
            candidates[path.stat().st_size].append(path)
    for hive in ('system.reg', 'user.reg', 'userdef.reg'):
        data = (prefix/hive).read_bytes()
        assert data.startswith(b'WINE REGISTRY Version 2\n') and b'#arch=win64' in data[:1024]
        assert b'/home/runner' not in data and b'github_token' not in data.lower()
    assert (prefix/'drive_c/windows/system32/kernel32.dll').is_file()
    assert (prefix/'dosdevices/c:').is_symlink()
    records = []
    hashes = {}
    extra = []
    included = set()
    total = 0
    with zipfile.ZipFile(target, 'x', compression=zipfile.ZIP_DEFLATED, compresslevel=8) as out:
        for p in sorted(prefix.rglob('*')):
            name = str(p.relative_to(prefix))
            if name == '.update-timestamp':
                continue  # Stamp with the actual installed wine.inf mtime when restoring.
            if p.is_symlink():
                link = os.readlink(p)
                print('Guest link', name, '->', link)
                assert str(root) not in link and '/home/runner' not in link
                records.append(['link', name, link])
            elif p.is_dir():
                records.append(['dir', name])
            else:
                assert p.is_file(), name
                size = p.stat().st_size
                total += size
                sha = digest(p)
                mode = 0o700 if p.stat().st_mode & 0o111 else 0o600
                source = None
                for other in candidates[size]:
                    if other not in hashes:
                        hashes[other] = digest(other)
                    if hashes[other] == sha:
                        source = str(other.relative_to(root/'opt/wine'))
                        break
                if not source and sha not in included:
                    out.write(p, 'extra/'+sha)
                    included.add(sha)
                    extra.append((size, name))
                records.append(['file', name, source, sha, mode, size])
        layout = dict(format=1, runtime=runtime, total=total, records=records)
        out.writestr('layout.json', json.dumps(layout, separators=(',', ':')))
    print('Wine template',len(records),'entries,',total,'expanded bytes,',len(extra),'unique extras')
    print('Largest extras', sorted(extra, reverse=True)[:12])
    print('wine.inf', list((root/'opt/wine').rglob('wine.inf')))
    print(target.name,target.stat().st_size,digest(target))


if __name__ == '__main__':
    make(Path(sys.argv[1]), sys.argv[2], Path(sys.argv[3]))
