#!/usr/bin/env bash
# The start script and the helper beside a stand-in game, in a real Wine. Needs wine64, Xvfb, gcc-mingw-w64-x86-64, Mesa and
# a JDK. Without a graphics card and on x86-64, but with the same calls as inside Winlator.
set -euo pipefail
cd "$(dirname "$0")/.."
wine=${WINE:-$(command -v wine64 || echo /usr/lib/wine/wine64)}
home=$(mktemp -d)
game="$home/My Games/PoE" own="$home/My Games/PoE/LocalExile"
mkdir -p "$game" "$home/classes"
run=(env -i "HOME=$home" "WINEPREFIX=$home/prefix" LC_ALL=C.UTF-8 WINEDEBUG=-all WINEDLLOVERRIDES=mscoree,mshtml= DISPLAY=:97 PATH=/usr/lib/wine:/usr/bin:/bin)
Xvfb :97 -screen 0 1280x720x24 >/dev/null 2>&1 &
screen=$!
# What Winlator does with its own Exit: everything ends at once.
exit_all() { "${run[@]}" "$(dirname "$wine")/wineserver" -k 2>/dev/null || "${run[@]}" /usr/lib/wine/wineserver64 -k 2>/dev/null || true; }
trap 'exit_all; kill $screen; rm -rf "$home"' EXIT
bash tools/build_helper.sh
x86_64-w64-mingw32-gcc -std=c11 -Os -s -Wall -Wextra -Werror -municode -mwindows -o "$game/Game.patched.exe" tests/stand_in_game.c -lgdi32 -lws2_32 -lwinmm
bash tests/compile.sh "$home/classes" 2>/dev/null
prepare() { java -cp "$home/classes" io.github.russianranger.exile4android.WinlatorTest prepare "$game" "$1"; }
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
    (cd "$own" && "${run[@]}" "$wine" explorer /desktop=shell,1280x720 cmd /c "Z:${own//\//\\}\\${script:-start.cmd}" >/dev/null 2>&1) &
}
# Nothing of ours may stay behind.
gone() { sleep 3; ! pgrep -xl 'watch[.]exe|Game[.]patched[.].*|winedbg[.]exe' || fail 'programs left'; }

"${run[@]}" "$wine" wineboot -i >/dev/null 2>&1
prepare dx11
echo "It closes by itself"
begin 'for 14'; await run 60; await 'end 1' 40; gone
grep -q 'front=1' "$game/started.txt" && grep -q 'device_type=DirectX11' "$game/started.txt" && grep -q 'patching-server 127.0.0.1:12995' "$game/started.txt" || fail "started $(cat "$game/started.txt")"
grep -qx $'dx11\r' "$own/settings.applied" || fail 'settings not in place'
[[ $(status) =~ ^end\ 1[2-6]\ [0-9]+\ [0-9]+\ 00000000$ ]] || fail 'how long it ran, or how it ended'
# What the game has made of its settings goes to the app, and the login in the same file does not.
printf '[LOGIN]\r\naccount=somebody\r\n[SOUND]\r\nmute=true\r\n' >>"$(ls "$home"/prefix/drive_c/users/*/Documents/"My Games/Path of Exile/production_Config.ini" | head -1)"
echo "It is asked to close"
begin ''; await 'run 0' 30; sleep 2; locked || fail 'no lock'; : >"$own/game.close"; await end 6; gone; [ ! -e "$own/game.close" ] || fail 'the wish is still there'
[ "$(tr -d '\r' <"$own/game.settings" | grep -c -x -e device_type=DirectX11 -e renderer_type=DirectX11 -e networking_type=lockstep -e mute=true)" = 4 ] || fail "settings $(cat "$own/game.settings")"
! grep -q -e LOGIN -e somebody -e GENERAL "$own/game.settings" || fail 'too much of the settings'
! locked || fail 'the lock is still there'
echo "Winlator ends everything"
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
echo "Another program is still open"
# Winlator closes after the last program that began later than its own starter. Here two copies of the stand-in play them.
mkdir "$home/side"; cp "$game/Game.patched.exe" "$home/side/winhandler.exe"; cp "$game/Game.patched.exe" "$home/side/other.exe"
for others in other.exe ''; do
    printf 'cd ..\\..\\..\\side\r\n' >"$own/beside.cmd"
    for program in winhandler.exe $others; do printf 'start "" %s\r\n' $program; done >>"$own/beside.cmd"
    printf 'cd /d "%%~dp0"\r\n"%%~dp0start.cmd"\r\n' >>"$own/beside.cmd"
    script=beside.cmd begin 'for 3'; await end 40; [ -z "$others" ] || sleep 10; gone
    [ "$(tr -d '\r' 2>/dev/null <"$own/watch_left.log")" = "$others" ] || fail "still open: $(cat "$own/watch_left.log")"
    exit_all
done
rm "$own/beside.cmd"
echo "The player's own settings"
prepare keep; rm -rf "$home"/prefix/drive_c/users/*/Documents
begin 'for 5'; await end 40; gone; grep -q 'settings=no' "$game/started.txt" || fail 'settings of ours'
echo "The test without the game"
# Runs $1 until it has written $2 into its result, and expects every fact after that.
check() {
    rm -f "$own"/check.txt "$own"/game.status
    (cd "$own" && "${run[@]}" "WINEDLLOVERRIDES=mscoree,mshtml=;d3d11=n,b" FEX_TSOENABLED=1 "$wine" explorer /desktop=shell,1280x720 cmd /c "$1" >/dev/null 2>&1) &
    for ((i = 0; i < 600; i++)); do ! grep -q "^$2" "$own/check.txt" 2>/dev/null || break; sleep 0.2; done
    gone; tr -d '\r' <"$own/check.txt" | paste -sd ' '; [ ! -e "$own/game.status" ] || fail 'taken for a game'
    for fact in "${@:2}"; do grep -q "^$fact" "$own/check.txt" || fail "no $fact"; done
}
# An archive as large as the game's. It is a hole behind its first eight bytes.
printf '\x1c\0\0\0GGPK' >"$game/Content.ggpk"
truncate -s 70G "$game/Content.ggpk"
# The app leaves the number of a port, and answers there with what it gets.
python3 -I -c 'if True:
    import socket, sys
    door = socket.create_server(("127.0.0.1", 0))
    open(sys.argv[1], "w").write(str(door.getsockname()[1]))
    caller = door.accept()[0]
    caller.sendall(caller.recv(4))' "$own/check.port" &
sleep 1
number='[1-9][0-9]*'
check "Z:${own//\//\\}\\check.cmd" stage=done net=0 data=0 device=0 picture=right layer=translated "frames=$number" 'ms=1[01][0-9][0-9][0-9]' vulkan= sound= \
    "cores=$number" "disk=$number" "flops=$number" "texels=$number" "calls=$number" ordered=1 "one=$number" "swapped=$number" "cool=$number" "four=$number"
grep -q '^end=' "$own/check.txt" && fail 'trouble without a reason'
wait $! || fail 'nobody has called'
# A driver that crashes, and one that never comes back.
for trouble in 'crash=*(volatile int *)self = 0' 'silence=Sleep(INFINITE)'; do
    echo "BOOL WINAPI DllMain(HINSTANCE self, DWORD why, void *more) { return self && (why || more); }
        __declspec(dllexport) long WINAPI D3D11CreateDeviceAndSwapChain(void) { HMODULE self = GetModuleHandleW(L\"d3d11.dll\"); (void)self; ${trouble#*=}; return 1; }" |
        x86_64-w64-mingw32-gcc -include windows.h -shared -s -o "$own/d3d11.dll" -x c -
    check "start watch.exe check 6" "end=${trouble%%=*}" stage=graphics data=0 net=10061   # Nobody is there any more.
done
# A game in many files has no archive, and one that cannot be opened is something else. The app may not have left a port.
rm "$game/Content.ggpk" "$own/check.port"
check "start watch.exe check 6" "end=silence" net='no port' data=none
mkdir "$game/Content.ggpk"
check "start watch.exe check 6" "end=silence" net='no port' data=5
rmdir "$game/Content.ggpk"
rm "$own/d3d11.dll"
echo "There is no game"
mv "$game/Game.patched.exe" "$game/gone.exe"; begin ''; await none 50; gone
echo "Result: passed"
