"""What a crashed ARM64 program was doing: the signal, the registers and the calls of the thread that crashed, by library and
offset."""
import struct
import sys

data = open(sys.argv[1], 'rb')


def at(offset, size):
    data.seek(offset)
    return data.read(size)


head = at(0, 64)
assert head[:4] == b'\x7fELF', head[:8]
phoff, = struct.unpack_from('<Q', head, 32)
phentsize, phnum = struct.unpack_from('<HH', head, 54)
if phnum == 0xffff:
    shoff, = struct.unpack_from('<Q', head, 40)
    phnum, = struct.unpack_from('<I', at(shoff, 64), 44)
loads, notes = [], b''
for i in range(phnum):
    kind, flags, offset, vaddr, _, filesz, memsz, _ = struct.unpack('<IIQQQQQQ', at(phoff + i * phentsize, 56))
    if kind == 4:
        notes += at(offset, filesz)
    elif kind == 1:
        loads.append((vaddr, memsz, filesz, offset, flags))
loads.sort()
threads, files, info = [], [], None
place = 0
while place + 12 <= len(notes):
    namesz, descsz, kind = struct.unpack_from('<III', notes, place)
    desc = place + 12 + (namesz + 3 & ~3)
    body = notes[desc:desc + descsz]
    place = desc + (descsz + 3 & ~3)
    if kind == 1:
        threads.append((struct.unpack_from('<i', body, 32)[0], struct.unpack_from('<h', body, 12)[0], struct.unpack_from('<34Q', body, 112)))
    elif kind == 0x53494749:
        info = struct.unpack_from('<iii', body), struct.unpack_from('<Q', body, 16)[0]
    elif kind == 0x46494c45:
        count, page = struct.unpack_from('<QQ', body)
        names = body[16 + 24 * count:].split(b'\0')
        for i in range(count):
            start, end, off = struct.unpack_from('<QQQ', body, 16 + 24 * i)
            files.append((start, end, off * page, names[i].decode(errors='replace')))


def read(address, size):
    for vaddr, memsz, filesz, offset, _ in loads:
        if vaddr <= address < vaddr + filesz:
            return at(offset + address - vaddr, min(size, vaddr + filesz - address))
    return b''


def runs(address):
    return any(vaddr <= address < vaddr + memsz and flags & 1 for vaddr, memsz, _, _, flags in loads)


def name(address):
    address &= (1 << 48) - 1
    for start, end, off, file in files:
        if start <= address < end:
            return '%s+0x%x' % ('/'.join(file.split('/')[-2:]), address - start + off)
    for vaddr, memsz, _, _, flags in loads:
        if vaddr <= address < vaddr + memsz:
            return 'memory %x+0x%x%s' % (vaddr, address - vaddr, ' (code)' if flags & 1 else '')
    return ''


def story(regs, frames=40):
    pc, lr, fp = regs[32], regs[30], regs[29]
    print('  pc %016x %s' % (pc, name(pc)))
    print('  lr %016x %s' % (lr, name(lr)))
    for _ in range(frames):
        pair = read(fp & (1 << 48) - 1, 16)
        if len(pair) < 16:
            break
        before, back = struct.unpack('<QQ', pair)
        print('     %016x %s' % (back & (1 << 48) - 1, name(back)))
        if before <= fp:
            break
        fp = before


print('=== %s: %d threads, %d parts of memory, %d files' % (sys.argv[1], len(threads), len(loads), len(files)))
print('signal, errno, code and address:', info)
pid, signal, regs = threads[0]
print('thread', pid, 'signal', signal)
for i in range(0, 34):
    print('  %-3s %016x  %s' % ('x%d' % i if i < 31 else ('sp', 'pc', 'cpsr')[i - 31], regs[i], name(regs[i])))
story(regs)
print('return addresses on its stack:')
stack, shown = read(regs[31], 32768), 0
for i in range(0, len(stack) - 7, 8):
    value, = struct.unpack_from('<Q', stack, i)
    value &= (1 << 48) - 1
    if value > 65536 and runs(value) and shown < 70:
        shown += 1
        print('  sp+%-5x %016x %s' % (i, value, name(value)))
for pid, signal, regs in threads[1:]:
    print('thread', pid)
    story(regs, 14)
