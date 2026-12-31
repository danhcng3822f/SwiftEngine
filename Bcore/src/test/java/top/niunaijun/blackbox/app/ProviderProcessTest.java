package top.niunaijun.blackbox.app;

import android.content.pm.ProviderInfo;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ProviderProcessTest {
    private static final String MAIN = "com.android.vending";
    private static final String BACKGROUND = MAIN + ":background";

    private static ProviderInfo provider(String process) {
        ProviderInfo info = new ProviderInfo();
        info.enabled = true;
        info.packageName = MAIN;
        info.processName = process;
        return info;
    }

    @Test
    public void backgroundLicensingServiceDoesNotInitializeMainProcessProviders() {
        ProviderInfo main = provider(MAIN);
        ProviderInfo background = provider(BACKGROUND);
        List<ProviderInfo> all = Arrays.asList(main, background);

        assertEquals(Collections.singletonList(background),
                BActivityThread.providersForProcess(all, BACKGROUND));
        assertTrue(BActivityThread.providersForProcess(all, MAIN + ":quick_launch").isEmpty());
        assertEquals(Collections.singletonList(main), BActivityThread.providersForProcess(all, MAIN));
        assertEquals(2, all.size());
    }

    @Test
    public void sharedProvidersKeepTheirOrderAndDisabledProvidersStayDisabled() {
        ProviderInfo shared = provider(MAIN);
        shared.multiprocess = true;
        ProviderInfo disabled = provider(BACKGROUND);
        disabled.enabled = false;
        ProviderInfo local = provider(BACKGROUND);
        List<ProviderInfo> all = Arrays.asList(shared, disabled, local);

        assertEquals(Arrays.asList(shared, local), BActivityThread.providersForProcess(all, BACKGROUND));
        assertEquals(Collections.singletonList(shared), BActivityThread.providersForProcess(all, MAIN));
    }

    @Test
    public void unspecifiedProcessDefaultsToPackage() {
        List<ProviderInfo> all = Collections.singletonList(provider(null));
        assertEquals(all, BActivityThread.providersForProcess(all, MAIN));
        assertTrue(BActivityThread.providersForProcess(all, BACKGROUND).isEmpty());
    }
}
