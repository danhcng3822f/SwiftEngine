package top.niunaijun.blackbox.fake.service;

import org.junit.Test;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SendIntentSenderTest {
    public static class FakeActivityManager {
        final AtomicBoolean invoked = new AtomicBoolean(false);

        public int sendIntentSender(int code) {
            invoked.set(true);
            return code;
        }

        public int sendIntentSenderThrowing(int code) {
            invoked.set(true);
            throw new SecurityException("denied");
        }
    }

    @Test
    public void forwardsSendIntentSenderToUnderlyingBinder() throws Throwable {
        FakeActivityManager fake = new FakeActivityManager();
        Method method = FakeActivityManager.class.getMethod("sendIntentSender", int.class);
        IActivityManagerProxy.SendIntentSender hook = new IActivityManagerProxy.SendIntentSender();

        Object result = hook.hook(fake, method, new Object[]{7});
        assertTrue(fake.invoked.get());
        assertEquals(7, result);
    }

    @Test
    public void returnsZeroOnSecurityExceptionInsteadOfCrashingGuest() throws Throwable {
        FakeActivityManager fake = new FakeActivityManager();
        Method method = FakeActivityManager.class.getMethod("sendIntentSenderThrowing", int.class);
        IActivityManagerProxy.SendIntentSender hook = new IActivityManagerProxy.SendIntentSender();

        Object result = hook.hook(fake, method, new Object[]{7});
        assertTrue(fake.invoked.get());
        assertEquals(0, result);
    }
}
