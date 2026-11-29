#!/bin/sh
# Usage: ./run.sh AwtFirst|FxFirst
#
# Needs a JDK 17+ with JavaFX (e.g. BellSoft Liberica "Full" JDK). With a plain JDK, download the JavaFX SDK
# for macOS and set PATH_TO_FX to its lib directory, e.g. PATH_TO_FX=~/javafx-sdk-21/lib ./run.sh FxFirst
set -e
cd "$(dirname "$0")"
MAIN=${1:?Usage: $0 AwtFirst|FxFirst}

FX_OPTS=""
if [ -n "$PATH_TO_FX" ]; then
  FX_OPTS="--module-path $PATH_TO_FX --add-modules javafx.controls,javafx.swing"
fi

rm -rf out
javac $FX_OPTS -d out src/menutest/*.java
exec java $FX_OPTS -cp out "menutest.$MAIN"
