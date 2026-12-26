"""Prints the checksum of the certificate that an Android app is signed with. Android itself checks the signature when it
installs the app, so this only has to say whose it claims to be."""
import hashlib
import struct
import sys


def parts(data):
    at = 0
    while at + 4 <= len(data):
        length = struct.unpack_from('<I', data, at)[0]
        yield data[at + 4:at + 4 + length]
        at += 4 + length


with open(sys.argv[1], 'rb') as app:
    app.seek(-min(65557, app.seek(0, 2)), 2)
    end = app.read()
    folder = struct.unpack_from('<I', end, end.rfind(b'PK\5\6') + 16)[0]  # The signatures lie before the list of files.
    app.seek(folder - 24)
    length, magic = struct.unpack('<Q16s', app.read(24))
    assert magic == b'APK Sig Block 42'
    app.seek(folder - length)
    block, at = app.read(length - 24), 0
signers = {}
while at < len(block):
    length, scheme = struct.unpack_from('<QI', block, at)
    signers[scheme], at = block[at + 12:at + 8 + length], at + 8 + length
first = next(parts(next(parts(signers[0x7109871a]))))  # Version 2 of Android's signatures, first signer
signed = next(parts(first))
print(hashlib.sha256(next(parts(list(parts(signed))[1]))).hexdigest())
