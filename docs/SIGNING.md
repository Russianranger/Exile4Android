# Android release signing

This project has two identities. The first one belongs to the app itself and stays offline. The second one belongs to [the test app](#the-test-app), which has an application ID of its own, and lives in this repository's secrets.

Use the same identity for every Exile4Android preview and production update intended to install over an earlier release. Keep debug builds on a separate application ID. Preserve the signing identity during runtime upgrades and CI changes.

| Property | Permanent value |
| --- | --- |
| Application ID | `io.github.russianranger.exile4android` |
| Key alias | `exile4android` |
| Store and algorithm | PKCS12, 4096-bit RSA, SHA256withRSA |
| Certificate expiration | 2076-12-19T11:59:32Z |
| SHA-256 of DER certificate | `EF:3F:1A:B3:16:ED:FA:F4:2F:59:EC:C9:43:12:B7:02:ED:9D:28:05:9E:55:5B:04:0C:1F:4E:70:70:E2:8D:47` |

The [public certificate](../signing/release-cert.pem) and [machine-readable pin](../signing/release.json) can be shared. Neither can sign an APK. The private key and its password are neither in Git nor in GitHub Actions.

## Recovery drill

The owner received the encrypted private keystore and its password as separate private archives. Keep two secure offline copies and put the password in a password manager. Never attach either archive to a GitHub release, commit, issue or support log. Losing the key can prevent installed users from upgrading in place.

Extract the recovery kit into a private folder outside the checkout. Verify `SHA256SUMS` from that folder. Recover the password file there only for signing. Its single line unlocks both the store and the key. Run the following from a trusted checkout using a JDK with `keytool` on PATH. The example assumes a private folder under the home directory.

```sh
set +x
umask 077
KEY_DIR="$HOME/.private/exile4android"
(cd "$KEY_DIR" && sha256sum --check SHA256SUMS)
python3 -B tools/sign_release.py \
    --keystore "$KEY_DIR/exile4android.p12" \
    --password-file "$KEY_DIR/release.pass"
```

The tool checks the certificate exported from the store against the public pin, then asks the private key to sign a certificate request. It never generates a key. If the certificate differs, stop and verify the archive against a previously trusted fingerprint. Do not change the pin to silence a failure.

## Sign an APK locally

Build an unsigned release APK from reviewed sources. Check the application ID, increasing versionCode, release flags and package contents first. On Linux, select an installed Android SDK Build Tools directory that contains `aapt2`, `zipalign` with 16 KB support and `apksigner`. Set `KEY_DIR` as above and choose a new version code for any future update.

```sh
set -eu
set +x
umask 077
mkdir -p artifacts
python3 -B tools/sign_release.py \
    --keystore "$KEY_DIR/exile4android.p12" \
    --password-file "$KEY_DIR/release.pass" \
    --build-tools "$ANDROID_HOME/build-tools/35.0.0" \
    --input app/build/outputs/apk/update/release/app-update-release-unsigned.apk \
    --output artifacts/Exile4Android-arm64.apk
(cd artifacts && sha256sum Exile4Android-arm64.apk > Exile4Android-arm64.apk.sha256)
```

Choose a fresh output path on a filesystem supporting hard links. The tool checks package identity and debuggable status, aligns the input, signs a staged copy, checks the signer, version and alignment, then publishes the verified file locally. Verify native ELF alignment separately. Test an in-place update on a device before marking a preview stable.

## The test app

Test releases have the application ID `io.github.russianranger.exile4android.debug`, so they install beside the app and can never replace it. Since version 0.6.0 they all have the same signature, so that a new one installs over the old one.

| Property | Permanent value |
| --- | --- |
| Certificate | [signing/test-cert.pem](../signing/test-cert.pem), 256-bit EC, until December 13, 2076 |
| SHA-256 of DER certificate | `EA:8D:9D:8A:84:ED:00:49:98:9C:91:E9:06:24:AF:14:17:3A:45:C5:9E:CE:00:28:D4:09:15:C8:7F:B9:43:9F` |
| Private key | the repository secret `TEST_SIGNING_KEY`, one line of 184 characters. The owner has a copy as a file |

Only the job `publish` in the [Android workflow](../.github/workflows/foundation.yml) gets the key. It runs after a push to main, when all other jobs have passed, and takes the very APK that they have tried. [sign_test.py](../tools/sign_test.py) checks that the key belongs to the certificate, signs, and checks the signer and the contents before anything goes out. Without the secret, or with another key, the job stops and publishes nothing. When the workflow is started by hand on a branch, the job only tries the signature.

An update needs more than the signature, so the job `winlator` installs every new build over the last published one, with a player's folder, account and copies, and plays. The key is not there for that. The job `android` checks that the published app has the permanent signature, and then gives it and the new build the same one-time key.

To add the key, open the repository on GitHub, then **Settings → Secrets and variables → Actions → New repository secret**. The name is `TEST_SIGNING_KEY`, and the secret is the whole line from the key file. GitHub never shows it again, so keep the file in a safe place. Whoever has it can sign something that passes for an update of the test app.

If the key gets lost, make a new one, replace the certificate and tell the owner that he has to uninstall once. Do not put the identity of the app itself in its place.

```sh
umask 077
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out test-key.pem
openssl req -x509 -new -key test-key.pem -sha256 -days 18250 -subj "/CN=Exile4Android test app" -out test-cert.pem
openssl pkcs8 -topk8 -nocrypt -in test-key.pem -outform DER | base64 -w0 > TEST_SIGNING_KEY.txt
```

## Foundation delivery

Version codes **1–3** are published with the identity of the app. **4 to 12** belong to 0.2.0 to 0.8.0, which exist only as test releases. Use **13** or greater after them. The [0.1.2 record](../delivery/wine-startup.json) covers only the new update. The [0.1.2 workflow](../.github/workflows/wine-startup.yml) uses the preceding published APK by checksum to test the signed upgrade. The Gradle `first` variant is a test fixture and must never replace a previously published APK.

### Original release pair
 The [build record](../delivery/foundation.json) contains public APK v2 signature blocks for two exact zipaligned inputs. The private signing operation ran outside GitHub. The [verification workflow](../.github/workflows/publish.yml) checks the build run and commit, reattaches the matching block, verifies the final checksum, then runs the Android SDK's `apksigner`, `zipalign` and `aapt2`. The upgrade job installs both verified releases on an emulator that accepts ARM64, checks recovery and reads the exported diagnostics ZIP. A signature block cannot sign a changed APK. Keep using the original private identity for every update.

The [final publishing check](https://github.com/Russianranger/Exile4Android/blob/6333c952e62eef65601405a3c3a2c08166dc9107/.github/workflows/complete-foundation.yml) matched the successful job evidence across identical app sources. The two one-time publication workflows are preserved under the release tag. The unsigned artifacts in Actions expire. Keep the signed APKs and corresponding source in the release. The build record documents those artifacts and does not promise a byte-for-byte rebuild after the inputs expire.

## Release hygiene

- Sign only reviewed release inputs. Keep the unsigned build and signing environment separate. Do not expose the key to pull requests, forks or untrusted scripts.
- Keep signing material out of shell arguments, logs, caches and public artifacts. The script passes password file paths to signing tools.
- The baseline verification workflow needs no secrets. If automated signing is added, restrict it to trusted releases and verify the same certificate before every upload. Never create a fallback identity when a secret is missing.
- Retain the last verified APK, checksum and the source and runtime revisions for rollback planning. Preserve player state before any migration.

See [Android app signing](https://developer.android.com/studio/publish/app-signing), [apksigner](https://developer.android.com/tools/apksigner) and [zipalign](https://developer.android.com/tools/zipalign).
