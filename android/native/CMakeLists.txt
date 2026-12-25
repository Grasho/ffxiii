# Android-only additions to libmain.so (GPL-3.0; setup adapted from ff13-lr-recomp's CMakeLists.txt).
# The root CMakeLists.txt calls add_subdirectory(android/native) after creating the ffxiii target.
set(_adrenotools ${CMAKE_CURRENT_SOURCE_DIR}/../../thirdparty/libadrenotools)
if(NOT EXISTS ${_adrenotools}/CMakeLists.txt)
    message(FATAL_ERROR "libadrenotools is missing: git submodule update --init --recursive")
endif()
add_subdirectory(${_adrenotools} ${CMAKE_CURRENT_BINARY_DIR}/adrenotools)

target_sources(ffxiii PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/driver_loader.cpp)
target_link_libraries(ffxiii PRIVATE adrenotools android log)
# The hook libraries are loaded by path at run time, so nothing links them.
add_dependencies(ffxiii hook_impl main_hook file_redirect_hook gsl_alloc_hook)
