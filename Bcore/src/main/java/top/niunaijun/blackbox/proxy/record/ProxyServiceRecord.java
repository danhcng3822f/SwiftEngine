package top.niunaijun.blackbox.proxy.record;

import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.Parcel;

import top.niunaijun.blackbox.utils.compat.BundleCompat;


public class ProxyServiceRecord {
    private static final String KEY_TARGET = "_B_|_target_";
    private static final String KEY_TARGET_BYTES = "_B_|_target_bytes_";

    public Intent mServiceIntent;
    public ServiceInfo mServiceInfo;
    public IBinder mToken;
    public int mUserId;
    public int mStartId;

    public ProxyServiceRecord(Intent serviceIntent, ServiceInfo serviceInfo, IBinder token, int userId, int startId) {
        mServiceIntent = serviceIntent;
        mServiceInfo = serviceInfo;
        mUserId = userId;
        mStartId = startId;
        mToken = token;
    }

    public static void saveStub(Intent shadow, Intent target, ServiceInfo serviceInfo, IBinder token, int userId, int startId) {
        shadow.removeExtra(KEY_TARGET);
        shadow.removeExtra(KEY_TARGET_BYTES);
        if (target != null) {
            boolean marshalled = false;
            Parcel parcel = Parcel.obtain();
            try {
                target.writeToParcel(parcel, 0);
                shadow.putExtra(KEY_TARGET_BYTES, parcel.marshall());
                marshalled = true;
            } catch (Throwable ignored) {
            } finally {
                parcel.recycle();
            }
            if (!marshalled) {
                shadow.putExtra(KEY_TARGET, target);
            }
        }
        shadow.putExtra("_B_|_service_info_", serviceInfo);
        shadow.putExtra("_B_|_user_id_", userId);
        shadow.putExtra("_B_|_start_id_", startId);
        BundleCompat.putBinder(shadow, "_B_|_token_", token);
    }

    public static ProxyServiceRecord create(Intent intent) {
        Intent target = null;
        byte[] targetBytes = intent.getByteArrayExtra(KEY_TARGET_BYTES);
        if (targetBytes != null && targetBytes.length > 0) {
            Parcel parcel = Parcel.obtain();
            try {
                parcel.unmarshall(targetBytes, 0, targetBytes.length);
                parcel.setDataPosition(0);
                target = Intent.CREATOR.createFromParcel(parcel);
            } catch (Throwable ignored) {
            } finally {
                parcel.recycle();
            }
        }
        if (target == null) {
            target = intent.getParcelableExtra(KEY_TARGET);
        }
        ServiceInfo serviceInfo = intent.getParcelableExtra("_B_|_service_info_");
        int userId = intent.getIntExtra("_B_|_user_id_", 0);
        int startId = intent.getIntExtra("_B_|_start_id_", 0);
        IBinder token = BundleCompat.getBinder(intent, "_B_|_token_");
        return new ProxyServiceRecord(target, serviceInfo, token, userId, startId);
    }
}
