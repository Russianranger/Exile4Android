#!/usr/bin/env bash
# Runs android_winlator.py on an ARM64 machine with Ubuntu and Docker: Android 13 in a container, the Winlator that the guide
# names, and a LocalExile that knows the stand-in game. Needs adb, mingw, the Vulkan headers, the .NET SDK and
# upstream/localexile.
set -euo pipefail
app=$(realpath "${1:?Pass the test app}")
cd "$(dirname "$0")/.."
# 13.0.0_64only-latest. Some of GitHub's machines cannot run 32-bit programs at all, and the usual image needs a few.
image=redroid/redroid@sha256:5a42a569ee1d7c71796c0385e906cbaa4c3e0a162a56d9f26b29bdb1befac13b
version=5.1 sum=b7b08613fbf7ff4b07afc04541c8618472c4d9b965404fe71731c1deb17241af
signer=e870d1c67cd197d13c52bc187632b9bbeff233d5abe0fb81a2833bf8f74a55ef
work=$(mktemp -d)
export ANDROID_SERIAL=localhost:5600
trap 'adb disconnect "$ANDROID_SERIAL" >/dev/null 2>&1 || true; docker rm -f android13 >/dev/null 2>&1 || true; sudo rm -rf "$work"' EXIT

# Android talks to its parts through this. The kernel of the hosted machines has it, but not switched on.
sudo modprobe binder_linux devices=binder,hwbinder,vndbinder
docker run -itd --privileged --name android13 -p 5600:5555 "$image" androidboot.redroid_width=1920 androidboot.redroid_height=1080 \
    androidboot.redroid_dpi=390 androidboot.redroid_gpu_mode=guest >/dev/null
curl -fsSL --retry 3 -o "$work/winlator.apk" "https://github.com/StevenMXZ/Winlator-Ludashi/releases/download/$version/bionic-vanilla.apk"
# Its author has replaced the file before without a new version. Then this goes on with what players get now, if it is his.
if ! echo "$sum  $work/winlator.apk" | sha256sum -c --status; then
    test "$(python3 -I tests/apk_signer.py "$work/winlator.apk")" = "$signer"
    echo "::warning::Winlator $version is another file than the one tested last: $(sha256sum <"$work/winlator.apk")"
fi

mask=$(grep -hoE '\b[0-9A-F]{128}\b' upstream/localexile/sql/updates/client/*client_constants.sql | sort -u)
{ read -r _ exe; read -r _ index; } < <(python3 -I tests/make_client.py "$work/client" standalone --mask "$mask" --files 10 --servers "$work/servers")
# This makes the game's archive on the device, as large as the real one. It could not go there over the wire.
g++ -O2 -static -o "$work/archive" tests/make_full_client.cpp
mkdir -p "$work/taught/opt/exile/app"
bash tests/build-test-server.sh "$work/taught" "$exe" "$index"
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
# An experiment: the kernel tells which signal ends a program, and keeps what is left of one that crashed.
T=/sys/kernel/tracing
sudo mount -t tracefs nodev $T 2>/dev/null || true
sudo tee /usr/local/bin/keepcore >/dev/null <<'END'
#!/bin/sh
# program, signal, pid
mkdir -p /var/tmp/cores
echo "$(date) $1 signal $2 pid $3" >> /var/tmp/cores/list.txt
case "$1" in *patched*|*AudioTrack*|*exe*) head -c 3000000000 > "/var/tmp/cores/$3.core";; *) cat > /dev/null;; esac
chmod -R a+rX /var/tmp/cores
END
sudo chmod 755 /usr/local/bin/keepcore
sudo sh -c "echo '|/usr/local/bin/keepcore %e %s %P' > /proc/sys/kernel/core_pattern; echo 0 > $T/tracing_on; echo 8000 > $T/buffer_size_kb; echo 1 > $T/options/record-tgid
echo 1 > $T/events/signal/signal_generate/enable; echo 1 > $T/events/signal/signal_deliver/enable
echo 1 > $T/events/syscalls/sys_enter_exit_group/enable; echo 1 > $T/events/sched/sched_process_exit/enable; echo 1 > $T/tracing_on"
sudo sysctl -w debug.exception-trace=1 || true
export E4_TRACE=$work/trace.txt
sudo cat $T/trace_pipe > "$E4_TRACE" &
status=0
python3 -Bu tests/android_winlator.py "$app" "$work/winlator.apk" "$work/client" "$work/taught" "$work/stand-in.exe" "$work/frames.exe" "$work/archive" "$work/servers" || status=$?
echo "=== cores"; ls -la /var/tmp/cores 2>/dev/null || true; cat /var/tmp/cores/list.txt 2>/dev/null || true
for core in /var/tmp/cores/*.core; do [ -f "$core" ] && python3 -I tests/read_core.py "$core" || true; done
echo "=== kernel"; sudo dmesg | tail -30 || true
wc "$E4_TRACE" || true; { grep patched "$E4_TRACE" | grep -E "exit_group|sig=(4|5|6|7|8|9|13|15|31) " | tail -80; } || true
sudo pkill -f trace_pipe || true
exit $status
