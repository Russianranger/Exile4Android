import io
import struct
import unittest
import zipfile
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]/'tools'))
from attach_release import assemble, split

class SigningBlock(unittest.TestCase):
    def test_only_directory_offset_changes(self):
        f = io.BytesIO()
        with zipfile.ZipFile(f, 'w') as z:
            z.writestr('a', b'fixture')
        source = f.getvalue()
        size = struct.pack('<Q', 24)
        block = size + size + b'APK Sig Block 42'
        result = assemble(source, block)
        self.assertEqual(split(source)[0]+block, split(result)[0])
        with zipfile.ZipFile(io.BytesIO(result)) as z:
            self.assertEqual(z.read('a'), b'fixture')
        with self.assertRaises(ValueError):
            assemble(source, b'wrong')
        with self.assertRaises(ValueError):
            assemble(result, block)
