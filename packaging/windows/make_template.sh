#!/usr/bin/env bash
# Makes template/windows.zip anew: Wine itself completes an empty Windows folder, on Android 13 in a container. Needs an ARM64
# machine with Ubuntu and Docker, adb and zstd. Takes nothing from any player's device.
# make_template.sh <new zip file>
set -euo pipefail
out=$(realpath -m "${1:?Pass the ZIP file to write}")
cd "$(dirname "$0")"
image=redroid/redroid@sha256:5a42a569ee1d7c71796c0385e906cbaa4c3e0a162a56d9f26b29bdb1befac13b
work=$(mktemp -d)
# Short, because it is part of a thousand links.
place=/data/local/w
export ANDROID_SERIAL=localhost:5600
trap 'adb disconnect "$ANDROID_SERIAL" >/dev/null 2>&1 || true; docker rm -f android13 >/dev/null 2>&1 || true; rm -rf "$work"' EXIT
sudo modprobe binder_linux devices=binder,hwbinder,vndbinder
docker run -itd --privileged --name android13 -p 5600:5555 "$image" androidboot.redroid_gpu_mode=guest >/dev/null
python3 -B build.py "$work/cache" "$work/package"
# As the app installs it.
python3 -I - "$work/package/exile-windows-arm64.zip" "$work/runtime" <<'PY'
import os, sys, zipfile
z, root = zipfile.ZipFile(sys.argv[1]), sys.argv[2]
for name in z.namelist():
    if name.startswith('root/'):
        path = os.path.join(root, name[5:])
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, 'wb') as file:
            file.write(z.read(name))
for line in z.read('layout.tsv').decode().splitlines()[1:]:
    kind, name, *target = line.split('\t')
    if kind == 'x':
        os.chmod(os.path.join(root, name), 0o555)
    elif kind == 'l':
        os.symlink(target[0], os.path.join(root, name))
PY
python3 -B make_template.py seed "$work/cache/wine.tar.xz" "$work/runtime" "$place/r" "$work/seed.tar"
for ((i = 0; ; i++)); do
    adb connect "$ANDROID_SERIAL" >/dev/null 2>&1 || true
    [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
    [ $i -lt 60 ] || { echo 'Android does not start'; exit 1; }
    sleep 2
done
docker exec android13 mkdir -p "$place/r" "$place/p" "$place/t"
tar -C "$work/runtime" -cf - . | docker cp - "android13:$place/r"
docker cp - "android13:$place/p" <"$work/seed.tar"
# An ordinary user as the app is one, for whom the runtime is read-only.
docker exec android13 sh -c "chmod 755 /data/local $place && chown -R 0:0 $place/r && chmod -R a+rX,go-w $place/r && chown -R 10200:10200 $place/p $place/t"
docker exec -u 10200:10200 android13 sh -c "cd $place && export HOME=$place/t USER=xuser TMPDIR=$place/t WINEPREFIX=$place/p WINEDEBUG=err+all,fixme-all \
    PATH=$place/r/wine/bin:/system/bin LD_LIBRARY_PATH=$place/r/lib:/system/lib64 && wine wineboot --update; wineserver -w; wine cmd /c ver; wineserver -w"
# Android's own tar would cut off the longest links.
docker cp "android13:$place/p/." - >"$work/done.tar"
python3 -B make_template.py keep "$work/done.tar" "$place/r" "$out"
sha256sum "$out"
