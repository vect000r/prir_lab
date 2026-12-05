#ifndef MPIDATAPROCESSOR_H_
#define MPIDATAPROCESSOR_H_

#include <mpi.h>
#include <math.h>
#include "DataProcessor.h"

class MPIDataProcessor : public DataProcessor { 
private:
    int rank;
    int size;
    bool splitRows;
    int B, N;
    int myFirst, myCount;
    int rowOffset, colOffset;
    int localRows, localCols;

    int first_block_row;
    int local_block_rows;
    int local_rows;

    double *local_buffer;
    double **local_data;

    int *send_counts;
    int *displacements;

    double blockDataVector[9];
    double blockMarginVector[4];
    
    void partition(int p, int &first, int &count) const;
    void rect(int p, int &r0, int &nr, int &c0, int &nc) const;
    void singleStep();
    void exchangeMargin();
    void Data(int localRowM, int colM);
    void blockMargin(int localRowM, int colM);
    void expandValue(int localRowM, int colM);

public:

	MPIDataProcessor();
	virtual ~MPIDataProcessor();

	virtual void shareData() override;
	virtual void collectData() override;
	virtual void processData( int repetitions ) override;

};

#endif