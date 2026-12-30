package top.niunaijun.blackbox.fake.service.libcore;

import android.os.Process;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetAddress;

import black.libcore.io.BRLibcore;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.core.IOCore;
import top.niunaijun.blackbox.fake.hook.ClassInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.utils.Reflector;


public class OsStub extends ClassInvocationStub {
    public static final String TAG = "OsStub";
    private Object mBase;

    public OsStub() {
        mBase = BRLibcore.get().os();
    }

    @Override
    protected Object getWho() {
        return mBase;
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        BRLibcore.get()._set_os(proxyInvocation);
    }

    @Override
    protected void onBindMethod() {
    }

    @Override
    public boolean isBadEnv() {
        return BRLibcore.get().os() != getProxyInvocation();
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                if (args[i] == null)
                    continue;
                if (args[i] instanceof String && ((String) args[i]).startsWith("/")) {
                    String orig = (String) args[i];
                    args[i] = IOCore.get().redirectPath(orig);



                }
            }
        }
        return super.invoke(proxy, method, args);
    }

    @ProxyMethod("getuid")
    public static class getuid extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            int callUid = (int) method.invoke(who, args);
            return getFakeUid(callUid);
        }
    }

    @ProxyMethod("stat")
    public static class stat extends MethodHook {

        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            Object invoke = null;
            try {
                invoke = method.invoke(who, args);
            } catch (Throwable e) {
                throw e.getCause();
            }
            Reflector.with(invoke).field("st_uid").set(getFakeUid(-1));
            return invoke;
        }
    }

    /**
     * Ad blocking seam.
     *
     * <p>Every Java-level name lookup in a sandboxed process funnels through
     * {@code Libcore.os.android_getaddrinfo}, so answering here covers {@code InetAddress},
     * OkHttp, {@code HttpURLConnection} and the Java side of WebView in one place.
     *
     * <p>Anything unexpected falls through to the real resolver. This hook can fail to block an
     * ad, but it cannot break name resolution — which is the property the VPN-based approach
     * could not offer.
     */
    @ProxyMethod("android_getaddrinfo")
    public static class AndroidGetAddrInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            if (args != null && args.length > 1 && args[0] instanceof String
                    && AdBlockDns.isEnabled()) {
                InetAddress hints = args[1] instanceof InetAddress ? (InetAddress) args[1] : null;
                InetAddress[] resolved = AdBlockDns.resolve((String) args[0], hints);
                if (resolved != null && resolved.length > 0) {
                    return resolved;
                }
            }
            return invokeReal(who, method, args);
        }
    }

    /**
     * Calls the real {@code android_getaddrinfo} and rethrows its own exception.
     *
     * <p>{@code Method.invoke} wraps whatever the callee threw in an {@code InvocationTargetException}.
     * Letting that escape is not a cosmetic problem: the proxy sees a checked exception the proxied
     * method never declared and converts it to {@code UndeclaredThrowableException}, which the
     * framework's resolver does not catch — it catches {@code GaiException}. Every failed lookup
     * then took its caller down with it. The unhooked path in {@link ClassInvocationStub} already
     * unwraps for this reason; a hook has to do it itself.
     */
    private static Object invokeReal(Object who, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(who, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static int getFakeUid(int callUid) {
        if (callUid > 0 && callUid <= Process.FIRST_APPLICATION_UID)
            return callUid;

        if (BActivityThread.isThreadInit() && BActivityThread.currentActivityThread().isInit()) {
            return BActivityThread.getBAppId();
        } else {
            return BlackBoxCore.getHostUid();
        }
    }
}
