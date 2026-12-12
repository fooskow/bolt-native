// SPDX-License-Identifier: GPL-3.0-or-later
// Bolt Native — loading a custom Adreno Vulkan driver package (Turnip, Qualcomm's newer drivers)
// through libadrenotools, and probing it.
#pragma once

#include <string>

namespace bolt::gpu {

struct ProbeResult {
    bool loaded = false;          // the package's library was loaded in place of the system's
    bool instance = false;        // a Vulkan instance could be created on it
    std::string device;           // "Turnip Adreno (TM) 740"
    std::string driver_version;   // as the driver reports it
    std::string api_version;      // "1.3.289"
    std::string detail;           // human-readable reason when something failed
};

// Loads `library` from `driver_dir` (app-private storage, never sdcard) with hooks from
// `native_lib_dir` (ApplicationInfo.nativeLibraryDir). Empty `library` probes the system driver.
// Intended to run in a throw-away process (DriverProbeService, ":probe"): a broken driver can
// crash, and a loaded driver cannot be unloaded.
ProbeResult probe(const std::string& driver_dir, const std::string& library,
                  const std::string& native_lib_dir);

std::string to_json(const ProbeResult& r);

}  // namespace bolt::gpu
