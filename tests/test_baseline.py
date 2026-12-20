"""Offline acceptance checks using synthetic data only."""
import json
import sqlite3
import subprocess
import sys
import tempfile
import unittest
from contextlib import closing
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))
from check_baseline import check_file, check_runtime, identity
from sign_release import check_package, check_signer

BACKUP = ROOT / "resources/waypoint/scripts/SaveBackup.py"
LOCK = json.loads((ROOT / "resources/sources.lock.json").read_text())


class PairedBackup(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.base = Path(temp.name)
        self.inputs = [self.base / name for name in ("characters.db", "auth.db")]
        output = self.base / "snapshot"
        output.mkdir()
        self.outputs = [output / path.name for path in self.inputs]
        self.db = []
        for index, path in enumerate(self.inputs):
            db = sqlite3.connect(path)
            self.addCleanup(db.close)
            self.db.append(db)
            db.execute("PRAGMA journal_mode=WAL")
            db.execute("PRAGMA wal_autocheckpoint=0")
            db.execute("CREATE TABLE checkpoint (owner INTEGER, kind TEXT)")
            db.execute("PRAGMA wal_checkpoint(TRUNCATE)")
            db.execute("INSERT INTO checkpoint VALUES (42, ?)", ("stash" if index == 0 else "account",))
            db.commit()
            self.assertGreater(Path(str(path) + "-wal").stat().st_size, 0)

    def snapshot(self):
        paths = [str(path) for pair in zip(self.inputs, self.outputs) for path in pair]
        return subprocess.run([sys.executable, "-I", "-B", BACKUP, *paths], capture_output=True, timeout=15)

    def test_committed_wal_and_uncommitted_edits(self):
        self.db[0].execute("INSERT INTO checkpoint VALUES (42, 'pending')")
        result = self.snapshot()
        self.assertEqual(result.returncode, 0, result.stderr)
        for i, path in enumerate(self.outputs):
            with closing(sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)) as db:
                self.assertEqual(db.execute("PRAGMA integrity_check").fetchone(), ("ok",))
                self.assertEqual(db.execute("SELECT * FROM checkpoint").fetchall(),
                                 [(42, "account" if i else "stash")])
            self.assertFalse(Path(str(path) + "-wal").exists())

    def test_existing_backup_is_preserved(self):
        self.outputs[1].write_bytes(b"known-good")
        self.assertNotEqual(self.snapshot().returncode, 0)
        self.assertFalse(self.outputs[0].exists())
        self.assertEqual(self.outputs[1].read_bytes(), b"known-good")

    def test_missing_database_fails(self):
        self.inputs[1] = self.base / "does-not-exist.db"
        self.assertNotEqual(self.snapshot().returncode, 0)
        self.assertFalse(self.inputs[1].exists())
        self.assertFalse(any(p.exists() for p in self.outputs))


class BaselineGuards(unittest.TestCase):
    def test_changed_file_fails(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "SaveBackup.py"
            path.write_bytes(BACKUP.read_bytes() + b"\n")
            with self.assertRaisesRegex(ValueError, "blob mismatch"):
                check_file(path, LOCK["sources"]["waypoint"]["files"]["scripts/SaveBackup.py"])

    def test_incomplete_runtime_fails(self):
        with tempfile.TemporaryDirectory() as folder, self.assertRaisesRegex(ValueError, "runtime asset"):
            check_runtime(LOCK["wineFex"], Path(folder))

    def test_package_and_debug_guards(self):
        package = identity()["applicationId"]
        text = f"package: name='{package}' versionCode='12' versionName='0.1.0'"
        self.assertEqual(check_package(text, package), 12)
        for bad in (text + "\napplication-debuggable", text.replace(package, "another.app"),
                    text.replace("'12'", "'0'"), ""):
            with self.assertRaises(ValueError):
                check_package(bad, package)

    def test_only_the_pinned_signer_is_accepted(self):
        pin = identity()["certificateSha256"]
        valid = "Signer #1 certificate SHA-256 digest: " + pin
        check_signer(valid, pin)
        for bad in ("", valid.replace(pin, "0" * 64), valid + "\n" + valid.replace("#1", "#2")):
            with self.assertRaises(ValueError):
                check_signer(bad, pin)


if __name__ == "__main__":
    unittest.main()
