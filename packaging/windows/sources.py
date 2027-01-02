"""Collects the sources of those parts of the Windows runtime whose licenses ask for them. They are released beside it.

sources.py <new tar file>"""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tarfile
import tempfile

HERE = Path(__file__).resolve().parent


def plain(entry):
    entry.uid = entry.gid = entry.mtime = 0
    entry.uname = entry.gname = ""
    return entry


def main(out):
    wanted = json.loads((HERE / "sources.json").read_text())
    with tempfile.TemporaryDirectory() as folder:
        folder = Path(folder)
        for entry in wanted["archives"]:
            file = folder / entry["file"]
            subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", file, entry["url"]], check=True)
            found = hashlib.sha256(file.read_bytes()).hexdigest()
            if found != entry["sha256"]:
                raise SystemExit(f"{file.name}: {found}")
        for entry in wanted["repositories"]:
            name = entry["url"].rpartition("/")[2]
            git = ["git", "-C", folder / (name + ".git")]
            subprocess.run(["git", "init", "-q", "--bare", git[2]], check=True)
            # Only this commit, and with paths only those files.
            subprocess.run([*git, "remote", "add", "origin", entry["url"]], check=True)
            subprocess.run([*git, "fetch", "-q", "--depth", "1", *(["--filter=blob:none"] if "paths" in entry else []), "origin", entry["commit"]], check=True)
            subprocess.run([*git, "archive", "--format=tar.gz", f"--prefix={name}/", "-o", folder / f"{name}-{entry['commit'][:12]}.tar.gz", entry["commit"], *entry.get("paths", [])], check=True)
        with tarfile.open(out, "w") as tar:
            for file in [HERE / "sources.json", HERE / "inputs.json", HERE / "LICENSES.txt", *sorted(f for f in folder.iterdir() if f.is_file())]:
                tar.add(file, "exile-windows-sources/" + file.name, filter=plain)
                print(file.name, file.stat().st_size)


if __name__ == "__main__":
    main(Path(sys.argv[1]))
