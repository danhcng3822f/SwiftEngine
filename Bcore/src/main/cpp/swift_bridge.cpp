#include "swift_bridge.h"

#include <dlfcn.h>
#include <pthread.h>

namespace swift_bridge {
namespace {

using FnBoot = void (*)(const char*, bool);
using FnEvalSec = int32_t (*)(bool);
using FnCheckPkg = int32_t (*)(const char*);
using FnIsMenu = bool (*)();
using FnSyncOverlay = void (*)(const char*, bool, bool, bool, bool, bool, int32_t, int32_t);

struct DispatchTable {
    void* handle = nullptr;
    FnBoot boot = nullptr;
    FnEvalSec eval_sec = nullptr;
    FnCheckPkg check_pkg = nullptr;
    FnIsMenu is_menu = nullptr;
    FnSyncOverlay sync_overlay = nullptr;
};

pthread_once_t g_once = PTHREAD_ONCE_INIT;
DispatchTable g_table;

void InitOnce() {
    // Only bind to SwiftEngineCore when already loaded by the host UI/:black process;
    // avoid mapping the Swift runtime into virtualized :p* child processes.
    g_table.handle = dlopen("libSwiftEngineCore.so", RTLD_NOLOAD | RTLD_NOW);
    if (!g_table.handle) {
        return;
    }
    g_table.boot = reinterpret_cast<FnBoot>(dlsym(g_table.handle, "swift_engine_boot"));
    g_table.eval_sec =
        reinterpret_cast<FnEvalSec>(dlsym(g_table.handle, "swift_engine_evaluate_security"));
    g_table.check_pkg =
        reinterpret_cast<FnCheckPkg>(dlsym(g_table.handle, "swift_engine_check_package_policy"));
    g_table.is_menu =
        reinterpret_cast<FnIsMenu>(dlsym(g_table.handle, "swift_engine_is_menu_enabled"));
    g_table.sync_overlay =
        reinterpret_cast<FnSyncOverlay>(dlsym(g_table.handle, "swift_engine_sync_overlay_state"));
}

const DispatchTable& GetTable() {
    pthread_once(&g_once, InitOnce);
    return g_table;
}

}  // namespace

void Boot(const char* host_package, bool release_mode) {
    const auto& t = GetTable();
    if (t.boot) {
        t.boot(host_package ? host_package : "", release_mode);
    }
}

int32_t EvaluateSecurity(bool deep_scan) {
    const auto& t = GetTable();
    if (t.eval_sec) {
        return t.eval_sec(deep_scan);
    }
    return -1;
}

int32_t CheckPackagePolicy(const char* package_name) {
    const auto& t = GetTable();
    if (t.check_pkg) {
        return t.check_pkg(package_name ? package_name : "");
    }
    return 0;
}

bool IsMenuEnabled() {
    const auto& t = GetTable();
    if (t.is_menu) {
        return t.is_menu();
    }
    return true;
}

void SyncOverlayState(const char* package_name,
                      bool overlay_visible,
                      bool hook_rendered,
                      bool fallback_active,
                      bool match_active,
                      bool target_loaded,
                      int32_t surface_width,
                      int32_t surface_height) {
    const auto& t = GetTable();
    if (t.sync_overlay) {
        t.sync_overlay(package_name ? package_name : "",
                       overlay_visible,
                       hook_rendered,
                       fallback_active,
                       match_active,
                       target_loaded,
                       surface_width,
                       surface_height);
    }
}

}  // namespace swift_bridge
