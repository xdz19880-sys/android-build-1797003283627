cmake_minimum_required(VERSION 3.22.1)
project(titan_llama LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Android CPU-only build; avoid optional accelerators on Helio G85.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)

# Prefer the source fetched by scripts/setup-llama.sh (when the workflow ran it).
# Generic Android builders may invoke Gradle directly and skip that script, so
# fetch the exact same pinned source during CMake configuration as a fallback.
set(LLAMA_CPP_DIR "${CMAKE_CURRENT_LIST_DIR}/../../../../third_party/llama.cpp")
if(EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    message(STATUS "TITAN: using llama.cpp from ${LLAMA_CPP_DIR}")
    add_subdirectory("${LLAMA_CPP_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/llama.cpp")
else()
    include(FetchContent)
    FetchContent_Declare(
        llama_cpp
        GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
        GIT_TAG 60caf03
        GIT_SUBMODULES_RECURSE TRUE
        GIT_PROGRESS TRUE
    )
    FetchContent_MakeAvailable(llama_cpp)
    set(LLAMA_CPP_DIR "${llama_cpp_SOURCE_DIR}")
    message(STATUS "TITAN: llama.cpp fetched at configure time: ${LLAMA_CPP_DIR}")
endif()

# llama.cpp uses C++ exceptions; do not compile its targets with -fno-exceptions.
foreach(target_name llama ggml ggml-base ggml-cpu)
    if(TARGET ${target_name})
        target_compile_options(${target_name} PRIVATE -fexceptions)
    endif()
endforeach()

add_library(titan_llama SHARED titan_jni.cpp)
target_compile_options(titan_llama PRIVATE -O3 -fexceptions)
target_include_directories(titan_llama PRIVATE "${LLAMA_CPP_DIR}/include")
target_link_libraries(titan_llama PRIVATE llama android log)

message(STATUS "TITAN: llama.cpp source found")
message(STATUS "TITAN: CPU-only build; C++ exceptions enabled")
