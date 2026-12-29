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
    # The baseline for both supported devices (Snapdragon 8 Gen 2); empty keeps the SDK's ARMv8.0.
    set(XIII_ANDROID_MARCH "armv8.2-a+lse+rcpc+dotprod+fp16" CACHE STRING "-march for Android")
    # SDLActivity loads libmain.so and calls its SDL_main.
    add_library(ffxiii SHARED src/main.cpp src/boot_fixes.cpp src/companion.cpp src/companion_state.cpp src/effect_sync.cpp src/frame_rate.cpp src/game_locks.cpp src/gpu_wait.cpp src/job_system.cpp src/shader_seed.cpp src/thread_cores.cpp src/trace.cpp)
    set_target_properties(ffxiii PROPERTIES OUTPUT_NAME main PREFIX "lib")
    set(xiii_shader_list ${CMAKE_CURRENT_SOURCE_DIR}/src/shader_list.dat)
    set_source_files_properties(src/shader_seed.cpp PROPERTIES
        COMPILE_DEFINITIONS XIII_SHADER_LIST="${xiii_shader_list}" OBJECT_DEPENDS ${xiii_shader_list})
    target_link_options(ffxiii PRIVATE -Wl,-z,max-page-size=16384 -Wl,-Bsymbolic-functions)
else()
    add_executable(ffxiii WIN32 src/main.cpp src/boot_fixes.cpp src/effect_sync.cpp src/frame_rate.cpp src/game_locks.cpp src/gpu_wait.cpp src/job_system.cpp src/thread_cores.cpp)
endif()

rexglue_setup_target(ffxiii GPU_PLUGINS xenos)

# rexglue_setup_target adds -march=armv8-a to these targets on AArch64, and the last -march
# wins, so ours goes after it. It must appear only here: CMake drops a repeated option.
if(ANDROID AND XIII_ANDROID_MARCH)
    foreach(xiii_target ffxiii ffxiii_recomp)
        if(TARGET ${xiii_target})
            target_compile_options(${xiii_target} PRIVATE -march=${XIII_ANDROID_MARCH} -mtune=cortex-a715)
        endif()
    endforeach()
endif()

# Guards, not speed: no multiply-add the guest did not ask for, and guest memory is read as
# different types (as fnxf_xiii builds it).
foreach(xiii_target ffxiii ffxiii_recomp)
    if(NOT MSVC AND TARGET ${xiii_target})
        target_compile_options(${xiii_target} PRIVATE -ffp-contract=off -fno-strict-aliasing)
    endif()
endforeach()

# A diagnostic build that records which parts of the recompiled code run (src/trace.cpp).
option(XIII_TRACE "Record which recompiled code runs" OFF)
if(ANDROID AND XIII_TRACE)
    target_compile_definitions(ffxiii PRIVATE XIII_TRACE)
    target_compile_options(ffxiii_recomp PRIVATE -fsanitize-coverage=inline-bool-flag,pc-table)
endif()

if(ANDROID)
    add_subdirectory(android/native)
endif()
