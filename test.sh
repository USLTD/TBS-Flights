#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
javac -encoding UTF-8 -source 8 -target 8 -d "$TMP" app/src/main/java/ge/usltd/tbsflights/FlightLogic.java app/src/main/java/ge/usltd/tbsflights/UpdateFiles.java app/src/main/java/ge/usltd/tbsflights/Ui.java tests/FlightLogicTest.java tests/UpdateFilesTest.java
java -cp "$TMP" ge.usltd.tbsflights.FlightLogicTest
java -cp "$TMP" ge.usltd.tbsflights.UpdateFilesTest
