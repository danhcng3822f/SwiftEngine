package top.niunaijun.blackbox.entity;

import android.content.Intent;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

public class ServiceRecordTest {
    @Test
    public void nullBindingDoesNotRegisterADeathRecipient() {
        ServiceRecord record = new ServiceRecord();
        Intent intent = new Intent("test.service.BIND");
        record.addBinder(intent, null);
        assertFalse(record.hasBinder(intent));
        assertNull(record.getBinder(intent));
    }
}
