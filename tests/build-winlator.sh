#!/usr/bin/env bash
# Builds the stand-in for Winlator with the bare SDK tools, signed with a throwaway key.
set -euo pipefail
out=$(realpath -m "${1:?Pass the APK file to write}")
cd "$(dirname "$0")/winlator"
tools=$ANDROID_HOME/build-tools/35.0.0 platform=$ANDROID_HOME/platforms/android-35/android.jar
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
"$tools/aapt2" link -o "$tmp/app.apk" --manifest AndroidManifest.xml -I "$platform"
javac -source 17 -target 17 -cp "$platform" -d "$tmp/classes" ./*.java
"$tools/d8" --lib "$platform" --min-api 26 --output "$tmp" "$tmp"/classes/com/winlator/cmod/*.class
(cd "$tmp" && zip -q app.apk classes.dex)
keytool -genkeypair -keystore "$tmp/key" -storepass android -keypass android -alias test -keyalg RSA -validity 9 -dname CN=test 2>/dev/null
"$tools/zipalign" 4 "$tmp/app.apk" "$out"
"$tools/apksigner" sign --ks "$tmp/key" --ks-pass pass:android "$out"
