#!/bin/bash
# Compiles the app classes that have no Android calls, and their tests, into the given folder. Needs JDK 17 or newer.
set -euo pipefail
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -source 17 -target 17 -d "$1" \
    app/src/main/java/io/github/russianranger/exile4android/{Check,ClientFolder,Cores,Events,FrameRate,GameData,GameState,Guest,Inflate,LastSave,LocalGame,LoginList,Meter,ProfileStore,Prepared,Runner,RunLogs,RuntimeTest,SaveCheck,SaveCopies,ServerProgress,SessionList,SessionWatch,SetupProgress,Stop,Thermometer,Unpacking,Vitals,Windows,WorldLog,Zip}.java \
    tests/*.java
