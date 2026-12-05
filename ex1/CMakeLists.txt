cmake_minimum_required(VERSION 3.16)

project(prir_ex1 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_executable(ex1
    src/main.cpp
    src/DataProcessor.cpp
    src/SequentialDataProcessor.cpp
    src/SimpleBlockProcessor.cpp
)

target_include_directories(ex1 PRIVATE include)

target_compile_options(ex1 PRIVATE
    -Wall
    -Wextra
    -Wpedantic
)

# Cele MPI pojawiają się dopiero, gdy istnieje src/MPIDataProcessor.cpp.
if(EXISTS ${CMAKE_CURRENT_SOURCE_DIR}/src/MPIDataProcessor.cpp)
    find_package(MPI REQUIRED)

    set(MPI_CORE_SOURCES
        src/DataProcessor.cpp
        src/SequentialDataProcessor.cpp
        src/SimpleBlockProcessor.cpp
        src/MPIDataProcessor.cpp
    )

    # Wersja z MPI (main.cpp, włączona przez MPI_ON)
    add_executable(ex1_mpi src/main.cpp ${MPI_CORE_SOURCES})
    target_include_directories(ex1_mpi PRIVATE include)
    target_compile_definitions(ex1_mpi PRIVATE MPI_ON)
    target_link_libraries(ex1_mpi PRIVATE MPI::MPI_CXX)
    target_compile_options(ex1_mpi PRIVATE -Wall -Wextra -Wpedantic)

    # Harness porównujący MPI z wersją sekwencyjną
    add_executable(ex1_test tests/test_main.cpp ${MPI_CORE_SOURCES})
    target_include_directories(ex1_test PRIVATE include)
    target_link_libraries(ex1_test PRIVATE MPI::MPI_CXX)
    target_compile_options(ex1_test PRIVATE -Wall -Wextra -Wpedantic)
endif()
