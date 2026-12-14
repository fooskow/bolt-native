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

    # The GOAL <-> C bridges: Ottsel wired its ARM64 assembly into the kernel only for Apple
    # (`defined __APPLE__ && defined __aarch64__`) and sends every __linux__ build to the x86-64
    # System V bridges. On Android (Linux, AArch64) use the ARM64 bridges.
    for rel in ("game/kernel/common/kscheme.cpp", "game/mips2c/mips2c_private.h"):
        f = root / rel
        t = f.read_text()
        if "defined(__linux__) && !defined(__aarch64__)" not in t:
            assert "#elif defined __APPLE__ && defined __aarch64__" in t, f"{rel}: ARM64 branch not found"
            t = t.replace("#ifdef __linux__\n", "#if defined(__linux__) && !defined(__aarch64__)\n")
            t = t.replace("#elif defined __APPLE__ && defined __aarch64__", "#elif defined __aarch64__")
            f.write_text(t)
            print(f"patched: {f}")

    # Ottsel's no-emit runtime (OTTSEL_NO_EMIT, set by android.cmake) maps EE memory writable and
    # flips code pages to read+execute as it links them, healing missed pages with a Darwin-only
    # signal handler. Android apps may map read+write+execute memory: the EE heap is mapped RWX and
    # linked code stays writable (the heap is reused for data when levels change), so no fault
    # handler is needed. The instruction cache is flushed where Ottsel flushes it.
    edit(root / "game/runtime.cpp", [
        ("(u8*)mmap((void*)EE_MAIN_MEM_MAP, EE_MAIN_MEM_SIZE, PROT_READ | PROT_WRITE,",
         "(u8*)mmap((void*)EE_MAIN_MEM_MAP, EE_MAIN_MEM_SIZE, PROT_READ | PROT_WRITE | BOLT_EE_EXEC,"),
    ])
    for rel in ("game/kernel/jak1/kscheme.cpp", "game/kernel/jak1/klink.cpp"):
        f = root / rel
        t = f.read_text()
        if "BOLT_EE_WRITE" not in t:
            assert "PROT_READ | PROT_EXEC" in t, f"{rel}: RX flip not found"
            t = t.replace("PROT_READ | PROT_EXEC", "PROT_READ | PROT_EXEC | BOLT_EE_WRITE")
            f.write_text(t)
            print(f"patched: {f}")
    (root / "game/bolt_android_compat.h").write_text('''// Bolt Native: Android stand-ins, force-included in OpenGOAL's C++ sources (android.cmake).
#pragma once
#if defined(__ANDROID__) && defined(__cplusplus)
#include <cstddef>
#include <sys/mman.h>
// Darwin's instruction cache flush, used by Ottsel's no-emit linker after code is written.
static inline void sys_icache_invalidate(void* start, size_t len) {
  __builtin___clear_cache(static_cast<char*>(start), static_cast<char*>(start) + len);
}
#endif
#ifndef BOLT_EE_EXEC
#define BOLT_EE_EXEC 0
#endif
#ifndef BOLT_EE_WRITE
#define BOLT_EE_WRITE 0
#endif
''')

    # Ottsel's extractor always compiles GOAL for x86 (Ottsel compiles ARM64 with a separate goalc
    # run on the Mac) and has no --instruction-set option, so CLI11 rejected Bolt's command line
    # with ExtrasError (exit 109). Give it the same option the Switch tree has, defaulting to ARM64
    # on ARM64, so the whole setup stays one on-device step.
    ext = root / "decompiler/extractor/main.cpp"
    edit(ext, [
        ("ExtractorErrorCode compile(const fs::path& iso_data_path, const std::string& data_subfolder) {",
         "ExtractorErrorCode compile(const fs::path& iso_data_path, const std::string& data_subfolder,\n"
         "                           emitter::InstructionSet bolt_isa) {"),
        ("  Compiler compiler(game_name_to_version(version_info.game_name), emitter::InstructionSet::X86);",
         "  Compiler compiler(game_name_to_version(version_info.game_name), bolt_isa);"),
        ('  app.add_flag("-f,--folder", flag_folder, "Take ISO input from a folder");\n',
         '  app.add_flag("-f,--folder", flag_folder, "Take ISO input from a folder");\n'
         '#if defined(__aarch64__)\n'
         '  std::string bolt_isa_name = "arm64";\n'
         '#else\n'
         '  std::string bolt_isa_name = "x86";\n'
         '#endif\n'
         '  app.add_option("--instruction-set", bolt_isa_name, "x86 or arm64 GOAL code generation");\n'),
        ("    const auto status_code = compile(iso_data_path, data_subfolder);",
         "    const auto bolt_isa = (bolt_isa_name == \"x86\" || bolt_isa_name == \"x86_64\")\n"
         "                              ? emitter::InstructionSet::X86\n"
         "                              : emitter::InstructionSet::ARM64;\n"
         "    lg::info(\"compiling GOAL for {}\", bolt_isa == emitter::InstructionSet::X86 ? \"x86\" : \"arm64\");\n"
         "    const auto status_code = compile(iso_data_path, data_subfolder, bolt_isa);"),
        # An uncaught exception (a std::filesystem error while copying the extracted disc, a compile
        # error thrown by goalc) ended the extractor with a bare abort (exit 134): print what it was.
        ("int main(int argc, char** argv) {\n  ArgumentGuard u8_guard(argc, argv);\n\n  fs::path input_file_path;",
         "static int bolt_extractor_main(int argc, char** argv);\n"
         "int main(int argc, char** argv) {\n"
         "  try {\n"
         "    return bolt_extractor_main(argc, argv);\n"
         "  } catch (const std::exception& e) {\n"
         "    fprintf(stderr, \"ERROR: uncaught exception: %s\\n\", e.what());\n"
         "    fflush(stderr);\n"
         "    return 120;\n"
         "  }\n"
         "}\n"
         "static int bolt_extractor_main(int argc, char** argv) {\n  ArgumentGuard u8_guard(argc, argv);\n\n  fs::path input_file_path;"),
    ])

    # gk exits at once on a CPU without AVX (x86 only): on the Thor's ARM64 that check always
    # fails ("Your CPU does not support AVX") before gk's own log exists. On ARM64 SIMD goes
    # through sse2neon and GOAL is compiled for ARM64, as on the Switch and Apple Silicon.
    edit(root / "game/main.cpp", [
        ("  if (!get_cpu_info().has_avx) {\n// Check if we are on a modern enough version of macOS",
         "  if (!get_cpu_info().has_avx && !BOLT_ANDROID_SKIP_AVX_CHECK) {\n// Check if we are on a modern enough version of macOS"),
        ("void setup_logging(", "#if defined(BOLT_ANDROID) && defined(__aarch64__)\n#define BOLT_ANDROID_SKIP_AVX_CHECK 1\n#else\n#define BOLT_ANDROID_SKIP_AVX_CHECK 0\n#endif\n\nvoid setup_logging("),
    ])

    # ImGui (the debug overlay and some menus) compiled "#version 430" shaders on OpenGL ES, which
    # the driver rejects ("Invalid #version") on every frame: GLSL ES 3.00 on Android.
    edit(root / "game/graphics/pipelines/opengl.cpp", [
        ("#ifdef __APPLE__\n    init_imgui(window, gl_context, \"#version 410\");\n#else",
         "#if defined(BOLT_ANDROID)\n    init_imgui(window, gl_context, \"#version 300 es\");\n#elif defined(__APPLE__)\n    init_imgui(window, gl_context, \"#version 410\");\n#else"),
    ])

    # Audio: AAudio first, and a missing latency query no longer aborts the stream.
    # Glow: GLES-correct depth copy for the glow occlusion probes.
    edit(root / "game/sound/989snd/player.cpp", [
        ("  const auto init_err = cubeb_init(&mCtx, \"OpenGOAL\", nullptr);",
         "  // Bolt: cubeb tries OpenSL ES first on Android, whose backend has no get_min_latency, so the\n  // stream was never opened (no sound, and cutscenes synced to audio streams never advanced).\n  // Ask for AAudio (Android 8+) first; cubeb falls back to its default order if it fails.\n  const auto init_err = cubeb_init(&mCtx, \"OpenGOAL\", \"aaudio\");"),
        ("  lg::info(\"OTTSEL AUDIO: output latency result={} frames={}\", err, latency);\n  if (err != CUBEB_OK) {\n    lg::error(\"Cubeb init failed\");\n    return;\n  }",
         "  lg::info(\"OTTSEL AUDIO: output latency result={} frames={}\", err, latency);\n  if (err != CUBEB_OK) {\n    // Bolt: a backend without a latency query still plays; use ~21 ms at 48 kHz.\n    lg::warn(\"cubeb: no minimum latency ({}), using 1024 frames\", err);\n    latency = 1024;\n    err = CUBEB_OK;\n  }"),
    ])
    edit(root / "game/graphics/opengl_renderer/sprite/GlowRenderer.cpp", [
        ("    glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT, m_ogl.probe_fbo_w, m_ogl.probe_fbo_h, 0,\n                 GL_DEPTH_COMPONENT, GL_UNSIGNED_INT, NULL);",
         "    // Bolt: same format as the scene's depth buffer, or GLES refuses the depth blit.\n    glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH24_STENCIL8, m_ogl.probe_fbo_w, m_ogl.probe_fbo_h, 0,\n                 GL_DEPTH_STENCIL, GL_UNSIGNED_INT_24_8, NULL);"),
        ("  glBindTexture(GL_TEXTURE_2D, m_ogl.probe_fbo_depth_tex);\n  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);\n  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);",
         "  glBindTexture(GL_TEXTURE_2D, m_ogl.probe_fbo_depth_tex);\n  // Bolt: GLES 3 depth/stencil textures are not filterable; with LINEAR the texture is incomplete,\n  // reads return 0 and every glow passes its depth test (lights seen through walls).\n  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);\n  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);"),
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
