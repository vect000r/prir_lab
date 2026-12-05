#!/usr/bin/env bash
# Symulacja sprawdzarki: składa paczkę z Twoimi plikami w katalogu tymczasowym,
# kompiluje tak jak w poleceniu (mpiCC -O *.cpp) i porównuje wynik z wersją sekwencyjną.
# Użycie: tests/check_submission.sh [ścieżka_do_paczki]
#   domyślnie paczka: ~/Work/paczka

set -u

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PACZKA="${1:-$HOME/Work/paczka}"
INC="$ROOT/include/MPIDataProcessor.h"
SRC="$ROOT/src/MPIDataProcessor.cpp"

[[ -f "$INC" && -f "$SRC" ]] || { echo "Brak include/MPIDataProcessor.h lub src/MPIDataProcessor.cpp"; exit 1; }
[[ -d "$PACZKA" ]] || { echo "Brak katalogu paczki: $PACZKA"; exit 1; }

# 1. Pliki źródłowe: .cpp nie wolno includować
if grep -nE '#include *"[^"]*\.cpp"' "$INC" "$SRC"; then
  echo "BŁĄD: #include pliku .cpp (zabronione)"; exit 1
fi
# 2. Wypisywanie na terminal w klasie spowalnia program (ostrzeżenie, nie błąd)
if grep -nE 'cout|printf|cerr|puts' "$SRC" "$INC"; then
  echo "UWAGA: klasa wypisuje na terminal - usuń to przed oddaniem"
fi

TMP="$(mktemp -d)"
for V in seq mpi; do
  mkdir "$TMP/$V"
  cp "$PACZKA"/*.h "$PACZKA"/*.cpp "$INC" "$SRC" "$TMP/$V/"
done

if grep -q '#define __MPI_ON' "$TMP/mpi/Main.cpp"; then
  echo "UWAGA: Main.cpp ma '#define __MPI_ON' (literówka), kod sprawdza MPI_ON."
  echo "       Wariant 'mpi' poniżej włącza MPI przez zamianę na '#define MPI_ON'."
fi
sed -i 's/#define __MPI_ON/#define MPI_ON/' "$TMP/mpi/Main.cpp"

for V in seq mpi; do
  (cd "$TMP/$V" && mpiCC -O *.cpp -o prog) || { echo "KOMPILACJA ($V) NIEUDANA"; exit 1; }
done

# Referencja: wersja sekwencyjna (bez MPI_ON)
(cd "$TMP/seq" && mpirun --oversubscribe -np 1 ./prog) | grep 'Dana' > "$TMP/ref.txt"

status=0
for P in 2 3 4 7 16; do
  out=$(cd "$TMP/mpi" && timeout 300 mpirun --oversubscribe -np "$P" ./prog 2>&1)
  rc=$?
  got=$(printf '%s\n' "$out" | grep 'Dana')
  if (( rc != 0 )); then
    echo "P=$P: błąd uruchomienia (kod $rc)"; status=1
  elif [[ "$got" != "$(cat "$TMP/ref.txt")" ]]; then
    echo "P=$P: wartości różnią się od sekwencyjnych"; status=1
  else
    echo "P=$P: OK"
  fi
done

echo
echo "To tylko 2 komórki kontrolne. Pełny test: tests/run_tests.sh"
echo "Pliki tymczasowe: $TMP"
exit $status
