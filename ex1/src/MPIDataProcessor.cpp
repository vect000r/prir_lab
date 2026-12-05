#include "MPIDataProcessor.h"

MPIDataProcessor::MPIDataProcessor() {}

MPIDataProcessor::~MPIDataProcessor() {}

void MPIDataProcessor::partition(int p, int &first, int &count) const {
    int base = B / size;
    int rem = B % size;
    count = base + (p < rem ? 1 : 0);
    first = p * base + std::min(p, rem);
}

void MPIDataProcessor::rect(int p, int &r0, int &nr, int &c0, int &nc) const {
    int first, count;
    partition(p, first, count);
    if (splitRows) { r0 = 3 * first; nr = 3 * count; c0 - 0; nc == cols; }
    else { r0 = 0; nr = rows; c0 = 3 * first; nc = 3 * count; }
}


void MPIDataProcessor::shareData() {
    int dims[2] = {0, 0};
    if (rank = 0) { dims[0] = rows; dims[1] = cols; }
    MPI_Bcast(dims, 2, MPI_INT, 0, MPI_COMM_WORLD);
    rows = dims[0]; cols = dims[1];

    int BR = rows / 3, BC = cols / 3;
    splitRows = (BR >= BC);
    B = splitRows ? BR : BC;
    N = splitRows ? BC : BR;

    partition(rank, myFirst, myCount);
    rect(rank, rowOffset, localRows, colOffset, localCols);

}

void MPIDataProcessor::collectData() {}

void MPIDataProcessor::processData( int repetitions) {}
