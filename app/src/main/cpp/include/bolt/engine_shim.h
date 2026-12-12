// SPDX-License-Identifier: MIT
// Bolt Native — header-only shim for engine patches.
//
// An engine patched for Bolt includes this header and calls bolt::shim::*. The calls resolve
// libboltcore.so's functions lazily with dlopen(RTLD_NOLOAD) + dlsym, so:
//   * the engine has no link-time dependency on Bolt (its CMake is untouched),
//   * outside Bolt (desktop builds, the engine's own launcher) every call is a cheap no-op,
//   * Android's per-library symbol namespaces don't matter (System.loadLibrary is RTLD_LOCAL).
// Keep this file dependency-free: it is copied verbatim into engine trees by the patches.
#pragma once

#include <cstdint>
#include <cstdlib>

#if defined(__ANDROID__) || defined(__linux__)
#include <dlfcn.h>
#define BOLT_SHIM_HAS_DL 1
#else
#define BOLT_SHIM_HAS_DL 0
#endif

namespace bolt::shim {

struct Api {
    int (*telemetry_open)(const char*) = nullptr;
    int (*telemetry_begin)() = nullptr;
    void (*telemetry_set)(const char*, int32_t, int32_t) = nullptr;
    void (*telemetry_set_area)(const char*) = nullptr;
    void (*telemetry_set_state)(const char*) = nullptr;
    void (*telemetry_end)() = nullptr;
    int (*runtime_init)(int) = nullptr;
    void (*frame_begin)() = nullptr;
    void (*frame_end)() = nullptr;
    int (*fps_cap)() = nullptr;
    float (*resolution_scale)() = nullptr;
};

inline const Api& api() {
    static const Api a = [] {
        Api r;
#if BOLT_SHIM_HAS_DL
        void* lib = dlopen("libboltcore.so", RTLD_NOW | RTLD_NOLOAD);
        if (lib == nullptr) return r;
        auto sym = [lib](const char* name) { return dlsym(lib, name); };
        r.telemetry_open = reinterpret_cast<int (*)(const char*)>(sym("bolt_telemetry_open"));
        r.telemetry_begin = reinterpret_cast<int (*)()>(sym("bolt_telemetry_begin"));
        r.telemetry_set =
            reinterpret_cast<void (*)(const char*, int32_t, int32_t)>(sym("bolt_telemetry_set"));
        r.telemetry_set_area = reinterpret_cast<void (*)(const char*)>(sym("bolt_telemetry_set_area"));
        r.telemetry_set_state =
            reinterpret_cast<void (*)(const char*)>(sym("bolt_telemetry_set_state"));
        r.telemetry_end = reinterpret_cast<void (*)()>(sym("bolt_telemetry_end"));
        r.runtime_init = reinterpret_cast<int (*)(int)>(sym("bolt_runtime_init"));
        r.frame_begin = reinterpret_cast<void (*)()>(sym("bolt_frame_begin"));
        r.frame_end = reinterpret_cast<void (*)()>(sym("bolt_frame_end"));
        r.fps_cap = reinterpret_cast<int (*)()>(sym("bolt_runtime_fps_cap"));
        r.resolution_scale = reinterpret_cast<float (*)()>(sym("bolt_runtime_resolution_scale"));
#endif
        return r;
    }();
    return a;
}

inline bool active() { return api().telemetry_open != nullptr; }

inline void telemetry_open(const char* game) {
    if (api().telemetry_open) api().telemetry_open(game);
}
// Returns true when this frame should publish (rate-limited inside Bolt).
inline bool telemetry_begin() { return api().telemetry_begin && api().telemetry_begin() != 0; }
inline void telemetry_set(const char* key, int32_t value, int32_t max = 0) {
    if (api().telemetry_set) api().telemetry_set(key, value, max);
}
inline void telemetry_area(const char* area) {
    if (api().telemetry_set_area) api().telemetry_set_area(area);
}
inline void telemetry_state(const char* state) {
    if (api().telemetry_set_state) api().telemetry_set_state(state);
}
inline void telemetry_end() {
    if (api().telemetry_end) api().telemetry_end();
}

// ADPF frame hints. Call runtime_init once from the thread whose frames you bracket.
inline void runtime_init_from_env() {
    if (!api().runtime_init) return;
    const char* fps = std::getenv("BOLT_TARGET_FPS");
    api().runtime_init(fps ? std::atoi(fps) : 60);
}
inline void frame_begin() {
    if (api().frame_begin) api().frame_begin();
}
inline void frame_end() {
    if (api().frame_end) api().frame_end();
}
inline int fps_cap() { return api().fps_cap ? api().fps_cap() : 0; }
inline float resolution_scale() { return api().resolution_scale ? api().resolution_scale() : 1.0f; }

}  // namespace bolt::shim
