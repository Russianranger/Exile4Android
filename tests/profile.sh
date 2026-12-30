#!/bin/bash
# Host tests of the app's plain Java classes. No Android SDK needed, but sqlite3 and strace.
set -euo pipefail
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
bash tests/compile.sh "$classes"
for test in ProfileTest WineProgressTest ServerProgressTest RunLogsTest GuestTest RuntimeTestTest \
        SetupProgressTest SaveCopiesTest GameFolderTest GameDataTest WinlatorTest LoginListTest VitalsTest InflateTest; do
    java -cp "$classes" "io.github.russianranger.exile4android.$test"
done
