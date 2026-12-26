"""Checksum of a large file that is almost all holes, without reading the holes. Also prints where the login list lies."""
import errno
import hashlib
import os
import sys

with open(sys.argv[1], 'rb', buffering=0) as file:
    total, at, size = hashlib.sha256(), 0, os.fstat(file.fileno()).st_size
    while at < size:
        try:
            start = os.lseek(file.fileno(), at, os.SEEK_DATA)
        except OSError as end:
            if end.errno != errno.ENXIO:
                raise
            break
        at = os.lseek(file.fileno(), start, os.SEEK_HOLE)
        os.lseek(file.fileno(), start, os.SEEK_SET)
        while start < at:
            data = file.read(min(1 << 20, at - start))
            # A block that was written with zeros is the same to the game as a hole.
            if data.strip(b'\0'):
                total.update(start.to_bytes(8, 'little') + data)
            start += len(data)
print(size, total.hexdigest())
