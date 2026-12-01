cmake_minimum_required(VERSION 3.22.1)

# Force Release-level optimization even during Gradle debug APK builds
set(CMAKE_BUILD_TYPE "Release" CACHE STRING "Force Release optimization for inference" FORCE)

project(fastfilesearch_llama C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Override any Debug flags injected by Android Gradle Plugin toolchain so ggml/llama never run at -O0
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O3 -DNDEBUG -march=armv8-a")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -O3 -DNDEBUG -march=armv8-a")
set(CMAKE_C_FLAGS_DEBUG "-O3 -DNDEBUG -march=armv8-a" CACHE STRING "C Debug flags overridden with O3" FORCE)
set(CMAKE_CXX_FLAGS_DEBUG "-O3 -DNDEBUG -march=armv8-a" CACHE STRING "CXX Debug flags overridden with O3" FORCE)
set(CMAKE_C_FLAGS_RELEASE "-O3 -DNDEBUG -march=armv8-a" CACHE STRING "C Release flags" FORCE)
set(CMAKE_CXX_FLAGS_RELEASE "-O3 -DNDEBUG -march=armv8-a" CACHE STRING "CXX Release flags" FORCE)

add_compile_options(-O3 -DNDEBUG -march=armv8-a)

# Configure llama.cpp build options before add_subdirectory
set(BUILD_SHARED_LIBS OFF CACHE BOOL "Build static libraries for embedding into JNI so" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "Build backends as dynamic libraries" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "llama: build tests" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "llama: build examples" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "llama: build tools" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "llama: build server example" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "llama: build common utils library" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "llama: use libcurl" FORCE)

set(GGML_OPENMP OFF CACHE BOOL "ggml: use OpenMP" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "ggml: optimize for host" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "ggml: use llamafile" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "ggml: use KleidiAI" FORCE)
set(GGML_CPU_ARM_ARCH "armv8-a" CACHE STRING "ggml: CPU architecture for ARM" FORCE)

# Add llama.cpp official repository
add_subdirectory(third_party/llama.cpp)

# Define our single JNI shared library
add_library(llama_android_jni SHARED
    llama_android_jni.cpp
)

target_include_directories(llama_android_jni PRIVATE
    third_party/llama.cpp/include
    third_party/llama.cpp/ggml/include
    third_party/llama.cpp/src
)

target_compile_options(llama_android_jni PRIVATE
    -Wall
    -O3
    -DNDEBUG
    -march=armv8-a
)

target_link_libraries(llama_android_jni PRIVATE
    llama
    ggml
    log
    android
)
