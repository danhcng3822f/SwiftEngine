package top.niunaijun.blackboxa.work

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.ResultReceiver
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.edit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import top.niunaijun.blackboxa.app.AppManager
import top.niunaijun.blackboxa.work.WorkProfileContract.toIpcParcelable
import java.io.File

data class WorkProfileStatus(
    val supported: Boolean,
    val isInsideWorkProfile: Boolean,
    val hasWorkProfile: Boolean,
    val isSwiftOwnerReady: Boolean,
    val profileName: String,
    val overlayPermissionGranted: Boolean,
    val overlayRunning: Boolean,
    val overlayAutoStart: Boolean
)

data class WorkAppEntry(
    val name: String,
    val packageName: String,
    val isFrozen: Boolean,
    val isSystem: Boolean,
    val icon: Drawable?
)

data class WorkCommandResult(
    val ok: Boolean,
    val msg: String,
    val dataJson: String? = null
)

object WorkProfileManager {
    private const val TAG = "WorkProfileManager"
    private const val PREF_WORK = "swift_work_profile_cache"
    private const val KEY_FROZEN_PKGS = "frozen_pkgs"

    fun isSupported(context: Context): Boolean {
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_MANAGED_USERS)
    }

    fun isInsideWorkProfile(context: Context): Boolean {
        return WorkProfileSetup.isProfileOwner(context)
    }

    fun findWorkUserHandle(context: Context): UserHandle? {
        if (isInsideWorkProfile(context)) {
            return Process.myUserHandle()
        }
        val um = context.getSystemService(Context.USER_SERVICE) as? UserManager ?: return null
        val myHandle = Process.myUserHandle()
        return um.userProfiles.firstOrNull { it != myHandle }
    }

    fun getStatus(context: Context): WorkProfileStatus {
        val supported = isSupported(context)
        val insideWork = isInsideWorkProfile(context)
        val workHandle = findWorkUserHandle(context)
        val hasWork = insideWork || workHandle != null
        val swiftReady = insideWork || (workHandle != null && isSwiftInstalledInProfile(context, workHandle))
        return WorkProfileStatus(
            supported = supported,
            isInsideWorkProfile = insideWork,
            hasWorkProfile = hasWork,
            isSwiftOwnerReady = swiftReady,
            profileName = WorkProfileSetup.PROFILE_NAME,
            overlayPermissionGranted = canDrawOverlays(context),
            overlayRunning = SwiftOverlayService.isRunning,
            overlayAutoStart = AppManager.mBlackBoxLoader.workOverlayAutoStart()
        )
    }

    fun canDrawOverlays(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    fun isSwiftInstalledInProfile(context: Context, userHandle: UserHandle): Boolean {
        return try {
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
                ?: return false
            launcherApps.getActivityList(context.packageName, userHandle).isNotEmpty()
        } catch (_: Throwable) {
            false
        }
    }

    fun startProvisioning(activity: Activity, requestCode: Int): Boolean {
        val intent = Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE).apply {
            putExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
                WorkProfileAdminReceiver.getComponentName(activity)
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_ENCRYPTION, true)
            }
        }
        return runCatching {
            @Suppress("DEPRECATION")
            activity.startActivityForResult(intent, requestCode)
            true
        }.onFailure {
            Log.e(TAG, "ACTION_PROVISION_MANAGED_PROFILE launch failed", it)
        }.getOrDefault(false)
    }

    /**
     * Lists active Work Profile apps via LauncherApps without launching any cross-profile UI.
     * Merges cached frozen packages so frozen apps stay visible and unfreezable.
     */
    fun getWorkAppsFast(context: Context): List<WorkAppEntry> {
        val pm = context.packageManager
        val inside = isInsideWorkProfile(context)
        val resultMap = LinkedHashMap<String, WorkAppEntry>()

        if (inside) {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            val admin = WorkProfileAdminReceiver.getComponentName(context)
            val visiblePkgs = pm.getInstalledApplications(0).mapTo(HashSet()) { it.packageName }
            @Suppress("DEPRECATION")
            val apps = pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)
            for (app in apps) {
                if (app.packageName == context.packageName) continue
                val isVisible = visiblePkgs.contains(app.packageName)
                val frozen = if (!isVisible) {
                    runCatching { dpm?.isApplicationHidden(admin, app.packageName) == true }.getOrDefault(false)
                } else {
                    false
                }
                if (!isVisible && !frozen) continue
                val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val hasLaunch = isVisible && pm.getLaunchIntentForPackage(app.packageName) != null
                if (!hasLaunch && isSystem && !frozen) continue
                val label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(app.packageName)
                val icon = runCatching { app.loadIcon(pm) }.getOrNull()
                resultMap[app.packageName] = WorkAppEntry(label, app.packageName, frozen, isSystem, icon)
            }
        } else {
            val workHandle = findWorkUserHandle(context) ?: return emptyList()
            val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
                ?: return emptyList()
            val activities = runCatching { launcherApps.getActivityList(null, workHandle) }.getOrDefault(emptyList())
            val activePkgs = HashSet<String>()
            for (act in activities) {
                val pkg = act.applicationInfo.packageName
                if (pkg == context.packageName) continue
                activePkgs.add(pkg)
                if (!resultMap.containsKey(pkg)) {
                    val label = act.label?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                    val icon = runCatching { act.getBadgedIcon(0) }.getOrNull()
                        ?: runCatching { act.getIcon(0) }.getOrNull()
                    val isSystem = (act.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    resultMap[pkg] = WorkAppEntry(label, pkg, false, isSystem, icon)
                }
            }
            // Merge any frozen packages remembered locally that are not currently in LauncherApps.
            val frozenCache = getCachedFrozenPackages(context)
            val staleFrozen = mutableSetOf<String>()
            for (pkg in frozenCache) {
                if (activePkgs.contains(pkg)) {
                    staleFrozen.add(pkg)
                    continue
                }
                if (!resultMap.containsKey(pkg)) {
                    val hostInfo = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull()
                    val label = hostInfo?.let { runCatching { pm.getApplicationLabel(it).toString() }.getOrNull() } ?: pkg
                    val icon = hostInfo?.let { runCatching { it.loadIcon(pm) }.getOrNull() }
                    val isSystem = hostInfo != null && (hostInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    resultMap[pkg] = WorkAppEntry(label, pkg, true, isSystem, icon)
                }
            }
            if (staleFrozen.isNotEmpty()) {
                removeCachedFrozenPackages(context, staleFrozen)
            }
        }

        return resultMap.values.sortedWith(
            compareBy<WorkAppEntry> { it.isFrozen }
                .thenBy { it.name.lowercase() }
        )
    }

    suspend fun syncFrozenAppsFromOwner(activity: Activity): WorkCommandResult {
        val res = sendWorkCommand(activity, WorkProfileContract.CMD_LIST_WORK_APPS, timeoutMs = 20_000L)
        if (res.ok && !res.dataJson.isNullOrBlank()) {
            val frozenSet = mutableSetOf<String>()
            runCatching {
                val arr = JSONArray(res.dataJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    if (obj.optBoolean("isFrozen", false)) {
                        val pkg = obj.optString("packageName")
                        if (pkg.isNotBlank()) frozenSet.add(pkg)
                    }
                }
            }
            saveCachedFrozenPackages(activity, frozenSet)
        }
        return res
    }

    suspend fun launchWorkApp(activity: Activity, packageName: String): WorkCommandResult {
        val status = getStatus(activity)
        if (!status.hasWorkProfile) {
            return WorkCommandResult(false, "Work Profile is not created yet")
        }

        // Auto-start ImGui floating overlay if enabled & overlay permission granted.
        if (status.overlayAutoStart && status.overlayPermissionGranted && AppManager.mBlackBoxLoader.imguiMenuEnable()) {
            SwiftOverlayService.start(activity, packageName)
        }

        if (status.isInsideWorkProfile) {
            val dpm = activity.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            val admin = WorkProfileAdminReceiver.getComponentName(activity)
            if (runCatching { dpm?.isApplicationHidden(admin, packageName) == true }.getOrDefault(false)) {
                runCatching { dpm?.setApplicationHidden(admin, packageName, false) }
            }
            val launch = activity.packageManager.getLaunchIntentForPackage(packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } ?: return WorkCommandResult(false, "No launcher activity found for $packageName")
            return runCatching {
                activity.startActivity(launch)
                WorkCommandResult(true, "Launched $packageName")
            }.getOrElse {
                WorkCommandResult(false, "Launch failed: ${it.message}")
            }
        }

        val workHandle = findWorkUserHandle(activity)
            ?: return WorkCommandResult(false, "Work Profile user not found")
        val launcherApps = activity.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            ?: return WorkCommandResult(false, "LauncherApps unavailable")

        var actList = runCatching { launcherApps.getActivityList(packageName, workHandle) }.getOrDefault(emptyList())
        if (actList.isEmpty()) {
            // App might be frozen; try unfreezing first.
            val unfreeze = setWorkAppFrozen(activity, packageName, false)
            if (unfreeze.ok) {
                actList = runCatching { launcherApps.getActivityList(packageName, workHandle) }.getOrDefault(emptyList())
            }
        }
        val target = actList.firstOrNull()
            ?: return WorkCommandResult(false, "App $packageName is not launchable in Work Profile")

        return runCatching {
            launcherApps.startMainActivity(target.componentName, workHandle, null, null)
            WorkCommandResult(true, "Launched $packageName in Work Profile")
        }.getOrElse {
            WorkCommandResult(false, "Failed to launch in Work Profile: ${it.message}")
        }
    }

    suspend fun clonePackageToWork(activity: Activity, packageName: String): WorkCommandResult {
        val apkPaths = ArrayList<String>()
        withContext(Dispatchers.IO) {
            runCatching {
                val ai = activity.packageManager.getApplicationInfo(packageName, 0)
                val base = ai.publicSourceDir ?: ai.sourceDir
                if (!base.isNullOrBlank()) {
                    apkPaths.add(base)
                }
                val splits = ai.splitPublicSourceDirs ?: ai.splitSourceDirs
                splits?.forEach { path ->
                    if (!path.isNullOrBlank()) {
                        apkPaths.add(path)
                    }
                }
            }
        }

        val res = sendWorkCommand(
            activity = activity,
            command = WorkProfileContract.CMD_CLONE_APP,
            packageName = packageName,
            apkPaths = apkPaths,
            timeoutMs = 300_000L
        )
        if (res.ok) {
            removeCachedFrozenPackages(activity, setOf(packageName))
        }
        return res
    }

    suspend fun installApkFileToWork(activity: Activity, localApkPath: String): WorkCommandResult {
        val file = File(localApkPath)
        if (!file.isFile || file.length() <= 0L) {
            return WorkCommandResult(false, "APK file not found: $localApkPath")
        }
        val contentUri = runCatching {
            FileProvider.getUriForFile(activity, WorkProfileContract.FILE_PROVIDER_AUTHORITY, file)
        }.getOrNull()

        return sendWorkCommand(
            activity = activity,
            command = WorkProfileContract.CMD_INSTALL_APK,
            apkPaths = arrayListOf(file.absolutePath),
            clipUris = if (contentUri != null) listOf(contentUri) else emptyList(),
            timeoutMs = 300_000L
        )
    }

    suspend fun uninstallWorkApp(activity: Activity, packageName: String): WorkCommandResult {
        val res = sendWorkCommand(
            activity = activity,
            command = WorkProfileContract.CMD_UNINSTALL_APP,
            packageName = packageName,
            timeoutMs = 120_000L
        )
        if (res.ok) {
            removeCachedFrozenPackages(activity, setOf(packageName))
        }
        return res
    }

    suspend fun setWorkAppFrozen(activity: Activity, packageName: String, freeze: Boolean): WorkCommandResult {
        val res = sendWorkCommand(
            activity = activity,
            command = WorkProfileContract.CMD_SET_HIDDEN,
            packageName = packageName,
            extras = Bundle().apply { putBoolean(WorkProfileContract.EXTRA_FREEZE, freeze) },
            timeoutMs = 20_000L
        )
        if (res.ok) {
            if (freeze) {
                addCachedFrozenPackage(activity, packageName)
            } else {
                removeCachedFrozenPackages(activity, setOf(packageName))
            }
        }
        return res
    }

    suspend fun openWorkPlayStore(activity: Activity, packageName: String = ""): WorkCommandResult {
        if (packageName.isBlank() && !isInsideWorkProfile(activity)) {
            val workHandle = findWorkUserHandle(activity)
            val launcherApps = activity.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
            if (workHandle != null && launcherApps != null) {
                val playAct = runCatching {
                    launcherApps.getActivityList("com.android.vending", workHandle).firstOrNull()
                }.getOrNull()
                if (playAct != null) {
                    val launched = runCatching {
                        launcherApps.startMainActivity(playAct.componentName, workHandle, null, null)
                        true
                    }.getOrDefault(false)
                    if (launched) {
                        return WorkCommandResult(true, "Opened Play Store in Work Profile")
                    }
                }
            }
        }
        return sendWorkCommand(
            activity = activity,
            command = WorkProfileContract.CMD_OPEN_PLAY_STORE,
            packageName = packageName,
            timeoutMs = 20_000L
        )
    }

    suspend fun addWorkGoogleAccount(activity: Activity): WorkCommandResult {
        return sendWorkCommand(
            activity = activity,
            command = WorkProfileContract.CMD_ADD_GOOGLE_ACCOUNT,
            timeoutMs = 20_000L
        )
    }

    suspend fun openWorkPlayGames(activity: Activity): WorkCommandResult {
        return sendWorkCommand(
            activity = activity,
            command = WorkProfileContract.CMD_OPEN_PLAY_GAMES,
            timeoutMs = 20_000L
        )
    }

    suspend fun enableWorkGms(activity: Activity): WorkCommandResult {
        return sendWorkCommand(
            activity = activity,
            command = WorkProfileContract.CMD_ENABLE_GMS,
            timeoutMs = 25_000L
        )
    }

    suspend fun pingWorkOwner(activity: Activity): WorkCommandResult {
        return sendWorkCommand(
            activity = activity,
            command = WorkProfileContract.CMD_PING,
            timeoutMs = 15_000L
        )
    }

    suspend fun wipeWorkProfile(activity: Activity): WorkCommandResult {
        saveCachedFrozenPackages(activity, emptySet())
        SwiftOverlayService.stop(activity)
        return sendWorkCommand(
            activity = activity,
            command = WorkProfileContract.CMD_WIPE_PROFILE,
            timeoutMs = 15_000L
        )
    }

    private suspend fun sendWorkCommand(
        activity: Activity,
        command: String,
        packageName: String = "",
        apkPaths: ArrayList<String> = arrayListOf(),
        clipUris: List<Uri> = emptyList(),
        extras: Bundle? = null,
        timeoutMs: Long = 30_000L
    ): WorkCommandResult {
        val deferred = CompletableDeferred<WorkCommandResult>()
        val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (!deferred.isCompleted) {
                    val ok = resultData?.getBoolean(WorkProfileContract.KEY_OK)
                        ?: (resultCode == WorkProfileContract.RESULT_OK)
                    val msg = resultData?.getString(WorkProfileContract.KEY_MSG).orEmpty()
                    val dataJson = resultData?.getString(WorkProfileContract.KEY_DATA_JSON)
                    deferred.complete(WorkCommandResult(ok, msg, dataJson))
                }
            }
        }

        val intent = if (isInsideWorkProfile(activity)) {
            Intent(activity, WorkProfileBridgeActivity::class.java)
        } else {
            // Resolve Android's ForwardIntentToManagedProfile directly (Shelter pattern)
            // so Personal Profile reaches WorkProfileBridgeActivity with zero chooser dialog.
            val crossIntent = Intent(WorkProfileContract.ACTION_WORK_COMMAND)
            val pm = activity.packageManager
            val directMatches = pm.queryIntentActivities(crossIntent, 0)
            val forwarder = directMatches.firstOrNull {
                it.activityInfo.packageName != activity.packageName
            } ?: run {
                crossIntent.addCategory(Intent.CATEGORY_DEFAULT)
                pm.queryIntentActivities(crossIntent, 0).firstOrNull {
                    it.activityInfo.packageName != activity.packageName
                }
            }
            if (forwarder != null) {
                crossIntent.component = ComponentName(
                    forwarder.activityInfo.packageName,
                    forwarder.activityInfo.name
                )
            }
            crossIntent
        }

        intent.apply {
            putExtra(WorkProfileContract.EXTRA_COMMAND, command)
            if (packageName.isNotBlank()) {
                putExtra(WorkProfileContract.EXTRA_PACKAGE_NAME, packageName)
            }
            if (apkPaths.isNotEmpty()) {
                putStringArrayListExtra(WorkProfileContract.EXTRA_APK_PATHS, apkPaths)
            }
            if (extras != null) {
                putExtras(extras)
            }
            putExtra(WorkProfileContract.EXTRA_RESULT_RECEIVER, receiver.toIpcParcelable())
            if (clipUris.isNotEmpty()) {
                val clip = ClipData.newRawUri("apk", clipUris.first())
                for (i in 1 until clipUris.size) {
                    clip.addItem(ClipData.Item(clipUris[i]))
                }
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        val started = withContext(Dispatchers.Main.immediate) {
            runCatching {
                activity.startActivity(intent)
                true
            }.onFailure {
                Log.e(TAG, "Failed to dispatch Work command '$command': ${it.message}", it)
            }.getOrDefault(false)
        }

        if (!started) {
            return WorkCommandResult(
                false,
                "Work Profile bridge is not ready yet. Open Swift inside Work Profile once or recreate Work Profile."
            )
        }

        return withTimeoutOrNull(timeoutMs) { deferred.await() }
            ?: WorkCommandResult(false, "Work Profile command timed out ($command)")
    }

    private fun getCachedFrozenPackages(context: Context): Set<String> {
        return context.getSharedPreferences(PREF_WORK, Context.MODE_PRIVATE)
            .getStringSet(KEY_FROZEN_PKGS, emptySet())
            ?.toSet()
            ?: emptySet()
    }

    private fun saveCachedFrozenPackages(context: Context, pkgs: Set<String>) {
        context.getSharedPreferences(PREF_WORK, Context.MODE_PRIVATE).edit {
            putStringSet(KEY_FROZEN_PKGS, pkgs)
        }
    }

    private fun addCachedFrozenPackage(context: Context, pkg: String) {
        val next = getCachedFrozenPackages(context).toMutableSet()
        next.add(pkg)
        saveCachedFrozenPackages(context, next)
    }

    private fun removeCachedFrozenPackages(context: Context, pkgs: Set<String>) {
        val next = getCachedFrozenPackages(context).toMutableSet()
        if (next.removeAll(pkgs)) {
            saveCachedFrozenPackages(context, next)
        }
    }
}
