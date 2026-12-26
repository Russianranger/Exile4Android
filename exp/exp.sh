#!/usr/bin/env bash
set -euo pipefail
image=redroid/redroid@sha256:5a42a569ee1d7c71796c0385e906cbaa4c3e0a162a56d9f26b29bdb1befac13b
export ANDROID_SERIAL=localhost:5600
sudo modprobe binder_linux devices=binder,hwbinder,vndbinder
docker run -itd --privileged --name android13 -p 5600:5555 "$image" androidboot.redroid_width=1920 androidboot.redroid_height=1080 \
    androidboot.redroid_dpi=390 androidboot.redroid_gpu_mode=guest >/dev/null
curl -fsSL --retry 3 -o /tmp/winlator.apk "https://github.com/StevenMXZ/Winlator-Ludashi/releases/download/5.1/bionic-vanilla.apk"
test "$(python3 -I tests/apk_signer.py /tmp/winlator.apk)" = e870d1c67cd197d13c52bc187632b9bbeff233d5abe0fb81a2833bf8f74a55ef
mkdir -p /tmp/include && cp -r /usr/include/vulkan /usr/include/vk_video /tmp/include
x86_64-w64-mingw32-gcc -std=c11 -Os -s -municode -mwindows -I/tmp/include -DFRAMES -o /tmp/frames.exe tests/stand_in_game.c -lgdi32 -lws2_32 -lwinmm
x86_64-w64-mingw32-gcc -std=c11 -Os -s -municode -mwindows -o /tmp/stand-in.exe tests/stand_in_game.c -lgdi32 -lws2_32 -lwinmm
sed "s/MMRESULT silent = sound();/MMRESULT silent = 9;/" tests/stand_in_game.c >/tmp/silent.c
x86_64-w64-mingw32-gcc -std=c11 -Os -s -municode -mwindows -o /tmp/silent.exe /tmp/silent.c -lgdi32 -lws2_32 -lwinmm
for ((i = 0; ; i++)); do
    adb connect "$ANDROID_SERIAL" >/dev/null 2>&1 || true
    [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
    [ $i -lt 60 ] || { echo 'Android does not start'; docker ps -a; exit 1; }
    sleep 2
done
python3 -Bu exp/exp.py
