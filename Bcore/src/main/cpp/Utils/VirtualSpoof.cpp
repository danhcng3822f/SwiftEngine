#include <sys/system_properties.h>
#include <cstring>
#include "./xdl.h"
#include <android/log.h>
#include <dlfcn.h>
#include "Dobby/dobby.h"
#include "TranslatorGuard.h"


#define LOG_TAG "VirtualSpoof"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

struct SpoofedProp {
    const char* key;
    const char* value;
};

SpoofedProp spoofed_props[] = {
        // Only mask emulator-detection properties; spoofing hardware/egl/abi breaks
        // GPU and Vulkan/EGL driver loading on MediaTek, Exynos, Tensor, and 32-bit devices.
        {"ro.kernel.qemu", "0"},
        {"ro.kernel.android.qemud", ""},
        {"ro.boot.qemu", "0"},
    {nullptr, nullptr}
};


static int (*orig_system_property_get)(const char *name, char *value) = nullptr;


int my_system_property_get(const char *name, char *value) {
    if (!value) {
        return 0;
    }
    if (!name) {
        value[0] = '\0';
        return 0;
    }
    for (int i = 0; spoofed_props[i].key != nullptr; ++i) {
        if (strcmp(name, spoofed_props[i].key) == 0) {
            size_t len = strlen(spoofed_props[i].value);
            if (len >= PROP_VALUE_MAX) {
                len = PROP_VALUE_MAX - 1;
            }
            memcpy(value, spoofed_props[i].value, len);
            value[len] = '\0';
            return static_cast<int>(len);
        }
    }
    if (orig_system_property_get) {
        return orig_system_property_get(name, value);
    }
    value[0] = '\0';
    return 0;
}

static bool is_emulator_environment() {
    char val[PROP_VALUE_MAX] = {};
    if (__system_property_get("ro.kernel.qemu", val) > 0 && strcmp(val, "1") == 0) {
        return true;
    }
    val[0] = '\0';
    if (__system_property_get("ro.boot.qemu", val) > 0 && strcmp(val, "1") == 0) {
        return true;
    }
    val[0] = '\0';
    if (__system_property_get("ro.kernel.android.qemud", val) > 0 && val[0] != '\0') {
        return true;
    }
    return false;
}

void install_property_get_hook() {
    if (!is_emulator_environment()) {
        LOGD("Real device detected; skipping __system_property_get Dobby hook");
        return;
    }
    if (swift_guard::IsRunningUnderBinaryTranslator()) {
        LOGD("Binary translator detected; skipping __system_property_get Dobby hook");
        return;
    }
    void* handle = xdl_open("libc.so", XDL_DEFAULT);
    void* target = xdl_dsym(handle, "__system_property_get", nullptr);
    if (target) {
        if (swift_guard::ShouldSkipDobbyHook(target)) {
            LOGD("Target is proxy stub; skipping __system_property_get Dobby hook");
        } else if (DobbyHook(target, (void*)my_system_property_get, (void**)&orig_system_property_get) == 0) {
            LOGD("Spoof installed successfully");
        } else {
            LOGD("Spoof hook failed");
        }
        xdl_close(handle);
    } else{
        xdl_close(handle);
    }

}


__attribute__((constructor)) void init_virtual_spoof()
{
    install_property_get_hook();
    LOGD("VirtualSpoof: __system_property_get hook loaded");
}
