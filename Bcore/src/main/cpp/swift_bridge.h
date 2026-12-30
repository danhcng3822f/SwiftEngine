#pragma once

#include <cstdint>

namespace swift_bridge {

void Boot(const char* host_package, bool release_mode);
int32_t EvaluateSecurity(bool deep_scan);
int32_t CheckPackagePolicy(const char* package_name);
bool IsMenuEnabled();
void SyncOverlayState(const char* package_name,
                      bool overlay_visible,
                      bool hook_rendered,
                      bool fallback_active,
                      bool match_active,
                      bool target_loaded,
                      int32_t surface_width,
                      int32_t surface_height);

}  // namespace swift_bridge
