package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.os.Process;
import android.os.UserHandle;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import black.android.content.pm.BRUserInfo;
import black.android.os.BRIUserManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Slog;


public class IUserManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IUserManagerProxy";

    public IUserManagerProxy() {
        super(BRServiceManager.get().getService(Context.USER_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIUserManagerStub.get().asInterface(BRServiceManager.get().getService(Context.USER_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.USER_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        String name = method.getName();
        Class<?> retType = method.getReturnType();
        if (retType == boolean.class || retType == Boolean.class) {
            if ("isMainUser".equals(name)
                    || "isSystemUser".equals(name)
                    || "isAdminUser".equals(name)
                    || "isUserForeground".equals(name)
                    || "isUserUnlocked".equals(name)
                    || "isUserUnlockingOrUnlocked".equals(name)
                    || "isUserRunning".equals(name)) {
                return true;
            }
            if ("isManagedProfile".equals(name)
                    || "isProfile".equals(name)
                    || "isGuestUser".equals(name)
                    || "isDemoUser".equals(name)
                    || "isRestricted".equals(name)
                    || "isHeadlessSystemUserMode".equals(name)) {
                return false;
            }
        }
        if ("getMainUser".equals(name)) {
            if (retType == int.class || retType == Integer.class) {
                return BlackBoxCore.getHostUserId();
            }
            if (retType == UserHandle.class) {
                return Process.myUserHandle();
            }
        }
        try {
            return super.invoke(proxy, method, args);
        } catch (InvocationTargetException e) {
            Throwable target = e.getTargetException();
            if (target instanceof SecurityException) {
                Slog.w(TAG, "Caught SecurityException in IUserManager." + name + ": " + target.getMessage());
                return emptyResultFor(method);
            }
            throw e;
        } catch (SecurityException e) {
            Slog.w(TAG, "Caught SecurityException in IUserManager." + name + ": " + e.getMessage());
            return emptyResultFor(method);
        }
    }

    @ProxyMethod("getApplicationRestrictions")
    public static class GetApplicationRestrictions extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length > 0 && args[0] instanceof String) {
                args[0] = BlackBoxCore.getHostPkg();
            }
            try {
                Object res = method.invoke(who, args);
                return res != null ? res : new Bundle();
            } catch (Throwable ignored) {
                return new Bundle();
            }
        }
    }

    @ProxyMethod("getApplicationRestrictionsForUser")
    public static class GetApplicationRestrictionsForUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length > 0 && args[0] instanceof String) {
                args[0] = BlackBoxCore.getHostPkg();
            }
            if (args != null && args.length > 1 && args[1] instanceof Integer) {
                args[1] = BlackBoxCore.getHostUserId();
            }
            try {
                Object res = method.invoke(who, args);
                return res != null ? res : new Bundle();
            } catch (Throwable ignored) {
                return new Bundle();
            }
        }
    }

    @ProxyMethod("getProfileParent")
    public static class GetProfileParent extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object blackBox = BRUserInfo.get()._new(BActivityThread.getUserId(), "BlackBox", BRUserInfo.get().FLAG_PRIMARY());
            return blackBox;
        }
    }

    @ProxyMethod("getUsers")
    public static class getUsers extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new ArrayList<>();
        }
    }

    @ProxyMethod("getSeedAccountOptions")
    public static class GetSeedAccountOptions extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return emptyResultFor(method);
        }
    }

    @ProxyMethod("getSeedAccountName")
    public static class GetSeedAccountName extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return emptyResultFor(method);
        }
    }

    @ProxyMethod("getSeedAccountType")
    public static class GetSeedAccountType extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return emptyResultFor(method);
        }
    }

    @ProxyMethod("setSeedAccountData")
    public static class SetSeedAccountData extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return emptyResultFor(method);
        }
    }

    @ProxyMethod("clearSeedAccountData")
    public static class ClearSeedAccountData extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return emptyResultFor(method);
        }
    }

    private static Object emptyResultFor(Method method) {
        Class<?> type = method.getReturnType();
        if (type == void.class) {
            return null;
        }
        if (type == Bundle.class) {
            return new Bundle();
        }
        if (type == PersistableBundle.class) {
            return new PersistableBundle();
        }
        if (List.class.isAssignableFrom(type)) {
            return new ArrayList<>();
        }
        if (Set.class.isAssignableFrom(type)) {
            return new HashSet<>();
        }
        if (type == int[].class) {
            return new int[0];
        }
        if (type == String[].class) {
            return new String[0];
        }
        if (type == UserHandle.class) {
            return Process.myUserHandle();
        }
        if (type == String.class) {
            return null;
        }
        if (type == boolean.class || type == Boolean.class) {
            return false;
        }
        if (type == long.class || type == Long.class) {
            return 0L;
        }
        if (type == float.class || type == Float.class) {
            return 0f;
        }
        if (type == double.class || type == Double.class) {
            return 0d;
        }
        if (type.isPrimitive() || type == Integer.class) {
            return 0;
        }
        return null;
    }
}
