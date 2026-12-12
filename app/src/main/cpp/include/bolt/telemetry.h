// SPDX-License-Identifier: MIT
// Bolt Native — companion telemetry ABI.
//
// A game engine running in Bolt's ":game" process publishes a handful of named counters
// (power cells, gold bolts, clue bottles...) into a small memory-mapped file. The companion
// screen on the AYN Thor's bottom display polls that file a few times a second.
//
// Design rules:
//  * Fixed-size, POD, little-endian, no pointers: the file is read from Kotlin through a
//    MappedByteBuffer, so the layout below is the contract (offsets are asserted).
//  * Single writer (the engine), many readers. A seqlock (odd = writing) makes torn reads
//    detectable without any lock shared across languages.
//  * Writing costs a few hundred nanoseconds: engines may publish every frame, but
//    bolt_telemetry_publish() rate-limits itself to ~10 Hz to keep cache traffic negligible.
//  * MIT licensed on purpose: GPL engines (OpenRAC), ISC engines (OpenGOAL) and MIT mods can
//    all include it.
#ifndef BOLT_TELEMETRY_H
#define BOLT_TELEMETRY_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define BOLT_TELEMETRY_MAGIC 0x544C4F42u /* "BOLT" */
#define BOLT_TELEMETRY_VERSION 1u
#define BOLT_TELEMETRY_MAX_COUNTERS 24
#define BOLT_TELEMETRY_KEY_LEN 24
#define BOLT_TELEMETRY_TEXT_LEN 48

/* Environment variable through which Bolt tells the engine where the file lives. */
#define BOLT_TELEMETRY_ENV "BOLT_TELEMETRY_FILE"

typedef struct bolt_counter {
    char key[BOLT_TELEMETRY_KEY_LEN]; /* stable id, e.g. "power_cells" (see docs/COMPANION.md) */
    int32_t value;                    /* current value */
    int32_t max;                      /* total available, 0 when unknown */
} bolt_counter; /* 32 bytes */

typedef struct bolt_telemetry {
    uint32_t magic;          /* BOLT_TELEMETRY_MAGIC */
    uint32_t version;        /* BOLT_TELEMETRY_VERSION */
    uint32_t seq;            /* seqlock: odd while the writer is inside */
    uint32_t count;          /* counters in use */
    uint64_t updated_ns;     /* CLOCK_MONOTONIC of the last publish */
    char game[16];           /* catalog id: "jak1", "rac1", "sly2"... */
    char area[BOLT_TELEMETRY_TEXT_LEN];  /* level / planet / episode, engine wording */
    char state[BOLT_TELEMETRY_TEXT_LEN]; /* "playing", "cutscene", "menu"... */
    bolt_counter counters[BOLT_TELEMETRY_MAX_COUNTERS];
} bolt_telemetry;

/* Layout contract with app/src/main/java/dev/boltnative/companion/TelemetryReader.kt */
#ifdef __cplusplus
static_assert(sizeof(bolt_counter) == 32, "bolt_counter layout");
static_assert(sizeof(bolt_telemetry) == 24 + 16 + 48 + 48 + 32 * BOLT_TELEMETRY_MAX_COUNTERS,
              "bolt_telemetry layout");
#else
_Static_assert(sizeof(bolt_counter) == 32, "bolt_counter layout");
_Static_assert(sizeof(bolt_telemetry) == 24 + 16 + 48 + 48 + 32 * BOLT_TELEMETRY_MAX_COUNTERS,
               "bolt_telemetry layout");
#endif

/* Writer API (telemetry.c). All functions are no-ops when BOLT_TELEMETRY_FILE is unset, so an
 * engine built with the hook still runs unchanged outside Bolt. */

/* Opens/maps the file named by $BOLT_TELEMETRY_FILE and stamps the game id. Returns 0 on success. */
int bolt_telemetry_open(const char* game_id);

/* Starts a frame of updates. Returns 0 when this call is rate-limited (skip the work). */
int bolt_telemetry_begin(void);

/* Sets a counter by key (creates it on first use). */
void bolt_telemetry_set(const char* key, int32_t value, int32_t max);

/* Sets the free-text area / state strings (truncated to fit). */
void bolt_telemetry_set_area(const char* area);
void bolt_telemetry_set_state(const char* state);

/* Publishes what was set since bolt_telemetry_begin(). */
void bolt_telemetry_end(void);

#ifdef __cplusplus
}
#endif

#endif /* BOLT_TELEMETRY_H */
