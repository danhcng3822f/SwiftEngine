#pragma once

#include <cstdint>
#include <cstdio>
#include <cstring>

namespace swift_guard {

inline bool IsRunningUnderBinaryTranslator() {
    static int s_cached = -1;
    if (s_cached >= 0) {
        return s_cached == 1;
    }
    int found = 0;
    FILE* fp = fopen("/proc/self/maps", "r");
    if (fp != nullptr) {
        char line[512];
        while (fgets(line, sizeof(line), fp) != nullptr) {
            if (strstr(line, "libndk_translation") != nullptr ||
                strstr(line, "libhoudini") != nullptr ||
                strstr(line, "libarm_translation") != nullptr) {
                found = 1;
                break;
            }
        }
        fclose(fp);
    }
    s_cached = found;
    return found == 1;
}

inline bool IsNdkTranslationProxyStub(const void* addr) {
#if defined(__aarch64__)
    if (addr == nullptr) {
        return true;
    }
    const auto* insns = reinterpret_cast<const uint32_t*>(addr);
    // libndk_translation ARM64 proxy stubs start with 8-byte `mov x3, #0; blr x3`.
    if (insns[0] == 0xd2800003U && insns[1] == 0xd63f0060U) {
        return true;
    }
#elif defined(__arm__)
    if (addr == nullptr) {
        return true;
    }
#endif
    return false;
}

inline bool ShouldSkipDobbyHook(const void* target) {
    return IsRunningUnderBinaryTranslator() || IsNdkTranslationProxyStub(target);
}

}  // namespace swift_guard
