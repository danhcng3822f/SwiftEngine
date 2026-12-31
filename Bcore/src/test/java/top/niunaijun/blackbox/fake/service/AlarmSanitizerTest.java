package top.niunaijun.blackbox.fake.service;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AlarmSanitizerTest {
    @Test
    public void rewritesCallingPackageAndDowngradesExactAlarm() {
        Object[] args = new Object[]{
                "com.google.android.gms",
                2,
                1000L,
                0L,
                0L,
                1 | 2 | 4,
                null,
                null,
                "GmsTaskScheduler",
                null,
                null
        };
        IAlarmManagerProxy.sanitizeAlarmSetArgs(args, "top.niunaijun.blackbox.test");
        assertEquals("top.niunaijun.blackbox.test", args[0]);

        assertTrue(IAlarmManagerProxy.downgradeExactAlarm(args));
        assertEquals(-1L, args[3]);
        assertEquals(4, args[5]);
        assertFalse(IAlarmManagerProxy.downgradeExactAlarm(args));
    }
}
