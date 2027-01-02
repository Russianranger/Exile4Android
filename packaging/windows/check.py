"""Whether every library in the package finds all functions that it asks for: in the package, in Android 13, or in the
libraries that come with the app. Otherwise Wine would go on without a display or without sound, and hardly say why.

check.py <package> <folder of the Android NDK>"""
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile

# What native/memory.c offers, by both names.
OURS = {prefix + name for prefix in ("", "libandroid_") for name in ("shmget", "shmat", "shmdt", "shmctl")}
# Of Android, but not for apps. The driver gets them because it is loaded in the place of the device's own.
DRIVER = {"hw_get_module", "sync_wait"}


def main(package, ndk):
    tools = ndk / "toolchains/llvm/prebuilt/linux-x86_64"

    def names(file, kind):
        said = subprocess.run([tools / "bin/llvm-nm", "-D", kind, file], check=True, capture_output=True, text=True).stdout
        return {line.split()[-1].split("@")[0] for line in said.splitlines() if line.split()[-2] != "w"}

    with tempfile.TemporaryDirectory() as folder, zipfile.ZipFile(package) as z:
        files = []
        for name in z.namelist():
            if name.startswith(("root/lib/", "root/wine/lib/wine/aarch64-unix/", "root/driver/")) and z.open(name).read(4) == b"\x7fELF":
                files.append(z.extract(name, folder))
        known = OURS | DRIVER
        system = (tools / "sysroot/usr/lib/aarch64-linux-android/33").glob("*.so")
        for file in [*files, *(file for file in system if file.read_bytes()[:4] == b"\x7fELF")]:
            known |= names(file, "--defined-only")
        trouble = {Path(file).name: sorted(names(file, "--undefined-only") - known) for file in files}
        trouble = {name: missing for name, missing in trouble.items() if missing}
    print(len(files), "libraries,", len(known), "functions")
    if trouble:
        raise SystemExit(f"Nobody has these: {trouble}")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
