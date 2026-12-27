"""Validate the portable Exile4Android baseline. No network or secrets needed."""

import argparse
import configparser
import hashlib
import json
from pathlib import Path
import re
import ssl
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
SOURCES = ROOT / "resources"
EXPECTED = {"localexile", "trasc", "eve", "winlator", "uo", "waypoint"}


def require(condition, problem):
    if not condition:
        raise ValueError(problem)


def sha256(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()


def git(*args, cwd=ROOT):
    return subprocess.check_output(["git", *args], cwd=cwd, text=True).strip()


def identity():
    info = json.loads((ROOT / "signing/release.json").read_text())
    cert = (ROOT / "signing/release-cert.pem").read_text()
    require(info["publicCertificate"] == "release-cert.pem", "invalid certificate path")
    der = ssl.PEM_cert_to_DER_cert(cert)
    require(hashlib.sha256(der).hexdigest() == info["certificateSha256"], "signer pin mismatch")
    require(info["applicationId"] == "io.github.russianranger.exile4android", "application ID changed")
    require(info["alias"] == "exile4android" and info["keystoreType"] == "PKCS12", "key settings changed")
    return info


def check_file(path, record):
    require(path.is_file() and not path.is_symlink(), f"missing or linked file {path}")
    data = path.read_bytes()
    blob = hashlib.sha1(b"blob " + str(len(data)).encode() + b"\0" + data).hexdigest()
    require(blob == record["gitBlob"], f"source blob mismatch {path}")
    require(hashlib.sha256(data).hexdigest() == record["sha256"], f"source SHA-256 mismatch {path}")


def check_sources(lock):
    modules = configparser.ConfigParser(interpolation=None)
    modules.read(ROOT / ".gitmodules")
    require(set(lock["sources"]) == EXPECTED, "unexpected source list")
    require(set(modules.sections()) == {f'submodule "{k}"' for k in EXPECTED}, "wrong submodule list")
    in_git = (ROOT / ".git").exists()
    count = 0
    for name, src in lock["sources"].items():
        revision = src["commit"]
        require(re.fullmatch("[0-9a-f]{40}", revision), f"bad commit for {name}")
        module = modules[f'submodule "{name}"']
        path = "upstream/" + name
        require(module["path"] == path and module["url"] == "https://github.com/" + src["repository"] + ".git",
                f"wrong path or repository for {name}")
        if in_git:
            require(git("ls-files", "--stage", "--", path) == f"160000 {revision} 0\t{path}",
                    f"gitlink mismatch for {name}")
        full = ROOT / path
        populated = (full / ".git").exists()
        if populated:
            require(git("rev-parse", "HEAD", cwd=full) == revision, f"wrong checkout of {name}")
        base = SOURCES / name
        disk = {p.relative_to(base).as_posix() for p in base.rglob("*") if p.is_file()}
        require(disk == set(src["files"]) and disk, f"resource inventory mismatch {name}")
        for rel, record in src["files"].items():
            check_file(base / rel, record)
            if populated:
                require(git("rev-parse", "HEAD:" + rel, cwd=full) == record["gitBlob"],
                        f"pinned source mismatch {name}/{rel}")
            count += 1
    return count


def check_runtime(config, directory=None):
    recipe = (SOURCES / "uo/scripts/fetch-stable-fex.py").read_text()
    names = {item["name"] for item in config["assets"]}
    require(names == {"client-runtime-arm64.tar.gz", "client-runtime-manifest.json",
                      "fex-2510-source-with-submodules.tar.gz", "wine-arm64ec-source.tar.gz"}
            and len(config["assets"]) == 4, "incomplete Wine/FEX package set")
    for item in config["assets"]:
        name = item["name"]
        require("'" + name + "':'" + item["sha256"] + "'" in recipe, f"Wine/FEX pin differs for {name}")
        if directory is not None:
            path = directory / name
            require(path.is_file() and not path.is_symlink() and path.stat().st_size == item["bytes"]
                    and sha256(path) == item["sha256"], f"wrong or missing runtime asset {name}")
    if directory is not None:
        manifest = json.loads((directory / "client-runtime-manifest.json").read_text())
        archive = next(x for x in config["assets"] if x["name"] == "client-runtime-arm64.tar.gz")
        require(manifest["runtime"] == config["runtime"] and manifest["sha256"] == archive["sha256"],
                "runtime metadata does not match the archive")


def check_tracked():
    # Never read the encrypted key or password here, including in CI.
    if not (ROOT / ".git").exists():
        return
    forbidden = re.compile(r"(?i)(\.(jks|p12|pfx|keystore|pk8|pass|key|pem|ggpk|apk|db|credentials)"
                           r"|(^|/)(local\.properties|login-keys\.json|instance-secret\.bin)"
                           r"|[^/]*signing-(password|recovery)\.zip)$")
    for path in git("ls-files", "-z").split("\0"):
        if not path or path in ("signing/release-cert.pem", "signing/test-cert.pem"):
            continue
        require(not forbidden.search(path), f"sensitive or generated file in Git: {path}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--runtime-dir", type=Path, help="also check the four downloaded Wine/FEX assets")
    args = parser.parse_args()
    lock = json.loads((SOURCES / "sources.lock.json").read_text())
    require(lock["format"] == 1, "unknown source lock format")
    count = check_sources(lock)
    check_tracked()
    check_runtime(lock["wineFex"], args.runtime_dir)
    report = ROOT / lock["report"]["path"]
    require(sha256(report) == lock["report"]["sha256"], "feasibility PDF changed")
    info = identity()
    ssl.PEM_cert_to_DER_cert((ROOT / "signing/test-cert.pem").read_text())   # A certificate, and nothing beside it
    print(f"Verified {count} files from {len(EXPECTED)} revisions, the report and the public signing identity.")
    if not (ROOT / ".git").exists():
        print("Source archive. Git index and gitlinks were not checked.")
    print("Wine/FEX asset bytes verified." if args.runtime_dir else "Wine/FEX pins checked. Binary assets not requested.")
    print(f'{info["applicationId"]}  SHA-256  {info["certificateSha256"]}')


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError) as exc:
        sys.exit(f"Baseline check failed: {exc}")
