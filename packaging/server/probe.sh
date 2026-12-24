#!/bin/sh
# Run in an isolated profile. No client access and no listener sockets.
set -eu
export DOTNET_EnableDiagnostics=0 DOTNET_PROCESSOR_COUNT=4 DOTNET_gcServer=0
# Reserve 32 GiB of addresses (hex). An Android process has 39 bits in all. This is no limit on memory use.
export DOTNET_GCRegionRange=800000000
export Game_AUTH_DB=/session/auth.db Game_CHARACTERS_DB=/session/characters.db
cd /opt/exile
test "$(uname -m)" = aarch64
echo E4A:ARM64
./LocalExile builds --json > /session/builds.jsonl
test "$(grep -c '"event":"build"' /session/builds.jsonl)" = 3
for n in 327984 328126 328228; do grep -q "$n" /session/builds.jsonl; done
echo E4A:BUILDS
code=0
./LocalExile check --client /session/absent --json > /session/missing.jsonl || code=$?
test "$code" = 3
grep -q '"event":"error"' /session/missing.jsonl
echo E4A:MISSING_CLIENT_REJECTED
test "$(Tools/node/node -p 'process.arch')" = arm64
(cd Tools/ooz && ../node/node --input-type=module -e 'await import("ooz-wasm")')
echo E4A:NODE
# Exercise the published Auth executable, Microsoft.Data.Sqlite, the native SQLite
# provider and both upstream schemas. Only disposable validation DBs are used.
./app/GameServer.Auth accounts >/session/auth-check.txt
test -s "$Game_CHARACTERS_DB" && test -s "$Game_AUTH_DB"
for file in "$Game_CHARACTERS_DB" "$Game_AUTH_DB"; do
    test "$(sqlite3 "$file" 'PRAGMA integrity_check;')" = ok
done
test "$(sqlite3 /session/scratch.db 'CREATE TABLE IF NOT EXISTS t(i);DELETE FROM t;INSERT INTO t VALUES(42);SELECT i FROM t;')" = 42
echo E4A:SQLITE
echo E4A:SERVER_OK
