package top.niunaijun.blackbox.fake.service;

import android.app.Activity;
import android.content.Intent;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ProgressBar;

import java.util.IdentityHashMap;

import black.android.app.BRActivity;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.delegate.AppInstrumentation;
import top.niunaijun.blackbox.utils.Slog;

/** Let a busy game renderer finish its frame before Android calls GLSurfaceView.onPause(). */
public final class GlActivityTransition {
    private static final String TAG = "GlActivityTransition";
    private static final long MAX_WAIT_MS = 45_000;
    private static final long SHOW_PROGRESS_MS = 350;

    // Main looper only. A launch can fail or reuse an activity without pausing the source.
    private static final IdentityHashMap<Activity, Runnable> restores = new IdentityHashMap<>();

    public static void afterPause(Activity source) {
        Runnable restore = restores.get(source);
        if (restore != null) restore.run();
    }

    private GlActivityTransition() {}

    static boolean isCandidate(int requestCode, int flags, String sourcePackage, String targetPackage,
                               String sourceProcess, String targetProcess) {
        return requestCode < 0 && (flags & Intent.FLAG_ACTIVITY_NEW_TASK) != 0
                && sourcePackage != null && sourcePackage.equals(targetPackage)
                && sourceProcess != null && sourceProcess.equals(targetProcess);
    }

    static void launch(Activity source, IBinder token, Runnable start) {
        Handler main = BlackBoxCore.get().getHandler();
        if (Looper.myLooper() != main.getLooper()) {
            if (!main.post(() -> launch(source, token, start))) start.run();
            return;
        }
        if (source != AppInstrumentation.get().getResumedActivity() || source.isFinishing()
                || source.isDestroyed() || (token != null && token != BRActivity.get(source).mToken())) {
            start.run();
            return;
        }
        View content = source.findViewById(android.R.id.content);
        GLSurfaceView surface = findSurface(content);
        if (surface == null || !(content instanceof FrameLayout)) {
            Slog.d(TAG, "No visible GL surface, launching immediately");
            start.run();
            return;
        }

        long started = SystemClock.uptimeMillis();
        Slog.d(TAG, "Waiting for renderer before activity transition");
        FrameLayout root = (FrameLayout) content;
        class ShowProgress implements Runnable {
            FrameLayout progress;

            @Override
            public void run() {
                if (!root.isAttachedToWindow() || source.isFinishing() || source.isDestroyed()) return;
                try {
                    progress = new FrameLayout(source);
                    progress.setClickable(true);
                    progress.setBackgroundColor(0x99000000);
                    progress.addView(new ProgressBar(source), new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
                    root.addView(progress);
                } catch (RuntimeException e) {
                    // Guest themes may not provide resources for the system progress bar.
                    Slog.w(TAG, "Could not show loading indicator", e);
                }
            }
        }
        ShowProgress show = new ShowProgress();
        final View.OnAttachStateChangeListener[] detachHolder = new View.OnAttachStateChangeListener[1];
        // queueEvent alone leaves a race: GL can enter another long frame before
        // the main looper receives the pause transaction. Suspend automatic frames only.
        Runnable restore = new Runnable() {
            @Override public void run() {
                if (restores.get(source) != this) return;
                restores.remove(source);
                main.removeCallbacks(this);
                try {
                    if (surface.getRenderMode() == GLSurfaceView.RENDERMODE_WHEN_DIRTY) {
                        surface.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
                    }
                } catch (RuntimeException e) {
                    Slog.w(TAG, "Could not restore renderer", e);
                }
            }
        };
        PendingLaunch pending = new PendingLaunch(() -> {
            main.removeCallbacks(show);
            if (detachHolder[0] != null) surface.removeOnAttachStateChangeListener(detachHolder[0]);
            if (show.progress != null && show.progress.getParent() == root) root.removeView(show.progress);
            long elapsed = SystemClock.uptimeMillis() - started;
            Slog.d(TAG, "Dispatching activity after " + elapsed + " ms");
            if (restores.get(source) == restore && !main.postDelayed(restore, 3000)) restore.run();
            start.run();
        });
        // If the GL surface is torn down before queueEvent runs, do not wait for MAX_WAIT_MS.
        detachHolder[0] = new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {}

            @Override
            public void onViewDetachedFromWindow(View v) {
                restore.run();
                main.removeCallbacks(pending);
                main.post(pending);
            }
        };
        surface.addOnAttachStateChangeListener(detachHolder[0]);
        // queueEvent runs between frames. Never wait on the UI thread or lose the
        // original launch if the GL thread is detached or stops servicing its queue.
        main.postDelayed(show, SHOW_PROGRESS_MS);
        if (!main.postDelayed(pending, MAX_WAIT_MS)) {
            pending.run();
            return;
        }
        try {
            if (!restores.containsKey(source)
                    && surface.getRenderMode() == GLSurfaceView.RENDERMODE_CONTINUOUSLY) {
                surface.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
                restores.put(source, restore);
            }
            surface.queueEvent(() -> {
                main.removeCallbacks(pending);
                main.post(pending);
            });
        } catch (RuntimeException e) {
            main.removeCallbacks(pending);
            Slog.w(TAG, "Renderer unavailable during activity transition", e);
            pending.run();
        }
    }

    private static GLSurfaceView findSurface(View view) {
        if (view == null || !view.isShown()) return null;
        if (view instanceof GLSurfaceView) return (GLSurfaceView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                GLSurfaceView surface = findSurface(group.getChildAt(i));
                if (surface != null) return surface;
            }
        }
        return null;
    }

    // The frame callback and deadline both run on the main looper. Drop the reference
    // immediately so a late callback cannot retain the Activity or repeat the launch.
    static final class PendingLaunch implements Runnable {
        private Runnable action;

        PendingLaunch(Runnable action) {
            this.action = action;
        }

        @Override
        public void run() {
            Runnable next = action;
            action = null;
            if (next != null) next.run();
        }
    }
}
