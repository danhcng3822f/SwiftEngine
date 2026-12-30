#include "nova_egl_hook.h"
#include "nova_elf.h"
#include "nova_features.h"
#include "nova_symbols.h"
#include "nova_touch.h"
#include "../Utils/AntiReverse.h"
#include "../Utils/ObfuscateString.h"
#include "../Utils/TranslatorGuard.h"
#include "../swift_bridge.h"

#include <android/log.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include <pthread.h>
#include <unistd.h>

#include <atomic>
#include <string>

#define LOG_TAG "NovaMenu"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

void UpdateLibraryStatus(bool found);

namespace {

constexpr int kEglWaitAttempts = 25;   // 25 * 200ms = 5s max waiting for libEGL
constexpr int kSpikeWaitAttempts = 60; // 60 * 500ms = 30s waiting for libyoyo
constexpr int kOtherWaitAttempts = 4;  // 4 * 500ms = 2s grace for other apps

std::atomic<bool> g_started{false};
std::string g_target_package;

void* init_thread(void*) {
    swift_bridge::Boot(g_target_package.c_str(), false);
    const int32_t policy = swift_bridge::CheckPackagePolicy(g_target_package.c_str());

    bool egl_hooked = false;
    if (swift_guard::IsRunningUnderBinaryTranslator()) {
        LOGI("Binary translator active; using fallback overlay instead of EGL Dobby hook");
    } else {
        for (int i = 0; i < kEglWaitAttempts; ++i) {
            if (InstallEglHook()) {
                egl_hooked = true;
                break;
            }
            usleep(200000);
        }
        if (!egl_hooked) {
            LOGW("Failed to install EGL hook; fallback TextureView remains available");
        }
    }

    auto spike_pkg = SWIFT_OBF("com.daerisoft.thespikerm");
    const bool is_game_target =
        ((policy & 2) != 0) || (g_target_package == spike_pkg.c_str());
    const int max_symbol_polls = is_game_target ? kSpikeWaitAttempts : kOtherWaitAttempts;

    auto runner_mod = SWIFT_OBF("libyoyo.so");
    for (int i = 0; i < max_symbol_polls; ++i) {
        if (NovaIsModuleLoaded(runner_mod.c_str())) {
            break;
        }
        usleep(500000);
    }

    const bool resolved = ResolveGameSymbols();
    UpdateLibraryStatus(resolved);
    if (resolved) {
        InitFeatures();
        InstallTouchHook();
    }
    int width = 0;
    int height = 0;
    NovaGetSurfaceSize(&width, &height);
    swift_bridge::SyncOverlayState(
        g_target_package.c_str(),
        swift_bridge::IsMenuEnabled(),
        NovaHasHookRendered(),
        false,
        false,
        resolved,
        width,
        height);
    return nullptr;
}

}  // namespace

extern "C" JNIEXPORT void JNICALL
Java_top_niunaijun_blackbox_core_NovaMenuNative_nativeStart(
    JNIEnv* env, jclass /*clazz*/, jstring package_name) {
    if (g_started.exchange(true, std::memory_order_acq_rel)) {
        return;
    }
    if (package_name != nullptr) {
        const char* chars = env->GetStringUTFChars(package_name, nullptr);
        if (chars != nullptr) {
            g_target_package = chars;
            env->ReleaseStringUTFChars(package_name, chars);
        }
    }
    LOGI("Nova nativeStart — pid %d, pkg=%s", getpid(), g_target_package.c_str());
    pthread_t t;
    if (pthread_create(&t, nullptr, init_thread, nullptr) == 0) {
        pthread_detach(t);
    } else {
        LOGE("Failed to spawn Nova init thread");
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_top_niunaijun_blackbox_core_NovaMenuNative_nativeOnTouchEvent(
    JNIEnv* /*env*/, jclass /*clazz*/, jint action, jint pointer_id,
    jfloat x, jfloat y) {
    return NovaOnTouchEvent(action, pointer_id, x, y) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_top_niunaijun_blackbox_core_NovaMenuNative_nativeIsPointHit(
    JNIEnv* /*env*/, jclass /*clazz*/, jfloat x, jfloat y) {
    return NovaPointInHitRect(x, y) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_top_niunaijun_blackbox_core_NovaMenuNative_nativeHasHookRendered(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    return NovaHasHookRendered() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_top_niunaijun_blackbox_core_NovaMenuNative_nativeGetSurfaceSize(
    JNIEnv* env, jclass /*clazz*/) {
    int width = 0;
    int height = 0;
    NovaGetSurfaceSize(&width, &height);
    jint vals[2] = {width, height};
    jintArray arr = env->NewIntArray(2);
    if (arr != nullptr) {
        env->SetIntArrayRegion(arr, 0, 2, vals);
    }
    return arr;
}

extern "C" JNIEXPORT void JNICALL
Java_top_niunaijun_blackbox_core_NovaMenuNative_nativeStartFallback(
    JNIEnv* env, jclass /*clazz*/, jobject surface) {
    if (surface == nullptr) {
        return;
    }
    ANativeWindow* window = ANativeWindow_fromSurface(env, surface);
    if (window != nullptr) {
        NovaStartFallbackOverlay(window);
        // NovaStartFallbackOverlay calls ANativeWindow_acquire if a thread starts.
        ANativeWindow_release(window);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_top_niunaijun_blackbox_core_NovaMenuNative_nativeStopFallback(
    JNIEnv* /*env*/, jclass /*clazz*/) {
    NovaStopFallbackOverlay();
}
