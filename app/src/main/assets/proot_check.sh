#!/bin/sh
# A short workout for PRoot: files, links, pipes, child processes and a signal. The app runs it before it trusts
# PRoot's fast mode on this device. Nothing here is kept.
set -eu
dir=/session/proot-check
rm -rf "$dir"
mkdir "$dir"
cd "$dir"
printf exile >a
ln -s a link
i=0
while [ $i -lt 20 ]; do
    cat link >b
    cmp -s a b
    mv b c
    [ -s c ] && [ ! -e b ]
    rm c
    i=$((i + 1))
done
[ "$(printf '%s' one two | wc -c)" -eq 6 ]
code=0
(exit 7) || code=$?
[ $code -eq 7 ]
sh -c 'trap "echo caught >signal; exit 5" TERM; echo >waiting; while :; do sleep 0.05; done' &
child=$!
while [ ! -e waiting ]; do sleep 0.05; done
kill -TERM $child
code=0
wait $child || code=$?
[ $code -eq 5 ] && [ -s signal ]
cd /
rm -rf "$dir"
echo E4A:PROOT_OK
