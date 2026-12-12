# Bolt Native — what an Android build of OpenGOAL adds (CMAKE_PROJECT_INCLUDE of the top project).
#
# OpenGOAL has no Android target upstream ("no plans to ever make a mobile release"), so Bolt adds
# it from outside, without editing OpenGOAL's CMake files:
#  * renderer: OpenGL ES 3.2 through Ottsel's OTTSEL_GLES path (OpenGOAL's own renderer with the
#    few desktop-only GL calls mapped by a force-included header, graphics sources only);
#  * gk as a shared library (libbolt-og-gk.so) whose main is SDL_main, loaded by EngineActivity;
#  * the extractor (decompiler + GOAL compiler) as a PIE executable shipped as
#    libbolt-og-extractor.so and run from the native library folder at setup;
#  * SDL3 shared (STATICALLY_LINK OFF) from Bolt's pinned SDL, swapped in by build_android.sh.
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

set(STATICALLY_LINK OFF CACHE BOOL "" FORCE)
add_compile_definitions(OTTSEL_GLES BOLT_ANDROID)
# Recent NDK libc++ no longer leaks <cstdlib>/<cstring>/... through other headers;
# bundled third-party code (fmt, etc.) relied on that. Force them in for C++ only.
add_compile_options(
  "$<$<COMPILE_LANGUAGE:CXX>:SHELL:-include cstdlib>"
  "$<$<COMPILE_LANGUAGE:CXX>:SHELL:-include cstring>"
  "$<$<COMPILE_LANGUAGE:CXX>:SHELL:-include cstdint>"
  "$<$<COMPILE_LANGUAGE:CXX>:SHELL:-include cstdio>")

function(bolt_android_finalize)
  # Force-include the GLES compatibility header in the renderer sources only, as Ottsel does.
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
  if(ANDROID)
    target_link_libraries(runtime GLESv3 EGL android log)
  endif()

  # libbolt-og-gk.so: OpenGOAL's main as SDL_main for SDLActivity.
  add_library(bolt-og-gk SHARED "${CMAKE_SOURCE_DIR}/game/main.cpp")
  target_compile_definitions(bolt-og-gk PRIVATE main=SDL_main)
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
