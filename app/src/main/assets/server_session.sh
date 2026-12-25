#!/bin/bash
# Runs in the server guest. Starts the login, patch and game servers, reports when each one is really up, and stops
# the game server the one way that saves: SIGINT to its own process, then its own line that says it saved.
#
#   test    two starts and stops with a disposable profile
#   check   names the version of the game in Client, which is the player's own folder
#   setup   prepares that folder and the permanent profile, then starts and stops the servers once
#   serve   the servers of a game, until the app says stop
#   undo    takes the changes of setup out of the player's folder again
#
# The app reads the fixed "E4A:" lines printed here, and LocalExile's own JSON lines during check and setup. Each server
# writes to its own file in /session.
# "stop" on standard input, or its end, stops the servers early in the same safe order.
set -u
export LC_ALL=C.UTF-8
session=${E4A_SESSION:-/session}
cd "${E4A_EXILE:-/opt/exile}" || exit 2

# Shared runtime settings
export DOTNET_ThreadPool_UnfairSemaphoreSpinLimit=0  # Idle pool threads sleep. Every spin would be a system call.
export DOTNET_gcServer=0                             # The patch server ships with the server collector switched on.
export DOTNET_GCRegionRange=800000000                # Reserve 32 GiB (hex). Android processes have 39-bit addresses.
export DOTNET_TieredPGO=0 DOTNET_PROCESSOR_COUNT=4 DOTNET_EnableDiagnostics=0
export DOTNET_hostBuilder__reloadConfigOnChange=false  # Else the patch server watches every folder below this one.

# Everything stays on loopback.
export Game_BIND=127.0.0.1 Game_GATEWAY_HOST=127.0.0.1
export Game_PATCH_TCP_PORT=12995 Game_PATCH_URL=http://127.0.0.1:18080  # Other Android apps like 8080.
export Game_LOGIN_PORT=20493 Game_AUTH_CONTROL_PORT=20495 Game_GATEWAY_PORT=6112
export Game_GATEWAY_ENTER=1               # Without it a client never enters its area.
export Game_SAVE_CHECKPOINT_SECONDS=15    # What a hard kill can cost. The server's default is 45.
export Game_PACKET_DUMPS=0

# Seconds. Host tests shorten these. The first start builds the game databases, so it gets ten minutes.
start_limit=${E4A_START_LIMIT:-600} save_limit=${E4A_SAVE_LIMIT:-60} settle=${E4A_SETTLE:-5} sample=${E4A_SAMPLE:-15}
declare -A pid=()
round=1
ready=
serving=
# The original login list belongs to the player's folder. A copy stays there, where it outlives the app.
original=data/gateway_list.original.txt kept=Client/LocalExile/gateway_list.original.txt

say() { printf 'E4A:%s\n' "$1"; }

# The time in $ms. No process is started: that is slow in the guest.
now() { ms=$((${EPOCHREALTIME/[^0-9]/} / 1000)); }

# Milliseconds since $1, in $took. Android may correct its clock meanwhile, and the app takes only sane numbers.
since() { now; took=$((ms - $1)); [ $took -ge 0 ] && [ $took -le 9999999 ] || took=0; }

alive() { [ -n "${pid[$1]-}" ] && kill -0 "${pid[$1]}" 2>/dev/null; }

has() { grep -qF -- "$2" "$session/$1-$round.log" 2>/dev/null; }

fail() {
    say "FAIL:$1:$2:${3:-0}"
    stop_all
    exit 1
}

# Before the player's session is up this gives up on it. Afterwards it is how a session ends.
cancel() {
    trap '' INT TERM HUP
    [ -z "$serving" ] || cost LOAD
    stop_all
    if [ -n "$serving" ]; then [ "$ready" = 1 ]; exit; fi
    say CANCELLED
    exit 3
}

# Waits up to $1 seconds for a line from the app.
pause() {
    local line rc
    read -r -t "$1" line
    rc=$?
    # Above 128 is the timeout. Any other failure means that the app closed its end.
    if [ $rc -le 128 ] && { [ $rc -ne 0 ] || [ "$line" = stop ]; }; then cancel; fi
}

launch() {
    local name=$1
    shift
    : >"$session/$name-$round.log"  # An older log must not count as this start's.
    # A background job ignores SIGINT until env resets it. env then becomes the server, so the process ID stays.
    env --default-signal=INT "$@" </dev/null >"$session/$name-$round.log" 2>&1 &
    pid[$name]=$!
}

# Its own log lines, not an open port: login listens before it can answer, and another process may own the port.
is_ready() {
    case $1 in
        auth) has auth 'instance control on 127.0.0.1:20495' && has auth 'login server on tcp/20493' ;;
        patch) has patch 'patching protocol on tcp/12995' ;;
        gateway) has gateway '[modules] loaded Game' && has gateway 'listening on 127.0.0.1:6112' ;;
        link) has gateway 'attached to Auth control channel' ;;
    esac
}

connects() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }

# Waits until each named part is up. Any server that has ended meanwhile is the failure to report.
await() {
    local name waiting=("$@") still looks=0
    while [ ${#waiting[@]} -gt 0 ]; do
        still=()
        for name in "${waiting[@]}"; do
            if is_ready "$name"; then
                since $began; say "UP:${name^^}:$took"
            else
                still+=("$name")
            fi
        done
        waiting=("${still[@]}")
        for name in "${!pid[@]}"; do
            alive "$name" && continue
            wait "${pid[$name]}"
            fail "${name^^}" EXIT $?
        done
        [ ${#waiting[@]} -gt 0 ] || break
        looks=$((looks + 1))
        [ $looks -lt $((start_limit * 2)) ] || fail "${waiting[0]^^}" TIMEOUT
        pause 0.5
    done
}

start_all() {
    local port began
    for port in 12995 18080 20493 20495 6112; do
        connects "$port" && fail PORTS BUSY "$port"
    done
    ready=
    now; began=$ms
    launch patch ./app/GameServer.Patch
    launch auth ./app/GameServer.Auth serve
    # The game server waits for the login server. Both build missing databases, and when they did so at the same time
    # one of them now and then stopped with "database schema has changed".
    await auth
    launch gateway ./app/GameServer.Gateway
    # The patch server tells the game this archive's checksum. With another one the game would try to patch itself.
    if [ -e Client/Game.patched.exe ]; then
        tool ./app/GameServer.Patch root-hash Client --repair --save >"$session/root-hash.log" 2>&1 || say CHECKSUM
    fi
    await patch gateway link
    connects 18080 || fail PATCH WEB
    ready=1
    since $began; say "READY:$round:$took"
}

# Adds the clock ticks (10 ms) that process $1 has used to $ticks.
used() {
    local line
    [ "$1" -gt 0 ] && read -r line <"/proc/$1/stat" || return 0
    set -- ${line##*) }
    ticks=$((ticks + ${12} + ${13}))
}

# Remembers what the servers and PRoot have used so far.
tally() {
    local name comm=
    ticks=0; for name in auth patch gateway; do used "${pid[$name]}"; done; server=$ticks
    ticks=0
    read -r comm <"/proc/$PPID/comm" 2>/dev/null
    case $comm in *proot*) used "$PPID" ;; esac
    tracer=$ticks
    now; measured=$ms
}

# What they cost since then: tenths of a millisecond of CPU per second, resident megabytes, and seconds.
cost() {
    local name was_server=$server was_tracer=$tracer began=$measured kb=0 key value rest
    tally
    [ $((ms - began)) -gt 0 ] || return
    for name in auth patch gateway; do
        while read -r key value rest; do
            [ "$key" = VmRSS: ] && kb=$((kb + value))
        done <"/proc/${pid[$name]}/status"
    done
    say "$1:$(((server - was_server) * 100000 / (ms - began))):$(((tracer - was_tracer) * 100000 / (ms - began))):$((kb / 1024)):$(((ms - began) / 1000))"
}

# With nobody connected.
measure() {
    pause "$settle"
    tally
    pause "$sample"
    cost IDLE
}

stop_all() {
    local name i began code=0 game=${pid[gateway]-} log=$session/gateway-$round.log before
    now; began=$ms
    if alive gateway; then
        before=$(wc -l <"$log")
        kill -INT "$game"
        for ((i = 0; i < save_limit * 4; i++)); do alive gateway || break; sleep 0.25; done
        if alive gateway; then
            say "FAIL:SAVE:TIMEOUT:0"
            kill -KILL "$game"
        fi
        wait "$game" 2>/dev/null
        code=$?
        if [ -n "$ready" ]; then
            since $began
            # The exit code says nothing: a failed save also ends with 0. Only what it says from here on counts, because
            # this save makes good for any that failed during the session.
            tail -n +$((before + 1)) "$log" >"$session/last-words.log"
            if grep -qF 'unsaved progress saved (the Gateway stopped)' "$session/last-words.log" &&
                ! grep -qE 'not saved|still pending|checkpoint (of .* )?failed' "$session/last-words.log"; then
                say "SAVED:$round:$took"
            else
                say "FAIL:SAVE:MISSING:$code"
                ready=lost
            fi
        fi
    fi
    # These two keep nothing in memory that needs saving.
    for name in auth patch; do alive "$name" && kill -TERM "${pid[$name]}"; done
    for ((i = 0; i < 20; i++)); do alive auth || alive patch || break; sleep 0.25; done
    for name in auth patch; do alive "$name" && kill -KILL "${pid[$name]}"; done
    pid=()
}

# Runs one of LocalExile's tools. They look for one value of the game in the servers' database first. A first start that
# was interrupted leaves that half-built, with the table but without the value, and they would fail. Without the database
# they take the value from the profile, as in the first setup.
tool() { Game_CLIENT_DB=data/none "$@"; }

# Prints the login list that the game would use, or fails if it has no rows. One that was cut off while it was written
# is empty in a Steam copy, and unreadable in an archive.
login_list() {
    local list
    list=$(tool ./app/GameServer.Patch gateway Client) && [[ $list == *\;*\;* ]] && printf '%s\n' "$list"
}

# Writes the original login list back into the game.
put_back() {
    [ ! -s $kept ] || cp $kept $original
    [ -s $original ] && tool ./app/GameServer.Patch gateway Client --restore
}

# The profile keeps the original list of one folder, $1. That of another folder is worth nothing here.
claim() {
    [ "$(cat data/client-folder 2>/dev/null)" != "$1" ] || return
    rm -f $original
    printf %s "$1" >data/client-folder
}

# The name of the account, if there is one.
account() { sqlite3 -readonly data/auth.db 'SELECT name FROM accounts LIMIT 1' 2>/dev/null; }

# The memory card may be pulled out next.
flush() {
    local file
    for file in $kept Client/{Game.exe,Game.patched.exe,Content.ggpk,gateway_list.txt,Bundles2/gateway_list.txt}; do
        [ ! -e "$file" ] || sync "$file"
    done
}

trap cancel INT TERM HUP
mkdir -p data Config logs Mods
case ${1-} in
    test)
        # Login reads its keys before anything else. Real ones come from the player's own client during setup. These
        # only fill the fields of this disposable profile, and no client could log in with them.
        [ -e data/login-keys.json ] || printf '%s\n' '{"dsaP":"17","dsaQ":"b","dsaG":"4","dsaY":"8","dsaX":"3","serverStaticPrivate":"5","clientStaticPublic":"9"}' >data/login-keys.json
        for round in 1 2; do
            say "START:$round"
            start_all
            [ $round -eq 1 ] || measure
            stop_all
            [ "$ready" = 1 ] || exit 1
        done
        say SERVERS_OK
        ;;
    check)
        # The player's folder is bound at Client. This only reads it.
        exec ./LocalExile check --json </dev/null
        ;;
    setup)
        # LocalExile's own setup, in the player's folder itself. $2 is the account to create, if there is none, $3 names
        # the folder. The app sends one line: the password, or nothing.
        IFS= read -r password
        claim "$3"
        if list=$(login_list); then
            # A list that does not lead to this device is the game's own. After an update it can be newer than the copy.
            [[ $list == *127.0.0.1:* ]] || rm -f $kept $original
        elif [ -s $kept ] || [ -s $original ]; then
            put_back || fail LIST EXIT $?
        fi
        [ ! -s $kept ] || cp $kept $original
        # An interrupted extraction leaves its unfinished file. The patched copy is always made anew: setup would judge
        # an old one by its date, and dates on a memory card can be off.
        rm -f data/game-files.zip.*.tmp Client/Game.patched.exe
        known=$(account)
        tool ./LocalExile setup --json --no-update-check ${2:+--account "$2"} --password-stdin <<<"$password"
        code=$?
        # The app has to know the name even if something failed after the account was made.
        name=$(account)
        [ -z "$name" ] || say "ACCOUNT:$name"
        [ $code -eq 0 ] || exit 1
        [ -s $kept ] || [ ! -s $original ] || { mkdir -p Client/LocalExile && cp $original $kept; }
        flush
        # LocalExile does not touch an account that exists. A password that comes with it is a new one.
        if [ -n "$known" ] && [ -n "$password" ]; then
            tool ./app/GameServer.Auth passwd "$known" "$password" || fail ACCOUNT EXIT $?
        fi
        # One start with the real keys and data builds the databases, and finds any problem before the first game.
        start_all
        stop_all
        [ "$ready" = 1 ] || exit 1
        say SETUP_OK
        ;;
    serve)
        [ -s Client/Game.patched.exe ] || fail CLIENT MISSING
        start_all
        serving=1
        tally
        # Which cores Android gives the servers. That decides much of what they cost.
        { cat /proc/$$/cgroup; grep Cpus_allowed_list "/proc/$$/status"; } >"$session/cores.log" 2>&1
        while :; do
            pause 5
            for name in auth patch gateway; do
                alive $name && continue
                wait "${pid[$name]}"
                fail "${name^^}" EXIT $?
            done
        done
        ;;
    undo)
        # $2 names the folder. The patched copy goes first: if this is cut off, no game starts any more, and undo can be
        # repeated.
        claim "$2"
        rm -f Client/Game.patched.exe
        lost=
        if ! list=$(login_list) || [[ $list == *127.0.0.1:* ]]; then
            # A game that was prepared on another device can come without its original list. Everything else still goes.
            if [ -s $kept ] || [ -s $original ]; then put_back || exit 1; else lost=1; fi
        fi
        # Game.exe is LocalExile's copy wherever the game's own program is beside it, also after that has been updated.
        # A small file of that name is only a launcher.
        for file in Client/PathOfExile.exe Client/PathOfExileSteam.exe; do
            if cmp -s Client/Game.exe $file || [ "$(stat -c %s $file 2>/dev/null || echo 0)" -ge 16777216 ]; then rm -f Client/Game.exe; fi
        done
        flush
        rm -f $kept $original data/client-folder
        say "UNDONE${lost:+:LIST_LOST}"
        ;;
    *)
        echo "usage: server_session.sh test | check | setup [account] <folder> | serve | undo <folder>" >&2
        exit 2
        ;;
esac
