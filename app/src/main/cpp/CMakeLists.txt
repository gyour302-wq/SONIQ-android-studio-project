cmake_minimum_required(VERSION 3.22.1)
project(soniq_native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Oboe comes from the Gradle dependency via Android Gradle Plugin prefab support.
find_package(oboe REQUIRED CONFIG)

add_library(soniq_native SHARED
        jni.cpp
        player.cpp
        dsp/engine.cpp
        dsp/offline.cpp
        dsp/selftest.cpp)

target_include_directories(soniq_native PRIVATE ${CMAKE_CURRENT_SOURCE_DIR} ${CMAKE_CURRENT_SOURCE_DIR}/dsp)
target_compile_options(soniq_native PRIVATE -O3 -Wall -Wextra)
target_link_libraries(soniq_native PRIVATE oboe::oboe log android)
