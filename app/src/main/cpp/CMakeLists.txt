cmake_minimum_required(VERSION 3.22.1)
project("liversp")

set(CMAKE_CXX_STANDARD 17)

# Otomatis unduh Oboe tanpa perlu setting Prefab/Gradle
include(FetchContent)
FetchContent_Declare(
    oboe
    GIT_REPOSITORY https://github.com
    GIT_TAG 1.9.3
)
FetchContent_MakeAvailable(oboe)

# Ganti nama_file_anda.cpp sesuai nama file C++ Anda
add_library(liversp SHARED
    nama_file_anda.cpp
)

target_link_libraries(liversp
    oboe
    log
)
