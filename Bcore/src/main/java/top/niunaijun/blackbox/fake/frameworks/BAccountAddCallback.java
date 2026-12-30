package top.niunaijun.blackbox.fake.frameworks;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.accounts.IAccountManagerResponse;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.utils.Slog;


/**
 * Bridges the virtual AccountManager's AIDL response back to a plain callback, so host-side UI
 * does not have to implement a hidden-framework AIDL Stub itself.
 *
 * <p>Add-account flow: the virtual {@code BAccountManagerService} binds the account authenticator
 * inside the sandbox and — because we pass {@code expectActivityLaunch = true} — hands the
 * authenticator's sign-in Intent back to us instead of trying to launch it from the {@code :black}
 * process (see {@code BAccountManagerService.Session.onResult}). We then launch that Intent inside
 * the sandbox via {@link BlackBoxCore#startActivity(Intent, int)}, which is the same path that
 * already works when a cloned app starts its own Google sign-in.
 *
 * <p>This lives in Bcore because it implements an AIDL interface that only exists here.
 */
public class BAccountAddCallback extends IAccountManagerResponse.Stub {

    public interface Listener {
        /**
         * The account was added directly, or the authenticator's sign-in UI was launched.
         * {@code account} is null when the authenticator opened its own UI — in that case the
         * account appears only after the user completes the flow.
         */
        void onSuccess(Account account);

        void onFailed(String message);
    }

    private static final String TAG = "BAccountAddCallback";

    private final Listener mListener;
    private final int mUserId;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    public BAccountAddCallback(int userId, Listener listener) {
        mUserId = userId;
        mListener = listener;
    }

    @Override
    public void onResult(Bundle value) throws RemoteException {
        Intent intent = value != null
                ? (Intent) value.getParcelable(AccountManager.KEY_INTENT)
                : null;

        if (intent != null) {
            // The authenticator wants to show UI. Launch it inside the sandbox so the sign-in
            // runs in the clone rather than in the host.
            Slog.d(TAG, "Launching authenticator UI in sandbox user " + mUserId + ": " + intent);
            try {
                BlackBoxCore.get().startActivity(intent, mUserId);
            } catch (Throwable t) {
                Slog.w(TAG, "Failed to launch authenticator UI: " + t.getMessage());
                final String message = t.getMessage();
                mHandler.post(() -> {
                    if (mListener != null) {
                        mListener.onFailed(message != null ? message : "launch failed");
                    }
                });
                return;
            }
            mHandler.post(() -> {
                if (mListener != null) {
                    mListener.onSuccess(null);
                }
            });
            return;
        }

        Account account = null;
        if (value != null) {
            String name = value.getString(AccountManager.KEY_ACCOUNT_NAME);
            String type = value.getString(AccountManager.KEY_ACCOUNT_TYPE);
            if (name != null && type != null) {
                account = new Account(name, type);
            }
        }
        final Account result = account;
        mHandler.post(() -> {
            if (mListener != null) {
                mListener.onSuccess(result);
            }
        });
    }

    @Override
    public void onError(int errorCode, String errorMessage) throws RemoteException {
        final String message = errorMessage != null ? errorMessage : ("error code " + errorCode);
        Slog.w(TAG, "addAccount failed: " + message);
        mHandler.post(() -> {
            if (mListener != null) {
                mListener.onFailed(message);
            }
        });
    }
}
