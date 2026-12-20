#!/bin/bash
set -euo pipefail
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$classes" app/src/main/java/io/github/russianranger/exile4android/ProfileStore.java tests/ProfileTest.java
java -cp "$classes" io.github.russianranger.exile4android.ProfileTest
