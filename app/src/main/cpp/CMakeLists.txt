cmake_minimum_required(VERSION 3.22.1)
project("liversp")

set(CMAKE_CXX_STANDARD 17)

# Otomatis unduh Oboe
include(FetchContent)
FetchContent_Declare(
    oboe
    GIT_REPOSITORY https://github.com
    GIT_TAG 1.9.3
)
FetchContent_MakeAvailable(oboe)

add_library(liversp SHARED
    native-lib.cpp
)

target_link_libraries(liversp
    oboe
    log
)
