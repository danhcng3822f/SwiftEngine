package top.niunaijun.blackbox.core.system.am;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import top.niunaijun.blackbox.entity.JobRecord;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class BJobManagerLookupTest {
    @Test
    public void isolatesJobsAcrossUsersAndProcessesAndSupportsColdFallback() {
        JobRecord user0GmsJob = new JobRecord();
        JobRecord user1GmsJob = new JobRecord();
        Map<String, JobRecord> byKey = new HashMap<>();
        Map<Integer, JobRecord> byId = new HashMap<>();
        byKey.put(BJobManagerService.formatKeyStatic(0, "com.google.android.gms", 42), user0GmsJob);
        byKey.put(BJobManagerService.formatKeyStatic(1, "com.google.android.gms", 42), user1GmsJob);
        byId.put(42, user1GmsJob);

        assertSame(user0GmsJob, BJobManagerService.lookupRecord(byKey, byId, 0, "com.google.android.gms", 42));
        assertSame(user1GmsJob, BJobManagerService.lookupRecord(byKey, byId, 1, "com.google.android.gms", 42));
        assertNull(BJobManagerService.lookupRecord(byKey, byId, 0, "com.other.app", 42));
        assertNull(BJobManagerService.lookupRecord(byKey, byId, 2, "com.google.android.gms", 42));
        assertSame(user1GmsJob, BJobManagerService.lookupRecord(byKey, byId, 0, null, 42));
        assertSame(user1GmsJob, BJobManagerService.lookupRecord(byKey, byId, 0, "", 42));
        assertNull(BJobManagerService.lookupRecord(byKey, byId, 0, null, 99));
    }
}
