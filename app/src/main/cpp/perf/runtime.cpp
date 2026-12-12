// SPDX-License-Identifier: GPL-3.0-or-later
// Bolt Native — ADPF frame hints and the thermal policy shared with engines (see bolt/runtime.h).
#include "bolt/runtime.h"

#include <atomic>
#include <ctime>
#include <dlfcn.h>
#include <mutex>
#include <unistd.h>
#include <vector>

#ifdef __ANDROID__
#include <android/log.h>
#define BOLT_LOG(...) __android_log_print(ANDROID_LOG_INFO, "BoltRuntime", __VA_ARGS__)
#else
#include <cstdio>
#define BOLT_LOG(...) (std::fprintf(stderr, __VA_ARGS__), std::fputc('\n', stderr))
#endif

namespace {

// APerformanceHint is API 33. We resolve it at run time so the app keeps minSdk 28.
struct HintApi {
    using GetManager = void* (*)();
    using CreateSession = void* (*)(void*, const int32_t*, size_t, int64_t);
    using UpdateTarget = int (*)(void*, int64_t);
    using ReportActual = int (*)(void*, int64_t);
    using SetThreads = int (*)(void*, const int32_t*, size_t);
    using CloseSession = void (*)(void*);

    GetManager get_manager = nullptr;
    CreateSession create_session = nullptr;
    UpdateTarget update_target = nullptr;
    ReportActual report_actual = nullptr;
    SetThreads set_threads = nullptr;  // API 34
    CloseSession close_session = nullptr;

    bool load() {
        void* lib = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
        if (lib == nullptr) return false;
        get_manager = reinterpret_cast<GetManager>(dlsym(lib, "APerformanceHint_getManager"));
        create_session =
            reinterpret_cast<CreateSession>(dlsym(lib, "APerformanceHint_createSession"));
        update_target = reinterpret_cast<UpdateTarget>(
            dlsym(lib, "APerformanceHint_updateTargetWorkDuration"));
        report_actual = reinterpret_cast<ReportActual>(
            dlsym(lib, "APerformanceHint_reportActualWorkDuration"));
        set_threads = reinterpret_cast<SetThreads>(dlsym(lib, "APerformanceHint_setThreads"));
        close_session = reinterpret_cast<CloseSession>(dlsym(lib, "APerformanceHint_closeSession"));
        return get_manager && create_session && update_target && report_actual;
    }
};

HintApi g_api;
std::mutex g_mutex;
void* g_session = nullptr;
std::vector<int32_t> g_tids;
thread_local int64_t t_frame_start = 0;

std::atomic<int> g_thermal{0};
std::atomic<int> g_fps_cap{0};
std::atomic<float> g_res_scale{1.0f};

int64_t now_ns() {
    timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return int64_t(ts.tv_sec) * 1000000000LL + ts.tv_nsec;
}

int64_t target_ns(int fps) { return fps > 0 ? 1000000000LL / fps : 16666667LL; }

}  // namespace

extern "C" {

int bolt_runtime_init(int target_fps) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_session != nullptr) return 0;
    if (!g_api.load()) {
        BOLT_LOG("ADPF unavailable (needs Android 13): running without frame hints");
        return -1;
    }
    void* manager = g_api.get_manager();
    if (manager == nullptr) return -1;
    g_tids = {gettid()};
    g_session = g_api.create_session(manager, g_tids.data(), g_tids.size(), target_ns(target_fps));
    BOLT_LOG("ADPF session %s (target %d fps)", g_session ? "created" : "refused", target_fps);
    return g_session ? 0 : -1;
}

void bolt_runtime_add_thread(int32_t tid) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_session == nullptr || g_api.set_threads == nullptr) return;
    for (int32_t t : g_tids)
        if (t == tid) return;
    g_tids.push_back(tid);
    g_api.set_threads(g_session, g_tids.data(), g_tids.size());
}

void bolt_frame_begin(void) { t_frame_start = now_ns(); }

void bolt_frame_end(void) {
    if (g_session == nullptr || t_frame_start == 0) return;
    const int64_t work = now_ns() - t_frame_start;
    if (work > 0) g_api.report_actual(g_session, work);
}

void bolt_runtime_set_target_fps(int target_fps) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_session != nullptr) g_api.update_target(g_session, target_ns(target_fps));
}

int bolt_runtime_thermal_level(void) { return g_thermal.load(std::memory_order_relaxed); }
int bolt_runtime_fps_cap(void) { return g_fps_cap.load(std::memory_order_relaxed); }
float bolt_runtime_resolution_scale(void) { return g_res_scale.load(std::memory_order_relaxed); }

void bolt_runtime_publish_policy(int thermal_level, int fps_cap, float resolution_scale) {
    g_thermal.store(thermal_level, std::memory_order_relaxed);
    const int old_cap = g_fps_cap.exchange(fps_cap, std::memory_order_relaxed);
    g_res_scale.store(resolution_scale, std::memory_order_relaxed);
    if (old_cap != fps_cap && fps_cap > 0) bolt_runtime_set_target_fps(fps_cap);
}

}  // extern "C"
