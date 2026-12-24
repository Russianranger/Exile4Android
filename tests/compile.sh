#!/bin/bash
# Compiles the app classes that have no Android calls, and their tests, into the given folder. Needs JDK 17 or newer.
set -euo pipefail
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -source 17 -target 17 -d "$1" \
    app/src/main/java/io/github/russianranger/exile4android/{Events,Guest,ProfileStore,RunLogs,RuntimeTest,ServerProgress,WineProgress}.java \
    tests/*.java
