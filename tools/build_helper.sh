#!/usr/bin/env bash
# Builds the small Windows program that runs beside the game inside Winlator. Needs gcc-mingw-w64-x86-64.
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
# What gets measured is built for speed, as a game is.
x86_64-w64-mingw32-gcc -std=c11 -O2 -Wall -Wextra -Werror -c -o "$work/speed.o" native/speed.c
x86_64-w64-mingw32-gcc -std=c11 -Os -s -Wall -Wextra -Werror -mwindows -Wl,--no-insert-timestamp \
    -o app/src/main/assets/watch.exe native/watch.c native/check.c "$work/speed.o" -lpsapi -lws2_32
# Only what every Windows has, so nothing else has to be in the container.
imports=$(x86_64-w64-mingw32-objdump -p app/src/main/assets/watch.exe | sed -n 's/^\s*DLL Name: //p' | sort | tr '[:upper:]' '[:lower:]' | tr '\n' ' ')
echo "watch.exe imports $imports"
for dll in $imports; do
    case $dll in kernel32.dll | user32.dll | psapi.dll | ws2_32.dll | msvcrt.dll | api-ms-win-crt-*.dll | ucrtbase.dll) ;; *) exit 1 ;; esac
done
