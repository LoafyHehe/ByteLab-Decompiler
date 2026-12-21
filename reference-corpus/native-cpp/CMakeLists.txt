cmake_minimum_required(VERSION 3.22.1)
project(bytelab_ndk_fixture)

add_library(native_bridge SHARED src/native_bridge.cpp)
target_include_directories(native_bridge PRIVATE include)
find_library(log-lib log)
target_link_libraries(native_bridge ${log-lib})
