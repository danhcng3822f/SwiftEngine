package top.niunaijun.blackbox.core.system.am;

import android.content.ComponentName;
import android.content.ContextWrapper;
import android.content.Intent;

import org.junit.Test;

import top.niunaijun.blackbox.entity.UnbindRecord;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

public class ServiceStartTest {
    @Test
    public void bindOnlyServiceSurvivesUntilLastUnbind() {
        UnbindRecord record = new UnbindRecord();
        record.setBindCount(2);
        assertFalse(record.shouldDestroy());
        record.setBindCount(1);
        assertFalse(record.shouldDestroy());
        record.setBindCount(0);
        assertTrue(record.shouldDestroy());
        record.setStartId(1);
        assertFalse(record.shouldDestroy());
    }

    @Test
    public void overlappingFailuresLeaveNoStartAndLateFailurePreservesSuccess() {
        ActiveServices.Starts starts = new ActiveServices.Starts();
        int first = starts.begin(), second = starts.begin();
        starts.finish(first, false);
        assertEquals(second, starts.current());
        starts.finish(second, false);
        assertEquals(0, starts.current());
        int third = starts.begin(), fourth = starts.begin();
        starts.finish(fourth, true);
        starts.finish(third, false);
        assertEquals(fourth, starts.current());
    }

    @Test
    public void returnsGuestComponentOnlyWhenAndroidAcceptsTheProxy() {
        Intent stub = new Intent();
        ComponentName target = new ComponentName("guest", "guest.Service");
        class Host extends ContextWrapper {
            ComponentName result;
            boolean denied;
            Host() { super(null); }
            @Override public ComponentName startService(Intent intent) {
                assertSame(stub, intent);
                if (denied) throw new SecurityException();
                return result;
            }
        }
        Host host = new Host();
        assertNull(ActiveServices.dispatchStart(host, stub, target));
        host.result = new ComponentName("host", "host.Proxy");
        assertSame(target, ActiveServices.dispatchStart(host, stub, target));
        host.denied = true;
        assertThrows(SecurityException.class, () -> ActiveServices.dispatchStart(host, stub, target));
    }
}
