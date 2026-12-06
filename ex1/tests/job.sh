#!/bin/bash
#SBATCH -p MPI
#SBATCH -N 2
#SBATCH --ntasks=12
#SBATCH --time=00:02:00
#SBATCH -J prir_ex1
#SBATCH -o %x_%j.out

set -u
cd "$SLURM_SUBMIT_DIR" || exit 1

LAUNCH="mpirun -np ${SLURM_NTASKS}"

mpiCC -O -DMPI_ON Main.cpp DataProcessor.cpp SequentialDataProcessor.cpp \
      SimpleBlockProcessor.cpp MPIDataProcessor.cpp -o prog || { echo "BUILD prog FAILED"; exit 1; }
mpiCC -O test_main.cpp DataProcessor.cpp SequentialDataProcessor.cpp \
      SimpleBlockProcessor.cpp MPIDataProcessor.cpp -o test || { echo "BUILD test FAILED"; exit 1; }

for args in "3 3 0 1 frac" "9 9 1 1 frac" "99 6 7 3 frac" "30 27 2 2 main" "300 180 7 1 frac"; do
  echo "== test $args"
  $LAUNCH ./test $args || { echo "TEST FAILED: $args"; exit 1; }
done

echo "== benchmark (ntasks=$SLURM_NTASKS)"
start=$(date +%s.%N)
$LAUNCH ./prog || { echo "BENCHMARK FAILED"; exit 1; }
end=$(date +%s.%N)
awk -v a="$start" -v b="$end" 'BEGIN { printf "czas calkowity: %.3f s\n", b - a }'
