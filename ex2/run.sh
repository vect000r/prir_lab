#!/usr/bin/env bash
# Kompiluje i uruchamia symulator. Argumenty przekazywane do symulatora, np.:
#   ./run.sh --rows 21 --cols 41 --robots 6 --runs 20 --delay 1:5
#   ./run.sh --board test/boards/corridor.txt --show
set -euo pipefail
cd "$(dirname "$0")"
./build.sh >/dev/null
if grep -nE 'Thread\.sleep|\bsleep\(' RobotEscapeCoordinator.java; then
  echo "UWAGA: Thread.sleep jest zabronione w rozwiązaniu" >&2
fi
if grep -nE '^\s*package\s' RobotEscapeCoordinator.java; then
  echo "UWAGA: rozwiązanie nie może używać pakietów" >&2
fi
if grep -nE '\bstatic\b' RobotEscapeCoordinator.java; then
  echo "UWAGA: znaleziono 'static' - pola statyczne są zabronione" >&2
fi
exec java -cp out Simulator "$@"
