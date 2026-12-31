package top.niunaijun.blackbox.core.system.am;

import android.app.job.JobInfo;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.RemoteException;
import android.text.TextUtils;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import black.android.app.job.BRJobInfo;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.core.system.BProcessManagerService;
import top.niunaijun.blackbox.core.system.ISystemService;
import top.niunaijun.blackbox.core.system.ProcessRecord;
import top.niunaijun.blackbox.core.system.pm.BPackageManagerService;
import top.niunaijun.blackbox.entity.JobRecord;
import top.niunaijun.blackbox.proxy.ProxyManifest;


public class BJobManagerService extends IBJobManagerService.Stub implements ISystemService {
    private static final BJobManagerService sService = new BJobManagerService();

    
    private final Map<String, JobRecord> mJobRecords = new ConcurrentHashMap<>();
    private final Map<Integer, JobRecord> mJobsById = new ConcurrentHashMap<>();

    public static BJobManagerService get() {
        return sService;
    }

    @Override
    public JobInfo schedule(JobInfo info, int userId) throws RemoteException {
        ComponentName componentName = info.getService();
        Intent intent = new Intent();
        intent.setComponent(componentName);
        ResolveInfo resolveInfo = BPackageManagerService.get().resolveService(intent, PackageManager.GET_META_DATA, null, userId);
        if (resolveInfo == null) {
            return info;
        }
        ServiceInfo serviceInfo = resolveInfo.serviceInfo;
        ProcessRecord processRecord = BProcessManagerService.get().findProcessRecord(serviceInfo.packageName, serviceInfo.processName, userId);
        if (processRecord == null) {
            processRecord = BProcessManagerService.get().
                    startProcessLocked(serviceInfo.packageName, serviceInfo.processName, userId, -1, Binder.getCallingPid());
            if (processRecord == null) {
                throw new RuntimeException(
                        "Unable to create Process " + serviceInfo.processName);
            }
        }
        return scheduleJob(processRecord, info, serviceInfo);
    }

    @Override
    public JobRecord queryJobRecord(String processName, int jobId, int userId) throws RemoteException {
        return lookupRecord(mJobRecords, mJobsById, processName, jobId);
    }

    static JobRecord lookupRecord(Map<String, JobRecord> byKey, Map<Integer, JobRecord> byId,
                                  String processName, int jobId) {
        if (processName != null && !processName.isEmpty()) {
            JobRecord exact = byKey.get(formatKeyStatic(processName, jobId));
            if (exact != null) {
                return exact;
            }
        }
        return byId.get(jobId);
    }

    public JobInfo scheduleJob(ProcessRecord processRecord, JobInfo info, ServiceInfo serviceInfo) {
        JobRecord jobRecord = new JobRecord();
        jobRecord.mJobInfo = info;
        jobRecord.mServiceInfo = serviceInfo;

        mJobRecords.put(formatKey(processRecord.processName, info.getId()), jobRecord);
        mJobsById.put(info.getId(), jobRecord);
        BRJobInfo.get(info)._set_service(new ComponentName(BlackBoxCore.getHostPkg(), ProxyManifest.getProxyJobService(processRecord.bpid)));
        return info;
    }

    @Override
    public void cancelAll(String processName, int userId) throws RemoteException {
        if (TextUtils.isEmpty(processName)) return;
        String prefix = processName + "_";
        Iterator<Map.Entry<String, JobRecord>> it = mJobRecords.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, JobRecord> entry = it.next();
            if (entry.getKey().startsWith(prefix)) {
                JobRecord removed = entry.getValue();
                it.remove();
                if (removed != null && removed.mJobInfo != null) {
                    mJobsById.remove(removed.mJobInfo.getId(), removed);
                }
            }
        }
    }

    @Override
    public int cancel(String processName, int jobId, int userId) throws RemoteException {
        if (!TextUtils.isEmpty(processName)) {
            JobRecord removed = mJobRecords.remove(formatKey(processName, jobId));
            if (removed != null) {
                mJobsById.remove(jobId, removed);
            } else {
                mJobsById.remove(jobId);
            }
        } else {
            mJobsById.remove(jobId);
        }
        return jobId;
    }

    private String formatKey(String processName, int jobId) {
        return formatKeyStatic(processName, jobId);
    }

    static String formatKeyStatic(String processName, int jobId) {
        return processName + "_" + jobId;
    }

    @Override
    public void systemReady() {

    }
}
