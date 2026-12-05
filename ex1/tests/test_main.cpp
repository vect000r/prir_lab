// Harness porównujący MPIDataProcessor z SequentialDataProcessor.
// Użycie: mpirun -np P ex1_test ROWS COLS STEPS [REPORT_EVERY] [frac|main]
//   frac (domyślnie) - wartości niecałkowite (wykrywa błędy marginesów)
//   main             - wartości row+col, jak w main.cpp
// Wynik: PASS/FAIL wypisany przez rank 0; kod wyjścia 0 = OK, 1 = błąd, 2 = zły argument.

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>

#include <mpi.h>

#include "BlockProcessor.h"
#include "DataProcessor.h"
#include "MPIDataProcessor.h"
#include "SequentialDataProcessor.h"
#include "SimpleBlockProcessor.h"

namespace {

double **allocMatrix(int rows, int cols) {
  double **m = new double *[rows];
  for (int r = 0; r < rows; ++r)
    m[r] = new double[cols]();
  return m;
}

void freeMatrix(double **m, int rows) {
  if (m == nullptr)
    return;
  for (int r = 0; r < rows; ++r)
    delete[] m[r];
  delete[] m;
}

void fillData(double **m, int rows, int cols, bool frac) {
  for (int r = 0; r < rows; ++r)
    for (int c = 0; c < cols; ++c)
      m[r][c] = frac ? std::fmod(r * 0.731 + c * 1.37, 10.0)
                     : static_cast<double>(r + c);
}

// Porównuje WSZYSTKIE komórki (równość dokładna). Zwraca liczbę różnic.
long long compareAll(double **expected, DataProcessor *actual, int rows,
                     int cols, int step, bool &printed) {
  long long bad = 0;
  for (int r = 0; r < rows; ++r)
    for (int c = 0; c < cols; ++c) {
      const double e = expected[r][c];
      const double a = actual->get(r, c);
      if (e != a) {
        if (!printed) {
          std::printf("  pierwsza różnica: krok %d, komórka [%d][%d], "
                      "oczekiwano %.17g, otrzymano %.17g\n",
                      step, r, c, e, a);
          printed = true;
        }
        ++bad;
      }
    }
  return bad;
}

} // namespace

int main(int argc, char **argv) {
  MPI_Init(&argc, &argv);
  int rank = 0;
  int size = 1;
  MPI_Comm_rank(MPI_COMM_WORLD, &rank);
  MPI_Comm_size(MPI_COMM_WORLD, &size);

  // Argumenty są identyczne we wszystkich procesach, więc walidacja nie
  // zakleszcza programu (wszystkie procesy wychodzą tak samo).
  if (argc < 4) {
    if (rank == 0)
      std::fprintf(stderr,
                   "Użycie: %s ROWS COLS STEPS [REPORT_EVERY] [frac|main]\n",
                   argv[0]);
    MPI_Finalize();
    return 2;
  }
  const int rows = std::atoi(argv[1]);
  const int cols = std::atoi(argv[2]);
  const int steps = std::atoi(argv[3]);
  const int every = (argc > 4) ? std::atoi(argv[4]) : std::max(1, steps);
  const bool frac = !(argc > 5 && std::strcmp(argv[5], "main") == 0);

  const bool valid = rows >= 3 && cols >= 3 && rows % 3 == 0 &&
                     cols % 3 == 0 && steps >= 0 && every >= 1;
  if (!valid) {
    if (rank == 0)
      std::fprintf(stderr, "Błędne argumenty: ROWS i COLS muszą być "
                           "wielokrotnościami 3 (>=3), STEPS>=0, REPORT>=1\n");
    MPI_Finalize();
    return 2;
  }

  SimpleBlockProcessor blockProcessor;  // obiekt lokalny: bez delete przez wskaźnik bazowy
  DataProcessor *mpi = new MPIDataProcessor();
  mpi->setBlockProcessor(&blockProcessor);

  // Jak w main.cpp: dane dużej tablicy ma tylko rank 0.
  double **mpiData = nullptr;
  double **refData = nullptr;
  DataProcessor *ref = nullptr;
  if (rank == 0) {
    mpiData = allocMatrix(rows, cols);
    refData = allocMatrix(rows, cols);
    fillData(mpiData, rows, cols, frac);
    fillData(refData, rows, cols, frac);
    mpi->setData(mpiData, rows, cols);

    ref = new SequentialDataProcessor();
    ref->setBlockProcessor(&blockProcessor);
    ref->setData(refData, rows, cols);
  }

  mpi->shareData();

  long long badCells = 0;
  bool printed = false;

  if (steps == 0) {
    // Sama tylko dystrybucja + zebranie: dane muszą wrócić nietknięte.
    mpi->collectData();
    if (rank == 0)
      badCells += compareAll(refData, mpi, rows, cols, 0, printed);
  }

  for (int done = 0; done < steps; done += every) {
    const int n = std::min(every, steps - done);
    if (rank == 0)
      ref->processData(n);
    mpi->processData(n);
    mpi->collectData();
    if (rank == 0)
      badCells += compareAll(refData, mpi, rows, cols, done + n, printed);
  }

  int failed = 0;
  if (rank == 0) {
    failed = badCells > 0 ? 1 : 0;
    const char *tag = failed ? "FAIL" : "PASS";
    std::printf("%s %dx%d P=%d steps=%d every=%d init=%s", tag, rows, cols,
                size, steps, every, frac ? "frac" : "main");
    if (failed)
      std::printf(" : błędnych komórek=%lld", badCells);
    std::printf("\n");
  }
  // Wszystkie procesy dostają ten sam wynik (np. do kodu wyjścia).
  MPI_Bcast(&failed, 1, MPI_INT, 0, MPI_COMM_WORLD);

  delete mpi;
  delete ref;
  freeMatrix(mpiData, rows);
  freeMatrix(refData, rows);

  MPI_Finalize();
  return failed;
}
