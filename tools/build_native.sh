#!/usr/bin/env bash
# Builds everything in this app that is machine code for the device: PRoot for the servers, and what the game needs around
# Wine. The Windows runtime itself is a package of its own, see packaging/windows.
set -euo pipefail
cd "$(dirname "$0")/.."
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/scripts" "$tmp/native" app/src/main/jniLibs/arm64-v8a
cp resources/trasc/scripts/build-proot.sh "$tmp/scripts/"
cp resources/trasc/native/*.patch "$tmp/native/"
# GNUmakefile links the unbundled loader separately from the main executable.
LOADER_LDFLAGS="-Wl,-z,max-page-size=16384" bash "$tmp/scripts/build-proot.sh"
libs=app/src/main/jniLibs/arm64-v8a
cp "$tmp/app/src/main/jniLibs/arm64-v8a/"*.so "$libs/"
bash tools/build_game_libs.sh arm64-v8a "$libs"
for exe in "$libs"/*.so; do
    readelf -W -l "$exe" | awk '$1=="LOAD" {n++; if ($NF!="0x4000" && $NF!="0x10000") exit 1} END {if (!n) exit 1}'
done
mkdir -p out "$tmp/sources"
git -C "$tmp/runtime-work/native/proot" archive --prefix=proot/ -o "$tmp/sources/proot.tar" HEAD
cp "$tmp/runtime-work/native/talloc.tar.gz" "$tmp/sources/"
cp -R "$tmp/native" "$tmp/scripts" "$tmp/sources/"
cp -R native third_party tools/build_native.sh tools/build_game_libs.sh "$tmp/sources/"
tar -czf out/native-sources.tar.gz -C "$tmp/sources" .
