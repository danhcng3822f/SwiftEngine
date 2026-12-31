package top.niunaijun.blackbox.fake.service;

import android.content.Context;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import black.android.media.session.BRISessionManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;


public class IMediaSessionManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IMediaSessionManagerProxy";

    public IMediaSessionManagerProxy() {
        super(BRServiceManager.get().getService(Context.MEDIA_SESSION_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRISessionManagerStub.get().asInterface(BRServiceManager.get().getService(Context.MEDIA_SESSION_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.MEDIA_SESSION_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (args != null && args.length > 0) {
            String appPkg = BActivityThread.getAppPackageName();
            String hostPkg = BlackBoxCore.getHostPkg();
            if (hostPkg != null) {
                for (int i = 0; i < args.length; i++) {
                    if (args[i] instanceof String) {
                        String s = (String) args[i];
                        if ((appPkg != null && appPkg.equals(s))
                                || (!hostPkg.equals(s) && BlackBoxCore.get().isInstalled(s, BActivityThread.getUserId()))) {
                            args[i] = hostPkg;
                        }
                    }
                }
            }
        }
        try {
            return super.invoke(proxy, method, args);
        } catch (InvocationTargetException e) {
            Throwable target = e.getTargetException();
            if (target instanceof SecurityException) {
                Slog.w(TAG, "Caught SecurityException in ISessionManager." + method.getName() + ": " + target.getMessage());
                return emptyResultFor(method);
            }
            throw e;
        } catch (SecurityException e) {
            Slog.w(TAG, "Caught SecurityException in ISessionManager." + method.getName() + ": " + e.getMessage());
            return emptyResultFor(method);
        }
    }

    private static Object emptyResultFor(Method method) {
        Class<?> type = method.getReturnType();
        if (type == void.class) return null;
        if (List.class.isAssignableFrom(type)) return new ArrayList<>();
        if (type == boolean.class || type == Boolean.class) return false;
        if (type == long.class || type == Long.class) return 0L;
        if (type.isPrimitive() || type == Integer.class) return 0;
        return null;
    }

    @ProxyMethod("createSession")
    public static class CreateSession extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length > 0 && args[0] instanceof String) {
                args[0] = BlackBoxCore.getHostPkg();
            }
            return method.invoke(who, args);
        }
    }
}
