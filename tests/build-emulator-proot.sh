#!/usr/bin/env bash
# The app's PRoot for the x86_64 emulator, from the same recipe and patches. For tests only: releases are ARM64.
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
tmp=$(mktemp -d)
mkdir -p "$tmp/scripts" "$tmp/native" app/src/debug/jniLibs/x86_64
cp resources/trasc/native/*.patch "$tmp/native/"
sed -e 's/aarch64/x86_64/g' -e 's/arm64-v8a/x86_64/g' -e 's#PROOT_UNBUNDLE_LOADER=/unused#& HAS_LOADER_32BIT=#' \
    resources/trasc/scripts/build-proot.sh > "$tmp/scripts/build-proot.sh"
bash "$tmp/scripts/build-proot.sh"
cp "$tmp/app/src/main/jniLibs/x86_64/"*.so app/src/debug/jniLibs/x86_64/
