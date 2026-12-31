package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.WorkSource;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import black.android.app.BRIAlarmManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;


public class IAlarmManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IAlarmManagerProxy";

    public IAlarmManagerProxy() {
        super(BRServiceManager.get().getService(Context.ALARM_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIAlarmManagerStub.get().asInterface(BRServiceManager.get().getService(Context.ALARM_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.ALARM_SERVICE);
    }

    /**
     * Sanitizes IAlarmManager.set(...) arguments so virtual apps (notably GMS GmsTaskScheduler)
     * can register alarms with the system AlarmManager instead of being dropped.
     */
    static void sanitizeAlarmSetArgs(Object[] args, String hostPkg) {
        if (args == null || args.length == 0) return;
        if (args[0] instanceof String && hostPkg != null) {
            args[0] = hostPkg;
        }
        for (int i = 1; i < args.length; i++) {
            if (args[i] instanceof WorkSource) {
                args[i] = null;
            }
        }
    }

    /**
     * Downgrades an exact alarm to an inexact window when Android 12+ rejects
     * SCHEDULE_EXACT_ALARM with a SecurityException.
     */
    static boolean downgradeExactAlarm(Object[] args) {
        if (args == null || args.length < 6) return false;
        // Standard IAlarmManager.set(String pkg, int type, long triggerAt, long window, long interval, int flags, ...)
        if (args[3] instanceof Long && args[5] instanceof Integer) {
            long window = (Long) args[3];
            int flags = (Integer) args[5];
            // Clear FLAG_STANDALONE(1) | FLAG_WAKE_FROM_IDLE(2) | FLAG_ALLOW_WHILE_IDLE_UNRESTRICTED(8)
            int relaxedFlags = flags & ~(1 | 2 | 8);
            if (window == 0L || relaxedFlags != flags) {
                args[3] = -1L; // AlarmManager.WINDOW_HEURISTIC (inexact)
                args[5] = relaxedFlags;
                return true;
            }
        }
        return false;
    }

    @ProxyMethod("set")
    public static class Set extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            sanitizeAlarmSetArgs(args, BlackBoxCore.getHostPkg());
            try {
                return method.invoke(who, args);
            } catch (InvocationTargetException e) {
                Throwable target = e.getTargetException();
                if (target instanceof SecurityException) {
                    if (downgradeExactAlarm(args)) {
                        try {
                            return method.invoke(who, args);
                        } catch (InvocationTargetException retryEx) {
                            Slog.w(TAG, "AlarmManager.set inexact retry failed: " + retryEx.getTargetException());
                            return null;
                        } catch (SecurityException retrySec) {
                            Slog.w(TAG, "AlarmManager.set inexact retry SecurityException: " + retrySec.getMessage());
                            return null;
                        }
                    }
                    Slog.w(TAG, "AlarmManager.set suppressed SecurityException: " + target.getMessage());
                    return null;
                }
                throw e;
            } catch (SecurityException e) {
                Slog.w(TAG, "AlarmManager.set suppressed SecurityException: " + e.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("canScheduleExactAlarms")
    public static class CanScheduleExactAlarms extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length > 0 && args[0] instanceof String) {
                args[0] = BlackBoxCore.getHostPkg();
            }
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                return false;
            }
        }
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }
}
