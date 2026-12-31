#!/usr/bin/env bash
# Teaches an unpacked ARM64 server runtime one more version of the game: the stand-in that make_client.py makes.
# LocalExile takes a game only by its checksum, so without this no test could go through its real setup.
# The runtime of an older version needs the commit that it was made from, as the last argument.
set -euo pipefail
root=$(realpath "${1:?Pass the unpacked runtime}") exe=${2:?Pass the checksum of the game program} index=${3:?Pass the checksum of the index}
cd "$(dirname "$0")/.."
commit=${4:-$(jq -r .localexile delivery/server.json)}
[[ $commit =~ ^[0-9a-f]{40}$ ]]
source=$(mktemp -d)
trap 'rm -rf "$source"' EXIT
git -C upstream/localexile cat-file -e "$commit^{commit}" 2>/dev/null || git -C upstream/localexile fetch -q --depth 1 origin "$commit"
git -C upstream/localexile archive "$commit" | tar -x -C "$source"
cd "$source"
python3 - "$exe" "$index" <<'PY'
import sys
from pathlib import Path
file = Path('src/GameServer.Core/Protocol/ClientBuilds.cs')
text, start = file.read_text(), 'Allowed { get; } =\n    [\n'
assert text.count(start) == 1
file.write_text(text.replace(start, start + '''        new("3.29.3c", "stand-in for tests, build 0", "%s", 0x142feaed0,
            SteamIndexSha256: "%s"),
''' % tuple(sys.argv[1:])))
PY
dotnet publish src/LocalExile -c Release -r linux-arm64 --self-contained true -p:PublishSingleFile=true -p:DebugType=embedded -o out -v q -nologo
install -m 700 out/LocalExile "$root/opt/exile/LocalExile"
# Login, patch and extraction share this one library.
cp src/GameServer.Core/bin/Release/net10.0/GameServer.Core.dll "$root/opt/exile/app/GameServer.Core.dll"
