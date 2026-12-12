// SPDX-License-Identifier: GPL-3.0-or-later
// Bolt Native — JNI bridge for dev.boltnative.core.NativeCore.
#include <jni.h>

#include <string>

#include "bolt/runtime.h"
#include "disc/disc.h"
#include "driver/gpu_driver.h"

namespace bolt::perf {
std::string topology_json();
int pin_current_thread_to_fast_cores(int top_clusters);
}  // namespace bolt::perf

namespace {

std::string str(JNIEnv* env, jstring s) {
    if (s == nullptr) return {};
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

jstring jstr(JNIEnv* env, const std::string& s) { return env->NewStringUTF(s.c_str()); }

std::string error_json(const std::string& msg) {
    std::string e;
    for (char c : msg) {
        if (c == '"' || c == '\\') e += '\\';
        e += c;
    }
    return "{\"error\":\"" + e + "\"}";
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL Java_dev_boltnative_core_NativeCore_identifyDisc(JNIEnv* env, jobject,
                                                                           jstring path) {
    std::string err;
    auto image = bolt::disc::open_image(str(env, path), &err);
    if (!image) return jstr(env, error_json(err));
    bolt::disc::Identity id;
    if (!bolt::disc::identify(*image, &id, &err)) return jstr(env, error_json(err));
    return jstr(env, bolt::disc::to_json(id));
}

// Returns null on success, else the error. `listener` is a dev.boltnative.core.ProgressListener
// (boolean onProgress(long done, long total)), may be null.
JNIEXPORT jstring JNICALL Java_dev_boltnative_core_NativeCore_convertToIso(JNIEnv* env, jobject,
                                                                           jstring src,
                                                                           jstring dst,
                                                                           jobject listener) {
    std::string err;
    auto image = bolt::disc::open_image(str(env, src), &err);
    if (!image) return jstr(env, err);
    jmethodID on_progress = nullptr;
    if (listener != nullptr) {
        jclass cls = env->GetObjectClass(listener);
        on_progress = env->GetMethodID(cls, "onProgress", "(JJ)Z");
    }
    const bool ok = bolt::disc::convert_to_iso(
        *image, str(env, dst),
        [&](uint64_t done, uint64_t total) {
            if (on_progress == nullptr) return true;
            const jboolean go =
                env->CallBooleanMethod(listener, on_progress, jlong(done), jlong(total));
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
                return false;
            }
            return go == JNI_TRUE;
        },
        &err);
    return ok ? nullptr : jstr(env, err);
}

JNIEXPORT jstring JNICALL Java_dev_boltnative_core_NativeCore_probeDriver(JNIEnv* env, jobject,
                                                                          jstring dir,
                                                                          jstring library,
                                                                          jstring nativeLibDir) {
    const auto r = bolt::gpu::probe(str(env, dir), str(env, library), str(env, nativeLibDir));
    return jstr(env, bolt::gpu::to_json(r));
}

JNIEXPORT jstring JNICALL Java_dev_boltnative_core_NativeCore_cpuTopology(JNIEnv* env, jobject) {
    return jstr(env, bolt::perf::topology_json());
}

JNIEXPORT jint JNICALL Java_dev_boltnative_core_NativeCore_pinToFastCores(JNIEnv*, jobject,
                                                                          jint clusters) {
    return bolt::perf::pin_current_thread_to_fast_cores(clusters);
}

JNIEXPORT void JNICALL Java_dev_boltnative_core_NativeCore_publishPolicy(JNIEnv*, jobject,
                                                                         jint level, jint fpsCap,
                                                                         jfloat scale) {
    bolt_runtime_publish_policy(level, fpsCap, scale);
}

}  // extern "C"
