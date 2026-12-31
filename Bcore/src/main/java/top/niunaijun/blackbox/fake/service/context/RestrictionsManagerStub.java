package top.niunaijun.blackbox.fake.service.context;

import android.content.Context;
import android.os.Bundle;

import java.lang.reflect.Method;
import java.util.ArrayList;

import black.android.content.BRIRestrictionsManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;


public class RestrictionsManagerStub extends BinderInvocationStub {

    public RestrictionsManagerStub() {
        super(BRServiceManager.get().getService(Context.RESTRICTIONS_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIRestrictionsManagerStub.get().asInterface(BRServiceManager.get().getService(Context.RESTRICTIONS_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.RESTRICTIONS_SERVICE);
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

    @ProxyMethod("getApplicationRestrictionsPerAdminForUser")
    public static class GetApplicationRestrictionsPerAdminForUser extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null) {
                for (int i = 0; i < args.length; i++) {
                    if (args[i] instanceof String) {
                        args[i] = BlackBoxCore.getHostPkg();
                    } else if (args[i] instanceof Integer) {
                        args[i] = BlackBoxCore.getHostUserId();
                    }
                }
            }
            try {
                Object res = method.invoke(who, args);
                return res != null ? res : new ArrayList<Bundle>();
            } catch (Throwable ignored) {
                return new ArrayList<Bundle>();
            }
        }
    }

    @ProxyMethod("requestPermission")
    public static class RequestPermission extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length > 0 && args[0] instanceof String) {
                args[0] = BlackBoxCore.getHostPkg();
            }
            try {
                return method.invoke(who, args);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    @ProxyMethod("notifyPermissionResponse")
    public static class NotifyPermissionResponse extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length > 0 && args[0] instanceof String) {
                args[0] = BlackBoxCore.getHostPkg();
            }
            try {
                return method.invoke(who, args);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }
}
