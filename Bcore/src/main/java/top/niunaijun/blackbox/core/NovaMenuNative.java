package top.niunaijun.blackbox.core;

import android.view.Surface;

import top.niunaijun.blackbox.utils.Slog;

public final class NovaMenuNative {
    private static final String TAG = "NovaMenuNative";
    private static volatile boolean sLoaded = false;

    private NovaMenuNative() {
    }

    public static synchronized boolean ensureLoaded() {
        if (sLoaded) {
            return true;
        }
        try {
            SwiftNative.ensureLoaded();
            sLoaded = true;
            return true;
        } catch (Throwable t) {
            Slog.e(TAG, "Failed to load Swift/libswift native stack: " + t.getMessage(), t);
            return false;
        }
    }

    public static boolean isLoaded() {
        return sLoaded;
    }

    public static native void nativeStart(String packageName);

    public static native boolean nativeOnTouchEvent(int action, int pointerId, float x, float y);

    public static native boolean nativeIsPointHit(float x, float y);

    public static native boolean nativeHasHookRendered();

    public static native int[] nativeGetSurfaceSize();

    public static native void nativeStartFallback(Surface surface);

    public static native void nativeStopFallback();
}
