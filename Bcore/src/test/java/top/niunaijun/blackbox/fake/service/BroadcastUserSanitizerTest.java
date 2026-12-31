package top.niunaijun.blackbox.fake.service;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class BroadcastUserSanitizerTest {
    @Test
    public void clampsUserAllAndForeignUsersToHostUser() {
        Object[] args = new Object[]{"intent", false, false, -1};
        IActivityManagerProxy.BroadcastIntent.sanitizeBroadcastUserId(args, 0);
        assertEquals(0, args[3]);

        Object[] foreign = new Object[]{"intent", true, false, 10};
        IActivityManagerProxy.BroadcastIntent.sanitizeBroadcastUserId(foreign, 0);
        assertEquals(0, foreign[3]);
    }

    @Test
    public void ignoresUnexpectedTailSignature() {
        Object[] args = new Object[]{"intent", "not-a-bool", -1};
        IActivityManagerProxy.BroadcastIntent.sanitizeBroadcastUserId(args, 0);
        assertEquals(-1, args[2]);
    }
}
