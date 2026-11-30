cmake_minimum_required(VERSION 3.22.1)
project("liversp")

set(CMAKE_CXX_STANDARD 17)

set(OBOE_HOST "https://github.com")
set(OBOE_REPO "${OBOE_HOST}/google/oboe.git")

include(FetchContent)
FetchContent_Declare(
    oboe
    GIT_REPOSITORY ${OBOE_REPO}
    GIT_TAG main
)
FetchContent_MakeAvailable(oboe)

add_library(liversp SHARED
    native-lib-v2.cpp
)

target_link_libraries(liversp
    oboe
    log
)
