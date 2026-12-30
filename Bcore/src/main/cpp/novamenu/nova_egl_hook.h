#pragma once

#include <android/native_window.h>
#include <mutex>
#include <vector>

// Install the eglSwapBuffers hook via Dobby.
// Must run after dlopen returns (not inside __attribute__((constructor))).
bool InstallEglHook();

// True once a real non-HWUI app GLES3 context has rendered at least one frame
// through HookedEglSwapBuffers.
bool NovaHasHookRendered();

// Active surface dimensions used by the last rendered menu frame (0 if not yet ready).
void NovaGetSurfaceSize(int* out_width, int* out_height);

// Fallback TextureView renderer for apps that do not swap a game GLES3 window
// surface (e.g. normal View/Compose/SkiaVk apps or ES2-only games).
void NovaStartFallbackOverlay(ANativeWindow* window);
void NovaStopFallbackOverlay();

struct TouchEvent {
    int action = 0;  // 0=DOWN, 1=UP, 2=MOVE, 3=CANCEL
    float x = 0.0F;
    float y = 0.0F;
};

extern std::mutex g_touch_mutex;
extern std::vector<TouchEvent> g_pending_touches;
