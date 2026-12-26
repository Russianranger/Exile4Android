#!/usr/bin/env bash
set -Eeuo pipefail
trap 'echo "ARM64 build failed on line $LINENO" >&2' ERR
test "$(uname -m)" = aarch64
repo=$PWD
work=$RUNNER_TEMP/e4-server
mkdir -p "$work/image" "$work/pwsh" out
commit=cb65496051c9b65a331479d50f30d3af6b6ff95a
test "$(git rev-parse HEAD:upstream/localexile)" = "$commit"
git submodule update --init --depth 1 -- upstream/localexile
test "$(git -C upstream/localexile rev-parse HEAD)" = "$commit"
curl --retry 3 -fLsS https://github.com/PowerShell/PowerShell/releases/download/v7.5.4/powershell-7.5.4-linux-arm64.tar.gz -o "$work/ps.tgz"
echo "4b32d4cb86a43dfb83d5602d0294295bf22fafbf9e0785d1aaef81938cda92f8  $work/ps.tgz" | sha256sum --check
tar xzf "$work/ps.tgz" -C "$work/pwsh"
chmod +x "$work/pwsh/pwsh"
export PATH="$work/pwsh:$PATH" DOTNET_CLI_TELEMETRY_OPTOUT=1
export E4_NODE=$(realpath "$(command -v node)")
test "$(node -p 'process.version+process.arch')" = v24.19.0arm64
export E4_NODE_LICENSE="$work/node-LICENSE"
curl --retry 3 -fsSL https://raw.githubusercontent.com/nodejs/node/v24.19.0/LICENSE -o "$E4_NODE_LICENSE"
test "$(git hash-object "$E4_NODE_LICENSE")" = "2842efa1288eef1de3a6778b5dd3519bc903308d"
echo '{"sdk":{"version":"10.0.405","rollForward":"disable"}}' >global.json
dotnet --info
test "$(dotnet --version)" = 10.0.405
test "$(dotnet --info | grep -c 'linux-arm64')" -ge 1
# Only adapt the release packaging in the isolated checkout.
python3 - <<'PY'
from pathlib import Path
p=Path('upstream/localexile/scripts/release/build-release.ps1')
s=p.read_text()
a=s.index("    $unpacked = Join-Path")
b=s.index("\n}\nelse {",a)
s=s[:a]+"""    Copy-Into $env:E4_NODE 'Tools/node/node'
    Copy-Into $env:E4_NODE_LICENSE 'app/licenses/node-LICENSE.txt'"""+s[b:]
s=s.replace("'linux-x64'", "'linux-arm64'")
p.write_text(s)
PY
pwsh -NoProfile -File upstream/localexile/scripts/release/build-release.ps1 -Version 0.2.0-foundation
mv upstream/localexile/artifacts/release/LocalExile "$work/image/"
cp packaging/server/{Dockerfile,probe.sh} "$work/image/"
(
 cd "$work/image/LocalExile"
 for f in LocalExile app/GameServer.{Auth,Gateway,Patch} app/GamePack Tools/node/node app/libe_sqlite3.so app/libcoreclr.so; do
   readelf -h "$f" | grep 'Machine:.*AArch64'
 done
 test -f app/Microsoft.AspNetCore.dll
 test -s Modules/Core/Game/bin/game.dll
)
docker build -t e4-server "$work/image"
docker run --rm --network none e4-server | tee out/server-check.txt
grep -q 'E4A:SERVER_OK' out/server-check.txt
# Start the real login, patch and game servers twice with the app's own script, and stop them the way it does.
docker create -i --name e4-session --network none -e HOME=/root -e TMPDIR=/tmp \
  -v "$repo/app/src/main/assets/server_session.sh:/session/server_session.sh:ro" \
  e4-server /bin/bash /session/server_session.sh test
if ! docker start -ai e4-session < <(sleep 1500) | tee "$work/session.txt" || ! grep -q 'E4A:SERVERS_OK' "$work/session.txt"; then
  docker cp e4-session:/session "$work/session"
  tail -n 60 "$work"/session/*.log
  exit 1
fi
cat "$work/session.txt" >> out/server-check.txt
docker rm e4-session
id=$(docker create e4-server)
docker export "$id" -o "$work/server.tar"
docker rm "$id"
python3 packaging/pack_root.py "$work/server.tar" out/exile-server-arm64.zip server
git -C upstream/localexile archive --prefix=localexile/ -o "$work/source.tar" HEAD
mkdir -p "$work/recipe"
cp packaging/server/{Dockerfile,build.sh,probe.sh} packaging/pack_root.py "$work/recipe/"
git -C upstream/localexile diff > "$work/recipe/linux-arm64.patch"
docker run --rm --network none e4-server cat /etc/e4a-packages.txt > "$work/recipe/packages.txt"
tar -rf "$work/source.tar" -C "$work" recipe
gzip -c "$work/source.tar" > out/exile-server-source.tar.gz
