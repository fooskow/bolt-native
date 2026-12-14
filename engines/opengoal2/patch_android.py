#!/usr/bin/env python3
"""Jak II and Jak 3 for Android: the Switch port of OpenGOAL (jak-project-switch: ARM64 GOAL bridges,
mips2c trampolines and the jak2/jak3 fixes made on real hardware) built as a Linux AArch64 program
(no __SWITCH__: libnx, deko3d and the Switch's GLES shims stay out), with Ottsel's additive OpenGL ES
layer (ottsel_gles_compat.h macros, ottsel_gles.cpp shims, GLSL ES shader translation at build time)
on top of OpenGOAL's own renderer, and a native OpenGL ES 3.2 context from SDL.

Every edit is anchored on exact text and asserted; running it twice changes nothing.

usage: patch_android.py <switch-tree> <ottsel-patch>
"""
import pathlib
import re
import sys

root = pathlib.Path(sys.argv[1])
ottsel_patch = pathlib.Path(sys.argv[2]).read_text()


def edit(path, pairs):
    s = path.read_text()
    orig = s
    for old, new in pairs:
        if new in s:
            continue
        n = s.count(old)
        assert n == 1, f"{path}: anchor found {n} times:\n{old}"
        s = s.replace(old, new)
    if s != orig:
        path.write_text(s)
        print(f"patched: {path}")


def new_file_from_patch(rel):
    """The content of a file the Ottsel patch adds (new file mode), from its diff."""
    m = re.search(r"^diff --git a/" + re.escape(rel) + r" b/" + re.escape(rel) + r"\n(.*?)(?=^diff --git |\Z)",
                  ottsel_patch, re.M | re.S)
    assert m, f"{rel} not in the Ottsel patch"
    body = m.group(1)
    assert "new file mode" in body, f"{rel} is not a new file in the Ottsel patch"
    hunk = body[body.index("@@"):]
    lines = [l[1:] for l in hunk.splitlines()[1:] if l.startswith("+")]
    return "\n".join(lines) + "\n"


# 1. Ottsel's OpenGL ES layer (additive files).
for rel in ("game/graphics/ottsel_gles_compat.h", "game/graphics/ottsel_gles.cpp"):
    dst = root / rel
    if not dst.exists():
        dst.write_text(new_file_from_patch(rel))
        print(f"added: {dst}")
# ottsel_gles.cpp also replaces desktop symbols for iOS: not on Android (gfx.cpp, dialogs build normally).
edit(root / "game/graphics/ottsel_gles.cpp", [
    ("// Desktop-only pieces the renderer's translation units reference.",
     "#ifndef BOLT_ANDROID\n// Desktop-only pieces the renderer's translation units reference."),
    ("OverlordStreamMemory g_overlord_stream_memory;\n}  // namespace jak3\n#endif",
     "OverlordStreamMemory g_overlord_stream_memory;\n}  // namespace jak3\n#endif  // BOLT_ANDROID\n#endif"),
])

# 2. A native OpenGL ES 3.2 context, and glad loaded through EGL (gladLoadGL opens desktop libGL).
gl = root / "game/graphics/pipelines/opengl.cpp"
edit(gl, [
    ("#else\n    SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_CORE);\n"
     "    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION, 4);\n",
     "#elif defined(BOLT_ANDROID)\n"
     "    SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_ES);\n"
     "    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION, 3);\n"
     "    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION, 2);\n"
     "#else\n    SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_CORE);\n"
     "    SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION, 4);\n"),
])
s = gl.read_text()
if "bolt_glad_load" not in s:
    assert s.count("if (!gladLoadGL()) {") == 1, "opengl.cpp: gladLoadGL anchor"
    s = s.replace("if (!gladLoadGL()) {", "if (!bolt_glad_load()) {")
    # A small helper before the first function that uses it.
    anchor = "static bool gl_inited = false;"
    assert s.count(anchor) == 1, "opengl.cpp: gl_inited anchor"
    s = s.replace(anchor, '''#ifdef BOLT_ANDROID
// glad through SDL's EGL loader, then the ES entry points glad's desktop tables skip (Ottsel).
static bool bolt_glad_load() {
  if (!gladLoadGLLoader((GLADloadproc)SDL_GL_GetProcAddress)) return false;
  ottsel_gles_load_missing((void* (*)(const char*))SDL_GL_GetProcAddress);
  return true;
}
#else
static bool bolt_glad_load() { return gladLoadGL(); }
#endif
''' + anchor)
    gl.write_text(s)
    print(f"patched: {gl}")

# 3. ES 3.0: draw buffer 0 must be COLOR_ATTACHMENT0 (each level has its own framebuffer).
edit(root / "game/graphics/opengl_renderer/opengl_utils.cpp", [
    ("    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0 + i, GL_TEXTURE_2D, m_texture, i);\n"
     "    GLenum draw_buffers[1] = {GLenum(GL_COLOR_ATTACHMENT0 + i)};",
     "#ifdef BOLT_ANDROID\n    const GLenum attachment = GL_COLOR_ATTACHMENT0;\n#else\n"
     "    const GLenum attachment = GL_COLOR_ATTACHMENT0 + i;\n#endif\n"
     "    glFramebufferTexture2D(GL_FRAMEBUFFER, attachment, GL_TEXTURE_2D, m_texture, i);\n"
     "    GLenum draw_buffers[1] = {attachment};"),
])

# 4. The x86-64 Linux debugger (ptrace user_regs) does not exist on ARM64 Android: OpenGOAL's stub.
xdbg = root / "common/cross_os_debug/xdbg.cpp"
s = xdbg.read_text()
if "defined(__linux) && !defined(__ANDROID__)" not in s:
    n = s.count("#ifdef __linux\n")
    assert n == 2, f"xdbg.cpp: {n} '#ifdef __linux'"
    s = s.replace("#ifdef __linux\n", "#if defined(__linux) && !defined(__ANDROID__)\n")
    # macOS's stub branch (POSIX ThreadID, no debugger) serves Android as well.
    assert s.count("#elif __APPLE__\n") == 1, "xdbg.cpp: macOS stub branch"
    s = s.replace("#elif __APPLE__\n", "#elif defined(__APPLE__) || defined(__ANDROID__)\n")
    # That branch only declares attach_and_break (macOS never links the debugger): define it here.
    old_decl = "bool attach_and_break(const ThreadID& tid);\n"
    assert s.count(old_decl) == 1, "xdbg.cpp: attach_and_break declaration"
    s = s.replace(old_decl, "#ifdef __ANDROID__\nbool attach_and_break(const ThreadID& tid) {\n  return false;\n}\n"
                  "#else\n" + old_decl + "#endif\n")
    xdbg.write_text(s)
    print(f"patched: {xdbg}")

# 5. Android stand-ins force-included in C++ (android.cmake) and Bolt's shell functions.
(root / "game/bolt_android_compat.h").write_text('''// Bolt Native: Android stand-ins, force-included in OpenGOAL's C++ sources (android.cmake).
#pragma once
#if defined(__ANDROID__) && defined(__cplusplus)
#include <cstddef>
#include <sys/mman.h>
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
(root / "game/bolt_android_glue.cpp").write_text('''// Bolt Native: Android counterparts of Ottsel's iOS shell functions.
#include <cstdlib>
#include <string>

#include "common/util/FileUtil.h"

std::string ottsel_ios_bundle_dir() {
  if (const char* dir = std::getenv("BOLT_OG_SHADER_ROOT")) return dir;
  return file_util::get_jak_project_dir().string();
}
''')

# 6. curl without OpenSSL on Android (no system OpenSSL; the game needs no HTTPS).
# gk exits at once on a CPU without AVX (x86 only); the Switch tree skips the check only for
# __SWITCH__. On the Thor's ARM64 it always failed before gk's own log existed.
edit(root / "game/main.cpp", [
    ("#if !defined(__SWITCH__)\n  if (!get_cpu_info().has_avx) {",
     "#if !defined(__SWITCH__) && !(defined(BOLT_ANDROID) && defined(__aarch64__))\n  if (!get_cpu_info().has_avx) {"),
    ("#endif  // !defined(__SWITCH__)\n\n  // set up file paths",
     "#endif  // !defined(__SWITCH__) && !BOLT_ANDROID\n\n  // set up file paths"),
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
    ("  cubeb_init(&mCtx, \"OpenGOAL\", nullptr);",
     "  // Bolt: cubeb tries OpenSL ES first on Android, whose backend has no get_min_latency, so the\n  // stream was never opened (no sound, and cutscenes synced to audio streams never advanced).\n  // Ask for AAudio (Android 8+) first; cubeb falls back to its default order if it fails.\n  cubeb_init(&mCtx, \"OpenGOAL\", \"aaudio\");"),
    ("  err = cubeb_get_min_latency(mCtx, &outparam, &latency);\n  if (err != CUBEB_OK) {\n    lg::error(\"Cubeb init failed\");\n    return;\n  }",
     "  err = cubeb_get_min_latency(mCtx, &outparam, &latency);\n  if (err != CUBEB_OK) {\n    // Bolt: a backend without a latency query still plays; use ~21 ms at 48 kHz.\n    lg::warn(\"cubeb: no minimum latency ({}), using 1024 frames\", err);\n    latency = 1024;\n    err = CUBEB_OK;\n  }"),
])
edit(root / "game/graphics/opengl_renderer/sprite/GlowRenderer.cpp", [
    ("  glBindTexture(GL_TEXTURE_2D, m_ogl.probe_fbo_depth_tex);\n  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);\n  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);",
     "  glBindTexture(GL_TEXTURE_2D, m_ogl.probe_fbo_depth_tex);\n  // Bolt: GLES 3 depth/stencil textures are not filterable; with LINEAR the texture is incomplete,\n  // reads return 0 and every glow passes its depth test (lights seen through walls).\n  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);\n  glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);"),
])

edit(root / "CMakeLists.txt", [
    ("    set(CURL_USE_OPENSSL ON)\n",
     "    if(ANDROID)\n        set(CURL_ENABLE_SSL OFF)\n        set(CURL_USE_OPENSSL OFF)\n    else()\n"
     "        set(CURL_USE_OPENSSL ON)\n    endif()\n"),
])
print("Jak II / Jak 3 Android tree ready")
