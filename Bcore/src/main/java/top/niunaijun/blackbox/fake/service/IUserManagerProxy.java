package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.os.Bundle;
import android.os.PersistableBundle;

import java.lang.reflect.Method;
import java.util.ArrayList;

import black.android.content.pm.BRUserInfo;
import black.android.os.BRIUserManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;


public class IUserManagerProxy extends BinderInvocationStub {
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

    /*
     * Seed-account methods.
     *
     * The sandboxed GMS UI process (com.google.android.gms.ui) queries UserManager for
     * "seed account" options while adding an account. The real UserManagerService guards
     * these with MANAGE_USERS, so calling through throws:
     *
     *   SecurityException: You need MANAGE_USERS permission to: Cannot get seed account information
     *
     * which kills the GMS UI process and aborts the add-account flow. Seed accounts are a
     * device-provisioning concept with no meaning inside a sandbox, so answer with an empty
     * result instead of calling through.
     *
     * The return type differs across platform versions (PersistableBundle on modern AOSP,
     * Bundle on some OEM builds), so derive the empty value from the method itself rather
     * than guessing — a wrong type would surface as a ClassCastException at the caller.
     */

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
        if (type == String.class) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0f;
        }
        if (type == double.class) {
            return 0d;
        }
        if (type.isPrimitive()) {
            return 0;
        }
        return null;
    }
}
