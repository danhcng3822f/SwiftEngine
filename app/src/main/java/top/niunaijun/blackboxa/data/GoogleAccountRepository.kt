package top.niunaijun.blackboxa.data

import android.accounts.Account
import android.accounts.AccountManager
import android.content.pm.PackageManager
import android.util.Log
import androidx.lifecycle.MutableLiveData
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.GmsCore
import top.niunaijun.blackbox.fake.frameworks.BAccountAddCallback
import top.niunaijun.blackbox.fake.frameworks.BAccountManager
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.app.App
import top.niunaijun.blackboxa.app.AppManager
import top.niunaijun.blackboxa.bean.GoogleAccountResultBean
import top.niunaijun.blackboxa.bean.GoogleAccountUserBean
import top.niunaijun.blackboxa.util.getString


/**
 * Reads and edits the Google accounts held by the virtual AccountManager, per sandbox user.
 *
 * Accounts belong to the Android *user*, not to a package, so this is per-user (the same scope as
 * GmsManagerActivity) rather than per-cloned-app.
 *
 * All BAccountManager calls used here take an explicit userId: the convenience overloads without
 * one resolve BActivityThread.getUserId(), which is 0 in the host process and would make every
 * user look like user 0.
 */
class GoogleAccountRepository {

    fun getUsers(mUsersLiveData: MutableLiveData<List<GoogleAccountUserBean>>) {
        // Mirror the real device's Google accounts into every sandbox first, so an account the
        // user added on the phone shows up inside the clones. Runs in the host process, where the
        // AccountManager hooks are inactive, so this reads the genuine system accounts.
        importHostAccounts()

        val list = arrayListOf<GoogleAccountUserBean>()

        BlackBoxCore.get().users.forEach {
            val userId = it.id
            val userName = AppManager.mRemarkSharedPreferences
                .getString("Remark$userId", "User $userId") ?: ""
            // The account store is read regardless of GMS: accounts are seeded into every user
            // from the shared store, and a user without GMS can still hold them. GMS is only
            // required to *add* an account (it supplies the authenticator), never to list one.
            list.add(
                GoogleAccountUserBean(
                    userId,
                    userName,
                    BlackBoxCore.get().isInstallGms(userId),
                    googleAccountNames(userId)
                )
            )
        }

        mUsersLiveData.postValue(list)
    }

    /**
     * Copies the host device's Google accounts into every sandbox user that does not already have
     * them.
     *
     * Only the account identity (name + type) is copied. Passwords and OAuth tokens live in the
     * real GMS's private, uid-scoped storage and cannot be read, so an imported account becomes
     * *visible* inside the clone but still relies on an authenticator to mint tokens on demand.
     * The import is skipped silently if the host has not granted GET_ACCOUNTS.
     */
    private fun importHostAccounts() {
        val hostAccounts: Array<Account> = try {
            AccountManager.get(App.getContext()).getAccountsByType(GOOGLE_ACCOUNT_TYPE)
        } catch (e: Throwable) {
            Log.w(TAG, "cannot read host Google accounts: ${e.message}")
            return
        }
        Log.d(TAG, "host Google accounts visible to BlackBox: ${hostAccounts.size}"
                + if (hostAccounts.isNotEmpty()) " (" + hostAccounts.joinToString { it.name } + ")" else "")
        if (hostAccounts.isEmpty()) {
            return
        }

        BlackBoxCore.get().users.forEach { user ->
            val userId = user.id
            val existing = try {
                BAccountManager.get().getAccountsAsUser(GOOGLE_ACCOUNT_TYPE, userId)
                    ?.mapNotNull { it?.name }?.toHashSet() ?: hashSetOf()
            } catch (e: Throwable) {
                hashSetOf<String>()
            }
            hostAccounts.forEach { account ->
                if (!existing.contains(account.name)) {
                    try {
                        val added = BAccountManager.get()
                            .addAccountExplicitly(account, null, null, userId)
                        Log.d(TAG, "import ${account.name} -> user $userId: $added")
                    } catch (e: Throwable) {
                        Log.w(TAG, "import ${account.name} -> user $userId failed: ${e.message}")
                    }
                }
            }
        }
    }

    private fun googleAccountNames(userId: Int): List<String> {
        val accounts: Array<Account>? = try {
            BAccountManager.get().getAccountsAsUser(GOOGLE_ACCOUNT_TYPE, userId)
        } catch (e: Throwable) {
            Log.e(TAG, "getAccountsAsUser($userId) failed: ${e.message}")
            null
        }
        return accounts?.mapNotNull { it?.name } ?: emptyList()
    }

    /**
     * Starts the add-account flow. The authenticator may answer either with the account directly,
     * or with the Intent for its own sign-in UI — which BAccountAddCallback launches inside the
     * sandbox. Either way the caller just needs to refresh once the result arrives.
     */
    fun addAccount(userId: Int, mResultLiveData: MutableLiveData<GoogleAccountResultBean>) {
        try {
            BAccountManager.get().addAccountWithCallback(
                userId,
                GOOGLE_ACCOUNT_TYPE,
                object : BAccountAddCallback.Listener {
                    override fun onSuccess(account: Account?) {
                        val msg = if (account != null) {
                            getString(R.string.google_account_added, account.name)
                        } else {
                            getString(R.string.google_account_sign_in_started)
                        }
                        mResultLiveData.postValue(GoogleAccountResultBean(true, msg))
                    }

                    override fun onFailed(message: String?) {
                        mResultLiveData.postValue(
                            GoogleAccountResultBean(
                                false,
                                getString(R.string.google_account_add_fail, message ?: "")
                            )
                        )
                    }
                })
        } catch (e: Throwable) {
            Log.e(TAG, "addAccount($userId) failed: ${e.message}")
            mResultLiveData.postValue(
                GoogleAccountResultBean(
                    false,
                    getString(R.string.google_account_add_fail, e.message ?: "")
                )
            )
        }
    }

    fun removeAccount(
        userId: Int,
        accountName: String,
        mResultLiveData: MutableLiveData<GoogleAccountResultBean>
    ) {
        val success = try {
            BAccountManager.get()
                .removeAccountExplicitly(Account(accountName, GOOGLE_ACCOUNT_TYPE), userId)
        } catch (e: Throwable) {
            Log.e(TAG, "removeAccount($userId, $accountName) failed: ${e.message}")
            false
        }

        val msg = if (success) {
            getString(R.string.google_account_removed, accountName)
        } else {
            getString(R.string.google_account_remove_fail)
        }
        mResultLiveData.postValue(GoogleAccountResultBean(success, msg))
    }

    /**
     * Opens Google Play Games inside the given sandbox user so the user can sign in or set up a
     * Play Games profile. Installs the app from the host first if it is missing in this user.
     */
    fun openPlayGames(userId: Int, mResultLiveData: MutableLiveData<GoogleAccountResultBean>) {
        try {
            val core = BlackBoxCore.get()
            if (!core.isInstalled(GmsCore.PLAY_GAMES_PKG, userId)) {
                val hostInstalled = try {
                    App.getContext().packageManager.getApplicationInfo(GmsCore.PLAY_GAMES_PKG, 0)
                    true
                } catch (_: PackageManager.NameNotFoundException) {
                    false
                }
                if (!hostInstalled) {
                    mResultLiveData.postValue(
                        GoogleAccountResultBean(
                            false,
                            getString(R.string.google_account_play_games_not_installed)
                        )
                    )
                    return
                }
                val installResult = core.installPackageAsUser(GmsCore.PLAY_GAMES_PKG, userId)
                if (!installResult.success) {
                    mResultLiveData.postValue(
                        GoogleAccountResultBean(
                            false,
                            getString(
                                R.string.google_account_play_games_fail,
                                installResult.msg ?: ""
                            )
                        )
                    )
                    return
                }
            }

            if (core.launchApk(GmsCore.PLAY_GAMES_PKG, userId)) {
                mResultLiveData.postValue(
                    GoogleAccountResultBean(
                        true,
                        getString(R.string.google_account_play_games_started),
                        showDialog = false
                    )
                )
            } else {
                mResultLiveData.postValue(
                    GoogleAccountResultBean(
                        false,
                        getString(R.string.google_account_play_games_fail, "no launch activity")
                    )
                )
            }
        } catch (e: Throwable) {
            Log.e(TAG, "openPlayGames($userId) failed: ${e.message}")
            mResultLiveData.postValue(
                GoogleAccountResultBean(
                    false,
                    getString(R.string.google_account_play_games_fail, e.message ?: "")
                )
            )
        }
    }

    companion object {
        private val TAG = GoogleAccountRepository::class.java.simpleName
        private const val GOOGLE_ACCOUNT_TYPE = "com.google"
    }
}
