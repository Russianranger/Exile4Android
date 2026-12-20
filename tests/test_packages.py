"""Host checks for versioned root archives and the two native test entry points."""
import contextlib
import importlib.util
import io
from pathlib import Path
import subprocess
import tarfile
import tempfile
import unittest
import zipfile

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("pack_root", ROOT / "packaging/pack_root.py")
packer = importlib.util.module_from_spec(spec)
spec.loader.exec_module(packer)

class Packages(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tar = Path(tmp.name) / "root.tar"
        self.out = Path(tmp.name) / "root.zip"

    def create(self, files):
        with tarfile.open(self.tar, 'w') as t:
            for name, target in files:
                entry = tarfile.TarInfo(name)
                entry.mode = 0o755
                if target is None:
                    entry.size = 4
                    t.addfile(entry, io.BytesIO(b'test'))
                else:
                    entry.type = tarfile.SYMTYPE
                    entry.linkname = target
                    t.addfile(entry)
        with contextlib.redirect_stdout(io.StringIO()):
            packer.pack(self.tar, self.out, "server")

    def test_executable_locations_and_link_targets(self):
        self.create([("usr/bin/tool",None),("bin","/usr/bin"),("usr/local/bin/node","/usr/bin/tool"),
                     ("tmp/session",None),("dev/null",None),("etc/hosts",None)])
        with zipfile.ZipFile(self.out) as z:
            self.assertEqual(z.namelist(), ["root/usr/bin/tool","layout.tsv"])
            data = z.read("layout.tsv").decode().splitlines()
            self.assertEqual(data[0], "E4A1\tserver\t4")
            self.assertIn("x\tusr/bin/tool",data)
            self.assertIn("l\tbin\tusr/bin",data)
            self.assertIn("l\tusr/local/bin/node\t../../bin/tool",data)

    def test_unsafe_or_ambiguous_entries(self):
        for files in [[("../bad",None)],[("/tmp/file",None)],[("a",None),("a",None)],
                      [("a","b"),("a/b",None)],[("usr/bin/test\tfile",None)]]:
            self.out.unlink(missing_ok=True)
            with self.assertRaises(ValueError):
                self.create(files)

    def test_shell_scripts_parse(self):
        for script in list((ROOT / "packaging").rglob("*.sh"))+[ROOT / "tools/build_native.sh"]:
            subprocess.run(["bash","-n",script],check=True)
