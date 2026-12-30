package top.niunaijun.blackbox.fake.delegate;

import android.app.IBinderSession;
import android.app.IServiceConnection;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.RemoteException;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

import black.android.app.BRIServiceConnectionO;
import top.niunaijun.blackbox.utils.compat.BuildCompat;


public class ServiceConnectionDelegate extends IServiceConnection.Stub {
    private static final Map<IBinder, ServiceConnectionDelegate> sServiceConnectDelegate = new HashMap<>();
    private static volatile Method sConnectedApi36Method;
    private static volatile boolean sConnectedApi36Checked;
    private final IServiceConnection mConn;
    private final ComponentName mComponentName;

    private ServiceConnectionDelegate(IServiceConnection mConn, ComponentName targetComponent) {
        this.mConn = mConn;
        this.mComponentName = targetComponent;
    }

    public static ServiceConnectionDelegate getDelegate(IBinder iBinder) {
        return sServiceConnectDelegate.get(iBinder);
    }

    public static IServiceConnection createProxy(IServiceConnection base, Intent intent) {
        final IBinder iBinder = base.asBinder();
        ServiceConnectionDelegate delegate = sServiceConnectDelegate.get(iBinder);
        if (delegate == null) {
            try {
                iBinder.linkToDeath(new IBinder.DeathRecipient() {
                    @Override
                    public void binderDied() {
                        sServiceConnectDelegate.remove(iBinder);
                        iBinder.unlinkToDeath(this, 0);
                    }
                }, 0);
            } catch (RemoteException e) {
                e.printStackTrace();
            }
            delegate = new ServiceConnectionDelegate(base, intent.getComponent());
            sServiceConnectDelegate.put(iBinder, delegate);
        }
        return delegate;
    }

    private static Method getConnectedApi36Method() {
        if (!sConnectedApi36Checked) {
            try {
                Method m = IServiceConnection.class.getMethod(
                        "connected",
                        ComponentName.class,
                        IBinder.class,
                        IBinderSession.class,
                        boolean.class);
                m.setAccessible(true);
                sConnectedApi36Method = m;
            } catch (Throwable ignored) {
                sConnectedApi36Method = null;
            }
            sConnectedApi36Checked = true;
        }
        return sConnectedApi36Method;
    }

    @Override
    public void connected(ComponentName name, IBinder service) throws RemoteException {
        connected(name, service, false);
    }

    public void connected(ComponentName name, IBinder service, IBinderSession session, boolean dead) throws RemoteException {
        ComponentName target = mComponentName != null ? mComponentName : name;
        Method api36 = getConnectedApi36Method();
        if (api36 != null) {
            try {
                api36.invoke(mConn, target, service, session, dead);
                return;
            } catch (InvocationTargetException e) {
                Throwable cause = e.getCause();
                if (cause instanceof RemoteException) {
                    throw (RemoteException) cause;
                }
            } catch (Throwable ignored) {
            }
        }
        connected(target, service, dead);
    }

    public void connected(ComponentName name, IBinder service, boolean dead) throws RemoteException {
        ComponentName target = mComponentName != null ? mComponentName : name;
        if (Build.VERSION.SDK_INT >= 36) {
            Method api36 = getConnectedApi36Method();
            if (api36 != null) {
                try {
                    api36.invoke(mConn, target, service, null, dead);
                    return;
                } catch (InvocationTargetException e) {
                    Throwable cause = e.getCause();
                    if (cause instanceof RemoteException) {
                        throw (RemoteException) cause;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        if (BuildCompat.isOreo()) {
            BRIServiceConnectionO.get(mConn).connected(target, service, dead);
        } else {
            mConn.connected(target, service);
        }
    }
}
