"""Offline checks for the guest startup script and its actual APK assets."""
import contextlib
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import struct
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import zipfile

MAIN = Path(__file__).resolve().parents[1]/'app/src/main'
JAVA = MAIN/'java/io/github/russianranger/exile4android'
TEMPLATE = MAIN/'assets/wine-template.zip'
spec = importlib.util.spec_from_file_location('windows_probe', MAIN/'assets/windows_probe.py')
win = importlib.util.module_from_spec(spec)
spec.loader.exec_module(win)


class WineTests(unittest.TestCase):
    def setUp(self):
        stack = contextlib.ExitStack()
        self.addCleanup(stack.close)
        tmp = Path(stack.enter_context(tempfile.TemporaryDirectory()))
        self.work = tmp/'work'
        self.work.mkdir()
        state, wine = tmp/'test', tmp/'wine'
        active = state/'active'
        stack.enter_context(patch.multiple(win, WORK=self.work, STATE=state, PREFIX=active,
                                           WINE=wine, READY=active/'.e4a-verified', PHASE='LAUNCH'))
        self.messages = stack.enter_context(contextlib.redirect_stdout(io.StringIO()))
        self.kernel = wine/'bin/kernel.dll'
        self.kernel.parent.mkdir(parents=True)
        self.kernel.write_bytes(b'component')
        self.info = wine/'share/wine/wine.inf'
        self.info.parent.mkdir(parents=True)
        self.info.write_bytes(b'info')
        self.z = tmp/'template.zip'
        records = [['dir','dosdevices'], ['file','drive_c/windows/system32/kernel32.dll',
                   'bin/kernel.dll',win.digest(self.kernel),384,self.kernel.stat().st_size]]
        records.extend(['link',k,v] for k,v in win.DRIVES.items())
        hive = b'WINE REGISTRY Version 2\n#arch=win64\n'
        with zipfile.ZipFile(self.z,'x') as z:
            for name in win.HIVES:
                data = hive + name.encode() + b'\n'
                if name == 'system.reg':
                    data += b'"MachineGuid"="00000000-0000-0000-0000-000000000000"\n'
                sha = hashlib.sha256(data).hexdigest()
                records.append(['file',name,None,sha,384,len(data)])
                z.writestr('extra/'+sha,data)
            size = sum(row[5] for row in records if row[0]=='file')
            z.writestr('layout.json',json.dumps(dict(format=1,runtime='fixture',total=size,records=records)))
        self.hash = win.digest(self.z)

    def test_published_asset_and_embedded_files(self):
        self.assertIn(win.digest(TEMPLATE), (JAVA/'WineProgress.java').read_text())
        with zipfile.ZipFile(TEMPLATE) as z:
            layout = json.loads(z.read('layout.json'))
            self.assertIn(layout['runtime'],(JAVA/'RuntimePack.java').read_text())
            records = layout['records']
            self.assertEqual(len(records),len({r[1] for r in records}))
            self.assertEqual(layout['total'],sum(r[5] for r in records if r[0]=='file'))
            self.assertEqual(win.DRIVES, {r[1]:r[2] for r in records if r[0]=='link'})
            expected = {'layout.json'}
            for row in records:
                win.safe(self.work,row[1])
                if row[0] != 'file':
                    continue
                if row[2]:
                    win.safe(win.WINE,row[2])
                    continue
                name = 'extra/'+row[3]
                data = z.read(name)
                self.assertEqual(hashlib.sha256(data).hexdigest(),row[3])
                self.assertEqual(len(data),row[5])
                expected.add(name)
                if row[1] in win.HIVES:
                    self.assertNotIn(b'/home/runner',data)
                    if row[1]=='system.reg':
                        self.assertEqual(data.count(b'"MachineGuid"="00000000-0000-0000-0000-000000000000"'),1)
            self.assertEqual(sorted(expected),sorted(z.namelist()))

    def prepare(self):
        win.prepare(self.z,'fixture',self.hash)

    def test_first_start_reuse_and_rebuild_after_interrupt(self):
        self.prepare()
        self.assertTrue(win.healthy(win.PREFIX))
        self.assertFalse(win.READY.exists())
        self.assertEqual((win.PREFIX/'.update-timestamp').read_text().strip(),str(int(self.info.stat().st_mtime)))
        original = (win.PREFIX/'system.reg').read_bytes()
        self.assertNotIn(b'00000000-0000-',original)
        win.READY.write_text(self.hash)
        self.prepare()
        self.assertIn('E4A:REUSE',self.messages.getvalue())
        self.assertFalse(win.READY.exists())
        self.assertEqual((win.PREFIX/'system.reg').read_bytes(),original)
        self.prepare()  # interrupted before successful shutdown
        self.assertNotEqual((win.PREFIX/'system.reg').read_bytes(),original)
        win.READY.write_text(self.hash)
        (win.PREFIX/'userdef.reg').write_bytes(b'torn')
        self.assertFalse(win.healthy(win.PREFIX))
        self.prepare()
        self.assertTrue(win.healthy(win.PREFIX))

    def test_invalid_source_never_replaces_existing_prefix(self):
        self.prepare()
        self.kernel.write_bytes(b'component'.upper())
        with self.assertRaisesRegex(win.Failure,'SOURCE'):
            self.prepare()
        self.assertEqual((win.PREFIX/'drive_c/windows/system32/kernel32.dll').read_bytes(),b'component')
        with self.assertRaisesRegex(win.Failure,'TEMPLATE'):
            win.prepare(self.z,'wrong',self.hash)
        with self.assertRaisesRegex(win.Failure,'TEMPLATE'):
            win.prepare(self.z,'fixture','bad')

    def test_space_paths_and_timeout(self):
        with patch.object(win.shutil,'disk_usage') as usage:
            usage.return_value.free = 0
            with self.assertRaisesRegex(win.Failure,'SPACE'):
                self.prepare()
        for name in ['a/../b','/root','./a','a//b','x\\y','']:
            with self.assertRaisesRegex(win.Failure,'TEMPLATE'):
                win.safe(self.work,name)
        with patch.object(win.subprocess,'run',side_effect=subprocess.TimeoutExpired('cmd',120)):
            with self.assertRaisesRegex(win.Failure,'TIMEOUT') as ctx:
                win.run(['cmd'],120)
            self.assertEqual(ctx.exception.code,124)

    def test_frame_evidence(self):
        data = bytearray(230432)
        struct.pack_into('<3I',data,0,960,480,1)
        (self.work/'click.raw').write_bytes(bytes(3840))
        (self.work/'screen.bin').write_bytes(data)
        with self.assertRaisesRegex(win.Failure,'FRAME'):
            win.verify_frame()
        data[32+320*4*60]=255
        (self.work/'screen.bin').write_bytes(data)
        (self.work/'probe_dxgi.log').write_text('software')
        with self.assertRaisesRegex(win.Failure,'GPU'):
            win.verify_frame()
        (self.work/'probe_dxgi.log').write_text('Adreno (TM) 740')
        win.verify_frame()
        self.assertIn('E4A:ADRENO',self.messages.getvalue())
        (self.work/'click.raw').write_bytes(bytes(17))
        with self.assertRaisesRegex(win.Failure,'AUDIO'):
            win.verify_frame()
