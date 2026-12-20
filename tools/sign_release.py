"""Check the permanent identity or sign one locally built Android release APK."""

import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile

from check_baseline import ROOT, identity, require, sha256


def run(*args):
    # Pass filenames to signing tools. Never print their arguments or capture a password in a log.
    proc = subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.PIPE, stdin=subprocess.DEVNULL)
    require(proc.returncode == 0, f"{Path(args[0]).name} failed. Check input files, alias and tool versions.")
    return proc.stdout


def check_key(store, password, info):
    for path in (store, password):
        require(path.is_file() and not path.resolve().is_relative_to(ROOT), "keep key files outside the checkout")
    opts = ["-keystore", store, "-alias", info["alias"], "-storetype", info["keystoreType"],
            "-storepass:file", password]
    cert = run("keytool", "-exportcert", *opts)
    require(hashlib.sha256(cert).hexdigest() == info["certificateSha256"], "wrong signing certificate")
    # A certificate-only keystore cannot sign a certificate request.
    run("keytool", "-certreq", *opts)


def check_package(badging, expected):
    package = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)'", badging, re.M)
    require(package and package[1] == expected and int(package[2]) > 0, "unexpected package or invalid versionCode")
    require("application-debuggable" not in badging, "debuggable app refused")
    return int(package[2])


def check_signer(report, pin):
    fingerprints = re.findall(r"^Signer #\d+ certificate SHA-256 digest:\s*([0-9a-fA-F]{64})\s*$", report, re.M)
    require([s.lower() for s in fingerprints] == [pin], "unexpected APK signer set")


def sign(args, info):
    src, dest = args.input.resolve(), args.output.absolute()
    require(src.is_file() and src.suffix == ".apk" and dest.suffix == ".apk", "expected an APK")
    require(not dest.exists() and not dest.is_symlink(), "choose a new output filename")
    sdk = args.build_tools.resolve()
    signer = sdk / "apksigner"
    def package(path):
        return check_package(run(sdk / "aapt2", "dump", "badging", path).decode(), info["applicationId"])
    code = package(src)
    with tempfile.TemporaryDirectory(dir=dest.parent) as tmp:
        aligned, signed = Path(tmp) / "aligned.apk", Path(tmp) / "release.apk"
        run(sdk / "zipalign", "-P", "16", "-f", "4", src, aligned)
        password = "file:" + str(args.password_file.resolve())
        run(signer, "sign", "--ks", args.keystore.resolve(), "--ks-type", "PKCS12",
            "--ks-key-alias", info["alias"], "--ks-pass", password, "--key-pass", password,
            "--v4-signing-enabled", "false", "--out", signed, aligned)
        report = run(signer, "verify", "--print-certs", signed).decode()
        check_signer(report, info["certificateSha256"])
        require(package(signed) == code, "package changed during signing")
        run(sdk / "zipalign", "-c", "-P", "16", "4", signed)
        os.link(signed, dest)  # fails atomically if another process just created the output
    print(f"Verified versionCode {code}. SHA-256  {sha256(dest)}  {dest.name}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--keystore", type=Path, required=True)
    parser.add_argument("--password-file", type=Path, required=True)
    parser.add_argument("--input", type=Path)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--build-tools", type=Path)
    args = parser.parse_args()
    options = [args.input, args.output, args.build_tools]
    if any(options) and not all(options):
        parser.error("signing requires --input, --output and --build-tools together")
    info = identity()
    check_key(args.keystore, args.password_file, info)
    print("Permanent signing identity verified:", info["certificateSha256"])
    if args.input:
        sign(args, info)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError) as error:
        sys.exit(f"Signing stopped: {error}")
