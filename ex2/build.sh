#!/usr/bin/env bash
# Kompilacja kodu prowadzącego, rozwiązania i symulatora (Java 25).
set -euo pipefail
cd "$(dirname "$0")"
rm -rf out && mkdir -p out
javac --release 25 -Xlint:all -d out src/*.java RobotEscapeCoordinator.java test/*.java
echo "OK -> out/"
