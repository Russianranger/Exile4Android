#!/bin/bash
set -euo pipefail
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -d "$classes" app/src/main/java/io/github/russianranger/exile4android/{ProfileStore,WineProgress}.java tests/{ProfileTest,WineProgressTest}.java
java -cp "$classes" io.github.russianranger.exile4android.ProfileTest
java -cp "$classes" io.github.russianranger.exile4android.WineProgressTest
