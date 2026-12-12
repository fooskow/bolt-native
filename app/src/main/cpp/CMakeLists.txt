# Bolt Native — libboltcore.so (disc reader, driver probe, runtime services, telemetry).
cmake_minimum_required(VERSION 3.22)
project(boltcore C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

set(BOLT_EXTERNAL "${CMAKE_CURRENT_SOURCE_DIR}/../../../../external" CACHE PATH
    "Third-party checkouts fetched by scripts/fetch_engines.py")

add_library(boltcore SHARED
    disc/disc.cpp
    driver/gpu_driver.cpp
    perf/runtime.cpp
    perf/cpu_topology.cpp
    telemetry/telemetry.c
    jni/bolt_jni.cpp)

target_include_directories(boltcore PUBLIC include PRIVATE .)
target_compile_options(boltcore PRIVATE -Wall -Wextra -O2 -fvisibility=hidden)
# The runtime and telemetry C APIs are called by engine libraries in the same process.
target_compile_definitions(boltcore PRIVATE VK_NO_PROTOTYPES)
set_source_files_properties(perf/runtime.cpp telemetry/telemetry.c jni/bolt_jni.cpp
    PROPERTIES COMPILE_OPTIONS "-fvisibility=default")

find_library(LOG_LIB log)
find_library(Z_LIB z)
target_link_libraries(boltcore PRIVATE ${LOG_LIB} ${Z_LIB} dl)

# libadrenotools (BSD-2-Clause): custom Adreno Vulkan drivers. Its hook libraries must end up in
# the APK's native library folder (useLegacyPackaging = true in app/build.gradle.kts).
if(EXISTS "${BOLT_EXTERNAL}/libadrenotools/CMakeLists.txt")
    # Not EXCLUDE_FROM_ALL: its hook libraries (hook_impl, main_hook, file_redirect_hook,
    # gsl_alloc_hook) are shared libraries that must be built and packaged into the APK.
    add_subdirectory("${BOLT_EXTERNAL}/libadrenotools" adrenotools)
    target_link_libraries(boltcore PRIVATE adrenotools)
    target_compile_definitions(boltcore PRIVATE BOLT_ADRENOTOOLS=1)
    message(STATUS "Bolt: libadrenotools enabled")
else()
    target_compile_definitions(boltcore PRIVATE BOLT_ADRENOTOOLS=0)
    message(WARNING "Bolt: external/libadrenotools missing, custom drivers disabled")
endif()

# libchdr (BSD-3-Clause): .chd disc images.
if(EXISTS "${BOLT_EXTERNAL}/libchdr/CMakeLists.txt")
    set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
    set(INSTALL_STATIC_LIBS OFF CACHE BOOL "" FORCE)
    add_subdirectory("${BOLT_EXTERNAL}/libchdr" libchdr EXCLUDE_FROM_ALL)
    target_link_libraries(boltcore PRIVATE chdr-static)
    target_compile_definitions(boltcore PRIVATE BOLT_HAVE_LIBCHDR=1)
    message(STATUS "Bolt: libchdr enabled")
endif()
