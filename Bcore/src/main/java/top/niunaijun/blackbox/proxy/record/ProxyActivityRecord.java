package top.niunaijun.blackbox.proxy.record;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;

import java.util.ArrayList;
import java.util.List;

import top.niunaijun.blackbox.utils.compat.BundleCompat;


public class ProxyActivityRecord {
    public static final String KEY_TARGET = "_B_|_target_";
    public static final String KEY_TARGET_BYTES = "_B_|_target_bytes_";
    public static final String KEY_PACKED_EXTRAS = "_B_|_packed_extras_";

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

    private static boolean canMarshallIntent(Intent intent) {
        Parcel p = Parcel.obtain();
        try {
            intent.writeToParcel(p, 0);
            p.marshall();
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            p.recycle();
        }
    }

    private static boolean canMarshallValue(Object value) {
        Parcel p = Parcel.obtain();
        try {
            p.writeValue(value);
            p.marshall();
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            p.recycle();
        }
    }

    public static Intent packExtrasIfNeeded(Intent intent, ClassLoader appClassLoader) {
        if (intent == null || canMarshallIntent(intent)) {
            return intent;
        }
        try {
            Intent copy = new Intent(intent);
            if (appClassLoader != null) {
                copy.setExtrasClassLoader(appClassLoader);
            }
            Bundle extras = copy.getExtras();
            if (extras == null || extras.isEmpty()) {
                return intent;
            }
            if (appClassLoader != null) {
                extras.setClassLoader(appClassLoader);
            }
            Bundle marshallableBundle = new Bundle(extras);
            if (appClassLoader != null) {
                marshallableBundle.setClassLoader(appClassLoader);
            }
            List<String> keysToRemove = new ArrayList<>();
            for (String key : new ArrayList<>(extras.keySet())) {
                if (KEY_PACKED_EXTRAS.equals(key)) {
                    marshallableBundle.remove(key);
                    continue;
                }
                Object val = extras.get(key);
                if (val != null && !canMarshallValue(val)) {
                    marshallableBundle.remove(key);
                } else {
                    keysToRemove.add(key);
                }
            }
            if (keysToRemove.isEmpty()) {
                return intent;
            }
            Parcel p = Parcel.obtain();
            byte[] packed;
            try {
                marshallableBundle.writeToParcel(p, 0);
                packed = p.marshall();
            } finally {
                p.recycle();
            }
            for (String key : keysToRemove) {
                copy.removeExtra(key);
            }
            copy.putExtra(KEY_PACKED_EXTRAS, packed);
            return copy;
        } catch (Throwable ignored) {
            return intent;
        }
    }

    public static void unpackExtras(Intent target, ClassLoader appClassLoader) {
        if (target == null) {
            return;
        }
        try {
            if (appClassLoader != null) {
                target.setExtrasClassLoader(appClassLoader);
            }
            byte[] packed = target.getByteArrayExtra(KEY_PACKED_EXTRAS);
            if (packed == null || packed.length == 0) {
                return;
            }
            Parcel p = Parcel.obtain();
            try {
                p.unmarshall(packed, 0, packed.length);
                p.setDataPosition(0);
                Bundle unpacked = Bundle.CREATOR.createFromParcel(p);
                if (unpacked != null) {
                    if (appClassLoader != null) {
                        unpacked.setClassLoader(appClassLoader);
                    }
                    target.removeExtra(KEY_PACKED_EXTRAS);
                    target.putExtras(unpacked);
                }
            } finally {
                p.recycle();
            }
        } catch (Throwable ignored) {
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
