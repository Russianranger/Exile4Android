"""Paired synthetic WAL databases for the portable Java test."""
from pathlib import Path
import sqlite3
import sys
import uuid

base, step = Path(sys.argv[1]), int(sys.argv[2])
key = str(uuid.uuid4())
found = []
for kind in ('auth','characters'):
    path = base / (kind + '.db')
    if step >= 0:
        path.unlink(missing_ok=True)
        db = sqlite3.connect(path)
        db.execute('PRAGMA journal_mode=WAL')
        db.execute('CREATE TABLE e4demo(pair,role,step)')
        db.execute('INSERT INTO e4demo VALUES(?,?,?)', (key,kind,step))
        db.commit()
        assert db.execute('PRAGMA wal_checkpoint(TRUNCATE)').fetchone()[0] == 0
        db.close()
    db = sqlite3.connect(path.as_uri() + '?mode=ro', uri=True)
    assert db.execute('PRAGMA integrity_check').fetchone()[0] == 'ok'
    pair, role, index = db.execute('SELECT * FROM e4demo').fetchone()
    assert role == kind
    found.append((pair,index))
    db.close()
assert found[0] == found[1]
print(found[0][1])
