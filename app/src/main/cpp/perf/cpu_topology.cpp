// SPDX-License-Identifier: GPL-3.0-or-later
// Bolt Native — CPU clusters read from sysfs, for the performance overlay and the optional
// "pin game thread to performance cores" toggle.
//
// Measured note carried over from the OpenGOAL Switch port (JAK2_JAK3_ROLLOUT_PLAN.md): core
// pinning was neutral there, so Bolt ships it OFF by default and only exposes it per game as an
// experiment. Android's scheduler with ADPF hints usually does better than a fixed mask.
#include <sched.h>
#include <unistd.h>

#include <fstream>
#include <map>
#include <sstream>
#include <string>
#include <vector>

namespace bolt::perf {
namespace {

long read_long(const std::string& path) {
    std::ifstream in(path);
    long v = -1;
    in >> v;
    return v;
}

}  // namespace

struct Core {
    int id;
    long capacity;  // relative compute capacity (1024 = biggest), -1 if unknown
    long max_khz;
};

std::vector<Core> cores() {
    std::vector<Core> out;
    const long n = sysconf(_SC_NPROCESSORS_CONF);
    for (int i = 0; i < n; ++i) {
        const std::string base = "/sys/devices/system/cpu/cpu" + std::to_string(i);
        out.push_back({i, read_long(base + "/cpu_capacity"),
                       read_long(base + "/cpufreq/cpuinfo_max_freq")});
    }
    return out;
}

// {"cores":[{"id":0,"capacity":325,"maxKhz":2016000},...],"clusters":[[0,1,2],[3,4,5,6],[7]]}
std::string topology_json() {
    const auto cs = cores();
    std::map<long, std::vector<int>> clusters;  // keyed by max frequency (ascending)
    std::ostringstream o;
    o << "{\"cores\":[";
    for (size_t i = 0; i < cs.size(); ++i) {
        if (i) o << ',';
        o << "{\"id\":" << cs[i].id << ",\"capacity\":" << cs[i].capacity
          << ",\"maxKhz\":" << cs[i].max_khz << '}';
        clusters[cs[i].max_khz].push_back(cs[i].id);
    }
    o << "],\"clusters\":[";
    bool first = true;
    for (const auto& [khz, ids] : clusters) {
        if (!first) o << ',';
        first = false;
        o << '[';
        for (size_t i = 0; i < ids.size(); ++i) o << (i ? "," : "") << ids[i];
        o << ']';
    }
    o << "]}";
    return o.str();
}

// Pins the calling thread to the cores of the fastest `top_clusters` clusters. Returns 0 on success.
int pin_current_thread_to_fast_cores(int top_clusters) {
    const auto cs = cores();
    std::map<long, std::vector<int>> clusters;
    for (const auto& c : cs) clusters[c.max_khz].push_back(c.id);
    cpu_set_t set;
    CPU_ZERO(&set);
    int taken = 0;
    for (auto it = clusters.rbegin(); it != clusters.rend() && taken < top_clusters; ++it, ++taken)
        for (int id : it->second) CPU_SET(id, &set);
    return sched_setaffinity(0, sizeof(set), &set);
}

}  // namespace bolt::perf
