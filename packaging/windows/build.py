"""Puts together what the app needs to run a Windows game by itself: Wine for Android, its libraries, the translator for PC
programs, and the graphics layer with its driver. Every input is fixed by its checksum, and nothing is compiled here.

build.py <folder for the downloads> <new folder for the result>"""
import hashlib
import io
import json
from pathlib import Path
import subprocess
import sys
import tarfile
import zipfile

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
from pack_root import pack

# Each library under the name by which the others, or Wine itself, load it. The rest of Winlator's three thousand files is for
# other programs.
LIBRARIES = """
libSDL2.so libX11.so.6 libX11-xcb.so libXau.so.6 libXcomposite.so libXcursor.so libXext.so.6 libXfixes.so.3 libXi.so libXinerama.so
libXrandr.so libXrender.so.1 libXxf86vm.so libandroid-shmem.so libandroid-sysv-semaphore.so libasound.so libbrotlicommon.so.1
libbrotlidec.so.1 libbz2.so.1.0 libc++_shared.so libdrm.so libexpat.so.1 libfontconfig.so libfreetype.so.6 libgmp.so.10 libgnutls.so
libhogweed.so.6 libiconv.so libidn2.so.0 libnettle.so.8 libpng16.so libunistring.so libvulkan.so.1 libxcb.so.1 libxcb-dri3.so
libxcb-present.so libxcb-randr.so libxcb-shm.so libxcb-sync.so libz.so.1
""".split()
# Some go by two names.
LINKS = {"libX11.so": "libX11.so.6", "libXext.so": "libXext.so.6", "libXfixes.so": "libXfixes.so.3", "libXrender.so": "libXrender.so.1",
         "libfreetype.so": "libfreetype.so.6", "libgmp.so": "libgmp.so.10", "libxcb.so": "libxcb.so.1"}
# They belong to the graphics layer, which loads a driver of our own in place of the one in the device.
LAYER = "libvulkan_wrapper.so libadrenotools.so libhook_impl.so libmain_hook.so libgsl_alloc_hook.so libfile_redirect_hook.so".split()
# Wine's ways into programs that Android does not have, and the data for languages that the game brings along itself.
LEFT_OUT = {"winegstreamer.so", "winedmo.so", "winepulse.so", "odbc32.so", "icudt68.dll", "icuin68.dll", "icuuc68.dll"}
DXVK = "d3d10core.dll d3d11.dll d3d8.dll d3d9.dll dxgi.dll".split()

def fetch(cache, name, entry):
    file = cache / name
    if not file.is_file():
        new = cache / (name + ".new")
        subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", new, entry["url"]], check=True)
        new.rename(file)
    with file.open("rb") as f:
        found = hashlib.file_digest(f, "sha256").hexdigest()
    if found != entry["sha256"] or file.stat().st_size != entry["bytes"]:
        raise SystemExit(f"{name}: {file.stat().st_size} bytes, {found}")
    return file

def unzstd(data):
    return tarfile.open(fileobj=io.BytesIO(subprocess.run(["zstd", "-dc"], input=data, stdout=subprocess.PIPE, check=True).stdout))

class Root:
    """The new folder, as a tar file in which everything has the same time and owner."""
    def __init__(self, file):
        self.tar, self.names = tarfile.open(file, "w"), set()
    def add(self, name, data, program=False):
        if name in self.names:
            raise ValueError("Twice: " + name)
        self.names.add(name)
        entry = tarfile.TarInfo(name)
        entry.size, entry.mode = len(data), 0o755 if program else 0o644
        self.tar.addfile(entry, io.BytesIO(data))
    def link(self, name, target):
        self.names.add(name)
        entry = tarfile.TarInfo(name)
        entry.type, entry.linkname = tarfile.SYMTYPE, target
        self.tar.addfile(entry)

def resolve(tar, name):
    """A member of a tar file, through its links."""
    for _ in range(4):
        entry = tar.getmember(name)
        if not entry.issym():
            return tar.extractfile(entry).read()
        name = name.rpartition("/")[0] + "/" + entry.linkname
    raise ValueError("Too many links: " + name)

def main(cache, out):
    cache.mkdir(parents=True, exist_ok=True)
    out.mkdir(parents=True)
    inputs = {name: fetch(cache, name, entry) for name, entry in json.loads((HERE / "inputs.json").read_text()).items()}
    root = Root(out / "root.tar")
    with zipfile.ZipFile(inputs["winlator.apk"]) as apk:
        image = unzstd(apk.read("assets/imagefs.tar.zst"))
        start = next(name for name in image.getnames() if name.endswith("usr/lib/libSDL2.so")).removesuffix("libSDL2.so")
        for name in LIBRARIES:
            root.add("lib/" + name, resolve(image, start + name))
        for name, target in LINKS.items():
            root.link("lib/" + name, target)
        layer = unzstd(apk.read("assets/graphics_driver/wrapper.tzst"))
        for name in LAYER:
            root.add("lib/" + name, resolve(layer, "usr/lib/" + name))
        driver = unzstd(apk.read("assets/graphics_driver/adrenotools-turnip27.0.0.tzst"))
        root.add("driver/vulkan.ad07xx.so", next(driver.extractfile(e).read() for e in driver if e.name.endswith("vulkan.ad07xx.so")))
        fex = unzstd(apk.read("assets/fexcore/fexcore-2611.tzst"))
        for entry in fex:
            name = Path(entry.name).name
            if name == "libarm64ecfex.dll":
                root.add("wine/lib/wine/aarch64-windows/" + name, fex.extractfile(entry).read())
            elif name == "libarm64ecfex.so":
                root.add("wine/lib/wine/aarch64-unix/" + name, fex.extractfile(entry).read())
    with tarfile.open(inputs["wine.tar.xz"]) as wine:
        for entry in wine:
            name = entry.name.removeprefix("./")
            last = Path(name).name
            wanted = name.startswith(("lib/wine/aarch64-unix/", "lib/wine/aarch64-windows/", "share/wine/")) or name == "bin/wineserver"
            if entry.isfile() and wanted and last not in LEFT_OUT and not last.endswith(".a"):
                root.add("wine/" + name, wine.extractfile(entry).read(), program=last in ("wine", "wine-preloader", "wineserver"))
    root.link("wine/bin/wine", "../lib/wine/aarch64-unix/wine")
    with tarfile.open(inputs["dxvk.tar.xz"]) as dxvk:
        for name in DXVK:
            root.add("dxvk/" + name, dxvk.extractfile("./system32/" + name).read())
    root.add("LICENSES.txt", (HERE / "LICENSES.txt").read_bytes())
    template = HERE / "template/windows.zip"
    with zipfile.ZipFile(template) as z:
        places = [line.split("\t") for line in z.read("places.tsv").decode().splitlines()]
    lost = [place[1] for place in places if place[0] == "l" and place[2] not in root.names]
    if lost:
        raise SystemExit(f"The Windows folder has links to nothing: {lost}")
    root.add("template/" + template.name, template.read_bytes())
    root.tar.close()
    pack(out / "root.tar", out / "exile-windows-arm64.zip", "windows")
    (out / "root.tar").unlink()

if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
