#!/usr/bin/env bash
# The helper that starts the game, beside a stand-in game and in a real Wine. Needs wine64, Xvfb, gcc-mingw-w64-x86-64 and
# Mesa. Without a graphics card and on x86-64, but with the same calls as inside the app.
set -euo pipefail
cd "$(dirname "$0")/.."
wine=${WINE:-$(command -v wine64 || echo /usr/lib/wine/wine64)}
home=$(mktemp -d)
game="$home/My Games/PoE" own="$home/box"
mkdir -p "$game" "$own" "$home/games"
run=(env -i "HOME=$home" "WINEPREFIX=$home/prefix" LC_ALL=C.UTF-8 WINEDEBUG=-all WINEDLLOVERRIDES=mscoree,mshtml= DISPLAY=:97 PATH=/usr/lib/wine:/usr/bin:/bin)
Xvfb :97 -screen 0 1280x720x24 >/dev/null 2>&1 &
screen=$!
# What the app does in the end, and Android when it needs the memory: everything ends at once.
exit_all() { "${run[@]}" "$(dirname "$wine")/wineserver" -k 2>/dev/null || "${run[@]}" /usr/lib/wine/wineserver64 -k 2>/dev/null || true; }
trap 'exit_all; kill $screen; rm -rf "$home"' EXIT
bash tools/build_helper.sh
x86_64-w64-mingw32-gcc -std=c11 -Os -s -Wall -Wextra -Werror -municode -mwindows -o "$game/Game.patched.exe" tests/stand_in_game.c -lgdi32 -lws2_32 -lwinmm
cp app/src/main/assets/watch.exe "$own"
status() { [ ! -e "$own/game.status" ] || tr -d '\r' <"$own/game.status"; }
# The app asks for the same kind of lock.
locked() { ! python3 -I -c 'import fcntl, sys; fcntl.lockf(open(sys.argv[1], "r+"), fcntl.LOCK_EX | fcntl.LOCK_NB)' "$own/game.lock" 2>/dev/null; }
fail() { echo "FAILED: $1"; ls -la "$own"; status; exit 1; }
# Waits up to $2 seconds for a status that starts with $1.
await() { for ((i = 0; i < $2 * 5; i++)); do case $(status) in $1*) return ;; esac; sleep 0.2; done; fail "no '$1' within $2 s"; }
begin() {
    printf '%s\n' "$1" >"$game/how.txt"
    rm -f "$own"/game.status "$game/started.txt"
    [ "${2:-}" = early ] && : >"$own/game.close" || rm -f "$own/game.close"
    (cd "$own" && "${run[@]}" "$wine" explorer /desktop=shell,1280x720 "Z:${own//\//\\}\\watch.exe" play 'D:\Path of Exile' >/dev/null 2>&1) &
}
# Nothing of ours may stay behind. The next start gets a new Wine, as in the app.
gone() { sleep 3; ! pgrep -xl 'watch[.]exe|Game[.]patched[.].*|winedbg[.]exe' || fail 'programs left'; exit_all; }

"${run[@]}" "$wine" wineboot -i >/dev/null 2>&1
# As the app does it: the game folder appears under a name of its own, wherever it is.
ln -s "$game" "$home/games/Path of Exile"
ln -sfn "$home/games" "$home/prefix/dosdevices/d:"
echo "It closes by itself"
begin 'for 14'; await run 60; await 'end 1' 40; gone
grep -q 'front=1' "$game/started.txt" && grep -q 'folder=D:\\Path of Exile' "$game/started.txt" && grep -q 'command="D:\\Path of Exile\\Game.patched.exe" --patching-server 127.0.0.1:12995' "$game/started.txt" ||
    fail "started $(cat "$game/started.txt")"
[[ $(status) =~ ^end\ 1[2-6]\ [0-9]+\ [0-9]+\ 00000000$ ]] || fail 'how long it ran, or how it ended'
echo "It is asked to close"
begin ''; await 'run 0' 30; sleep 2; locked || fail 'no lock'; : >"$own/game.close"; await end 6; gone; [ ! -e "$own/game.close" ] || fail 'the wish is still there'
! locked || fail 'the lock is still there'
echo "It stands still for a while, and that does not count"
all() { for it in /proc/[0-9]*; do ! grep -qzx "WINEPREFIX=$home/prefix" "$it/environ" 2>/dev/null || kill "-$1" "${it#/proc/}"; done; }
begin 'for 30'; await 'run 0' 30; sleep 3; all STOP; sleep 15; all CONT; await end 40; gone
[[ $(status) =~ ^end\ 1[3-7]\  ]] || fail 'how long it was played'
echo "Everything ends at once"
begin ''; await 'run 0' 30; locked || fail 'no lock'; exit_all; gone; case $(status) in run*) ;; *) fail 'who has said more?' ;; esac; ! locked || fail 'the lock is still there'
echo "It is asked before it is up"
begin '' early; await end 20; gone
echo "It does not listen"
begin deaf; await 'run 0' 30; : >"$own/game.close"; sleep 8; case $(status) in run*) ;; *) fail 'closed too early' ;; esac; await end 15; gone
echo "It crashes"
begin 'crash 3'; await crash 40; : >"$own/game.close"; await end 6; gone
echo "It starts itself anew"
# The time between the two does not count, so the first ten seconds can also be nine. From the third line on there is a word about the threads.
begin 'again 4'; await 'run [19]' 40
for ((i = 0; i < 80; i++)); do [[ $(status) =~ ^run\ [0-9]+\ [0-9]+\ [0-9]+\ [0-9]+$ ]] && break; sleep 0.5; done
[ $i -lt 80 ] || fail "no word about its threads: $(status)"
sleep 2; case $(status) in run*) ;; *) fail 'taken for an end' ;; esac; : >"$own/game.close"; await end 6; gone
echo "The test without the game"
# Runs the test with the given limit until it has written $2 into its result, and expects every fact after that.
check() {
    rm -f "$own"/check.txt "$own"/game.status
    (cd "$own" && "${run[@]}" "WINEDLLOVERRIDES=mscoree,mshtml=;d3d11=n,b" FEX_TSOENABLED=1 "$wine" explorer /desktop=shell,1280x720 "Z:${own//\//\\}\\watch.exe" check $1 >/dev/null 2>&1) &
    for ((i = 0; i < 600; i++)); do ! grep -q "^$2" "$own/check.txt" 2>/dev/null || break; sleep 0.2; done
    gone; tr -d '\r' <"$own/check.txt" | paste -sd ' '; [ ! -e "$own/game.status" ] || fail 'taken for a game'
    for fact in "${@:2}"; do grep -q "^$fact" "$own/check.txt" || fail "no $fact"; done
}
# An archive as large as the game's. It is a hole behind its first eight bytes.
printf '\x1c\0\0\0GGPK' >"$game/Content.ggpk"
truncate -s 70G "$game/Content.ggpk"
# The app leaves the numbers of the other cores and of a port, and answers there with what it gets.
echo '1 cool' >"$own/check.cores"
python3 -I -c 'if True:
    import socket, sys
    door = socket.create_server(("127.0.0.1", 0))
    open(sys.argv[1], "w").write(str(door.getsockname()[1]))
    caller = door.accept()[0]
    caller.sendall(caller.recv(4))' "$own/check.port" &
sleep 1
number='[1-9][0-9]*'
check '' stage=done net=0 data=0 device=0 picture=right layer=translated "frames=$number" 'ms=1[01][0-9][0-9][0-9]' vulkan= sound= \
    "cores=$number" "disk=$number" "flops=$number" "texels=$number" "calls=$number" ordered=1 "one=$number" "swapped=$number" "cool=$number" "four=$number"
grep -q '^end=' "$own/check.txt" && fail 'trouble without a reason'
wait $! || fail 'nobody has called'
# A driver that crashes, and one that never comes back.
for trouble in 'crash=*(volatile int *)self = 0' 'silence=Sleep(INFINITE)'; do
    echo "BOOL WINAPI DllMain(HINSTANCE self, DWORD why, void *more) { return self && (why || more); }
        __declspec(dllexport) long WINAPI D3D11CreateDeviceAndSwapChain(void) { HMODULE self = GetModuleHandleW(L\"d3d11.dll\"); (void)self; ${trouble#*=}; return 1; }" |
        x86_64-w64-mingw32-gcc -include windows.h -shared -s -o "$own/d3d11.dll" -x c -
    check 6 "end=${trouble%%=*}" stage=graphics data=0 net=10061   # Nobody is there any more.
done
# A game in many files has no archive, and one that cannot be opened is something else. The app may not have left a port.
rm "$game/Content.ggpk" "$own/check.port"
check 6 "end=silence" net='no port' data=none
mkdir "$game/Content.ggpk"
check 6 "end=silence" net='no port' data=5
rmdir "$game/Content.ggpk"
rm "$own/d3d11.dll"
echo "There is no game"
mv "$game/Game.patched.exe" "$game/gone.exe"; begin ''; await none 50; gone
echo "Result: passed"
