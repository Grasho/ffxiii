# Final Fantasy XIII (Xbox 360) recompiled with ReXGlue.
# Run tools\setup_sdk.cmd and tools\codegen.cmd first.

cmake_minimum_required(VERSION 3.25)
project(ffxiii LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 23)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Written by codegen.
if(NOT EXISTS ${CMAKE_CURRENT_SOURCE_DIR}/generated/rexglue.cmake)
    message(FATAL_ERROR "No generated code. Run tools\\codegen.cmd first.")
endif()
include(generated/rexglue.cmake)

if(ANDROID)
    # The baseline for both supported devices (Snapdragon 8 Gen 2). Set before the targets
    # are created so the recompiled code gets it too; empty keeps the SDK's ARMv8.0.
    set(XIII_ANDROID_MARCH "armv8.2-a+lse+rcpc+dotprod+fp16" CACHE STRING "-march for Android")
    if(XIII_ANDROID_MARCH)
        add_compile_options(-march=${XIII_ANDROID_MARCH})
    endif()
    # SDLActivity loads libmain.so and calls its SDL_main.
    add_library(ffxiii SHARED src/main.cpp)
    set_target_properties(ffxiii PROPERTIES OUTPUT_NAME main PREFIX "lib")
    target_link_options(ffxiii PRIVATE -Wl,-z,max-page-size=16384 -Wl,-Bsymbolic-functions)
else()
    add_executable(ffxiii WIN32 src/main.cpp)
endif()

rexglue_setup_target(ffxiii GPU_PLUGINS xenos)

if(ANDROID)
    add_subdirectory(android/native)
endif()
