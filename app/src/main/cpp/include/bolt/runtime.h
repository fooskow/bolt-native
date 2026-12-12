// SPDX-License-Identifier: MIT
// Bolt Native — runtime services an engine can opt into with a few lines of patch.
//
// libboltcore.so is loaded in the ":game" process before the engine library, so an engine patch
// can call these through the header (linking against libboltcore) or look them up with dlsym
// (no link dependency: see BOLT_RUNTIME_DLSYM below).
//
//  * Frame pacing hints (ADPF): Android's PerformanceHintManager learns the real work time of the
//    game and render threads and picks the lowest CPU clocks that still hit the target. On a
//    Snapdragon 8 Gen 2 this is the single biggest lever on battery and skin temperature for a
//    game that is not GPU bound. Engines that already use ADPF (OpenRAC) should not call these.
//  * The thermal state Bolt's governor decided (0 normal .. 3 critical) and the frame-rate cap it
//    wants, so an engine can adapt (lower resolution scale, cap 30) without its own policy.
#ifndef BOLT_RUNTIME_H
#define BOLT_RUNTIME_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Starts a hint session for the calling thread (call from the game's main loop thread) with a
 * target frame rate. Returns 0 when ADPF is available (Android 13+), -1 otherwise (harmless). */
int bolt_runtime_init(int target_fps);

/* Adds another thread (the render thread) to the session. */
void bolt_runtime_add_thread(int32_t tid);

/* Brackets one frame's CPU work on the main thread. */
void bolt_frame_begin(void);
void bolt_frame_end(void);

/* Changes the target (e.g. the governor capped the game to 30). */
void bolt_runtime_set_target_fps(int target_fps);

/* What Bolt's thermal governor wants right now, refreshed by the Kotlin side. */
int bolt_runtime_thermal_level(void); /* 0 normal, 1 warm, 2 hot, 3 critical */
int bolt_runtime_fps_cap(void);       /* 0 = no cap, else 30/40/60 */
float bolt_runtime_resolution_scale(void); /* 0.5 .. 2.0, 1.0 default */

/* Called from Kotlin through JNI (ThermalGovernor). */
void bolt_runtime_publish_policy(int thermal_level, int fps_cap, float resolution_scale);

#ifdef __cplusplus
}
#endif

#endif /* BOLT_RUNTIME_H */
