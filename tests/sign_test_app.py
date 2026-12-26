"""Tries tools/sign_test.py on a real APK, with keys that are thrown away: the right one, another one, a part of one and none."""
import base64
from pathlib import Path
import subprocess
import sys
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'tools'))
import sign_test


def pair(folder, name):
    """A new key as the secret has it, and its certificate."""
    pem, der, cert = (folder / (name + end) for end in ('.key', '.der', '.pem'))
    subprocess.run(['openssl', 'req', '-x509', '-newkey', 'ec', '-pkeyopt', 'ec_paramgen_curve:P-256', '-nodes', '-days', '2',
                    '-subj', '/CN=' + name, '-keyout', pem, '-out', cert], check=True, capture_output=True)
    subprocess.run(['openssl', 'pkcs8', '-topk8', '-nocrypt', '-in', pem, '-outform', 'DER', '-out', der], check=True)
    return base64.b64encode(der.read_bytes()).decode(), cert


apk, sdk = map(Path, sys.argv[1:])
with tempfile.TemporaryDirectory() as home:
    home = Path(home)
    (mine, cert), (other, _) = pair(home, 'mine'), pair(home, 'other')
    # Pasted on a phone, a line can be broken.
    sign_test.sign(apk, home / 'signed.apk', sdk, '\n' + mine[:60] + '\n ' + mine[60:] + '\n', cert)
    assert sign_test.contents(home / 'signed.apk') == sign_test.contents(apk)
    for what, secret in ('none', ' \n'), ('another one', other), ('a part', mine[:92]), ('some words', 'this is no key'):
        try:
            sign_test.sign(apk, home / 'refused.apk', sdk, secret, cert)
        except ValueError as reason:
            print(what, '-', reason)
            assert mine[:20] not in str(reason) and not (home / 'refused.apk').exists()
        else:
            raise AssertionError(what + ' was accepted')
print('Only the right key signs the test app')
