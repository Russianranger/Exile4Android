#!/usr/bin/env bash
# Runs android_play.py on an ARM64 machine with Ubuntu and Docker: Android 13 in a container, the app with its real servers and
# its real Windows, and a LocalExile that knows the stand-in game. With an older test app behind the new one, and beside that
# its delivery/server.json, it runs android_update.py instead. Needs adb, mingw, 7-Zip, the Vulkan headers, python3-evdev, the
# .NET SDK and upstream/localexile.
set -euo pipefail
app=$(realpath "${1:?Pass the test app}")
previous=${2:+$(realpath "$2")}
cd "$(dirname "$0")/.."
# 13.0.0_64only-latest. Some of GitHub's machines cannot run 32-bit programs at all, and the usual image needs a few.
image=redroid/redroid@sha256:5a42a569ee1d7c71796c0385e906cbaa4c3e0a162a56d9f26b29bdb1befac13b
work=$(mktemp -d)
export ANDROID_SERIAL=localhost:5600
trap '[ -z "${pad:-}" ] || sudo kill "$pad" || true; adb disconnect "$ANDROID_SERIAL" >/dev/null 2>&1 || true; docker rm -f android13 >/dev/null 2>&1 || true; sudo rm -rf "$work"' EXIT

# Android talks to its parts through this. The kernel of the hosted machines has it, but not switched on.
sudo modprobe binder_linux devices=binder,hwbinder,vndbinder
docker run -itd --privileged --name android13 -p 5600:5555 "$image" androidboot.redroid_width=1920 androidboot.redroid_height=1080 \
    androidboot.redroid_dpi=390 androidboot.redroid_gpu_mode=guest >/dev/null

mask=$(grep -hoE '\b[0-9A-F]{128}\b' upstream/localexile/sql/updates/client/*client_constants.sql | sort -u)
{ read -r _ exe; read -r _ index; } < <(python3 -I tests/make_client.py "$work/client" standalone --mask "$mask" --files 10 --servers "$work/servers")
# This makes the game's archive on the device, as large as the real one. It could not go there over the wire.
g++ -O2 -static -o "$work/archive" tests/make_full_client.cpp
mkdir -p "$work/taught/opt/exile/app" "$work/taught-before/opt/exile/app"
bash tests/build-test-server.sh "$work/taught" "$exe" "$index"
# The older app has servers of its own, maybe from another commit.
[ -z "$previous" ] || bash tests/build-test-server.sh "$work/taught-before" "$exe" "$index" "$(jq -r .localexile "$(dirname "$previous")/server.json")"
# Twice: a plain window, and one that shows its pictures through Vulkan like the game.
mkdir "$work/include" && cp -r /usr/include/vulkan /usr/include/vk_video "$work/include"
for kind in stand-in: frames:-DFRAMES; do
    x86_64-w64-mingw32-gcc -std=c11 -Os -s -Wall -Wextra -Werror -municode -mwindows -I"$work/include" ${kind#*:} -o "$work/${kind%:*}.exe" tests/stand_in_game.c -lgdi32 -lws2_32 -lwinmm
done

for ((i = 0; ; i++)); do
    adb connect "$ANDROID_SERIAL" >/dev/null 2>&1 || true
    [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
    [ $i -lt 60 ] || { echo 'Android does not start'; docker ps -a; sudo dmesg | tail -40; exit 1; }
    sleep 2
done
if [ -n "$previous" ]; then
    python3 -Bu tests/android_update.py "$previous" "$app" "$work/client" "$work/taught-before" "$work/taught" "$work/archive" "$work/servers"
    exit
fi
# A controller of this machine, which Android takes for a real one once it finds it among its own.
export E4_PAD="$work/pad" E4_MOTOR="$work/motor.txt"
mkfifo "$E4_PAD"
sudo python3 -u tests/gamepad.py <>"$E4_PAD" >"$E4_MOTOR" 2>&1 &
pad=$!
for ((i = 0; i < 50; i++)); do [ -s "$E4_MOTOR" ] && break; sleep 0.2; done
node=$(stat -c '%Hr %Lr' "$(head -1 "$E4_MOTOR")")
docker exec android13 /system/bin/sh -c "mknod /dev/pad c $node && chown system:input /dev/pad && chmod 660 /dev/pad && ln /dev/pad /dev/input/event9"
# The same game in a ZIP file, as Windows packs it: in a folder, and as Deflate64. Most of a real one does not get smaller.
mkdir "$work/zip" && cp -r "$work/client" "$work/zip/Path of Exile"
head -c 600M /dev/urandom >>"$work/zip/Path of Exile/Content.ggpk"
(cd "$work/zip" && 7z a -bd -tzip -mm=Deflate64 -mx=1 ../game.zip . >/dev/null)
python3 -Bu tests/android_play.py "$app" "$work/client" "$work/taught" "$work/stand-in.exe" "$work/frames.exe" "$work/archive" "$work/servers" \
    "$work/game.zip" "$work/zip/Path of Exile/Content.ggpk"
