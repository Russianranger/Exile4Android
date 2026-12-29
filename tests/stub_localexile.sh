#!/bin/sh
# Stands in for LocalExile's check and setup where the real one or a real game is missing: the same events, files, exit
# codes and order. The game is a few words in PathOfExile.exe and Content.ggpk.
event() { printf '{"schema":1,"event":%s}\n' "$1"; }
fail() { event "\"error\",\"code\":$1,\"kind\":\"$2\",\"message\":\"$3\""; exit "$1"; }
known() { grep -q 'stand-in 3.29.3c' Client/PathOfExile.exe 2>/dev/null || fail 3 Client 'Client/PathOfExile.exe (SHA-256 00) is another build of Path of Exile.'; }
step() { event "\"step\",\"id\":\"$1\",\"message\":\"$1 ...\""; }
mode=$1 account=
while [ $# -gt 0 ]; do [ "$1" = --account ] && account=$2; shift; done
if [ "$mode" = check ]; then
    known
    event '"value","name":"client","value":"Client/PathOfExile.exe is the 3.29.3c client (stand-in for tests, build 0)"'
    exit 0
fi
step client-check
known
cp Client/PathOfExile.exe Client/Game.exe
step extract
if [ ! -s data/game-files.zip ]; then
    event '"progress","id":"extract","message":"[1/1] game-pack (data\\game-files.zip missing) ...","current":0,"total":1'
    head -c 3000000 /dev/zero >data/game-files.zip.1234.tmp
    [ ! -e Client/slow ] || sleep 7777
    mv data/game-files.zip.1234.tmp data/game-files.zip
    echo '{"HncMask":"00"}' >data/client-constants.json
    echo '{"game-pack":{"version":11}}' >data/extract-stamps.json
fi
step keys
[ -s data/login-keys.json ] || echo '{"dsaP":"17"}' >data/login-keys.json
# The real one judges an existing copy by its date.
[ Client/Game.patched.exe -nt Client/Game.exe ] || { cat Client/Game.exe; echo patched; } >Client/Game.patched.exe
step account
if [ ! -s data/characters.db ]; then
    [ -n "$account" ] || fail 7 NeedsInput 'no account yet'
    IFS= read -r password
    [ ${#password} -ge 4 ] || fail 2 Usage '[auth] exile: WeakPassword'
    # As far as the app and its script look into them. The real ones are of this strict kind too, which Android 13 cannot read.
    sqlite3 data/auth.db 'PRAGMA journal_mode=WAL' 'CREATE TABLE accounts(id TEXT PRIMARY KEY, name TEXT NOT NULL UNIQUE, account TEXT NOT NULL) STRICT' \
        "INSERT INTO accounts VALUES('id of $account', '$account', '{}')" >/dev/null || fail 1 Internal 'no accounts'
    sqlite3 data/characters.db 'PRAGMA journal_mode=WAL' 'CREATE TABLE account_characters(id TEXT PRIMARY KEY, account_id TEXT NOT NULL, name TEXT NOT NULL UNIQUE) STRICT' \
        'CREATE TABLE sessions(what TEXT NOT NULL) STRICT' "INSERT INTO account_characters VALUES('1', 'id of $account', 'Someone')" >/dev/null || fail 1 Internal 'no characters'
fi
step login-list
# The real one would change the list itself. The app has to have done that before.
tr -d '\000' <Client/Content.ggpk | grep -q ';127.0.0.1:20493;' || fail 3 Client 'the login list still leads elsewhere'
event '"done","message":"setup finished; start the game with LocalExile.exe"'
