package top.niunaijun.blackboxa.data

import android.accounts.Account
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import java.security.MessageDigest
import java.math.BigInteger
import android.content.pm.PackageManager
import android.util.Log
import androidx.lifecycle.MutableLiveData
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.GmsCore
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
        val list = arrayListOf<GoogleAccountUserBean>()

        BlackBoxCore.get().users.forEach {
            val userId = it.id
            val userName = AppManager.mRemarkSharedPreferences
                .getString("Remark$userId", "User $userId") ?: ""
            list.add(
                GoogleAccountUserBean(
                    userId,
                    userName,
                    BlackBoxCore.get().isInstallGms(userId),
                    googleAccountNames(userId),
                    hasLimited(userId)
                )
            )
        }

        mUsersLiveData.postValue(list)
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

    private fun hasLimited(userId: Int) = BlackBoxCore.getHostPkg() == "top.niunaijun.blackbox.test" &&
        Build.VERSION.SDK_INT >= 28 && BlackBoxCore.get().isInstalled(LIMITED, userId)

    // Test-only: launch the verified public entry directly, not the broken Settings self-link.
    private fun openLimited(userId: Int): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        val login = ComponentName(LIMITED, "org.microg.gms.auth.login.LoginActivity")
        val info = BlackBoxCore.getBPackageManager().getActivityInfo(login, 0, userId) ?: return false
        val app = info.applicationInfo ?: return false
        if (!info.enabled || !info.exported || info.permission != null || !app.enabled ||
            info.packageName != LIMITED || info.name != login.className) return false
        val apk = BlackBoxCore.getPackageManager().getPackageArchiveInfo(
            app.sourceDir ?: return false, PackageManager.GET_SIGNING_CERTIFICATES
        ) ?: return false
        if (apk.packageName != LIMITED || apk.longVersionCode != 252432038L) return false
        val signer = apk.signingInfo?.apkContentsSigners?.singleOrNull() ?: return false
        val digest = MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())
        if (BigInteger(1, digest).toString(16) != LIMITED_CERT) return false
        BlackBoxCore.get().startActivity(Intent().setComponent(login), userId)
        return true
    }

    fun openSandboxGoogle(userId: Int): GoogleAccountResultBean {
        val core = BlackBoxCore.get()
        val launched = try {
            when {
                core.users.none { it.id == userId } -> false
                core.isInstallGms(userId) -> core.launchApk(GmsCore.VENDING_PKG, userId)
                hasLimited(userId) -> openLimited(userId)
                else -> false
            }
        } catch (_: Exception) {
            false
        }
        return GoogleAccountResultBean(launched,
            if (launched) "" else getString(R.string.google_account_launch_failed), false)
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
            Log.e(TAG, "removeAccount($userId) failed")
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
        private const val LIMITED = "org.microg.gms"
        private const val LIMITED_CERT = "9bd06727e62796c0130eb6dab39b73157451582cbd138e86c468acc395d14165"
        private const val GOOGLE_ACCOUNT_TYPE = "com.google"
    }
}
