#include "AntiReverse.h"
#include "ObfuscateString.h"

#include <cstdlib>
#include <cstring>
#include <stdio.h>
#include <sys/prctl.h>

namespace swift_sec {

void HardenProcessEnvironment(bool release_mode) {
    if (release_mode) {
        prctl(PR_SET_DUMPABLE, 0, 0, 0, 0);
    }
}

NativeIntegrityReport InspectNativeIntegrity() {
    NativeIntegrityReport report{0, 0};

    auto status_path = SWIFT_OBF("/proc/self/status");
    FILE* fp = fopen(status_path.c_str(), "r");
    if (fp) {
        auto tracer_prefix = SWIFT_OBF("TracerPid:");
        const size_t prefix_len = strlen(tracer_prefix.c_str());
        char line[256];
        while (fgets(line, sizeof(line), fp)) {
            if (strncmp(line, tracer_prefix.c_str(), prefix_len) == 0) {
                report.tracer_pid = atoi(line + prefix_len);
                if (report.tracer_pid > 0) {
                    report.flags |= (1U << 0);
                }
                break;
            }
        }
        fclose(fp);
    }

    auto maps_path = SWIFT_OBF("/proc/self/maps");
    FILE* maps = fopen(maps_path.c_str(), "r");
    if (maps) {
        auto tok_frida = SWIFT_OBF("frida");
        auto tok_gadget = SWIFT_OBF("gadget");
        auto tok_sub = SWIFT_OBF("substrate");
        char line[512];
        while (fgets(line, sizeof(line), maps)) {
            if (strstr(line, tok_frida.c_str())) {
                report.flags |= (1U << 1);
            }
            if (strstr(line, tok_gadget.c_str())) {
                report.flags |= (1U << 2);
            }
            if (strstr(line, tok_sub.c_str())) {
                report.flags |= (1U << 3);
            }
        }
        fclose(maps);
    }

    return report;
}

}  // namespace swift_sec
