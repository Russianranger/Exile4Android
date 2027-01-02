"""The Windows folder in which the game runs, as a small archive: Wine's own libraries are not in it, only where they belong.

make_template.py seed <wine package> <runtime folder> <its place on the device> <new tar file>
    what Wine needs so that it can complete such a folder by itself
make_template.py keep <tar file of the completed folder> <place of the runtime on the device> <new zip file>
    what the app needs from it, without anything that belongs to that one device"""
import io
from pathlib import Path
import re
import sys
import tarfile
import zipfile

LIBRARIES = "wine/lib/wine/aarch64-windows/"
# The first one is shown under its real name only to programs that ask for it. The other one is an on-screen keyboard for
# another device, which would run beside every game.
NOT_THERE = {"comctl32_v6.dll", "tabtip.exe"}
SYSTEM = "drive_c/windows/system32/"

def seed(package, runtime, place, out):
    wine = {f.name for f in Path(runtime, LIBRARIES).iterdir()}
    dxvk = {f.name for f in Path(runtime, "dxvk").iterdir()}
    with tarfile.open(package) as tar:
        inner = next(name for name in tar.getnames() if name.endswith("prefixPack.txz"))
        old = tarfile.open(fileobj=io.BytesIO(tar.extractfile(inner).read()))
    seen = set()
    with tarfile.open(out, "w") as new:
        def add(name, data=None, link=None):
            if name in seen:
                return
            seen.add(name)
            entry = tarfile.TarInfo(name)
            entry.mode = 0o755 if data is None else 0o644
            if link:
                entry.type, entry.linkname = tarfile.SYMTYPE, link
            elif data is None:
                entry.type = tarfile.DIRTYPE
            else:
                entry.size = len(data)
            new.addfile(entry, io.BytesIO(data) if data is not None else None)
        for name in (".", "drive_c", "dosdevices"):
            add(name)
        for entry in old:
            name = entry.name.removeprefix("./").removeprefix(".wine").removeprefix("/")
            last = Path(name).name
            # Some files of a Mac got into it. The parts for 32-bit programs are not in the runtime.
            if not name or last.startswith("._") or name.startswith("dosdevices") or re.search(r"/syswow64|\(x86\)|/winsxs/x86_", name):
                continue
            library = "comctl32_v6.dll" if "common-controls" in name and last == "comctl32.dll" else last
            if entry.isdir():
                add(name)
            elif entry.isfile() and library in wine:
                add(name, link=f"{place}/{LIBRARIES}{library}")
            elif entry.isfile() and Path(last).suffix not in (".dll", ".exe", ".sys", ".drv"):
                add(name, old.extractfile(entry).read())
        for name in sorted(wine | dxvk):
            if Path(name).suffix not in (".sys", ".msstyles", ".vxd", ".ds") and not name.endswith("16") and name not in NOT_THERE:
                add(SYSTEM + name, link=f"{place}/dxvk/{name}" if name in dxvk else f"{place}/{LIBRARIES}{name}")
        add("dosdevices/c:", link="../drive_c")
        add("dosdevices/z:", link="/")

# What the game's Windows is like. The first ones are the graphics layer, and what hands over the controller.
USER = r'''
[Software\\Wine]
"Version"="win10"

[Software\\Wine\\DllOverrides]
"d3d10core"="native,builtin"
"d3d11"="native,builtin"
"d3d8"="native,builtin"
"d3d9"="native,builtin"
"dxgi"="native,builtin"

[Software\\Wine\\Drivers]
"Audio"="alsa"

[Control Panel\\Colors]
"Background"="0 0 0"

[Software\\Wine\\DirectInput]
"MouseWarpOverride"="disable"

[Software\\Wine\\DirectInput\\Joysticks]
"Generic HID Gamepad 0"="disabled"
"ric HID Gamepad 0"="disabled"

[Software\\Wine\\X11 Driver]
"ClientSideWithRender"="N"
"EmulateModelist"="Y"
"EmulateModeset"="Y"
'''
# Nobody reads its events, and there is no such driver.
OFF = ("Eventlog", "SharedGpuResources", "winebth")

def clean(name, text, place):
    """Without the fonts of that device, which Wine finds anew with every start, and its screen and controllers."""
    windows = "Z:" + place.replace("/", "\\\\")
    kept, skip, service = [], False, None
    for line in text.split("\n"):
        key = re.match(r"\[(.*)\](?: \d+)?$", line)
        if key:
            skip = bool(re.search(r"\\Fonts\\\\(External Fonts|Cache)|\\Enum\\\\(HID|DISPLAY|PCI|WINEBUS)\\\\", key[1]))
            service = re.search(r"\\Services\\\\([^\\]+)$", key[1])
        if service and service[1] in OFF:
            line = re.sub(r'^"Start"=.*', '"Start"=dword:00000004', line)
        if not skip and windows not in line and '="Z:\\\\system\\\\fonts' not in line:
            kept.append(line)
    text = "\n".join(kept)
    if place in text or windows in text:
        raise SystemExit(name + " still names " + place)
    return text.rstrip("\n") + "\n" + (USER if name == "user.reg" else "")

def keep(source, place, out):
    files, places = {}, []
    with tarfile.open(source) as tar:
        for entry in tar:
            name = entry.name.removeprefix("./")
            if name in ("", ".") or name.split("/")[0] in ("dosdevices", ".wineserver", ".machine-id", ".update-timestamp"):
                continue
            # Wine has put it back, because it is in its own list.
            if Path(name).name in NOT_THERE:
                continue
            if entry.isdir():
                places.append("d\t" + name)
            elif entry.issym():
                if not entry.linkname.startswith(place + "/"):
                    raise SystemExit(f"{name} leads to {entry.linkname}")
                places.append(f"l\t{name}\t{entry.linkname.removeprefix(place + '/')}")
            elif entry.isfile():
                data = tar.extractfile(entry).read()
                if name.endswith(".nls"):
                    places.append(f"l\t{name}\twine/share/wine/nls/{Path(name).name}")
                elif name.endswith(".winmd"):
                    places.append(f"l\t{name}\twine/share/wine/winmd/{Path(name).name}")
                elif name.endswith(".reg"):
                    files[name] = clean(name, data.decode("latin-1"), place).encode("latin-1")
                elif Path(name).suffix in (".dll", ".exe"):
                    raise SystemExit("A copy of a library: " + name)
                else:
                    files[name] = data
    # Otherwise Wine looks at every start whether it has to complete the folder.
    files[".update-timestamp"] = b"disable\n"
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as new:
        for name, data in [("places.tsv", ("\n".join(sorted(places)) + "\n").encode())] + sorted(files.items()):
            entry = zipfile.ZipInfo(name)
            entry.compress_type = zipfile.ZIP_DEFLATED
            new.writestr(entry, data, compresslevel=9)
    print(len(files), "files and", len(places), "folders and links in", Path(out).stat().st_size, "bytes")

if __name__ == "__main__":
    {"seed": seed, "keep": keep}[sys.argv[1]](*sys.argv[2:])
