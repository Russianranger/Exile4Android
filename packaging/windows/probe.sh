#!/bin/bash
set -eu
export DISPLAY=:9 WINEPREFIX=/prefix WINEDEBUG=-all,err+all WINEDLLOVERRIDES="winemenubuilder,mshtml,mscoree="
export FEX_DISABLETELEMETRY=1 WINEESYNC=0 WINEFSYNC=0 DXVK_LOG_PATH=/session
export XDG_RUNTIME_DIR=/tmp/xrun
mkdir -p "$XDG_RUNTIME_DIR" /session /prefix
chmod 700 "$XDG_RUNTIME_DIR"
wine=/opt/wine/bin/wine
Xtigervnc :9 -geometry 640x360 -depth 24 -rfbport -1 -SecurityTypes None -nolisten tcp -ac >/tmp/display.log 2>&1 &
screen=$!
trap '/opt/wine/bin/wineserver -k || true; kill "$screen" || true' EXIT
sleep 2
kill -0 "$screen"
echo E4A:DISPLAY
timeout 150 "$wine" wineboot -u
cd /opt/e4
rc=0
timeout 60 "$wine" probe.exe check || rc=$?
test "$rc" = 37
echo E4A:X64
if [ "$1" = ci ]; then
    python3 -c "import struct;open('/session/pad.bin','wb').write(struct.pack('<IHBBhhhh',42,4096,0,0,16384,0,0,0))"
    export LIBGL_ALWAYS_SOFTWARE=1
    # Use the same x64 DXVK DLLs on the runner with its software Vulkan ICD.
    export WINEDLLOVERRIDES="d3d11,dxgi=n;$WINEDLLOVERRIDES"
    export VK_ICD_FILENAMES="$(find /usr/share/vulkan/icd.d -name 'lvp*.json' -print -quit)"
    test -s "$VK_ICD_FILENAMES"
    mode=quick
else
    test -c /dev/kgsl-3d0 || { echo E4A:NO_KGSL; exit 11; }
    export VK_ICD_FILENAMES=/opt/renderer/turnip_icd.json MESA_VK_WSI_DEBUG=sw
    export WINEDLLOVERRIDES="d3d11,dxgi=n;$WINEDLLOVERRIDES"
    mode=normal
fi
echo E4A:D3D11
timeout 120 "$wine" probe.exe "$mode" || {
    rc=$?
    if [ "$1" = ci ]; then tail -100 /session/probe_*.log || true; fi
    exit "$rc"
}
python3 - "$1" <<'PY'
from pathlib import Path
import sys,struct
data=Path('/session/screen.bin').read_bytes()
seq,n,pad,btn,ms=struct.unpack_from('<5I',data)
if len(data)!=230432 or seq!=n*2 or n!=(24 if sys.argv[1]=='ci' else 480):raise SystemExit('frame sequence error')
row=data[32+320*4*60:32+320*4*61]
if len(set(row[i:i+4] for i in range(0,len(row),4)))<2: raise SystemExit('single colour frame')
if sys.argv[1]=='ci' and (pad,btn)!=(1,4096):raise SystemExit('pad bridge')
if Path('/session/click.raw').stat().st_size!=3840:raise SystemExit('audio fixture')
if pad:print('E4A:PAD')
if sys.argv[1]!='ci':
    log=Path('/session/probe_d3d11.log').read_text(errors='ignore') if Path('/session/probe_d3d11.log').exists() else ''
    names=' '.join(p.read_text(errors='ignore')[:50000] for p in Path('/session').glob('*dxgi.log'))+log
    if not any(s in names.lower() for s in ('adreno','turnip','fd740','fd830')):raise SystemExit("No hardware GPU marker")
    print('E4A:ADRENO')
print('E4A:WINDOWS_OK')
PY
