#ifndef MPIDATAPROCESSOR_H_
#define MPIDATAPROCESSOR_H_

#include <mpi.h>
#include "DataProcessor.h"

class MPIDataProcessor : public DataProcessor { 
private:
    int rank;
    int size;

    double blockDataVector[4];
    double blockMarginVector[5];

    void singleStep();
public:

	MPIDataProcessor();
	virtual ~MPIDataProcessor();

	virtual void shareData() override;
	virtual void collectData() override;
	virtual void processData( int repetitions ) override;

};



#endif