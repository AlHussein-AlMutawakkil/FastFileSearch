cmake_minimum_required(VERSION 3.22.1)

project(fastfilesearch_desktop_llama C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(NOT CMAKE_BUILD_TYPE)
    set(CMAKE_BUILD_TYPE "Release" CACHE STRING "Force Release build" FORCE)
endif()

if(MSVC)
    # Use static CRT (/MT) so llama_desktop_jni.dll runs without external VC++ redistributable DLLs
    set(CMAKE_MSVC_RUNTIME_LIBRARY "MultiThreaded$<$<CONFIG:Debug>:Debug>")
    add_compile_options(/utf-8 /O2 /DNDEBUG)
endif()

find_package(JNI REQUIRED)

option(DESKTOP_ENABLE_VULKAN "Enable Vulkan GPU offload when compiling desktop llama.cpp" ON)

# Configure llama.cpp static build options before add_subdirectory
set(BUILD_SHARED_LIBS OFF CACHE BOOL "Build static libraries for embedding into JNI DLL" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "Build backends as dynamic libraries" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "llama: build tests" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "llama: build examples" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "llama: build tools" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "llama: build server example" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "llama: build common utils library" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "llama: use libcurl" FORCE)

if(DESKTOP_ENABLE_VULKAN)
    set(GGML_VULKAN ON CACHE BOOL "ggml: enable Vulkan GPU acceleration" FORCE)
else()
    set(GGML_VULKAN OFF CACHE BOOL "ggml: enable Vulkan GPU acceleration" FORCE)
endif()

set(GGML_OPENMP OFF CACHE BOOL "ggml: use OpenMP" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "ggml: optimize for host CPU only" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "ggml: use llamafile" FORCE)
# Enable portable x64 SIMD (SSE4.2 / AVX / AVX2) supported on standard Windows 64-bit PCs
set(GGML_AVX ON CACHE BOOL "ggml: enable AVX" FORCE)
set(GGML_AVX2 ON CACHE BOOL "ggml: enable AVX2" FORCE)
set(GGML_FMA ON CACHE BOOL "ggml: enable FMA" FORCE)
set(GGML_F16C ON CACHE BOOL "ggml: enable F16C" FORCE)

set(LLAMA_CPP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../app/src/main/cpp/third_party/llama.cpp")

add_subdirectory("${LLAMA_CPP_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/llama_cpp_build")

add_library(llama_desktop_jni SHARED
    llama_desktop_jni.cpp
)

target_include_directories(llama_desktop_jni PRIVATE
    "${LLAMA_CPP_DIR}/include"
    "${LLAMA_CPP_DIR}/ggml/include"
    "${LLAMA_CPP_DIR}/src"
    ${JNI_INCLUDE_DIRS}
)

if(MSVC)
    target_compile_options(llama_desktop_jni PRIVATE /W3 /O2 /DNDEBUG /utf-8)
else()
    target_compile_options(llama_desktop_jni PRIVATE -Wall -O3 -DNDEBUG)
    if(MINGW)
        set_target_properties(llama_desktop_jni PROPERTIES PREFIX "")
        target_link_options(llama_desktop_jni PRIVATE
            -static-libgcc
            -static-libstdc++
            -Wl,-Bstatic
            -lwinpthread
            -Wl,-Bdynamic
        )
    endif()
endif()

target_link_libraries(llama_desktop_jni PRIVATE
    llama
    ggml
)
