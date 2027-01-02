"""Host checks for the two packages that the app downloads, and for everything that puts them together."""
import contextlib
import importlib.util
import io
import json
from pathlib import Path
import re
import subprocess
import tarfile
import tempfile
import time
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

    def test_the_same_input_gives_the_same_package(self):
        packages = []
        for _ in range(2):
            self.create([("opt/a", None), ("b", "opt/a")])
            packages.append(self.out.read_bytes())
            self.out.unlink()
            time.sleep(2.1)   # ZIP files have the time in steps of two seconds.
        self.assertEqual(*packages)

    def test_unsafe_or_ambiguous_entries(self):
        for files in [[("../bad",None)],[("/tmp/file",None)],[("a",None),("a",None)],
                      [("a","b"),("a/b",None)],[("usr/bin/test\tfile",None)]]:
            self.out.unlink(missing_ok=True)
            with self.assertRaises(ValueError):
                self.create(files)

    def test_the_app_pins_the_recorded_builds(self):
        app = (ROOT / "app/src/main/java/io/github/russianranger/exile4android/RuntimePack.java").read_text()
        for kind in ("server", "windows"):
            record = json.loads((ROOT / f"delivery/{kind}.json").read_text())
            pin = re.search(rf'new RuntimePack\("{kind}","([-\w]+)",\s*"([a-f0-9]{{64}})",(\d+)L,(\d+)L\)', app).groups()
            self.assertEqual(pin, (record["tag"], record["sha256"], str(record["bytes"]), str(record["expanded"])))
            self.assertIn(str(record["buildRun"]), record["tag"])
        server = json.loads((ROOT / "delivery/server.json").read_text())
        sources = json.loads((ROOT / "resources/sources.lock.json").read_text())["sources"]
        self.assertEqual(server["localexile"], sources["localexile"]["commit"])
        self.assertIn("commit=" + server["localexile"], (ROOT / "packaging/server/build.sh").read_text())

    def test_the_windows_folder_belongs_to_nobody(self):
        with zipfile.ZipFile(ROOT / "packaging/windows/template/windows.zip") as z:
            self.assertIsNone(z.testzip())
            places = [line.split("\t") for line in z.read("places.tsv").decode().splitlines()]
            everything = b"".join(z.read(name) for name in z.namelist())
        self.assertEqual(len(places), len({place[1] for place in places}))
        self.assertEqual({len(place) for place in places if place[0] == "l"}, {3})
        for path in (path for place in places for path in place[1:]):
            self.assertFalse(path.startswith("/") or ".." in path.split("/"), path)
        # No device, no machine that made it, and no program of any player.
        for trace in (b"/data/", b"/sdcard", b"/storage/", b"/home/runner", b"GrindingGear", b"Path of Exile", b"pathofexile"):
            self.assertNotIn(trace, everything)

    def test_shell_scripts_parse(self):
        for script in [*(ROOT / "packaging").rglob("*.sh"), *(ROOT / "tests").glob("*.sh"), *(ROOT / "tools").glob("*.sh"),
                       *(ROOT / "app/src/main/assets").glob("*.sh")]:
            subprocess.run(["bash","-n",script],check=True)
