package top.niunaijun.blackboxa.work

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import android.util.Log

object WorkProfileSetup {
    private const val TAG = "WorkProfileSetup"
    const val PROFILE_NAME = "Swift Work Space"

    fun isProfileOwner(context: Context): Boolean {
        return try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            dpm?.isProfileOwnerApp(context.packageName) == true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Idempotent setup executed inside the Managed Profile as Profile Owner.
     * Enables the cross-profile bridge activity, registers cross-profile intent filters,
     * clears unknown-source install blocks, enables Play Store/GMS, and enables the profile.
     */
    fun finalizeProfileSetup(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        if (!dpm.isProfileOwnerApp(context.packageName)) {
            Log.w(TAG, "finalizeProfileSetup skipped: not profile owner in current user")
            return false
        }
        val admin = WorkProfileAdminReceiver.getComponentName(context)

        runCatching { dpm.setProfileName(admin, PROFILE_NAME) }
            .onFailure { Log.w(TAG, "setProfileName failed: ${it.message}") }

        enableBridgeComponent(context, true)

        // Allow cloning/installing APKs into Work Profile without enterprise restriction blocks.
        clearRestrictionSafe(dpm, admin, UserManager.DISALLOW_INSTALL_APPS)
        clearRestrictionSafe(dpm, admin, UserManager.DISALLOW_UNINSTALL_APPS)
        clearRestrictionSafe(dpm, admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            clearRestrictionSafe(dpm, admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
        }

        // Register cross-profile filters so Personal Profile (parent) reaches Work Profile (managed).
        // In Android DPM, FLAG_MANAGED_CAN_ACCESS_PARENT routes parent -> managed intents via ForwardIntentToManagedProfile.
        runCatching {
            dpm.clearCrossProfileIntentFilters(admin)
            val bareFilter = IntentFilter(WorkProfileContract.ACTION_WORK_COMMAND)
            dpm.addCrossProfileIntentFilter(
                admin,
                bareFilter,
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT
            )
            val defaultCatFilter = IntentFilter(WorkProfileContract.ACTION_WORK_COMMAND).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
            }
            dpm.addCrossProfileIntentFilter(
                admin,
                defaultCatFilter,
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT
            )
        }.onFailure { Log.e(TAG, "addCrossProfileIntentFilter failed: ${it.message}") }

        enableEssentialGoogleApps(context, dpm, admin)

        runCatching { dpm.setProfileEnabled(admin) }
            .onFailure { Log.w(TAG, "setProfileEnabled failed: ${it.message}") }

        Log.i(TAG, "Work Profile finalized successfully")
        return true
    }

    fun enableEssentialGoogleApps(
        context: Context,
        dpm: DevicePolicyManager? = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager,
        admin: ComponentName = WorkProfileAdminReceiver.getComponentName(context)
    ): List<String> {
        if (dpm == null || !dpm.isProfileOwnerApp(context.packageName)) return emptyList()
        val enabled = mutableListOf<String>()
        for (pkg in WorkProfileContract.ESSENTIAL_GOOGLE_PACKAGES) {
            try {
                dpm.enableSystemApp(admin, pkg)
                runCatching { dpm.setApplicationHidden(admin, pkg, false) }
                enabled.add(pkg)
            } catch (_: IllegalArgumentException) {
                // System app not present on this ROM; try installExistingPackage fallback below.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching {
                        if (dpm.installExistingPackage(admin, pkg)) {
                            dpm.setApplicationHidden(admin, pkg, false)
                            enabled.add(pkg)
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "enableSystemApp($pkg) failed: ${t.message}")
            }
        }
        return enabled
    }

    fun enableBridgeComponent(context: Context, enabled: Boolean) {
        runCatching {
            val component = ComponentName(context, WorkProfileBridgeActivity::class.java)
            val state = if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            context.packageManager.setComponentEnabledSetting(
                component,
                state,
                PackageManager.DONT_KILL_APP
            )
        }.onFailure { Log.w(TAG, "setComponentEnabledSetting failed: ${it.message}") }
    }

    private fun clearRestrictionSafe(
        dpm: DevicePolicyManager,
        admin: ComponentName,
        restriction: String
    ) {
        runCatching { dpm.clearUserRestriction(admin, restriction) }
            .onFailure { Log.w(TAG, "clearUserRestriction($restriction) failed: ${it.message}") }
    }
}
