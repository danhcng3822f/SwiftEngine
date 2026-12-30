// eglSwapBuffers hook + fallback TextureView GL renderer for BlackBox.
//
// Primary path: renders directly inside non-HWUI OpenGL ES 3+ game contexts
// (e.g. DemoGLSurfaceView, Unity, Cocos) during eglSwapBuffers.
//
// Fallback path: for apps that render only with SkiaVk/SkiaGL HWUI or ES2,
// NovaOverlayManager attaches a transparent TextureView and drives an
// isolated GLES 3 render loop on this module's ANativeWindow, shutting down
// cleanly if a real app GL thread later swaps buffers.

#include "nova_egl_hook.h"
#include "nova_elf.h"
#include "nova_features.h"
#include "nova_hud.h"
#include "nova_touch.h"

#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <android/log.h>
#include <dlfcn.h>
#include <pthread.h>
#include <sys/prctl.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cfloat>
#include <cstdio>
#include <cstring>
#include <ctime>
#include <mutex>
#include <vector>

#include <dobby.h>
#include "../Utils/TranslatorGuard.h"

#include "imgui/imgui.h"
#include "imgui/backends/imgui_impl_opengl3.h"

#define LOG_TAG "NovaMenu"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

void LoadEmbeddedFonts();
void SetNovaDisplaySize(int width, int height);
void SetupNovaMenuStyle();
void RenderRemakeMenu();
bool IsNovaMenuVisible();
void SyncNavAnimations();
void ResetMenuState();
void ClearNovaGestureState();

std::mutex g_touch_mutex;
std::vector<TouchEvent> g_pending_touches;

namespace {

constexpr int kActionDown = 0;
constexpr int kActionUp = 1;
constexpr int kActionMove = 2;
constexpr int kActionCancel = 3;
constexpr int kMinSurfaceDimension = 200;
constexpr int64_t kStaleContextThresholdNs = 400000000LL;  // 400 ms

using EglSwapBuffersFn = EGLBoolean (*)(EGLDisplay, EGLSurface);
std::atomic<EglSwapBuffersFn> g_orig_swap_buffers{nullptr};

std::mutex g_imgui_mutex;
bool g_hook_installed = false;
bool g_imgui_ready = false;
bool g_ever_initialized = false;
EGLContext g_owner_context = EGL_NO_CONTEXT;
pthread_t g_owner_thread{};
int64_t g_last_hook_swap_ns = 0;

std::atomic<bool> g_hook_rendered{false};
std::atomic<bool> g_want_hook{false};
std::atomic<bool> g_fallback_active{false};
std::atomic<bool> g_fallback_stop{false};
std::atomic<bool> g_fallback_exited{true};
std::mutex g_fallback_lifecycle_mutex;
bool g_fallback_thread_joined = true;
pthread_t g_fallback_thread{};

std::atomic<int> g_width{0};
std::atomic<int> g_height{0};
double g_last_frame_seconds = 0.0;

thread_local bool t_in_hook = false;
thread_local bool t_is_fallback_thread = false;

int64_t NowNs() {
    timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<int64_t>(ts.tv_sec) * 1000000000LL +
           static_cast<int64_t>(ts.tv_nsec);
}

bool IsHwuiThread() {
    char name[16] = {};
    if (prctl(PR_GET_NAME, name, 0, 0, 0) != 0) {
        return false;
    }
    return std::strcmp(name, "RenderThread") == 0 ||
           std::strncmp(name, "hwuiTask", 8) == 0;
}

bool IsGles3OrHigher() {
    const char* ver = reinterpret_cast<const char*>(glGetString(GL_VERSION));
    if (ver == nullptr) {
        return false;
    }
    int major = 0;
    int minor = 0;
    if (std::sscanf(ver, "OpenGL ES %d.%d", &major, &minor) >= 1) {
        return major >= 3;
    }
    return std::strstr(ver, "OpenGL ES 3") != nullptr;
}

struct GlState {
    GLint framebuffer;
    GLboolean color_mask[4];
    GLint unpack_alignment;
    GLboolean blend;
    GLboolean cull_face;
    GLboolean depth_test;
    GLboolean scissor_test;
    GLboolean stencil_test;
    GLint blend_src_rgb;
    GLint blend_dst_rgb;
    GLint blend_src_alpha;
    GLint blend_dst_alpha;
    GLint blend_equation_rgb;
    GLint blend_equation_alpha;
    GLint viewport[4];
    GLint scissor_box[4];
    GLint program;
    GLint active_texture;
    GLint texture_2d;
    GLint array_buffer;
    GLint element_array_buffer;
    GLint vertex_array;
};

void SaveGlState(GlState& s) {
    glGetIntegerv(GL_FRAMEBUFFER_BINDING, &s.framebuffer);
    glGetBooleanv(GL_COLOR_WRITEMASK, s.color_mask);
    glGetIntegerv(GL_UNPACK_ALIGNMENT, &s.unpack_alignment);
    s.blend = glIsEnabled(GL_BLEND);
    s.cull_face = glIsEnabled(GL_CULL_FACE);
    s.depth_test = glIsEnabled(GL_DEPTH_TEST);
    s.scissor_test = glIsEnabled(GL_SCISSOR_TEST);
    s.stencil_test = glIsEnabled(GL_STENCIL_TEST);
    glGetIntegerv(GL_BLEND_SRC_RGB, &s.blend_src_rgb);
    glGetIntegerv(GL_BLEND_DST_RGB, &s.blend_dst_rgb);
    glGetIntegerv(GL_BLEND_SRC_ALPHA, &s.blend_src_alpha);
    glGetIntegerv(GL_BLEND_DST_ALPHA, &s.blend_dst_alpha);
    glGetIntegerv(GL_BLEND_EQUATION_RGB, &s.blend_equation_rgb);
    glGetIntegerv(GL_BLEND_EQUATION_ALPHA, &s.blend_equation_alpha);
    glGetIntegerv(GL_VIEWPORT, s.viewport);
    glGetIntegerv(GL_SCISSOR_BOX, s.scissor_box);
    glGetIntegerv(GL_CURRENT_PROGRAM, &s.program);
    glGetIntegerv(GL_ACTIVE_TEXTURE, &s.active_texture);
    glGetIntegerv(GL_TEXTURE_BINDING_2D, &s.texture_2d);
    glGetIntegerv(GL_ARRAY_BUFFER_BINDING, &s.array_buffer);
    glGetIntegerv(GL_ELEMENT_ARRAY_BUFFER_BINDING, &s.element_array_buffer);
    glGetIntegerv(GL_VERTEX_ARRAY_BINDING, &s.vertex_array);
}

void SetEnabled(GLenum cap, GLboolean enabled) {
    if (enabled == GL_TRUE) {
        glEnable(cap);
    } else {
        glDisable(cap);
    }
}

void RestoreGlState(const GlState& s) {
    glBindFramebuffer(GL_FRAMEBUFFER, static_cast<GLuint>(s.framebuffer));
    glColorMask(s.color_mask[0], s.color_mask[1], s.color_mask[2], s.color_mask[3]);
    glPixelStorei(GL_UNPACK_ALIGNMENT, s.unpack_alignment);
    glUseProgram(static_cast<GLuint>(s.program));
    glBindVertexArray(static_cast<GLuint>(s.vertex_array));
    glBindBuffer(GL_ARRAY_BUFFER, static_cast<GLuint>(s.array_buffer));
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,
                 static_cast<GLuint>(s.element_array_buffer));
    glActiveTexture(static_cast<GLenum>(s.active_texture));
    glBindTexture(GL_TEXTURE_2D, static_cast<GLuint>(s.texture_2d));

    glBlendEquationSeparate(static_cast<GLenum>(s.blend_equation_rgb),
                            static_cast<GLenum>(s.blend_equation_alpha));
    glBlendFuncSeparate(static_cast<GLenum>(s.blend_src_rgb),
                        static_cast<GLenum>(s.blend_dst_rgb),
                        static_cast<GLenum>(s.blend_src_alpha),
                        static_cast<GLenum>(s.blend_dst_alpha));

    SetEnabled(GL_BLEND, s.blend);
    SetEnabled(GL_CULL_FACE, s.cull_face);
    SetEnabled(GL_DEPTH_TEST, s.depth_test);
    SetEnabled(GL_SCISSOR_TEST, s.scissor_test);
    SetEnabled(GL_STENCIL_TEST, s.stencil_test);

    glScissor(s.scissor_box[0], s.scissor_box[1], s.scissor_box[2],
              s.scissor_box[3]);
    glViewport(s.viewport[0], s.viewport[1], s.viewport[2], s.viewport[3]);
}

void BeginFrameIO(int width, int height) {
    ImGuiIO& io = ImGui::GetIO();
    io.DisplaySize = ImVec2(static_cast<float>(width),
                            static_cast<float>(height));
    io.DisplayFramebufferScale = ImVec2(1.0F, 1.0F);

    timespec now{};
    clock_gettime(CLOCK_MONOTONIC, &now);
    const double seconds = static_cast<double>(now.tv_sec) +
                           static_cast<double>(now.tv_nsec) / 1.0e9;
    const double delta =
        g_last_frame_seconds > 0.0 ? seconds - g_last_frame_seconds : 0.0;
    io.DeltaTime = static_cast<float>(std::clamp(delta, 1.0 / 1000.0, 1.0 / 15.0));
    g_last_frame_seconds = seconds;
}

void ApplyPendingTouches() {
    std::vector<TouchEvent> touches;
    {
        std::lock_guard<std::mutex> lock(g_touch_mutex);
        touches.swap(g_pending_touches);
    }

    ImGuiIO& io = ImGui::GetIO();
    for (const TouchEvent& touch : touches) {
        io.AddMousePosEvent(touch.x, touch.y);
        switch (touch.action) {
            case kActionDown:
                io.AddMouseButtonEvent(0, true);
                break;
            case kActionUp:
                io.AddMouseButtonEvent(0, false);
                break;
            case kActionCancel:
                io.AddMouseButtonEvent(0, false);
                io.AddMousePosEvent(-FLT_MAX, -FLT_MAX);
                break;
            case kActionMove:
            default:
                break;
        }
    }
}

bool InitImGuiCurrentContext(const char* platform_name) {
    IMGUI_CHECKVERSION();
    ImGui::CreateContext();
    ImGuiIO& io = ImGui::GetIO();
    io.IniFilename = nullptr;
    io.LogFilename = nullptr;
    io.ConfigFlags |= ImGuiConfigFlags_NoMouseCursorChange;
    io.MouseDrawCursor = false;
    io.BackendPlatformName = platform_name;

    LoadEmbeddedFonts();

    if (!ImGui_ImplOpenGL3_Init("#version 300 es")) {
        LOGE("ImGui_ImplOpenGL3_Init failed");
        ImGui::DestroyContext();
        return false;
    }

    SetupNovaMenuStyle();
    if (!g_ever_initialized) {
        ResetMenuState();
        g_ever_initialized = true;
    } else {
        ClearNovaGestureState();
        ClearNovaHudGestures();
    }

    g_owner_context = eglGetCurrentContext();
    g_owner_thread = pthread_self();
    LOGI("ImGui initialised (%s) on context %p", platform_name, g_owner_context);
    return true;
}

// Tears down ImGui while the owning GL context is still current.
void ShutdownImGuiCurrentContext() {
    if (ImGui::GetCurrentContext() != nullptr) {
        ImGui_ImplOpenGL3_Shutdown();
        ImGui::DestroyContext();
    }
    g_imgui_ready = false;
    g_owner_context = EGL_NO_CONTEXT;
}

// Drops a dead/replaced GL context's ImGui state without calling glDelete* on
// the unrelated new GL context.
void DiscardDetachedImGuiContext() {
    if (ImGui::GetCurrentContext() != nullptr) {
        ImGui::DestroyContext();
    }
    g_imgui_ready = false;
    g_owner_context = EGL_NO_CONTEXT;
}

void RenderNovaFrameLocked(int width, int height) {
    g_width.store(width, std::memory_order_relaxed);
    g_height.store(height, std::memory_order_relaxed);
    SetNovaDisplaySize(width, height);

    ApplyPendingTouches();
    ImGui_ImplOpenGL3_NewFrame();
    BeginFrameIO(width, height);
    ImGui::NewFrame();

    if (IsNovaMenuVisible()) {
        RenderRemakeMenu();
    } else {
        NovaClearHitRect(kNovaHitMenu);
    }
    RenderNovaHud();
    ImGui::Render();
    ImGui_ImplOpenGL3_RenderDrawData(ImGui::GetDrawData());
}

void* FallbackRenderThread(void* arg) {
    t_is_fallback_thread = true;
    pthread_setname_np(pthread_self(), "NovaFallbackGL");

    ANativeWindow* window = static_cast<ANativeWindow*>(arg);
    EGLDisplay display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (display == EGL_NO_DISPLAY || !eglInitialize(display, nullptr, nullptr)) {
        LOGE("Fallback: eglInitialize failed");
        ANativeWindow_release(window);
        g_fallback_active.store(false, std::memory_order_release);
        g_fallback_exited.store(true, std::memory_order_release);
        return nullptr;
    }

    const EGLint config_attribs[] = {
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RED_SIZE, 8,
        EGL_GREEN_SIZE, 8,
        EGL_BLUE_SIZE, 8,
        EGL_ALPHA_SIZE, 8,
        EGL_NONE,
    };
    EGLConfig config = nullptr;
    EGLint num_configs = 0;
    if (!eglChooseConfig(display, config_attribs, &config, 1, &num_configs) ||
        num_configs == 0) {
        LOGE("Fallback: eglChooseConfig ES3 failed");
        ANativeWindow_release(window);
        g_fallback_active.store(false, std::memory_order_release);
        g_fallback_exited.store(true, std::memory_order_release);
        return nullptr;
    }

    const EGLint context_attribs[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    EGLContext context = eglCreateContext(display, config, EGL_NO_CONTEXT, context_attribs);
    EGLSurface surface = eglCreateWindowSurface(display, config, window, nullptr);
    if (context == EGL_NO_CONTEXT || surface == EGL_NO_SURFACE ||
        !eglMakeCurrent(display, surface, surface, context)) {
        LOGE("Fallback: eglCreate/MakeCurrent failed: 0x%x", eglGetError());
        if (surface != EGL_NO_SURFACE) eglDestroySurface(display, surface);
        if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context);
        ANativeWindow_release(window);
        g_fallback_active.store(false, std::memory_order_release);
        g_fallback_exited.store(true, std::memory_order_release);
        return nullptr;
    }
    eglSwapInterval(display, 1);

    LOGI("Fallback overlay GL loop started");
    while (!g_fallback_stop.load(std::memory_order_acquire) &&
           !g_want_hook.load(std::memory_order_acquire)) {
        const int64_t frame_start = NowNs();

        EGLint width = 0;
        EGLint height = 0;
        eglQuerySurface(display, surface, EGL_WIDTH, &width);
        eglQuerySurface(display, surface, EGL_HEIGHT, &height);
        if (width <= 0 || height <= 0) {
            width = ANativeWindow_getWidth(window);
            height = ANativeWindow_getHeight(window);
        }

        if (width > 0 && height > 0) {
            std::lock_guard<std::mutex> lock(g_imgui_mutex);
            if (g_fallback_stop.load(std::memory_order_relaxed) ||
                g_want_hook.load(std::memory_order_relaxed)) {
                break;
            }
            if (!g_imgui_ready) {
                g_imgui_ready = InitImGuiCurrentContext("nova_fallback_egl");
            }
            if (g_imgui_ready) {
                glBindFramebuffer(GL_FRAMEBUFFER, 0);
                glViewport(0, 0, width, height);
                glDisable(GL_DEPTH_TEST);
                glDisable(GL_CULL_FACE);
                glDisable(GL_SCISSOR_TEST);
                glDisable(GL_STENCIL_TEST);
                glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
                glClearColor(0.0F, 0.0F, 0.0F, 0.0F);
                glClear(GL_COLOR_BUFFER_BIT);
                glEnable(GL_BLEND);
                glBlendEquation(GL_FUNC_ADD);
                glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA,
                                    GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
                RenderNovaFrameLocked(width, height);
            }
        }

        EglSwapBuffersFn orig = g_orig_swap_buffers.load(std::memory_order_acquire);
        if (orig != nullptr) {
            orig(display, surface);
        } else {
            eglSwapBuffers(display, surface);
        }

        // Cap CPU usage if driver swaps without blocking on vsync.
        const int64_t elapsed_ms = (NowNs() - frame_start) / 1000000LL;
        if (elapsed_ms < 14) {
            for (int i = 0; i < 4 && !g_fallback_stop.load(std::memory_order_relaxed) &&
                            !g_want_hook.load(std::memory_order_relaxed);
                 ++i) {
                usleep(3500);
            }
        }
    }

    {
        std::lock_guard<std::mutex> lock(g_imgui_mutex);
        ShutdownImGuiCurrentContext();
    }

    eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroySurface(display, surface);
    eglDestroyContext(display, context);
    // Never call eglTerminate(display) on EGL_DEFAULT_DISPLAY: it is a
    // process-wide singleton shared with HWUI RenderThread and game GL engines.
    ANativeWindow_release(window);
    g_fallback_active.store(false, std::memory_order_release);
    g_fallback_exited.store(true, std::memory_order_release);
    LOGI("Fallback overlay GL loop stopped");
    return nullptr;
}

EGLBoolean HookedEglSwapBuffers(EGLDisplay dpy, EGLSurface surface) {
    EglSwapBuffersFn orig = g_orig_swap_buffers.load(std::memory_order_acquire);
    if (t_is_fallback_thread || t_in_hook || orig == nullptr) {
        return orig != nullptr ? orig(dpy, surface) : eglSwapBuffers(dpy, surface);
    }

    struct HookGuard {
        HookGuard() { t_in_hook = true; }
        ~HookGuard() { t_in_hook = false; }
    } guard;

    TickFeatures();

    if (IsHwuiThread()) {
        return orig(dpy, surface);
    }

    const EGLContext current = eglGetCurrentContext();
    if (current == EGL_NO_CONTEXT || dpy == EGL_NO_DISPLAY || surface == EGL_NO_SURFACE) {
        return orig(dpy, surface);
    }

    EGLint width = 0;
    EGLint height = 0;
    if (!eglQuerySurface(dpy, surface, EGL_WIDTH, &width) ||
        !eglQuerySurface(dpy, surface, EGL_HEIGHT, &height) ||
        width < kMinSurfaceDimension || height < kMinSurfaceDimension) {
        return orig(dpy, surface);
    }

    std::unique_lock<std::mutex> lock(g_imgui_mutex, std::try_to_lock);
    if (!lock.owns_lock()) {
        g_want_hook.store(true, std::memory_order_release);
        return orig(dpy, surface);
    }

    if (g_fallback_active.load(std::memory_order_acquire)) {
        // Yield for at most ~1 frame while FallbackRenderThread exits and destroys
        // its ImGui GL objects cleanly on its own EGLContext.
        g_want_hook.store(true, std::memory_order_release);
        return orig(dpy, surface);
    }

    const int64_t now_ns = NowNs();
    if (g_imgui_ready && current != g_owner_context) {
        const bool same_thread = pthread_equal(pthread_self(), g_owner_thread) != 0;
        const bool stale =
            g_last_hook_swap_ns > 0 && (now_ns - g_last_hook_swap_ns) > kStaleContextThresholdNs;
        if (!same_thread && !stale) {
            return orig(dpy, surface);
        }
        DiscardDetachedImGuiContext();
    }

    if (!g_imgui_ready) {
        if (!IsGles3OrHigher()) {
            return orig(dpy, surface);
        }
        if (!InitImGuiCurrentContext("nova_internal_egl")) {
            return orig(dpy, surface);
        }
        g_imgui_ready = true;
    }

    GlState saved{};
    SaveGlState(saved);

    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
    glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
    glViewport(0, 0, width, height);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_CULL_FACE);
    glDisable(GL_SCISSOR_TEST);
    glDisable(GL_STENCIL_TEST);
    glEnable(GL_BLEND);
    glBlendEquation(GL_FUNC_ADD);
    glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE,
                        GL_ONE_MINUS_SRC_ALPHA);

    RenderNovaFrameLocked(width, height);
    RestoreGlState(saved);

    g_last_hook_swap_ns = now_ns;
    g_hook_rendered.store(true, std::memory_order_release);
    return orig(dpy, surface);
}

}  // namespace

bool InstallEglHook() {
    if (g_hook_installed) {
        return true;
    }
    if (swift_guard::IsRunningUnderBinaryTranslator()) {
        LOGI("Binary translator active; using fallback overlay instead of Dobby EGL hook");
        return false;
    }

    void* target = NovaResolveSymbol("libEGL.so", "eglSwapBuffers");
    if (target == nullptr) {
        void* handle = dlopen("libEGL.so", RTLD_NOW);
        if (handle != nullptr) {
            target = dlsym(handle, "eglSwapBuffers");
        }
    }
    if (target == nullptr) {
        LOGE("Could not resolve eglSwapBuffers in libEGL.so");
        return false;
    }
    if (swift_guard::ShouldSkipDobbyHook(target)) {
        LOGI("eglSwapBuffers is a translator proxy stub; skipping Dobby hook");
        return false;
    }
    LOGI("eglSwapBuffers resolved at %p", target);

    EglSwapBuffersFn orig = nullptr;
    const int result = DobbyHook(
        target, reinterpret_cast<void*>(HookedEglSwapBuffers),
        reinterpret_cast<void**>(&orig));
    if (result != 0 || orig == nullptr) {
        LOGE("DobbyHook(eglSwapBuffers) failed with %d", result);
        return false;
    }
    g_orig_swap_buffers.store(orig, std::memory_order_release);

    g_hook_installed = true;
    LOGI("eglSwapBuffers hooked — trampoline at %p",
         reinterpret_cast<void*>(orig));
    return true;
}

bool NovaHasHookRendered() {
    return g_hook_rendered.load(std::memory_order_acquire);
}

void NovaGetSurfaceSize(int* out_width, int* out_height) {
    if (out_width != nullptr) {
        *out_width = g_width.load(std::memory_order_relaxed);
    }
    if (out_height != nullptr) {
        *out_height = g_height.load(std::memory_order_relaxed);
    }
}

void NovaStartFallbackOverlay(ANativeWindow* window) {
    if (window == nullptr || g_hook_rendered.load(std::memory_order_acquire)) {
        return;
    }
    NovaStopFallbackOverlay();

    std::lock_guard<std::mutex> lock(g_fallback_lifecycle_mutex);
    if (g_hook_rendered.load(std::memory_order_acquire)) {
        return;
    }
    g_want_hook.store(false, std::memory_order_release);
    g_fallback_stop.store(false, std::memory_order_release);
    g_fallback_exited.store(false, std::memory_order_release);
    g_fallback_active.store(true, std::memory_order_release);
    ANativeWindow_acquire(window);
    if (pthread_create(&g_fallback_thread, nullptr, FallbackRenderThread, window) == 0) {
        g_fallback_thread_joined = false;
    } else {
        ANativeWindow_release(window);
        g_fallback_active.store(false, std::memory_order_release);
        g_fallback_exited.store(true, std::memory_order_release);
    }
}

void NovaStopFallbackOverlay() {
    std::lock_guard<std::mutex> lock(g_fallback_lifecycle_mutex);
    if (!g_fallback_thread_joined) {
        g_fallback_stop.store(true, std::memory_order_release);
        // Bounded wait avoids main-thread ANR if eglSwapBuffers stalls during teardown.
        for (int i = 0; i < 60 && !g_fallback_exited.load(std::memory_order_acquire); ++i) {
            usleep(5000);
        }
        if (g_fallback_exited.load(std::memory_order_acquire)) {
            pthread_join(g_fallback_thread, nullptr);
        } else {
            pthread_detach(g_fallback_thread);
            LOGW("Detached slow FallbackRenderThread after timeout");
        }
        g_fallback_thread_joined = true;
    }
}
