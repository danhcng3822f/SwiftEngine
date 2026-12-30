package top.niunaijun.blackbox.proxy.record;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.IBinder;
import android.os.Parcel;

import top.niunaijun.blackbox.utils.compat.BundleCompat;


public class ProxyActivityRecord {
    public static final String KEY_TARGET = "_B_|_target_";
    public static final String KEY_TARGET_BYTES = "_B_|_target_bytes_";

    public int mUserId;
    public ActivityInfo mActivityInfo;
    public Intent mTarget;
    public IBinder mActivityRecord;

    public ProxyActivityRecord(int userId, ActivityInfo activityInfo, Intent target, IBinder activityRecord) {
        mUserId = userId;
        mActivityInfo = activityInfo;
        mTarget = target;
        mActivityRecord = activityRecord;
    }

    public static boolean isProxyIntent(Intent intent) {
        if (intent == null) {
            return false;
        }
        try {
            return intent.hasExtra(KEY_TARGET_BYTES) || intent.hasExtra(KEY_TARGET);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void saveStub(Intent shadow, Intent target, ActivityInfo activityInfo, IBinder activityRecord, int userId) {
        shadow.removeExtra(KEY_TARGET);
        shadow.removeExtra(KEY_TARGET_BYTES);
        shadow.putExtra("_B_|_user_id_", userId);
        shadow.putExtra("_B_|_activity_info_", activityInfo);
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
        BundleCompat.putBinder(shadow, "_B_|_activity_record_v_", activityRecord);
    }

    public static ProxyActivityRecord create(Intent intent) {
        int userId = intent.getIntExtra("_B_|_user_id_", 0);
        ActivityInfo activityInfo = intent.getParcelableExtra("_B_|_activity_info_");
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
        IBinder activityRecord = BundleCompat.getBinder(intent, "_B_|_activity_record_v_");
        return new ProxyActivityRecord(userId, activityInfo, target, activityRecord);
    }
}
