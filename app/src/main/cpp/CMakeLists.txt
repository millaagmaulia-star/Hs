cmake_minimum_required(VERSION 3.22.1)
project("liversp")

find_package(oboe REQUIRED CONFIG)

add_library(liversp SHARED
    native-lib.cpp
)

target_compile_options(liversp PRIVATE
    -std=c++17
    -O3
    -ffast-math
    -Wall
    -Wextra
)

target_link_libraries(liversp
    oboe::oboe
    log
    android
)
