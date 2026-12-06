#!/usr/bin/env bash
# Benchmark na rozmiarach z main.cpp (3300x1800, 500 kroków):
# czas wersji sekwencyjnej (build/ex1) i MPI (build/ex1_mpi) dla różnych P.
# Sprawdza też, czy wypisane wartości (0,0) i (100,100) są takie same.
# Użycie: tests/bench.sh            (domyślnie P = 1 2 4 6 8 12)
#         PROCS="1 2 4" tests/bench.sh

set -u

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BUILD="$ROOT/build"
PROCS="${PROCS:-1 2 4 6 8 12}"

cmake -S "$ROOT" -B "$BUILD" -DCMAKE_BUILD_TYPE=Release >/dev/null || exit 1
cmake --build "$BUILD" --target ex1 ex1_mpi -j >"$BUILD/bench_build.log" 2>&1 || {
  echo "BUILD FAILED - zobacz $BUILD/bench_build.log"; exit 1; }

now() { date +%s.%N; }
elapsed() { awk -v a="$1" -v b="$2" 'BEGIN { printf "%.3f", b - a }'; }

SEQ_OUT="$(mktemp)"
t0=$(now)
"$BUILD/ex1" > "$SEQ_OUT"
t1=$(now)
T_SEQ=$(elapsed "$t0" "$t1")
grep 'Dana' "$SEQ_OUT" > "$SEQ_OUT.dana"

printf '%4s %10s %10s  %s\n' "P" "czas[s]" "przysp." "zgodność"
printf '%4s %10s %10s  %s\n' "seq" "$T_SEQ" "1.00" "-"

for P in $PROCS; do
  OUT="$(mktemp)"
  t0=$(now)
  mpirun --oversubscribe -np "$P" "$BUILD/ex1_mpi" > "$OUT" 2>&1
  rc=$?
  t1=$(now)
  T=$(elapsed "$t0" "$t1")
  if (( rc != 0 )); then
    printf '%4s %10s %10s  %s\n' "$P" "$T" "-" "BŁĄD uruchomienia (kod $rc)"
  else
    grep 'Dana' "$OUT" > "$OUT.dana"
    if cmp -s "$SEQ_OUT.dana" "$OUT.dana"; then ZG="OK"; else ZG="RÓŻNE WARTOŚCI"; fi
    SPEED=$(awk -v s="$T_SEQ" -v t="$T" 'BEGIN { if (t > 0) printf "%.2f", s / t; else print "-" }')
    printf '%4s %10s %10s  %s\n' "$P" "$T" "$SPEED" "$ZG"
  fi
  rm -f "$OUT" "$OUT.dana"
done

rm -f "$SEQ_OUT" "$SEQ_OUT.dana"
