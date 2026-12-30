#ifndef C_SWIFT_PLATFORM_H
#define C_SWIFT_PLATFORM_H

#include <stdbool.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct {
    int32_t tracer_pid;
    uint32_t threat_flags;
} se_proc_audit_t;

typedef struct se_mutex se_mutex_t;

se_mutex_t* se_mutex_create(void);
void se_mutex_destroy(se_mutex_t* mtx);
void se_mutex_lock(se_mutex_t* mtx);
void se_mutex_unlock(se_mutex_t* mtx);

int32_t se_get_pid(void);
uint64_t se_monotonic_ms(void);
void se_disable_dumpable(void);
se_proc_audit_t se_scan_proc_environment(void);
bool se_probe_local_port(uint16_t port);
void se_log_info(const char* msg);
void se_log_warn(const char* msg);

// Implemented in Swift via @_cdecl and forwarded by JNI exports
void swift_engine_boot(const char* host_package, bool release_mode);
int32_t swift_engine_evaluate_security(bool deep_scan);
int32_t swift_engine_check_package_policy(const char* package_name);
void swift_engine_set_menu_enabled(bool enabled);
bool swift_engine_is_menu_enabled(void);
void swift_engine_sync_overlay_state(
    const char* package_name,
    bool overlay_visible,
    bool hook_rendered,
    bool fallback_active,
    bool match_active,
    bool target_loaded,
    int32_t surface_width,
    int32_t surface_height
);
int32_t swift_engine_export_status_json(char* out_buf, int32_t out_cap);
int32_t swift_engine_get_identity(char* out_buf, int32_t out_cap);
uint64_t swift_engine_derive_session_token(const char* seed);

#ifdef __cplusplus
}
#endif

#endif
