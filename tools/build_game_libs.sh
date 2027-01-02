#!/usr/bin/env bash
# Builds what the game needs around Wine: the display server's native part, shared memory, sound and controller.
# build_game_libs.sh <arm64-v8a or x86_64> <folder for the libraries>. Needs the headers of libasound2-dev.
set -euo pipefail
out=$(mkdir -p "$2" && cd "$2" && pwd)
cd "$(dirname "$0")/.."
case $1 in arm64-v8a) arch=aarch64 ;; x86_64) arch=x86_64 ;; *) exit 2 ;; esac
bin=$ANDROID_HOME/ndk/27.2.12479018/toolchains/llvm/prebuilt/linux-x86_64/bin
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
flags=(-O2 -fPIC -Wall -Wextra -Werror)
shared=(-shared -Wl,-z,max-page-size=16384 -Wl,-z,defs -Wl,--as-needed)
cc=$bin/$arch-linux-android33-clang

# The display server. Its C files come from Winlator, whose style leaves many small warnings.
third=(-O2 -fPIC -fvisibility=hidden -Wall -Werror -Wno-unused)
for file in drawable xconnector_epoll sysvshared_memory; do
    "$cc" "${third[@]}" -c -o "$work/$file.o" "third_party/winlator/cpp/$file.c"
done
"$cc++" "${flags[@]}" -fvisibility=hidden -std=c++17 -fno-exceptions -fno-rtti -c -o "$work/compositor.o" native/compositor.cpp
"$cc++" "${shared[@]}" -nostdlib++ -o "$out/libscreen.so" "$work"/{compositor,drawable,xconnector_epoll,sysvshared_memory}.o -landroid -lnativewindow -llog

"$cc" "${flags[@]}" "${shared[@]}" -Wl,-soname,libandroid-sysvshm.so -o "$out/libandroid-sysvshm.so" native/memory.c
"$cc" "${flags[@]}" "${shared[@]}" -Wl,-soname,libpad.so -o "$out/libpad.so" native/pad.c

# ALSA itself is in the Windows runtime. Here an empty library of the same name with the same functions stands for it.
mkdir "$work/include"
ln -s /usr/include/alsa "$work/include/alsa"
"$cc" "${flags[@]}" -isystem "$work/include" -c -o "$work/sound.o" native/sound.c
"$bin/llvm-nm" -u "$work/sound.o" | sed -n 's/^ *U \(snd_[a-z0-9_]*\)$/void \1(void) {}/p' >"$work/asound.c"
"$cc" -shared -Wl,-soname,libasound.so -o "$work/libasound.so" "$work/asound.c"
"$cc" "${shared[@]}" -Wl,-soname,libasound_module_pcm_aaudio.so -o "$out/libasound_module_pcm_aaudio.so" "$work/sound.o" "$work/libasound.so" -laaudio
for lib in screen android-sysvshm pad asound_module_pcm_aaudio; do
    echo "lib$lib.so: $(stat -c %s "$out/lib$lib.so") bytes, needs $("$bin/llvm-readelf" -d "$out/lib$lib.so" | sed -n 's/.*NEEDED.*\[\(.*\)\]/\1/p' | tr '\n' ' ')"
done
