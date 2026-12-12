// SPDX-License-Identifier: MIT
// Bolt companion — an OpenRAC native mod that publishes the player's progress to Bolt Native's
// companion screen (the AYN Thor's bottom display). It changes nothing in the game.
//
// Per tick it reads, through the OpenRAC mod API (SDK 1.9+):
//   * bolts            api->bolts(0)                         (all games)
//   * level / phase    api->play_status + api->level_name     (all games)
//   * gold bolts       GoldBolts_CountCollected (rac1 hook point, original called directly)
// and hands them to Bolt through bolt/engine_shim.h, which is a no-op outside Bolt, so the mod is
// harmless in the desktop OpenRAC launcher too.
#include <cstdint>
#include <cstdio>
#include <cstring>

#include "bolt/engine_shim.h"
#include "openrac/openrac_mod.h"

namespace {

const openrac_api* g_api = nullptr;
openrac_mod* g_mod = nullptr;
bool g_rac1 = false;

using CountFn = int32_t (*)();
CountFn g_gold_collected = nullptr;  // the game's own function (or an earlier mod's replacement)

// Pass-through replacement: taking the hook point is how a mod gets the original to call.
int32_t gold_collected_passthrough() { return g_gold_collected ? g_gold_collected() : 0; }

const char* phase_name(int32_t phase) {
    switch (phase) {
        case OPENRAC_PLAY_PLAYING: return "playing";
        case OPENRAC_PLAY_SCENE: return "cutscene";
        case OPENRAC_PLAY_MENU: return "menu";
        default: return "loading";
    }
}

void on_frame(void*) {
    if (!bolt::shim::telemetry_begin()) return;  // Bolt rate-limits to ~10 Hz

    openrac_play_status st{};
    st.size = sizeof(st);
    const bool have_status = g_api->play_status && g_api->play_status(&st) == OPENRAC_HOOK_OK;
    if (have_status) {
        const char* name = st.level >= 0 && g_api->level_name ? g_api->level_name(st.level) : nullptr;
        bolt::shim::telemetry_area(name ? name : "Menu");
        bolt::shim::telemetry_state(phase_name(st.phase));
    }
    // Only read game state while a level is up: in the front end the counters are stale.
    if (have_status && st.level >= 0) {
        if (g_api->bolts) bolt::shim::telemetry_set("bolts", g_api->bolts(0), 0);
        if (g_rac1 && g_gold_collected) {
            bolt::shim::telemetry_set("gold_bolts", g_gold_collected(), 40);
        }
    }
    bolt::shim::telemetry_end();
}

}  // namespace

extern "C" {

OPENRAC_MOD_DEFINE("bolt-companion", "1.0.0")

OPENRAC_MOD_EXPORT int openrac_mod_load(const openrac_api* api, openrac_mod* mod) {
    g_api = api;
    g_mod = mod;
    if (api->api_major != 1 || api->api_minor < 9) {
        api->fail(mod, "Bolt companion needs OpenRAC mod interface 1.9 or newer");
        return 1;
    }
    char id[24];
    std::snprintf(id, sizeof(id), "%s", api->game);
    g_rac1 = std::strcmp(api->game, "rac1") == 0;
    bolt::shim::telemetry_open(id);

    if (g_rac1) {
        void* original = nullptr;
        const int r = api->hook(mod, "rac1.gold_bolt.count_collected", "i32()",
                                reinterpret_cast<void*>(&gold_collected_passthrough), &original);
        if (r == OPENRAC_HOOK_OK) g_gold_collected = reinterpret_cast<CountFn>(original);
        else api->log(mod, OPENRAC_LOG_INFO, "gold bolt counter unavailable in this build");
    }
    api->on_frame(mod, on_frame, nullptr);
    api->log(mod, OPENRAC_LOG_INFO,
             bolt::shim::active() ? "publishing to Bolt Native" : "Bolt Native not present: idle");
    return 0;
}

}  // extern "C"
