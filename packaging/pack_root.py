"""Convert a Docker export to a bounded ZIP with a separate link and mode table."""
import argparse
import hashlib
import os
import posixpath
from pathlib import Path
import shutil
import tarfile
import zipfile

def clean(s):
    if not s or s.startswith("/") or any(c in s for c in "\\\n\r\t\0") or len(s.encode()) > 2000:
        raise ValueError("Unsafe name")
    if any(x in ("", ".", "..") for x in s.split("/")):
        raise ValueError("Non-canonical name " + s)
    return s

def entry_for(name):
    """Without the time of the build, so that the same input always gives the same package."""
    info = zipfile.ZipInfo(name)
    info.compress_type, info._compresslevel = zipfile.ZIP_DEFLATED, 4
    return info

def pack(source, target, component):
    names, links, modes = set(), {}, []
    size = 0
    with tarfile.open(source, 'r:') as root, zipfile.ZipFile(
            target, "x", zipfile.ZIP_DEFLATED, compresslevel=4) as z:
        for entry in root:
            raw = entry.name.removeprefix("./").rstrip("/")
            if not raw or raw == ".":
                continue
            name = clean(raw)
            if name.split('/')[0] in {"dev","proc","sys","run","tmp","session","logs"} or name in {
                    ".dockerenv","etc/hostname","etc/hosts","etc/resolv.conf","etc/machine-id","etc/ld.so.preload"}:
                continue
            if name in names or len(names) >= 190000:
                raise ValueError("Duplicate or excessive entries")
            names.add(name)
            if entry.isdir():
                modes.append("d\t"+name)
            elif entry.issym():
                # All symlinks are relative and created after files and directories.
                base = posixpath.dirname(name) or "."
                absolute = posixpath.normpath(posixpath.join("/",base,entry.linkname)).lstrip("/")
                clean(absolute)
                links[name] = posixpath.relpath(absolute,base)
            elif entry.isfile() or entry.islnk():
                with root.extractfile(entry) as src, z.open(entry_for("root/"+name),"w",force_zip64=True) as dst:
                    shutil.copyfileobj(src,dst,1024*512)
                size += z.getinfo("root/"+name).file_size
                if entry.mode & 0o111:
                    modes.append("x\t"+name)
            else:
                raise ValueError("Unsupported node "+name)
        if size > 5*1024**3:
            raise ValueError("Root too large")
        for name in names:
            parent = posixpath.dirname(name)
            while parent:
                if parent in links:
                    raise ValueError("Symlink parent " + name)
                parent = posixpath.dirname(parent)
        records = [f"E4A1\t{component}\t{size}"] + modes + ["l\t"+k+"\t"+v for k,v in links.items()]
        z.writestr(entry_for("layout.tsv"), "\n".join(records)+"\n")
    with zipfile.ZipFile(target) as package:
        if package.testzip():
            raise ValueError("Bad ZIP CRC")
    with open(target,"rb") as f:
        digest = hashlib.file_digest(f,"sha256").hexdigest()
    print(component, len(names), "entries,", size, "unpacked,", os.stat(target).st_size, "bytes,", digest)
    Path(str(target)+".sha256").write_text(digest+"  "+Path(target).name+"\n")

if __name__ == "__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("source")
    p.add_argument("output")
    p.add_argument("component",choices=["server","windows"])
    a=p.parse_args()
    pack(a.source,a.output,a.component)
