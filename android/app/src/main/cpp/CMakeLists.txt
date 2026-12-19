cmake_minimum_required(VERSION 3.22.1)
project(loomdsp CXX)

file(GLOB SOUNDTOUCH_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/soundtouch/*.cpp)

add_library(loomdsp SHARED loomdsp.cpp ${SOUNDTOUCH_SOURCES})
target_include_directories(loomdsp PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/soundtouch)
target_compile_definitions(loomdsp PRIVATE SOUNDTOUCH_FLOAT_SAMPLES=1
        SOUNDTOUCH_DISABLE_X86_OPTIMIZATIONS=1)
target_compile_options(loomdsp PRIVATE -O3 -ffast-math)
