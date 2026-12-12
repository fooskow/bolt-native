// SPDX-License-Identifier: MIT
// Bolt Native — telemetry writer (see include/bolt/telemetry.h).
#if !defined(_POSIX_C_SOURCE) || _POSIX_C_SOURCE < 200809L
#undef _POSIX_C_SOURCE
#define _POSIX_C_SOURCE 200809L
#endif
#include "bolt/telemetry.h"

#include <fcntl.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>

static bolt_telemetry* g_map = NULL;
static uint64_t g_last_ns = 0;
static int g_open = 0;

/* 100 ms between publishes: the companion polls at 4 Hz, so faster buys nothing. */
#define BOLT_TELEMETRY_PERIOD_NS 100000000ull

static uint64_t now_ns(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000ull + (uint64_t)ts.tv_nsec;
}

static void copy_text(char* dst, size_t cap, const char* src) {
    if (src == NULL) {
        dst[0] = '\0';
        return;
    }
    size_t n = strlen(src);
    if (n >= cap) n = cap - 1;
    memcpy(dst, src, n);
    memset(dst + n, 0, cap - n);
}

int bolt_telemetry_open(const char* game_id) {
    if (g_open) return 0;
    const char* path = getenv(BOLT_TELEMETRY_ENV);
    if (path == NULL || path[0] == '\0') return -1;
    int fd = open(path, O_RDWR | O_CREAT | O_CLOEXEC, 0600);
    if (fd < 0) return -1;
    if (ftruncate(fd, (off_t)sizeof(bolt_telemetry)) != 0) {
        close(fd);
        return -1;
    }
    void* p = mmap(NULL, sizeof(bolt_telemetry), PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
    close(fd);
    if (p == MAP_FAILED) return -1;
    g_map = (bolt_telemetry*)p;
    __atomic_store_n(&g_map->seq, 1u, __ATOMIC_RELEASE);
    memset((char*)g_map + 12, 0, sizeof(bolt_telemetry) - 12);
    g_map->magic = BOLT_TELEMETRY_MAGIC;
    g_map->version = BOLT_TELEMETRY_VERSION;
    copy_text(g_map->game, sizeof(g_map->game), game_id);
    __atomic_store_n(&g_map->seq, 2u, __ATOMIC_RELEASE);
    g_open = 1;
    return 0;
}

int bolt_telemetry_begin(void) {
    if (!g_open) return 0;
    uint64_t t = now_ns();
    if (t - g_last_ns < BOLT_TELEMETRY_PERIOD_NS) return 0;
    g_last_ns = t;
    uint32_t s = __atomic_load_n(&g_map->seq, __ATOMIC_RELAXED);
    __atomic_store_n(&g_map->seq, s | 1u, __ATOMIC_RELEASE); /* odd: writing */
    __atomic_thread_fence(__ATOMIC_SEQ_CST);
    return 1;
}

void bolt_telemetry_set(const char* key, int32_t value, int32_t max) {
    if (!g_open || key == NULL) return;
    uint32_t n = g_map->count;
    for (uint32_t i = 0; i < n; ++i) {
        if (strncmp(g_map->counters[i].key, key, BOLT_TELEMETRY_KEY_LEN) == 0) {
            g_map->counters[i].value = value;
            g_map->counters[i].max = max;
            return;
        }
    }
    if (n >= BOLT_TELEMETRY_MAX_COUNTERS) return;
    copy_text(g_map->counters[n].key, BOLT_TELEMETRY_KEY_LEN, key);
    g_map->counters[n].value = value;
    g_map->counters[n].max = max;
    g_map->count = n + 1;
}

void bolt_telemetry_set_area(const char* area) {
    if (g_open) copy_text(g_map->area, sizeof(g_map->area), area);
}

void bolt_telemetry_set_state(const char* state) {
    if (g_open) copy_text(g_map->state, sizeof(g_map->state), state);
}

void bolt_telemetry_end(void) {
    if (!g_open) return;
    g_map->updated_ns = now_ns();
    __atomic_thread_fence(__ATOMIC_SEQ_CST);
    uint32_t s = __atomic_load_n(&g_map->seq, __ATOMIC_RELAXED);
    __atomic_store_n(&g_map->seq, (s | 1u) + 1u, __ATOMIC_RELEASE); /* even: stable */
}
