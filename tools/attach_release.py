"""Rejoin an APK signing block to the exact aligned input. No keys are used here.

This step is only for a separately signed, already aligned APK. Always use
Android's apksigner verify and check the certificate pin before publishing.
"""
import base64
import hashlib
import json
import re
import struct
import sys
import zipfile
from pathlib import Path


def split(data):
    eocd = len(data) - 22
    if data[eocd:eocd+4] != b"PK\x05\x06" or data[-2:] != bytes(2):
        raise ValueError("Expected a ZIP without a comment")
    size, offset = struct.unpack_from("<II", data, eocd+12)
    if offset + size != eocd or data[offset:offset+4] != b"PK\x01\x02":
        raise ValueError("Central directory mismatch")
    return data[:offset], data[offset:eocd], data[eocd:]


def assemble(data, block):
    payload, cd, end = split(data)
    magic = b"APK Sig Block 42"
    if payload.endswith(magic) or not block.endswith(magic) or not 32 <= len(block) < 131072:
        raise ValueError("Expected one detached APK signature")
    size = struct.pack("<Q", len(block) - 8)
    if not block.startswith(size) or block[-24:-16] != size:
        raise ValueError("Invalid block lengths")
    return payload + block + cd + end[:16] + struct.pack("<I", len(payload)+len(block)) + end[20:]


def attach(directory, receipt, target):
    target.mkdir(parents=True, exist_ok=True)
    if "versionCode" in receipt:
        code = receipt["versionCode"]
        if code != 3 or receipt["versionName"] != "0.1.2" or set(receipt["packages"]) != {"update"}:
            raise ValueError("Unexpected Windows startup release")
        builds = [("update",code)]
    else:
        builds = [("first",1),("update",2)]
    for flavor, code in builds:
        rec = receipt["packages"][flavor]
        name = f"Exile4Android-0.1.{code-1}-arm64.apk"
        apk = directory / f"Exile4Android-{flavor}-unsigned.apk"
        data = apk.read_bytes()
        if hashlib.sha256(data).hexdigest() != rec["alignedSha256"]:
            raise ValueError("Unrecognized unsigned APK")
        signed = assemble(data, base64.b64decode(rec["signingBlock"], validate=True))
        digest = hashlib.sha256(signed).hexdigest()
        if digest != rec["signedSha256"]:
            raise ValueError("Signed APK does not match offline result")
        with (target/name).open("xb") as f:
            f.write(signed)
        with zipfile.ZipFile(target/name) as f:
            if f.testzip() is not None:
                raise ValueError("Corrupt output")
        (target/(name+".sha256")).write_text(digest+"  "+name+"\n")
        print(name, digest)


if __name__ == "__main__":
    attach(Path(sys.argv[1]), json.loads(Path(sys.argv[2]).read_text()), Path(sys.argv[3]))
