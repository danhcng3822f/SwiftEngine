package top.niunaijun.blackbox.core;

import android.app.Activity;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback;
import top.niunaijun.blackbox.proxy.ProxyActivity;
import top.niunaijun.blackbox.proxy.ProxyPendingActivity;
import top.niunaijun.blackbox.utils.Slog;

public final class NovaOverlayManager {
    private static final String TAG = "NovaOverlayManager";
    private static final long FALLBACK_DELAY_MS = 900L;
    private static final long HOOK_WATCH_INTERVAL_MS = 500L;

    private static final Handler sMainHandler = new Handler(Looper.getMainLooper());
    private static volatile boolean sLifecycleRegistered = false;
    private static volatile boolean sInitialized = false;

    private static WeakReference<Activity> sResumedActivity = new WeakReference<>(null);
    private static WeakReference<Activity> sAttachedActivity = new WeakReference<>(null);
    private static WeakReference<View> sCachedSurfaceView = new WeakReference<>(null);
    private static NovaFallbackView sFallbackView;

    private static Runnable sPendingFallbackTask;
    private static Runnable sHookWatchTask;

    private NovaOverlayManager() {
    }

    public static void registerLifecycle() {
        if (sLifecycleRegistered || !BlackBoxCore.get().isBlackProcess()) {
            return;
        }
        sLifecycleRegistered = true;
        BlackBoxCore.get().addAppLifecycleCallback(new AppLifecycleCallback() {
            @Override
            public void onActivityCreated(Activity activity, android.os.Bundle savedInstanceState) {
                if (!sInitialized || isProxyActivity(activity)) {
                    return;
                }
                wrapWindowCallback(activity);
            }

            @Override
            public void onActivityResumed(Activity activity) {
                if (!sInitialized || isProxyActivity(activity)) {
                    return;
                }
                NovaOverlayManager.onActivityResumed(activity);
            }

            @Override
            public void onActivityPaused(Activity activity) {
                if (!sInitialized || isProxyActivity(activity)) {
                    return;
                }
                NovaOverlayManager.onActivityPaused(activity);
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
                if (!sInitialized || isProxyActivity(activity)) {
                    return;
                }
                NovaOverlayManager.onActivityDestroyed(activity);
            }
        });
    }

    public static void initForApp(String packageName) {
        if (sInitialized || !BlackBoxCore.get().isBlackProcess()) {
            return;
        }
        if (!BlackBoxCore.get().isEnableImGuiMenu() || shouldSkipPackage(packageName)) {
            return;
        }
        if (!NovaMenuNative.ensureLoaded()) {
            return;
        }
        sInitialized = true;
        NovaMenuNative.nativeStart(packageName);
        Slog.d(TAG, "Nova ImGui menu started for " + packageName);
    }

    private static boolean shouldSkipPackage(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return true;
        }
        if (packageName.equals(BlackBoxCore.getHostPkg())) {
            return true;
        }
        if (GmsCore.isGoogleAppOrService(packageName)) {
            return true;
        }
        return "com.google.android.webview".equals(packageName)
                || "com.android.webview".equals(packageName);
    }

    private static boolean isProxyActivity(Activity activity) {
        return activity == null
                || activity instanceof ProxyActivity
                || activity instanceof ProxyPendingActivity;
    }

    private static void onActivityResumed(Activity activity) {
        sResumedActivity = new WeakReference<>(activity);
        sCachedSurfaceView = new WeakReference<>(null);
        wrapWindowCallback(activity);

        cancelScheduledTasks();

        Activity previousOwner = sAttachedActivity.get();
        if (previousOwner != null && previousOwner != activity) {
            detachFallbackView(previousOwner);
        }

        if (NovaMenuNative.nativeHasHookRendered()) {
            detachFallbackView(activity);
            return;
        }

        sPendingFallbackTask = () -> {
            if (sResumedActivity.get() != activity
                    || activity.isFinishing()
                    || activity.isDestroyed()) {
                return;
            }
            if (NovaMenuNative.nativeHasHookRendered()) {
                return;
            }
            attachFallbackView(activity);
            scheduleHookWatcher(activity);
        };
        sMainHandler.postDelayed(sPendingFallbackTask, FALLBACK_DELAY_MS);
    }

    private static void onActivityPaused(Activity activity) {
        if (sResumedActivity.get() == activity) {
            sResumedActivity = new WeakReference<>(null);
        }
        cancelScheduledTasks();
        if (NovaMenuNative.isLoaded()) {
            NovaMenuNative.nativeOnTouchEvent(MotionEvent.ACTION_CANCEL, 0, 0f, 0f);
        }
        detachFallbackView(activity);
    }

    private static void onActivityDestroyed(Activity activity) {
        if (sAttachedActivity.get() == activity) {
            detachFallbackView(activity);
        }
    }

    private static void cancelScheduledTasks() {
        if (sPendingFallbackTask != null) {
            sMainHandler.removeCallbacks(sPendingFallbackTask);
            sPendingFallbackTask = null;
        }
        if (sHookWatchTask != null) {
            sMainHandler.removeCallbacks(sHookWatchTask);
            sHookWatchTask = null;
        }
    }

    private static void scheduleHookWatcher(Activity activity) {
        sHookWatchTask = new Runnable() {
            @Override
            public void run() {
                if (sFallbackView == null || sAttachedActivity.get() != activity) {
                    return;
                }
                if (NovaMenuNative.nativeHasHookRendered()) {
                    detachFallbackView(activity);
                    return;
                }
                sMainHandler.postDelayed(this, HOOK_WATCH_INTERVAL_MS);
            }
        };
        sMainHandler.postDelayed(sHookWatchTask, HOOK_WATCH_INTERVAL_MS);
    }

    private static void attachFallbackView(Activity activity) {
        if (sFallbackView != null && sAttachedActivity.get() == activity) {
            return;
        }
        detachFallbackView(sAttachedActivity.get());

        Window window = activity.getWindow();
        if (window == null) {
            return;
        }
        View decorView = window.getDecorView();
        if (!(decorView instanceof ViewGroup)) {
            return;
        }

        try {
            NovaFallbackView view = new NovaFallbackView(activity);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            ((ViewGroup) decorView).addView(view, lp);
            sFallbackView = view;
            sAttachedActivity = new WeakReference<>(activity);
        } catch (Throwable t) {
            Slog.w(TAG, "Failed to attach fallback overlay: " + t.getMessage());
        }
    }

    private static void detachFallbackView(Activity activity) {
        NovaFallbackView view = sFallbackView;
        sFallbackView = null;
        sAttachedActivity = new WeakReference<>(null);
        if (view != null) {
            if (view.getParent() instanceof ViewGroup) {
                try {
                    ((ViewGroup) view.getParent()).removeView(view);
                } catch (Throwable ignored) {
                }
            }
            view.stopIfNeeded();
        } else if (NovaMenuNative.isLoaded()) {
            NovaMenuNative.nativeStopFallback();
        }
    }

    private static void wrapWindowCallback(Activity activity) {
        Window window = activity.getWindow();
        if (window == null) {
            return;
        }
        Window.Callback current = window.getCallback();
        if (current == null) {
            current = activity;
        }
        if (Proxy.isProxyClass(current.getClass())
                && Proxy.getInvocationHandler(current) instanceof WindowTouchProxyHandler) {
            return;
        }
        Window.Callback wrapped = (Window.Callback) Proxy.newProxyInstance(
                Window.Callback.class.getClassLoader(),
                new Class<?>[]{Window.Callback.class},
                new WindowTouchProxyHandler(activity, current));
        window.setCallback(wrapped);
    }

    private static final class WindowTouchProxyHandler implements InvocationHandler {
        private final WeakReference<Activity> mActivityRef;
        private final Window.Callback mOriginal;

        WindowTouchProxyHandler(Activity activity, Window.Callback original) {
            mActivityRef = new WeakReference<>(activity);
            mOriginal = original;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if ("dispatchTouchEvent".equals(method.getName())
                    && args != null
                    && args.length == 1
                    && args[0] instanceof MotionEvent) {
                try {
                    Activity activity = mActivityRef.get();
                    if (activity != null && handleTouchEvent(activity, (MotionEvent) args[0])) {
                        return Boolean.TRUE;
                    }
                } catch (Throwable ignored) {
                }
            }
            try {
                return method.invoke(mOriginal, args);
            } catch (InvocationTargetException e) {
                Throwable cause = e.getTargetException();
                if (cause != null) {
                    throw cause;
                }
                throw e;
            }
        }
    }

    private static boolean handleTouchEvent(Activity activity, MotionEvent event) {
        if (!NovaMenuNative.isLoaded()) {
            return false;
        }
        Window window = activity.getWindow();
        if (window == null) {
            return false;
        }
        View decor = window.getDecorView();
        if (decor == null) {
            return false;
        }

        View target = resolveTargetSurfaceView(decor);
        int[] decorLoc = new int[2];
        int[] targetLoc = new int[2];
        decor.getLocationInWindow(decorLoc);
        target.getLocationInWindow(targetLoc);

        float offsetX = targetLoc[0] - decorLoc[0];
        float offsetY = targetLoc[1] - decorLoc[1];
        float scaleX = 1.0f;
        float scaleY = 1.0f;

        int[] surfaceSize = NovaMenuNative.nativeGetSurfaceSize();
        if (surfaceSize != null && surfaceSize.length == 2
                && surfaceSize[0] > 0 && surfaceSize[1] > 0
                && target.getWidth() > 0 && target.getHeight() > 0) {
            scaleX = (float) surfaceSize[0] / (float) target.getWidth();
            scaleY = (float) surfaceSize[1] / (float) target.getHeight();
        }

        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int idx = event.getActionIndex();
                int id = event.getPointerId(idx);
                float mx = (event.getX(idx) - offsetX) * scaleX;
                float my = (event.getY(idx) - offsetY) * scaleY;
                return NovaMenuNative.nativeOnTouchEvent(action, id, mx, my);
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int idx = event.getActionIndex();
                int id = event.getPointerId(idx);
                float mx = (event.getX(idx) - offsetX) * scaleX;
                float my = (event.getY(idx) - offsetY) * scaleY;
                return NovaMenuNative.nativeOnTouchEvent(action, id, mx, my);
            }

            case MotionEvent.ACTION_MOVE: {
                int count = event.getPointerCount();
                boolean allSwallowed = count > 0;
                for (int i = 0; i < count; i++) {
                    float mx = (event.getX(i) - offsetX) * scaleX;
                    float my = (event.getY(i) - offsetY) * scaleY;
                    boolean owned = NovaMenuNative.nativeOnTouchEvent(
                            MotionEvent.ACTION_MOVE, event.getPointerId(i), mx, my);
                    if (!owned) {
                        allSwallowed = false;
                    }
                }
                return allSwallowed;
            }

            case MotionEvent.ACTION_CANCEL:
                return NovaMenuNative.nativeOnTouchEvent(MotionEvent.ACTION_CANCEL, 0, 0f, 0f);

            default:
                return false;
        }
    }

    private static View resolveTargetSurfaceView(View decor) {
        NovaFallbackView fallback = sFallbackView;
        if (fallback != null && fallback.getParent() != null && fallback.isShown()) {
            return fallback;
        }
        View cached = sCachedSurfaceView.get();
        if (cached != null && cached.isAttachedToWindow()
                && cached.isShown() && cached.getWidth() >= 200 && cached.getHeight() >= 200) {
            return cached;
        }
        View found = findLargestRenderSurface(decor);
        if (found != null) {
            sCachedSurfaceView = new WeakReference<>(found);
            return found;
        }
        return decor;
    }

    private static View findLargestRenderSurface(View root) {
        if (root == null || root.getVisibility() != View.VISIBLE) {
            return null;
        }
        if ((root instanceof SurfaceView || root instanceof TextureView)
                && root.getWidth() >= 200 && root.getHeight() >= 200) {
            return root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            View best = null;
            long bestArea = 0;
            for (int i = 0; i < group.getChildCount(); i++) {
                View candidate = findLargestRenderSurface(group.getChildAt(i));
                if (candidate != null) {
                    long area = (long) candidate.getWidth() * candidate.getHeight();
                    if (area > bestArea) {
                        best = candidate;
                        bestArea = area;
                    }
                }
            }
            return best;
        }
        return null;
    }

    private static final class NovaFallbackView extends TextureView
            implements TextureView.SurfaceTextureListener {
        private Surface mSurface;

        NovaFallbackView(Activity context) {
            super(context);
            setOpaque(false);
            setClickable(false);
            setFocusable(false);
            setSurfaceTextureListener(this);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            return false;
        }

        @Override
        public void onSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int width, int height) {
            stopIfNeeded();
            mSurface = new Surface(surfaceTexture);
            NovaMenuNative.nativeStartFallback(mSurface);
        }

        @Override
        public void onSurfaceTextureSizeChanged(SurfaceTexture surfaceTexture, int width, int height) {
        }

        @Override
        public boolean onSurfaceTextureDestroyed(SurfaceTexture surfaceTexture) {
            stopIfNeeded();
            return true;
        }

        @Override
        public void onSurfaceTextureUpdated(SurfaceTexture surfaceTexture) {
        }

        void stopIfNeeded() {
            if (NovaMenuNative.isLoaded()) {
                NovaMenuNative.nativeStopFallback();
            }
            if (mSurface != null) {
                mSurface.release();
                mSurface = null;
            }
        }
    }
}
