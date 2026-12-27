"""Signs one tested APK of the test app with that app's own permanent key, so that it installs over the version before.

The key is the secret TEST_SIGNING_KEY of this repository, one line of base64. Its public certificate is
signing/test-cert.pem. Without the right key this stops: it never makes another one, and it never shows the one it got."""

import argparse
import base64
import hashlib
import os
from pathlib import Path
import re
import shutil
import ssl
import sys
import tempfile
import zipfile

from check_baseline import ROOT, require, sha256
from sign_release import check_signer, run

PACKAGE = "io.github.russianranger.exile4android.debug"
CERTIFICATE = ROOT / "signing/test-cert.pem"


def contents(apk):
    with zipfile.ZipFile(apk) as archive:
        return [(part.filename, part.file_size, part.CRC) for part in archive.infolist()]


def fits(key, cert):
    try:
        return run("openssl", "pkey", "-inform", "DER", "-in", key, "-pubout") == run("openssl", "x509", "-in", cert, "-noout", "-pubkey")
    except ValueError:
        return False


def sign(src, dest, sdk, secret, cert=CERTIFICATE):
    require(secret.strip(), "this repository has no secret TEST_SIGNING_KEY. docs/SIGNING.md says how to add it")
    require(not dest.exists(), "choose a new output filename")
    package = re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", run(sdk / "aapt2", "dump", "badging", src).decode(), re.M)
    require(package and package[1] == PACKAGE, "this is not the test app")
    with tempfile.TemporaryDirectory() as tmp:   # Only this user can open it.
        key, signed = Path(tmp) / "key", Path(tmp) / "signed.apk"
        try:
            key.write_bytes(base64.b64decode("".join(secret.split()), validate=True))
        except ValueError:
            key.write_bytes(b"")
        require(fits(key, cert), f"the secret TEST_SIGNING_KEY does not belong to {cert.name}. Paste the whole line of the key file again")
        # Android 11 and later need none of the old signature, which would add files.
        run(sdk / "apksigner", "sign", "--key", key, "--cert", cert, "--v1-signing-enabled", "false", "--v4-signing-enabled", "false", "--out", signed, src)
        check_signer(run(sdk / "apksigner", "verify", "--print-certs", signed).decode(), hashlib.sha256(ssl.PEM_cert_to_DER_cert(cert.read_text())).hexdigest())
        require(contents(signed) == contents(src), "signing has changed the contents")
        run(sdk / "zipalign", "-c", "-P", "16", "4", signed)
        shutil.copyfile(signed, dest)
    print(f"Signed test app {package[3]}, versionCode {package[2]}. SHA-256  {sha256(dest)}  {dest.name}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--build-tools", type=Path, required=True)
    args = parser.parse_args()
    sign(args.input, args.output, args.build_tools, os.environ.get("TEST_SIGNING_KEY", ""))


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError) as error:
        sys.exit(f"Signing stopped: {error}")
