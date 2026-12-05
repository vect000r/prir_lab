#include "MPIDataProcessor.h"

#include <algorithm>

MPIDataProcessor::MPIDataProcessor() {
    MPI_Comm_rank(MPI_COMM_WORLD, &rank);
    MPI_Comm_size(MPI_COMM_WORLD, &size);

    splitRows = true;
    B = 0;
    N = 0;
    myFirst = 0;
    myCount = 0;
    rowOffset = 0;
    colOffset = 0;
    localRows = 0;
    localCols = 0;
    prev = MPI_PROC_NULL;
    next = MPI_PROC_NULL;

    local_buffer = nullptr;
    local_data = nullptr;
    sendFirst = nullptr;
    sendLast = nullptr;
    marginsBefore = nullptr;
    marginsAfter = nullptr;
    send_counts = nullptr;
    displacements = nullptr;
    packBuf = nullptr;
}

MPIDataProcessor::~MPIDataProcessor() {
    delete[] local_buffer;
    delete[] local_data;
    delete[] sendFirst;
    delete[] sendLast;
    delete[] marginsBefore;
    delete[] marginsAfter;
    delete[] send_counts;
    delete[] displacements;
    delete[] packBuf;
}

void MPIDataProcessor::partition(int p, int &first, int &count) const {
    int base = B / size;
    int rem = B % size;
    count = base + (p < rem ? 1 : 0);
    first = p * base + std::min(p, rem);
}

void MPIDataProcessor::rect(int p, int &r0, int &nr, int &c0, int &nc) const {
    int first, count;
    partition(p, first, count);
    if (splitRows) { r0 = 3 * first; nr = 3 * count; c0 = 0; nc = cols; }
    else           { r0 = 0; nr = rows; c0 = 3 * first; nc = 3 * count; }
}

void MPIDataProcessor::shareData() {
    int dims[2] = {0, 0};
    if (rank == 0) { dims[0] = rows; dims[1] = cols; }
    MPI_Bcast(dims, 2, MPI_INT, 0, MPI_COMM_WORLD);
    rows = dims[0];
    cols = dims[1];

    int BR = rows / 3, BC = cols / 3;
    splitRows = (BR >= BC);
    B = splitRows ? BR : BC;
    N = splitRows ? BC : BR;

    partition(rank, myFirst, myCount);
    rect(rank, rowOffset, localRows, colOffset, localCols);

    prev = (rank > 0 && myCount > 0) ? rank - 1 : MPI_PROC_NULL;

    next = MPI_PROC_NULL;
    if (rank + 1 < size && myCount > 0) {
        int nextFirst, nextCount;
        partition(rank + 1, nextFirst, nextCount);
        if (nextCount > 0)
            next = rank + 1;
    }

    local_buffer = new double[localRows * localCols]();
    local_data = new double *[localRows];
    for (int r = 0; r < localRows; ++r)
        local_data[r] = local_buffer + r * localCols;

    sendFirst = new double[N]();
    sendLast = new double[N]();
    marginsBefore = new double[N]();
    marginsAfter = new double[N]();

    send_counts = new int[size];
    displacements = new int[size];
    for (int p = 0; p < size; ++p) {
        int r0, nr, c0, nc;
        rect(p, r0, nr, c0, nc);
        send_counts[p] = nr * nc;
        displacements[p] = (p == 0) ? 0 : displacements[p - 1] + send_counts[p - 1];
    }

    if (rank == 0) {
        packBuf = new double[rows * cols];
        int idx = 0;
        for (int p = 0; p < size; ++p) {
            int r0, nr, c0, nc;
            rect(p, r0, nr, c0, nc);
            for (int r = r0; r < r0 + nr; ++r)
                for (int c = c0; c < c0 + nc; ++c)
                    packBuf[idx++] = data[r][c];
        }
    }

    MPI_Scatterv(packBuf, send_counts, displacements, MPI_DOUBLE,
                 local_buffer, localRows * localCols, MPI_DOUBLE,
                 0, MPI_COMM_WORLD);
}

void MPIDataProcessor::collectData() {
    MPI_Gatherv(local_buffer, localRows * localCols, MPI_DOUBLE,
    packBuf, send_counts, displacements, MPI_DOUBLE,
    0, MPI_COMM_WORLD);

    if (rank == 0) {
        int idx = 0;
        for (int p = 0; p < size; ++p) {
            int r0, nr, c0, nc;
            rect(p, r0, nr, c0, nc);
            for (int r = r0; r < r0 + nr; ++r)
                for (int c = c0; c < c0 + nc; ++c)
                    data[r][c] = packBuf[idx++];
        }
    }
}

void MPIDataProcessor::processData( int repetitions) {
    if (myCount == 0) return;
    for (int i = 0; i < repetitions; ++i) {
        exchangeMargin();
        singleStep();
    }
}

void MPIDataProcessor::exchangeMargin() {

    for (int k = 0; k < N; ++k) {
        if (splitRows) {
            sendFirst[k] = local_data[0][3*k + 1];
            sendLast[k]  = local_data[localRows - 1][3*k + 1];
        } else {
            sendFirst[k] = local_data[3*k + 1][0];
            sendLast[k]  = local_data[3*k + 1][localCols - 1];
        }
    }

    MPI_Sendrecv(sendFirst, N, MPI_DOUBLE, prev, /*tag*/ 0,
                 marginsAfter, N, MPI_DOUBLE, next, /*tag*/ 0,
                 MPI_COMM_WORLD, MPI_STATUS_IGNORE);

    MPI_Sendrecv(sendLast, N, MPI_DOUBLE, next, /*tag*/ 1,
                 marginsBefore, N, MPI_DOUBLE, prev, /*tag*/ 1,
                 MPI_COMM_WORLD, MPI_STATUS_IGNORE);
}

double MPIDataProcessor::localGet(int lr, int lc) const {
    int gr = rowOffset + lr;
    int gc = colOffset + lc;
    if (gr < 0 || gr >= rows || gc < 0 || gc >= cols)
        return 0.0;                                   
    if (lr >= 0 && lr < localRows && lc >= 0 && lc < localCols)
        return local_data[lr][lc];                    
 
    if (splitRows) {
        int k = lc / 3;
        return (lr < 0) ? marginsBefore[k] : marginsAfter[k];
    } else {
        int k = lr / 3;
        return (lc < 0) ? marginsBefore[k] : marginsAfter[k];
    }
}

void MPIDataProcessor::blockData(int lr, int lc) {
    int idx = 0;
    for (int r = -1; r <= 1; ++r)
        for (int c = -1; c <= 1; ++c)
            blockDataVector[idx++] = local_data[lr + r][lc + c];
}


void MPIDataProcessor::singleStep() {
    for (int lr = 1; lr < localRows; lr += 3)
        for (int lc = 1; lc < localCols; lc += 3) {
            blockData(lr, lc);
            blockMargin(lr, lc);
            local_data[lr][lc] = blockProcessor->process(blockDataVector, blockMarginVector);
        }

    for (int lr = 1; lr < localRows; lr += 3)
        for (int lc = 1; lc < localCols; lc += 3)
            expandValue(lr, lc);
}

void MPIDataProcessor::blockMargin(int lr, int lc) {
    blockMarginVector[0] = localGet(lr - 2, lc);   // góra
    blockMarginVector[1] = localGet(lr, lc - 2);   // lewo
    blockMarginVector[2] = localGet(lr, lc + 2);   // prawo
    blockMarginVector[3] = localGet(lr + 2, lc);   // dół
}

void MPIDataProcessor::expandValue(int lr, int lc) {
    double v = local_data[lr][lc];

    for (int c = -1; c < 2; ++c) {
        local_data[lr - 1][lc + c] = v;
        local_data[lr + 1][lc + c] = v;
    }
    local_data[lr][lc - 1] = v;
    local_data[lr][lc + 1] = v;
}
