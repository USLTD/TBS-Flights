#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
javac -encoding UTF-8 -source 8 -target 8 -d "$TMP" app/src/main/java/ge/usltd/tbsflights/FlightLogic.java tests/FlightLogicTest.java
java -cp "$TMP" ge.usltd.tbsflights.FlightLogicTest
