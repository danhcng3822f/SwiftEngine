#include "nova_touch.h"

#include "nova_egl_hook.h"
#include "nova_elf.h"
#include "../Utils/ObfuscateString.h"

#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>

#include <atomic>
#include <mutex>

#include <dobby.h>
#include "../Utils/TranslatorGuard.h"

#define LOG_TAG "NovaMenu"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int kMotionDown = 0;
constexpr int kMotionUp = 1;
constexpr int kMotionMove = 2;
constexpr int kMotionCancel = 3;
constexpr int kMotionPointerDown = 5;
constexpr int kMotionPointerUp = 6;

constexpr int kQueueDown = 0;
constexpr int kQueueUp = 1;
constexpr int kQueueMove = 2;
constexpr int kQueueCancel = 3;

constexpr size_t kMaxQueued = 256;
constexpr int kMaxPointers = 10;

struct HitRect {
    std::atomic<uint64_t> lo{0};
    std::atomic<uint64_t> hi{0};
    std::atomic<bool> active{false};
};

HitRect g_hit_rects[kNovaHitSlotCount];
std::atomic<bool> g_pointer_is_nova[kMaxPointers];
std::atomic<int> g_primary_nova_pointer{-1};

uint64_t Pack(float a, float b) {
    uint32_t ua = 0;
    uint32_t ub = 0;
    __builtin_memcpy(&ua, &a, 4);
    __builtin_memcpy(&ub, &b, 4);
    return (static_cast<uint64_t>(ua) << 32) | ub;
}

void Unpack(uint64_t word, float* a, float* b) {
    const uint32_t ua = static_cast<uint32_t>(word >> 32);
    const uint32_t ub = static_cast<uint32_t>(word & 0xFFFFFFFFULL);
    __builtin_memcpy(a, &ua, 4);
    __builtin_memcpy(b, &ub, 4);
}

bool PointInSlot(int slot, float x, float y) {
    HitRect& r = g_hit_rects[slot];
    if (!r.active.load(std::memory_order_acquire)) {
        return false;
    }
    for (int attempt = 0; attempt < 2; ++attempt) {
        const uint64_t lo = r.lo.load(std::memory_order_acquire);
        const uint64_t hi = r.hi.load(std::memory_order_acquire);
        if (lo != r.lo.load(std::memory_order_acquire)) {
            continue;
        }
        float x0 = 0.0F;
        float y0 = 0.0F;
        float x1 = 0.0F;
        float y1 = 0.0F;
        Unpack(lo, &x0, &y0);
        Unpack(hi, &x1, &y1);
        return x >= x0 && x <= x1 && y >= y0 && y <= y1;
    }
    return false;
}

bool OwnedByNova(int id) {
    if (id < 0 || id >= kMaxPointers) {
        return false;
    }
    return g_pointer_is_nova[id].load(std::memory_order_relaxed);
}

void SetOwner(int id, bool nova) {
    if (id < 0 || id >= kMaxPointers) {
        return;
    }
    g_pointer_is_nova[id].store(nova, std::memory_order_relaxed);
}

void PushQueue(int action, float x, float y) {
    std::lock_guard<std::mutex> lock(g_touch_mutex);
    if (g_pending_touches.size() >= kMaxQueued) {
        return;
    }
    TouchEvent event;
    event.action = action;
    event.x = x;
    event.y = y;
    g_pending_touches.push_back(event);
}

using TouchEventFn = void (*)(JNIEnv*, jclass, jint, jint, jfloat, jfloat, jint);
TouchEventFn g_orig_touch_event = nullptr;
bool g_hook_installed = false;

void HookedTouchEvent(JNIEnv* env, jclass clazz, jint action, jint id, jfloat x,
                      jfloat y, jint count) {
    if (NovaOnTouchEvent(action, id, x, y)) {
        return;
    }
    if (g_orig_touch_event != nullptr) {
        g_orig_touch_event(env, clazz, action, id, x, y, count);
    }
}

}  // namespace

void NovaPublishHitRect(NovaHitSlot slot, float x0, float y0, float x1,
                        float y1) {
    if (slot < 0 || slot >= kNovaHitSlotCount) {
        return;
    }
    HitRect& r = g_hit_rects[slot];
    r.lo.store(Pack(x0, y0), std::memory_order_release);
    r.hi.store(Pack(x1, y1), std::memory_order_release);
    r.active.store(true, std::memory_order_release);
}

void NovaClearHitRect(NovaHitSlot slot) {
    if (slot < 0 || slot >= kNovaHitSlotCount) {
        return;
    }
    g_hit_rects[slot].active.store(false, std::memory_order_release);
}

bool NovaPointInHitRect(float x, float y) {
    for (int slot = 0; slot < kNovaHitSlotCount; ++slot) {
        if (PointInSlot(slot, x, y)) {
            return true;
        }
    }
    return false;
}

bool NovaOnTouchEvent(int action, int pointer_id, float x, float y) {
    bool nova = false;

    switch (action) {
        case kMotionDown: {
            // ACTION_DOWN always starts a brand-new single-pointer gesture stream.
            // Reset stale state first so lost UP/CANCEL from pause never wedges input.
            for (int i = 0; i < kMaxPointers; ++i) {
                SetOwner(i, false);
            }
            if (g_primary_nova_pointer.exchange(-1, std::memory_order_relaxed) != -1) {
                PushQueue(kQueueCancel, x, y);
            }

            nova = NovaPointInHitRect(x, y);
            SetOwner(pointer_id, nova);
            if (nova && pointer_id >= 0 && pointer_id < kMaxPointers) {
                g_primary_nova_pointer.store(pointer_id, std::memory_order_relaxed);
                PushQueue(kQueueDown, x, y);
            }
            break;
        }

        case kMotionPointerDown: {
            nova = NovaPointInHitRect(x, y);
            SetOwner(pointer_id, nova);
            if (nova && pointer_id >= 0 && pointer_id < kMaxPointers) {
                int expected = -1;
                if (g_primary_nova_pointer.compare_exchange_strong(
                        expected, pointer_id, std::memory_order_relaxed)) {
                    PushQueue(kQueueDown, x, y);
                }
            }
            break;
        }

        case kMotionMove: {
            nova = OwnedByNova(pointer_id);
            if (nova &&
                g_primary_nova_pointer.load(std::memory_order_relaxed) == pointer_id) {
                PushQueue(kQueueMove, x, y);
            }
            break;
        }

        case kMotionUp:
        case kMotionPointerUp: {
            nova = OwnedByNova(pointer_id);
            if (nova) {
                int expected = pointer_id;
                if (g_primary_nova_pointer.compare_exchange_strong(
                        expected, -1, std::memory_order_relaxed)) {
                    PushQueue(kQueueUp, x, y);
                }
            }
            SetOwner(pointer_id, false);
            if (action == kMotionUp) {
                g_primary_nova_pointer.store(-1, std::memory_order_relaxed);
                for (int i = 0; i < kMaxPointers; ++i) {
                    SetOwner(i, false);
                }
            }
            break;
        }

        case kMotionCancel: {
            bool any_owned =
                g_primary_nova_pointer.exchange(-1, std::memory_order_relaxed) != -1;
            for (int i = 0; i < kMaxPointers; ++i) {
                if (OwnedByNova(i)) {
                    any_owned = true;
                }
                SetOwner(i, false);
            }
            if (any_owned) {
                PushQueue(kQueueCancel, x, y);
            }
            nova = any_owned;
            break;
        }

        default:
            nova = OwnedByNova(pointer_id);
            break;
    }

    return nova;
}

bool InstallTouchHook() {
    if (g_hook_installed) {
        return true;
    }
    if (swift_guard::IsRunningUnderBinaryTranslator()) {
        LOGI("touch: binary translator active — using Java Window.Callback touch path");
        return false;
    }

    auto sym = SWIFT_OBF("Java_com_yoyogames_runner_RunnerJNILib_TouchEvent");
    auto mod = SWIFT_OBF("libyoyo.so");

    void* target = NovaResolveSymbol(mod.c_str(), sym.c_str());
    if (target == nullptr) {
        void* handle = dlopen(mod.c_str(), RTLD_NOLOAD);
        if (handle != nullptr) {
            target = dlsym(handle, sym.c_str());
        }
    }
    if (target == nullptr || swift_guard::ShouldSkipDobbyHook(target)) {
        LOGI("touch: native TouchEvent absent — using Java Window.Callback touch path");
        return false;
    }

    const int rc = DobbyHook(
        target, reinterpret_cast<void*>(HookedTouchEvent),
        reinterpret_cast<void**>(&g_orig_touch_event));
    if (rc != 0 || g_orig_touch_event == nullptr) {
        LOGW("touch: DobbyHook(TouchEvent) failed with %d", rc);
        return false;
    }

    g_hook_installed = true;
    LOGI("touch: RunnerJNILib.TouchEvent hooked at %p", target);
    return true;
}
