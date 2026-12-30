#pragma once

#include <cstdint>

namespace swift_sec {

struct NativeIntegrityReport {
    int32_t tracer_pid;
    uint32_t flags;
};

void HardenProcessEnvironment(bool release_mode);
NativeIntegrityReport InspectNativeIntegrity();

}  // namespace swift_sec
