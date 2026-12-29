#!/usr/bin/env bash
# Packs a small x86_64 server runtime for the emulator: real shell tools and SQLite, stand-in servers, no .NET.
set -euo pipefail
cd "$(dirname "$0")/.."
docker build --platform linux/amd64 -t e4-guest -f - tests <<'EOF'
FROM debian:trixie-slim
COPY stub_server.pl /opt/
COPY stub_localexile.sh /opt/exile/LocalExile
RUN apt-get update -q && apt-get install -qy --no-install-recommends sqlite3
RUN mkdir -p /opt/exile/app /opt/exile/data/schema && cd /opt/exile/app \
 && for name in Auth Patch Gateway; do \
      printf '#!/bin/sh\nexec perl /opt/stub_server.pl %s "$@"\n' "$(echo $name | tr A-Z a-z)" > GameServer.$name; done \
 && chmod 755 GameServer.* \
 && printf '%s\n' '#!/bin/sh' '# Hangs, daemon included, when a test asks for it.' \
      'if [ -e /opt/hang ]; then setsid sleep 7777 & sleep 7777; fi' \
      'for step in ARM64 BUILDS MISSING_CLIENT_REJECTED NODE SQLITE SERVER_OK; do echo E4A:$step; done' > /opt/probe.sh
EOF
id=$(docker create e4-guest)
files=$(mktemp -d)
docker export "$id" | tar -x --exclude='dev/*' -C "$files"
docker rm "$id"
# Android does not let an app create hard links.
tar -c --hard-dereference -f "${1:?Pass the tar file to write}" -C "$files" .
