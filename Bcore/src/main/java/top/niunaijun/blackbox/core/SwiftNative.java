package top.niunaijun.blackbox.core;

import androidx.annotation.Keep;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.Slog;

/**
 * Loads SwiftEngineCore native library (and its optional Swift Android runtime deps)
 * followed by libswift.so, and exposes Swift core JNI entry points safely.
 */
@Keep
public final class SwiftNative {
    private static final String TAG = "SwiftNative";

    // Topological load order: libc++ and core Swift runtime must precede higher-level libs.
    private static final String[] OPTIONAL_SWIFT_DEPS = {
            "c++_shared",
            "BlocksRuntime",
            "dispatch",
            "swift_Builtin_float",
            "swiftCore",
            "swift_RegexParser",
            "swift_StringProcessing",
            "swift_Concurrency",
            "swiftAndroid"
    };

    private static volatile boolean sEngineLoaded = false;
    private static volatile boolean sSwiftLoaded = false;
    private static volatile boolean sBooted = false;

    private SwiftNative() {
    }

    private static boolean isVirtualChildProcess() {
        java.io.FileInputStream fis = null;
        try {
            fis = new java.io.FileInputStream("/proc/self/cmdline");
            byte[] buf = new byte[256];
            int len = fis.read(buf);
            if (len > 0) {
                int end = 0;
                while (end < len && buf[end] != 0) {
                    end++;
                }
                String cmdline = new String(buf, 0, end);
                int colon = cmdline.lastIndexOf(':');
                if (colon >= 0 && colon + 1 < cmdline.length()) {
                    String suffix = cmdline.substring(colon + 1);
                    return suffix.startsWith("p") && suffix.length() >= 2 && Character.isDigit(suffix.charAt(1));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (fis != null) {
                try {
                    fis.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return false;
    }

    public static synchronized boolean ensureLoaded() {
        if (!sEngineLoaded) {
            boolean childProcess = isVirtualChildProcess();
            if (!childProcess) {
                for (String dep : OPTIONAL_SWIFT_DEPS) {
                    try {
                        System.loadLibrary(dep);
                    } catch (UnsatisfiedLinkError ignored) {
                        // Static stdlib builds or stripped deps do not emit separate runtime libs.
                    }
                }
                try {
                    System.loadLibrary("SwiftEngineCore");
                    sSwiftLoaded = true;
                } catch (Throwable t) {
                    Slog.w(TAG, "libSwiftEngineCore.so unavailable for current ABI: " + t.getMessage());
                }
            }
            System.loadLibrary("swift");
            sEngineLoaded = true;
        }

        if (sSwiftLoaded && !sBooted && BlackBoxCore.getContext() != null) {
            try {
                String hostPkg = BlackBoxCore.getHostPkg();
                // Keep PR_SET_DUMPABLE active inside :p* virtualized app processes so Crashpad/Firebase/WebView SDKs work cleanly.
                boolean releaseMode = !isDebuggableHost() && !BlackBoxCore.get().isBlackProcess();
                nativeBoot(hostPkg != null ? hostPkg : "", releaseMode);
                sBooted = true;
            } catch (Throwable t) {
                Slog.w(TAG, "nativeBoot failed: " + t.getMessage());
            }
        }
        return sEngineLoaded;
    }

    private static boolean isDebuggableHost() {
        try {
            android.content.Context ctx = BlackBoxCore.getContext();
            if (ctx == null) return false;
            return (ctx.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isSwiftCoreLoaded() {
        return sSwiftLoaded;
    }

    public static int safeEvaluateSecurity(boolean deepScan) {
        if (!ensureLoaded() || !sSwiftLoaded) return -1;
        try {
            return nativeEvaluateSecurity(deepScan);
        } catch (Throwable t) {
            return -1;
        }
    }

    public static int safeCheckPackagePolicy(String packageName) {
        if (!ensureLoaded() || !sSwiftLoaded || packageName == null) return 0;
        try {
            return nativeCheckPackagePolicy(packageName);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static void safeSetMenuEnabled(boolean enabled) {
        if (!ensureLoaded() || !sSwiftLoaded) return;
        try {
            nativeSetMenuEnabled(enabled);
        } catch (Throwable ignored) {
        }
    }

    public static String safeGetStatusJson() {
        if (!ensureLoaded()) {
            return "{\"engine\":\"Unavailable\",\"booted\":false}";
        }
        if (!sSwiftLoaded) {
            return "{\"engine\":\"Native-C++-Fallback\",\"booted\":false,\"swiftLoaded\":false}";
        }
        try {
            return nativeGetStatusJson();
        } catch (Throwable t) {
            return "{\"engine\":\"SwiftEngine-Error\",\"booted\":false}";
        }
    }

    public static String safeGetIdentity() {
        if (!ensureLoaded() || !sSwiftLoaded) {
            return "SwiftEngine/NativeFallback";
        }
        try {
            return nativeGetIdentity();
        } catch (Throwable t) {
            return "SwiftEngine/NativeFallback";
        }
    }

    public static long safeDeriveSessionToken(String seed) {
        if (!ensureLoaded() || !sSwiftLoaded) return 0L;
        try {
            return nativeDeriveSessionToken(seed != null ? seed : "");
        } catch (Throwable t) {
            return 0L;
        }
    }

    public static native void nativeBoot(String hostPackage, boolean releaseMode);

    public static native int nativeEvaluateSecurity(boolean deepScan);

    public static native int nativeCheckPackagePolicy(String packageName);

    public static native void nativeSetMenuEnabled(boolean enabled);

    public static native boolean nativeIsMenuEnabled();

    public static native String nativeGetStatusJson();

    public static native String nativeGetIdentity();

    public static native long nativeDeriveSessionToken(String seed);
}
