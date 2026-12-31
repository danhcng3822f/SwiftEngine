package top.niunaijun.blackbox.fake.service;

import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.PersistableBundle;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import black.android.app.admin.BRIDevicePolicyManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.MethodParameterUtils;
import top.niunaijun.blackbox.utils.Slog;


public class IDevicePolicyManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IDevicePolicyManagerProxy";

    public IDevicePolicyManagerProxy() {
        super(BRServiceManager.get().getService(Context.DEVICE_POLICY_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIDevicePolicyManagerStub.get().asInterface(BRServiceManager.get().getService(Context.DEVICE_POLICY_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.DEVICE_POLICY_SERVICE);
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
                Slog.w(TAG, "Caught SecurityException in IDevicePolicyManager." + method.getName() + ": " + target.getMessage());
                return emptyResultFor(method);
            }
            throw e;
        } catch (SecurityException e) {
            Slog.w(TAG, "Caught SecurityException in IDevicePolicyManager." + method.getName() + ": " + e.getMessage());
            return emptyResultFor(method);
        }
    }

    private static Object emptyResultFor(Method method) {
        Class<?> type = method.getReturnType();
        if (type == void.class) return null;
        if (type == Bundle.class) return new Bundle();
        if (type == PersistableBundle.class) return new PersistableBundle();
        if (List.class.isAssignableFrom(type)) return new ArrayList<>();
        if (Set.class.isAssignableFrom(type)) return new HashSet<>();
        if (type == String[].class) return new String[0];
        if (type == int[].class) return new int[0];
        if (type == boolean.class || type == Boolean.class) return false;
        if (type == long.class || type == Long.class) return 0L;
        if (type.isPrimitive() || type == Integer.class) return 0;
        return null;
    }

    @ProxyMethod("getApplicationRestrictions")
    public static class GetApplicationRestrictions extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                Object res = method.invoke(who, args);
                return res != null ? res : new Bundle();
            } catch (Throwable ignored) {
                return new Bundle();
            }
        }
    }

    @ProxyMethod("getApplicationRestrictionsManagingPackage")
    public static class GetApplicationRestrictionsManagingPackage extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) {
            return null;
        }
    }

    @ProxyMethod("getStorageEncryptionStatus")
    public static class GetStorageEncryptionStatus extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            MethodParameterUtils.replaceFirstAppPkg(args);
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getDeviceOwnerComponent")
    public static class GetDeviceOwnerComponent extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return new ComponentName("", "");
        }
    }

    @ProxyMethod("getDeviceOwnerName")
    public static class getDeviceOwnerName extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return "BlackBox";
        }
    }

    @ProxyMethod("getProfileOwnerName")
    public static class getProfileOwnerName extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return "BlackBox";
        }
    }

    @ProxyMethod("isDeviceProvisioned")
    public static class isDeviceProvisioned extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return true;
        }
    }
}
