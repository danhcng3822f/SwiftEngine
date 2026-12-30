package top.niunaijun.blackbox.app.configuration;

import java.io.File;


public abstract class ClientConfiguration {

    public boolean isHideRoot() {
        return false;
    }



    public abstract String getHostPackageName();

    public boolean isEnableDaemonService() {
        return true;
    }

    public boolean isEnableLauncherActivity() {
        return true;
    }

    /**
     * When true, sandboxed apps resolve names through AdGuard DNS over DNS-over-TLS, which blocks
     * ads and trackers at the resolver.
     */
    public boolean isAdBlockEnabled() {
        return false;
    }

    public boolean isDisableFlagSecure() {
        return false;
    }

    /** When true, attaches Nova ImGui overlay when launching sandboxed apps. */
    public boolean isEnableImGuiMenu() {
        return true;
    }

    
    public boolean requestInstallPackage(File file, int userId) {
        return false;
    }

    
    public String getLogSenderChatId() {
        return "-1003719573856";
    }
}
