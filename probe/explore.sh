#!/usr/bin/env bash
# Only Android and Winlator: looks at the pages of Winlator that the guide names.
set -euo pipefail
sudo modprobe binder_linux devices=binder,hwbinder,vndbinder
docker run -itd --restart always --privileged --name android13 -p 5600:5555 redroid/redroid:13.0.0-latest androidboot.redroid_width=1920 androidboot.redroid_height=1080 \
    androidboot.redroid_dpi=390 androidboot.redroid_gpu_mode=guest >/dev/null
curl -fsSL --retry 3 -o winlator.apk "https://github.com/StevenMXZ/Winlator-Ludashi/releases/download/5.1/bionic-vanilla.apk"
export ANDROID_SERIAL=localhost:5600
for ((i = 0; ; i++)); do
    adb connect "$ANDROID_SERIAL" >/dev/null 2>&1 || true
    [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
    [ $i -lt 60 ] || { docker ps -a; exit 1; }
    sleep 2
done
PYTHONPATH=tests python3 -Bu probe/explore.py x winlator.apk x x x
