#!/usr/bin/env python3
"""Android adaptations of the Ottsel OpenGOAL tree, applied after Ottsel's patch and Bolt's hooks.

Ottsel's GLES renderer was written for iOS: an iOS shell attaches an ANGLE/Metal EGL surface, ships
shaders in the app bundle and stubs out desktop pieces. On Android, Bolt keeps OpenGOAL's own SDL
display path and asks SDL for a native OpenGL ES 3.2 context instead, while reusing Ottsel's ES
renderer fixes (ottsel_gles_compat.h / ottsel_gles.cpp) and its GLSL ES shader translations.

Every edit is anchored on exact text and asserted, and the whole set is idempotent: running it on
an already patched tree changes nothing.

usage: patch_android.py <opengoal-tree>
"""
import pathlib
import re
import sys

MARK = "BOLT_ANDROID"


def edit(path: pathlib.Path, pairs):
    s = path.read_text()
    orig = s
    for old, new in pairs:
        if new in s:
            continue  # already applied
        n = s.count(old)
        assert n == 1, f"{path}: anchor found {n} times:\n{old}"
        s = s.replace(old, new)
    if s != orig:
        path.write_text(s)
        print(f"patched: {path}")


def main():
    root = pathlib.Path(sys.argv[1])

    # The x86-64 Linux debugger (ptrace + user_regs) does not apply to ARM64 Android: use the stub
    # implementation OpenGOAL already has for macOS and ARM64 Windows.
    xdbg = root / "common/cross_os_debug/xdbg.cpp"
    s = xdbg.read_text()
    if "defined(__linux) && !defined(__ANDROID__)" not in s:
        assert s.count("#ifdef __linux\n") == 2, "xdbg.cpp: expected two '#ifdef __linux'"
        s = s.replace("#ifdef __linux\n", "#if defined(__linux) && !defined(__ANDROID__)\n")
        old = "#elif defined(__APPLE__) || defined(_WIN32)  // ARM64 Windows: no debugger yet\n"
        assert s.count(old) == 1, "xdbg.cpp: stub branch anchor not found"
        s = s.replace(old, "#elif defined(__APPLE__) || defined(_WIN32) || defined(__ANDROID__)\n")
        xdbg.write_text(s)
        print(f"patched: {xdbg}")

    gl = root / "game/graphics/pipelines/opengl.cpp"
    edit(gl, [
        # Loader root: the normal project folder, not the iOS document pack.
        ("#ifdef OTTSEL_GLES\n            fs::path(ee::ottsel_iso_data_dir())",
         "#if defined(OTTSEL_GLES) && !defined(BOLT_ANDROID)\n            fs::path(ee::ottsel_iso_data_dir())"),
        # The ANGLE/Metal glue only exists on iOS.
        ("#ifdef OTTSEL_GLES\n// Ottsel iOS glue",
         "#if defined(OTTSEL_GLES) && !defined(BOLT_ANDROID)\n// Ottsel iOS glue"),
        # A native OpenGL ES 3.2 context (Adreno 740 has 3.2).
        ("    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION, 1);\n#endif\n",
         "    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION, 1);\n#endif\n"
         "#ifdef BOLT_ANDROID\n"
         "    SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_ES);\n"
         "    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION, 3);\n"
         "    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION, 2);\n"
         "#endif\n"),
        # gladLoadGL() opens the desktop GL library itself; on Android only the EGL loader works.
        ("      gladLoadGLLoader((GLADloadproc)SDL_GL_GetProcAddress);\n      if (!gladLoadGL()) {\n",
         "#ifdef BOLT_ANDROID\n"
         "      const bool bolt_gl_ok = gladLoadGLLoader((GLADloadproc)SDL_GL_GetProcAddress) != 0;\n"
         "      if (bolt_gl_ok) {\n"
         "        ottsel_gles_load_missing((void* (*)(const char*))SDL_GL_GetProcAddress);\n"
         "      }\n"
         "      if (!bolt_gl_ok) {\n"
         "#else\n"
         "      gladLoadGLLoader((GLADloadproc)SDL_GL_GetProcAddress);\n      if (!gladLoadGL()) {\n"
         "#endif\n"),
    ])

    # ottsel_gles.cpp: keep the ES shims, drop the iOS replacements of desktop symbols (gfx.cpp,
    # dialogs and the jak3 overlord are built normally on Android).
    gles = root / "game/graphics/ottsel_gles.cpp"
    edit(gles, [
        ("// Desktop-only pieces the renderer's translation units reference.",
         "#ifndef BOLT_ANDROID\n// Desktop-only pieces the renderer's translation units reference."),
        ("OverlordStreamMemory g_overlord_stream_memory;\n}  // namespace jak3\n#endif",
         "OverlordStreamMemory g_overlord_stream_memory;\n}  // namespace jak3\n#endif  // BOLT_ANDROID\n#endif"),
    ])

    # SDL stays shared on Android (one libSDL3.so for SDLActivity and every engine) while the rest
    # of OpenGOAL links statically.
    edit(root / "CMakeLists.txt", [
        ("    build_third_party_lib(SDL SDL3-static)\n",
         "    if(ANDROID)\n        build_third_party_lib(SDL SDL3-shared)\n    else()\n"
         "        build_third_party_lib(SDL SDL3-static)\n    endif()\n"),
    ])
    edit(root / "third-party/cmake/modules/SDLOptions.cmake", [
        ('if(STATICALLY_LINK)\n    message(STATUS "Statically Linking SDL")',
         'if(STATICALLY_LINK AND NOT ANDROID)\n    message(STATUS "Statically Linking SDL")'),
    ])

    # The runtime's ARM64 assembly is written for Apple's assembler (Mach-O: ';' comments,
    # sym@PAGE / sym@PAGEOFF, .zerofill). Android needs ELF: translate it into a sibling file and
    # build that one. The bridge's diagnostic counters stay hidden in the library (adrp/:lo12:
    # against a preemptible symbol is not allowed in a shared object).
    mach = root / "game/kernel/asm_funcs_arm64.s"
    lines = []
    for line in mach.read_text().splitlines():
        code, sep, comment = line.partition(";")
        m = re.match(r"\s*\.zerofill\s+__DATA,__bss,(\w+),(\d+),(\d+)", code)
        if m:
            name, size, align = m.groups()
            lines += [".bss", f".balign {1 << int(align)}", f".hidden {name}", f".type {name}, %object",
                      f".size {name}, {size}", f"{name}:", f"  .zero {size}", ".text"]
            continue
        code = re.sub(r"(\w+)@PAGEOFF", r":lo12:\1", code)
        code = re.sub(r"(\w+)@PAGE\b", r"\1", code)
        lines.append(code + (("//" + comment) if sep else ""))
    lines.append('.section .note.GNU-stack,"",%progbits')
    (root / "game/kernel/asm_funcs_arm64_elf.s").write_text("\n".join(lines) + "\n")

    # ARM64 detection: Android's processor name is "aarch64" (the top CMakeLists already knows it);
    # on Android build the ELF assembly, without Apple's -arch flag.
    edit(root / "game/CMakeLists.txt", [
        ('if(CMAKE_SYSTEM_PROCESSOR MATCHES "[Aa][Rr][Mm]64")\n    set(ARM64_ARCH TRUE)',
         'if(CMAKE_SYSTEM_PROCESSOR MATCHES "[Aa][Rr][Mm]64|aarch64")\n    set(ARM64_ARCH TRUE)'),
        ('    set_source_files_properties(${OG_ASM_FUNCS_FILE} PROPERTIES COMPILE_FLAGS "-arch arm64 -g")\n',
         '    if(ANDROID)\n'
         '        set(OG_ASM_FUNCS_FILE kernel/asm_funcs_arm64_elf.s)\n'
         '        set_source_files_properties(${OG_ASM_FUNCS_FILE} PROPERTIES COMPILE_FLAGS "-g")\n'
         '    else()\n'
         '        set_source_files_properties(${OG_ASM_FUNCS_FILE} PROPERTIES COMPILE_FLAGS "-arch arm64 -g")\n'
         '    endif()\n'),
    ])

    glue = root / "game/bolt_android_glue.cpp"
    glue.write_text('''// Bolt Native: Android counterparts of Ottsel's iOS shell functions.
#include <cstdlib>
#include <string>

#include "common/util/FileUtil.h"

// Shader.cpp loads the GLSL ES translations from <this>/game/graphics/opengl_renderer/shaders.
std::string ottsel_ios_bundle_dir() {
  if (const char* dir = std::getenv("BOLT_OG_SHADER_ROOT")) {
    return dir;
  }
  return file_util::get_jak_project_dir().string();
}
''')


if __name__ == "__main__":
    main()
