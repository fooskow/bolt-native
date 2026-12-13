# Bolt Native — what an Android build of OpenGOAL adds (CMAKE_PROJECT_INCLUDE of the top project).
#
# OpenGOAL has no Android target upstream ("no plans to ever make a mobile release"), so Bolt adds
# it from outside, without editing OpenGOAL's CMake files:
#  * renderer: OpenGL ES 3.2 through Ottsel's OTTSEL_GLES path (OpenGOAL's own renderer with the
#    few desktop-only GL calls mapped by a force-included header, graphics sources only);
#  * gk as a shared library (libbolt-og-gk.so) whose main is SDL_main, loaded by EngineActivity;
#  * the extractor (decompiler + GOAL compiler) as a PIE executable shipped as
#    libbolt-og-extractor.so and run from the native library folder at setup;
#  * SDL3 shared (the rest static) from Bolt's pinned SDL, swapped in by build_android.sh.
#
# The per-target work runs deferred, after OpenGOAL's own CMakeLists defined its targets.

if(NOT ANDROID AND NOT BOLT_ANDROID_DRY_RUN)
  return()
endif()
# CMAKE_PROJECT_INCLUDE runs after every project() call, third-party subprojects included:
# act only for OpenGOAL's own top-level project.
if(NOT CMAKE_CURRENT_SOURCE_DIR STREQUAL CMAKE_SOURCE_DIR OR BOLT_ANDROID_CMAKE_DONE)
  return()
endif()
set(BOLT_ANDROID_CMAKE_DONE TRUE)

# The finalizer links to OpenGOAL's `runtime` target, defined in game/: allowed with CMP0079.
cmake_policy(SET CMP0079 NEW)

# Everything static except SDL3 (patch_android.py keeps SDL shared on Android): gk is one .so and
# the extractor one executable, sharing Bolt's single libSDL3.so with SDLActivity.
set(STATICALLY_LINK ON CACHE BOOL "" FORCE)
# MAP_32BIT is x86-64 only; OpenGOAL only uses it on a path disabled by EE_MEM_LOW_MAP.
# OTTSEL_NO_EMIT: Ottsel's ARM64 runtime (no x86 code generation at run time; Jak 1).
# BOLT_EE_*: EE memory read+write+execute on Android (patch_android.py).
set(OTTSEL_NO_EMIT ON CACHE BOOL "" FORCE)
add_compile_definitions(OTTSEL_GLES BOLT_ANDROID MAP_32BIT=0 BOLT_EE_EXEC=PROT_EXEC BOLT_EE_WRITE=PROT_WRITE)
# Every ARMv8.2 core (the Thor's included) has the CRC32 instructions common/util/crc32.h uses.
add_compile_options("$<$<COMPILE_LANGUAGE:C,CXX>:-march=armv8.2-a+crc>")
# Bionic has pthread and rt in libc and libc++ has <filesystem> built in: empty stand-ins satisfy
# OpenGOAL's "-lpthread", "-lrt" and "-lstdc++fs".
set(bolt_stub_dir "${CMAKE_BINARY_DIR}/bolt-stub-libs")
file(MAKE_DIRECTORY "${bolt_stub_dir}")
foreach(lib pthread rt stdc++fs)
  file(WRITE "${bolt_stub_dir}/lib${lib}.a" "!<arch>\n")
endforeach()
add_link_options("-L${bolt_stub_dir}")
# The renderer, imgui's ES3 backend and SDL's EGL code call GLES/EGL directly.
if(ANDROID)
  link_libraries(GLESv3 EGL android log)
endif()
# Recent NDK libc++ no longer leaks <cstdlib>/<cstring>/... through other headers;
# bundled third-party code (fmt, etc.) relied on that. Force them in for C++ only.
add_compile_options(
  "$<$<COMPILE_LANGUAGE:CXX>:SHELL:-include cstdlib>"
  "$<$<COMPILE_LANGUAGE:CXX>:SHELL:-include cstring>"
  "$<$<COMPILE_LANGUAGE:CXX>:SHELL:-include cstdint>"
  "$<$<COMPILE_LANGUAGE:CXX>:SHELL:-include cstdio>"
  "$<$<COMPILE_LANGUAGE:CXX>:SHELL:-include ${CMAKE_SOURCE_DIR}/game/bolt_android_compat.h>")

# OpenGOAL's decompiled runtime keeps -1 "not specified" sentinels in plain `char` fields and
# compares them against -1: on x86 and Apple ARM64 char is signed, on Android (and Linux) ARM64 it
# is unsigned, so those checks are dead code. format then reads a negative precision / garbage pad
# character (Jak 1 printed corrupted file names and crashed at a -1 pointer). The Switch port sets
# -fsigned-char for the same reason (its CMakeLists.txt); Android needs it too.
add_compile_options(-fsigned-char)

set(BOLT_OG_ENGINE_DIR "${CMAKE_CURRENT_LIST_DIR}")

function(bolt_android_finalize)
  # Force-include the GLES compatibility header in the renderer sources only, as Ottsel does.
  # Ottsel's ES shims and Bolt's Android stand-ins for Ottsel's iOS shell functions.
  target_sources(runtime PRIVATE "${CMAKE_SOURCE_DIR}/game/graphics/ottsel_gles.cpp"
                                 "${CMAKE_SOURCE_DIR}/game/bolt_android_glue.cpp")
  get_target_property(rt_sources runtime SOURCES)
  get_target_property(rt_dir runtime SOURCE_DIR)
  set(gles_compat "${CMAKE_SOURCE_DIR}/game/graphics/ottsel_gles_compat.h")
  foreach(src IN LISTS rt_sources)
    if(src MATCHES "graphics/" AND src MATCHES "\\.(cpp|cc|c)$")
      # SOURCES holds paths relative to game/: make them absolute, or they would resolve here.
      if(NOT IS_ABSOLUTE "${src}")
        set(src "${rt_dir}/${src}")
      endif()
      set_source_files_properties("${src}" TARGET_DIRECTORY runtime
        PROPERTIES COMPILE_OPTIONS "-include;${gles_compat}")
    endif()
  endforeach()

  # libbolt-og-gk.so: OpenGOAL's main as SDL_main for SDLActivity.
  # Renamed with a plain #define, C++ mangles it (_Z8SDL_mainiPPc) and SDLActivity cannot find
  # "SDL_main" ("Couldn't find function SDL_main"): main becomes bolt_og_main and a C-linkage
  # SDL_main calls it.
  set(bolt_sdl_main "${BOLT_OG_ENGINE_DIR}/bolt_sdl_main.cpp")
  add_library(bolt-og-gk SHARED "${CMAKE_SOURCE_DIR}/game/main.cpp" "${bolt_sdl_main}")
  target_compile_definitions(bolt-og-gk PRIVATE main=bolt_og_main)
  target_link_libraries(bolt-og-gk PRIVATE runtime)
  set_target_properties(bolt-og-gk PROPERTIES OUTPUT_NAME "bolt-og-gk")
  target_link_options(bolt-og-gk PRIVATE "-Wl,--export-dynamic-symbol=SDL_main")

  # The extractor stays an executable: Android runs PIE executables from nativeLibraryDir.
  if(TARGET extractor)
    set_target_properties(extractor PROPERTIES POSITION_INDEPENDENT_CODE ON)
    target_link_options(extractor PRIVATE -pie)
  endif()
endfunction()

cmake_language(DEFER DIRECTORY "${CMAKE_SOURCE_DIR}" CALL bolt_android_finalize)
