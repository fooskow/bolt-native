// SPDX-License-Identifier: GPL-3.0-or-later
// Bolt Native — custom Vulkan driver probe (see gpu_driver.h).
//
// Same loading scheme as OpenRAC's port/android/gpu_driver.cpp and the Android emulators:
// libadrenotools opens a private copy of the system libvulkan.so whose driver lookup is redirected
// to the package's library. It needs Qualcomm's kernel driver (/dev/kgsl-3d0).
#include "gpu_driver.h"

#include <dlfcn.h>
#include <sys/stat.h>

#include <cstdio>
#include <sstream>
#include <vector>

#include <vulkan/vulkan.h>

#if BOLT_ADRENOTOOLS
#include <adrenotools/driver.h>
#endif

namespace bolt::gpu {
namespace {

bool exists(const std::string& p) {
    struct stat st{};
    return ::stat(p.c_str(), &st) == 0;
}

std::string folder(std::string p) {
    if (!p.empty() && p.back() != '/') p += '/';
    return p;
}

std::string version_string(uint32_t v) {
    char buf[32];
    std::snprintf(buf, sizeof(buf), "%u.%u.%u", VK_API_VERSION_MAJOR(v), VK_API_VERSION_MINOR(v),
                  VK_API_VERSION_PATCH(v));
    return buf;
}

void describe(PFN_vkGetInstanceProcAddr gipa, ProbeResult* r) {
    auto create = reinterpret_cast<PFN_vkCreateInstance>(gipa(nullptr, "vkCreateInstance"));
    if (create == nullptr) {
        r->detail = "vkCreateInstance missing";
        return;
    }
    VkApplicationInfo app{};
    app.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    app.pApplicationName = "Bolt Native driver probe";
    app.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo info{};
    info.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    info.pApplicationInfo = &app;
    VkInstance instance = VK_NULL_HANDLE;
    const VkResult res = create(&info, nullptr, &instance);
    if (res != VK_SUCCESS) {
        r->detail = "vkCreateInstance failed (" + std::to_string(int(res)) + ")";
        return;
    }
    r->instance = true;
    auto destroy = reinterpret_cast<PFN_vkDestroyInstance>(gipa(instance, "vkDestroyInstance"));
    auto enumerate = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(
        gipa(instance, "vkEnumeratePhysicalDevices"));
    auto props = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(
        gipa(instance, "vkGetPhysicalDeviceProperties"));
    uint32_t count = 0;
    if (enumerate && props && enumerate(instance, &count, nullptr) == VK_SUCCESS && count > 0) {
        std::vector<VkPhysicalDevice> devices(count);
        enumerate(instance, &count, devices.data());
        VkPhysicalDeviceProperties p{};
        props(devices[0], &p);
        r->device = p.deviceName;
        r->api_version = version_string(p.apiVersion);
        // Mesa encodes driverVersion like the Vulkan API version; Qualcomm uses its own scheme.
        r->driver_version = version_string(p.driverVersion);
    } else {
        r->detail = "no Vulkan device";
    }
    if (destroy) destroy(instance, nullptr);
}

std::string esc(const std::string& s) {
    std::string o;
    for (char c : s) {
        if (c == '"' || c == '\\') o += '\\';
        if (static_cast<unsigned char>(c) >= 0x20) o += c;
    }
    return o;
}

}  // namespace

ProbeResult probe(const std::string& driver_dir, const std::string& library,
                  const std::string& native_lib_dir) {
    ProbeResult r;
    void* vulkan = nullptr;
    if (library.empty()) {
        vulkan = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
        r.loaded = vulkan != nullptr;
        if (!r.loaded) r.detail = "system libvulkan.so not found";
    } else {
        if (!exists("/dev/kgsl-3d0")) {
            r.detail = "not an Adreno GPU (/dev/kgsl-3d0 missing): custom drivers need Qualcomm";
            return r;
        }
        if (!exists(folder(driver_dir) + library)) {
            r.detail = library + " is not in the package folder";
            return r;
        }
#if BOLT_ADRENOTOOLS
        const std::string redirect = folder(driver_dir) + "redirect/";
        const std::string patched = folder(driver_dir) + "patched/";
        ::mkdir(redirect.c_str(), 0700);
        ::mkdir(patched.c_str(), 0700);
        vulkan = adrenotools_open_libvulkan(RTLD_NOW,
                                            ADRENOTOOLS_DRIVER_CUSTOM | ADRENOTOOLS_DRIVER_FILE_REDIRECT,
                                            patched.c_str(), folder(native_lib_dir).c_str(),
                                            folder(driver_dir).c_str(), library.c_str(),
                                            redirect.c_str(), nullptr);
        r.loaded = vulkan != nullptr;
        if (!r.loaded) r.detail = "libadrenotools could not load the package";
#else
        (void)native_lib_dir;
        r.detail = "built without libadrenotools";
        return r;
#endif
    }
    if (vulkan == nullptr) return r;
    auto gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(vulkan, "vkGetInstanceProcAddr"));
    if (gipa == nullptr) {
        r.detail = "vkGetInstanceProcAddr missing";
        return r;
    }
    describe(gipa, &r);
    return r;
}

std::string to_json(const ProbeResult& r) {
    std::ostringstream o;
    o << "{\"loaded\":" << (r.loaded ? "true" : "false")
      << ",\"instance\":" << (r.instance ? "true" : "false") << ",\"device\":\"" << esc(r.device)
      << "\",\"driverVersion\":\"" << esc(r.driver_version) << "\",\"apiVersion\":\""
      << esc(r.api_version) << "\",\"detail\":\"" << esc(r.detail) << "\"}";
    return o.str();
}

}  // namespace bolt::gpu
