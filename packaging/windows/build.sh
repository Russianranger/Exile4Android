#!/usr/bin/env bash
set -Eeuo pipefail
trap 'echo "Windows build failed on line $LINENO" >&2' ERR
test "$(uname -m)" = aarch64
work=$RUNNER_TEMP/e4-windows
mkdir -p "$work/image/e4" "$work/download" out
sudo apt-get update -qq
sudo apt-get install -y --no-install-recommends gcc-mingw-w64-x86-64
python3 - "$work/download" <<'PY'
from pathlib import Path
import json,subprocess,sys
spec=json.loads(Path('resources/sources.lock.json').read_text())['wineFex']
for asset in spec['assets']:
    url='https://github.com/'+spec['source']+'/releases/download/'+spec['tag']+'/'+asset['name']
    subprocess.run(['curl','-fsSL','--retry','3',url,'-o',str(Path(sys.argv[1])/asset['name'])],check=True)
PY
python3 -B tools/check_baseline.py --runtime-dir "$work/download"
docker import "$work/download/client-runtime-arm64.tar.gz" e4-wine:local
cp "$work/download/"*source*.tar.gz out/
cp resources/eve/docs/licenses/mingw-w64-copyright.txt "$work/image/e4/"
x86_64-w64-mingw32-gcc -static-libgcc -O2 -Wall -shared packaging/windows/pad.c packaging/windows/pad.def -o "$work/image/e4/e4input.dll"
x86_64-w64-mingw32-gcc -static-libgcc -O2 -Wall packaging/windows/probe.c -ld3d11 -o "$work/image/e4/probe.exe"
x86_64-w64-mingw32-objdump -p "$work/image/e4/e4input.dll" | grep XInputGetState
x86_64-w64-mingw32-objdump -f "$work/image/e4/probe.exe" | grep pei-x86-64
cp -r resources/eve "$work/renderer"
(
 cd "$work/renderer"
 sed -i 's/debian:bookworm-slim/debian@sha256:898b9f95fe67a02cfcc6bf94ad4876c4294e434edc9052e858cb430c2af40ec5/' renderer-runtime/Dockerfile
 bash scripts/build-client-renderer.sh
)
cp "$work/renderer"/out/renderer-{corresponding-source.tar.gz,manifest.json} out/
mkdir "$work/image/renderer"
tar -xzf "$work/renderer/out/renderer-runtime.tar.gz" -C "$work/image/renderer"
cp "$work/image/renderer/dxvk/"*.dll "$work/image/e4/"
cp packaging/windows/probe.sh "$work/image/"
cp resources/uo/{client-runtime/Dockerfile,docs/DXVK-LICENSE} "$work/image/e4/"
cp resources/eve/THIRD_PARTY_NOTICES.md "$work/image/e4/"
docker build --pull=false --network=none -t e4-windows -f packaging/windows/Dockerfile "$work/image"
bash packaging/windows/ci-driver.sh "$work"
docker run --rm --network none --init -v "$work/software:/opt/software:ro" e4-windows /bin/bash /opt/probe.sh ci | tee out/windows-check.txt
grep -q 'E4A:WINDOWS_OK' out/windows-check.txt
id=$(docker create e4-windows)
docker export -o "$work/windows.tar" "$id"
docker rm "$id"
python3 packaging/pack_root.py "$work/windows.tar" out/exile-windows-arm64.zip windows
git archive --format=tar.gz -o out/probe-source.tar.gz HEAD packaging/windows packaging/pack_root.py resources/eve/renderer-runtime resources/eve/scripts resources/uo/client-runtime resources/uo/scripts/fetch-stable-fex.py
