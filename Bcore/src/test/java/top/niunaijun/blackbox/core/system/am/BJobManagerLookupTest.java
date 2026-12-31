package top.niunaijun.blackbox.core.system.am;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import top.niunaijun.blackbox.entity.JobRecord;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class BJobManagerLookupTest {
    @Test
    public void fallsBackToJobIdWhenColdJobServiceHasNullProcessName() {
        JobRecord gmsJob = new JobRecord();
        Map<String, JobRecord> byKey = new HashMap<>();
        Map<Integer, JobRecord> byId = new HashMap<>();
        byKey.put(BJobManagerService.formatKeyStatic("com.google.android.gms", 42), gmsJob);
        byId.put(42, gmsJob);

        assertSame(gmsJob, BJobManagerService.lookupRecord(byKey, byId, "com.google.android.gms", 42));
        assertSame(gmsJob, BJobManagerService.lookupRecord(byKey, byId, null, 42));
        assertSame(gmsJob, BJobManagerService.lookupRecord(byKey, byId, "", 42));
        assertNull(BJobManagerService.lookupRecord(byKey, byId, null, 99));
    }
}
