#!/usr/bin/env bash
# Buduje ex1_test i uruchamia macierz przypadków (P x kształty x kroki).
# Użycie: tests/run_tests.sh [--quick]
#   --quick  mniej procesów i kształtów (szybki sprawdzian)
# Szczegóły błędnych przypadków: build/test_fail.log

set -u

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BUILD="$ROOT/build"
BIN="$BUILD/ex1_test"
LOG="$BUILD/test_fail.log"
QUICK=0
[[ "${1:-}" == "--quick" ]] && QUICK=1

PROCS=(2 3 4 5 7 8 12 16)
SHAPES=("3 3" "3 30" "30 3" "9 9" "3 3000" "3000 3" "30 27" "21 48"
        "300 180" "99 6" "48 48")
if (( QUICK )); then
  PROCS=(2 3 5 16)
  SHAPES=("3 3" "3 30" "30 3" "21 48" "99 6")
fi

cmake -S "$ROOT" -B "$BUILD" -DCMAKE_BUILD_TYPE=Release >/dev/null || {
  echo "Błąd konfiguracji cmake"; exit 1; }
if ! cmake --build "$BUILD" --target ex1_test -j >"$BUILD/test_build.log" 2>&1; then
  echo "BUILD FAILED - pełny log: $BUILD/test_build.log"
  tail -n 25 "$BUILD/test_build.log"
  exit 1
fi

mkdir -p "$BUILD"
: > "$LOG"
pass=0
total=0
failures=()

run_case() {
  local P=$1 R=$2 C=$3 S=$4 E=$5 I=$6
  local out rc
  out=$(timeout 60 mpirun --oversubscribe -np "$P" "$BIN" "$R" "$C" "$S" "$E" "$I" 2>&1)
  rc=$?
  total=$((total + 1))
  if (( rc == 0 )); then
    pass=$((pass + 1))
    printf '.'
  else
    local why="kod=$rc"
    (( rc == 124 )) && why="TIMEOUT (możliwe zakleszczenie)"
    failures+=("P=$P ${R}x${C} steps=$S every=$E init=$I ($why)
      odtworzenie: mpirun --oversubscribe -np $P build/ex1_test $R $C $S $E $I")
    printf 'F'
    { echo "== P=$P ${R}x${C} steps=$S every=$E init=$I ($why)"; echo "$out"; echo; } >> "$LOG"
  fi
}

for P in "${PROCS[@]}"; do
  for SH in "${SHAPES[@]}"; do
    read -r R C <<< "$SH"
    run_case "$P" "$R" "$C" 0 1 frac   # tylko dystrybucja + zebranie
    run_case "$P" "$R" "$C" 1 1 frac   # jeden krok (wykrywa brak wymiany marginesów)
    run_case "$P" "$R" "$C" 2 2 main   # dwa kroki, wartości jak w main.cpp
    run_case "$P" "$R" "$C" 7 1 frac   # wiele kroków, raport co krok
    run_case "$P" "$R" "$C" 7 3 frac   # wiele kroków, raport co 3
  done
done

echo
echo "Wynik: $pass/$total przypadków zaliczonych"
if (( ${#failures[@]} > 0 )); then
  printf '  - %s\n' "${failures[@]}"
  echo "Szczegóły w: $LOG"
  exit 1
fi
echo "Wszystko OK."
