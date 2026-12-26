"""Makes a stand-in for the Windows game: the structure that LocalExile's real setup needs, filled with random bytes.
LocalExile only takes it after a test build has been told its checksums, which this prints."""
import argparse
import hashlib
import random
import struct
import subprocess
import sys
from pathlib import Path

rnd = random.Random(7)  # The same bytes every time.
EXE_SIZE = 79_394_136
MASK_VA = 0x142feaed0


def der(tag, body):
    n = len(body)
    head = bytes([n]) if n < 128 else bytes([0x81, n]) if n < 256 else b"\x82" + struct.pack(">H", n)
    return bytes([tag]) + head + body


def integer(value, size):
    raw = value.to_bytes(size, "big")
    return der(2, (b"\0" if raw[0] & 128 else b"") + raw)


def executable(mask):
    exe = bytearray(EXE_SIZE)
    exe[:2] = b"MZ"
    struct.pack_into("<I", exe, 0x3c, 0x80)
    sections = [(0xfc000, 0x1000, 0x1000), (0x28f3000, 0x1000, 0x2000), (0x2fca000, 0x23000, 0x3000)]
    exe[0x80:0x84] = b"PE\0\0"
    struct.pack_into("<HH", exe, 0x84, 0x8664, len(sections))
    struct.pack_into("<H", exe, 0x80 + 20, 0xf0)
    optional = 0x80 + 24
    struct.pack_into("<H", exe, optional, 0x20b)
    struct.pack_into("<Q", exe, optional + 24, 0x140000000)
    for i, (rva, size, raw) in enumerate(sections):
        at = optional + 0xf0 + i * 40
        exe[at:at + 8] = b".s%d\0\0\0\0\0" % i
        struct.pack_into("<IIII", exe, at + 8, size, rva, size, raw)

    def put(va, data):
        rva = va - 0x140000000
        for start, size, raw in sections:
            if start <= rva < start + size:
                exe[raw + rva - start:raw + rva - start + len(data)] = data
                return
        raise ValueError(hex(va))

    put(0x1400fc426, bytes.fromhex("0f852b010000"))
    put(0x1428f3221, bytes.fromhex("32c0"))
    put(MASK_VA, bytes.fromhex(mask))
    high = lambda bits: rnd.getrandbits(bits) | 1 << (bits - 1) | 1
    low = lambda bits: rnd.getrandbits(bits - 1) | 1 << (bits - 2)
    oid = bytes.fromhex("06072a8648ce380401")
    group = der(0x30, integer(high(2048), 256) + integer(high(224), 28) + integer(low(2048), 256))
    key = der(0x30, der(0x30, oid + group) + der(3, b"\0" + integer(low(2048), 256)))
    assert len(key) == 0x346 and key.startswith(bytes.fromhex("308203423082023506072a8648ce380401")), len(key)
    blob = bytearray(0x650)
    blob[:len(key)] = key
    blob[0x350:0x4d0] = low(3072).to_bytes(384, "big")
    blob[0x4d0:0x650] = low(3072).to_bytes(384, "big")
    put(0x142fca1f0, blob)
    return bytes(exe)


def murmur64a(data, seed=0x1337b33f):
    m, mask = 0xc6a4a7935bd1e995, (1 << 64) - 1
    h = (seed ^ (len(data) * m)) & mask
    for i in range(0, len(data) // 8 * 8, 8):
        k = int.from_bytes(data[i:i + 8], "little") * m & mask
        k = (k ^ k >> 47) * m & mask
        h = (h ^ k) * m & mask
    tail = data[len(data) // 8 * 8:]
    if tail:
        h = (h ^ int.from_bytes(tail, "little")) * m & mask
    h = (h ^ h >> 47) * m & mask
    return h ^ h >> 47


def bundle(data, granularity=0x40000):
    """Chunks stored uncompressed, which the Oodle stream format allows."""
    chunks = []
    for at in range(0, len(data), granularity):
        part = data[at:at + granularity]
        chunks.append(b"\xcc\x06" + part)
    head = struct.pack("<iii", len(data), sum(map(len, chunks)), 48 + 4 * len(chunks))
    head += struct.pack("<IIqqiiiiii", 8, 1, len(data), sum(map(len, chunks)), len(chunks), granularity, 0, 0, 0, 0)
    assert len(head) == 60, len(head)
    return head + b"".join(struct.pack("<i", len(c)) for c in chunks) + b"".join(chunks)


def index(files, name="Tiny_00"):
    """One bundle with every file, and the index that finds them by path."""
    body, records, table = bytearray(), bytearray(), bytearray()
    for path, data in files.items():
        records += struct.pack("<Qiii", murmur64a(path.lower().encode()), 0, len(body), len(data))
        table += struct.pack("<i", 1) + path.encode() + b"\0"
        body += data
    out = struct.pack("<i", 1) + struct.pack("<i", len(name)) + name.encode() + struct.pack("<i", len(body))
    out += struct.pack("<i", len(files)) + records
    out += struct.pack("<i", 1) + struct.pack("<Qiii", murmur64a(b""), 0, len(table), len(table))
    return bundle(bytes(body)), bundle(out + bundle(bytes(table)))


def murmur2(data, seed=0):
    m, mask = 0x5bd1e995, 0xffffffff
    h = seed ^ len(data)
    for i in range(0, len(data) // 4 * 4, 4):
        k = int.from_bytes(data[i:i + 4], "little") * m & mask
        k = (k ^ k >> 24) * m & mask
        h = (h * m & mask) ^ k
    tail = data[len(data) // 4 * 4:]
    if tail:
        h = (h ^ int.from_bytes(tail, "little")) * m & mask
    h = (h ^ h >> 13) * m & mask
    return h ^ h >> 15


class Ggpk:
    """The archive's record tree (version 3, UTF-16 names)."""

    def __init__(self):
        self.out = bytearray(28)

    def file(self, name, data):
        text = (name + "\0").encode("utf-16-le")
        body = struct.pack("<I", len(name) + 1) + hashlib.sha256(data).digest() + text + data
        return self.record(b"FILE", body), hashlib.sha256(data).digest(), name

    def folder(self, name, children):
        text = (name + "\0").encode("utf-16-le")
        entries = sorted((murmur2(n.lower().encode("utf-16-le")), at) for at, _, n in children)
        digest = hashlib.sha256(b"".join(h for _, h, _ in children)).digest()
        body = struct.pack("<II", len(name) + 1, len(entries)) + digest + text
        body += b"".join(struct.pack("<IQ", h, at) for h, at in entries)
        return self.record(b"PDIR", body), digest, name

    def record(self, tag, body):
        at = len(self.out)
        self.out += struct.pack("<I", 8 + len(body)) + tag + body
        return at

    def finish(self, root):
        free = self.record(b"FREE", struct.pack("<Q", 0))
        struct.pack_into("<I4sIQQ", self.out, 0, 28, b"GGPK", 3, root[0], free)
        return bytes(self.out)


def gateway_list():
    """The real format: an ID, a name, the login server, a server to measure the way to, and a switch."""
    towns = ['Amsterdam', 'Auckland', 'California', 'Frankfurt', 'Hong Kong', 'London', 'Milan', 'Paris', 'Singapore', 'Sydney',
             'Sao Paulo', 'Texas', 'Toronto', 'Washington']
    hosts = [t.lower().replace(' ', '-') for t in towns]
    rows = ['%s;%s (X);%s.login.example.com:20481;%s.speed.example.com;false' % (t, t, h, h) for t, h in zip(towns, hosts)]
    return ('\ufeff' + '\r\n'.join(rows) + '\r\n').encode('utf-16-le')


def main():
    options = argparse.ArgumentParser(description=__doc__)
    options.add_argument('folder', type=Path)
    options.add_argument('layout', choices=('standalone', 'steam'))
    options.add_argument('--mask', default='11' * 64, help='the 64 bytes that the game server also has in its tables')
    options.add_argument('--files', type=int, default=400, help='how many files the server would extract')
    options.add_argument('--archive', type=Path, help='a program made from make_full_client.cpp. It makes the archive at the size of the real one')
    options.add_argument('--servers', type=Path, help='also writes what make_full_client.cpp takes on its standard input')
    args = options.parse_args()
    folder = args.folder
    folder.mkdir(parents=True)
    exe = executable(args.mask)
    names = ['Data/WorldAreas.datc64', 'Data/Topologies.datc64', 'metadata/passiveskillgraph.psg']
    names += ['Metadata/Terrain/Act1/room%06d.arm' % i for i in range(args.files)] + ['Art/not-needed%02d.dds' % i for i in range(20)]
    files = {n: rnd.randbytes(rnd.randrange(200, 1500)) for n in names}
    data, idx = index(files)
    if args.layout == 'steam':
        (folder / 'PathOfExileSteam.exe').write_bytes(exe)
        (folder / 'Bundles2').mkdir()
        (folder / 'Bundles2/_.index.bin').write_bytes(idx)
        (folder / 'Bundles2/Tiny_00.bundle.bin').write_bytes(data)
        (folder / 'gateway_list.txt').write_bytes(gateway_list())
    else:
        (folder / 'PathOfExile.exe').write_bytes(exe)
        servers = hashlib.sha256(gateway_list()).digest() + gateway_list()
        if args.servers:
            args.servers.write_bytes(servers)
        if args.archive:
            subprocess.run([args.archive, folder / 'Content.ggpk'], input=servers, check=True)
            return
        g = Ggpk()
        bundles = g.folder('Bundles2', [g.file('_.index.bin', idx), g.file('Tiny_00.bundle.bin', data)])
        root = g.folder('', [bundles, g.file('gateway_list.txt', gateway_list()), g.file('other.txt', b'keep me')])
        (folder / 'Content.ggpk').write_bytes(g.finish(root))
    print('exe', hashlib.sha256(exe).hexdigest())
    print('index', hashlib.sha256(idx).hexdigest())


if __name__ == '__main__':
    main()
