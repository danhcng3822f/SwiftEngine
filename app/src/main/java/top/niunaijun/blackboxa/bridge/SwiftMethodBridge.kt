package top.niunaijun.blackboxa.bridge

import android.Manifest
import android.accounts.AccountManager
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.SwiftNative
import top.niunaijun.blackbox.entity.location.BLocation
import top.niunaijun.blackbox.fake.frameworks.BLocationManager
import top.niunaijun.blackboxa.app.App
import top.niunaijun.blackboxa.app.AppManager
import top.niunaijun.blackboxa.util.InjectionUtil
import top.niunaijun.blackboxa.view.fake.FollowMyLocationOverlay
import top.niunaijun.blackboxa.view.main.ShortcutActivity
import top.niunaijun.blackboxa.work.SwiftOverlayService
import top.niunaijun.blackboxa.work.WorkProfileManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

class SwiftMethodBridge(
    private val activity: Activity,
    messenger: BinaryMessenger
) : MethodChannel.MethodCallHandler {

    companion object {
        const val CHANNEL = "com.swift.engine/bridge"
        const val REQ_PICK_APK = 2001
        const val REQ_STORAGE_SETTINGS = 2002
        const val REQ_LEGACY_STORAGE = 2003
        const val REQ_MAP_PICKER = 2004
        const val REQ_WORK_PROVISION = 2005
        const val REQ_OVERLAY_PERMISSION = 2006
        const val REQ_GOOGLE_ACCOUNT = 2007
    }

    private val channel = MethodChannel(messenger, CHANNEL)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val iconCache = ConcurrentHashMap<String, ByteArray>()

    private var pendingGoogle: MethodChannel.Result? = null
    private var pendingApkPickResult: MethodChannel.Result? = null
    private var pendingStorageResult: MethodChannel.Result? = null
    private var pendingMapResult: MethodChannel.Result? = null
    private var pendingWorkProvisionResult: MethodChannel.Result? = null
    private var pendingOverlayPermResult: MethodChannel.Result? = null
    private var pendingMapUserId: Int = 0
    private var pendingMapPkg: String = ""

    init {
        channel.setMethodCallHandler(this)
    }

    fun dispose() {
        pendingGoogle = null
        channel.setMethodCallHandler(null)
        scope.cancel()
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "getUsers" -> handleGetUsers(result)
            "createUser" -> handleCreateUser(call, result)
            "deleteUser" -> handleDeleteUser(call, result)
            "setUserRemark" -> handleSetUserRemark(call, result)
            "getVmApps" -> handleGetVmApps(call, result)
            "getHostApps" -> handleGetHostApps(call, result)
            "launchApk" -> handleLaunchApk(call, result)
            "launchApkDetailed" -> handleLaunchApkDetailed(call, result)
            "installApk" -> handleInstallApk(call, result)
            "uninstallApk" -> handleUninstallApk(call, result)
            "clearApkData" -> handleClearApkData(call, result)
            "stopApk" -> handleStopApk(call, result)
            "createShortcut" -> handleCreateShortcut(call, result)
            "pickApkFile" -> handlePickApkFile(result)
            "getGmsUsers" -> handleGetGmsUsers(result)
            "installGms" -> handleInstallGms(call, result)
            "uninstallGms" -> handleUninstallGms(call, result)
            "getGoogleAccounts" -> handleGetGoogleAccounts(result)
            "signInDeviceGoogle" -> signInDeviceGoogle(result)
            "openSandboxGoogle" -> openSandboxGoogle(call, result)
            "openPlayGames" -> handleOpenPlayGames(call, result)
            "removeGoogleAccount" -> handleRemoveGoogleAccount(call, result)
            "getFakeLocationApps" -> handleGetFakeLocationApps(call, result)
            "openMapPicker" -> handleOpenMapPicker(call, result)
            "setFakeLocation" -> handleSetFakeLocation(call, result)
            "disableFakeLocation" -> handleDisableFakeLocation(call, result)
            "getSettings" -> handleGetSettings(result)
            "setSetting" -> handleSetSetting(call, result)
            "getSwiftEngineStatus" -> handleGetSwiftEngineStatus(result)
            "evaluateSwiftSecurity" -> handleEvaluateSwiftSecurity(result)
            "checkStoragePermission" -> result.success(hasStoragePermission())
            "requestStoragePermission" -> handleRequestStoragePermission(result)
            "getDiagnosticsLog" -> handleGetDiagnosticsLog(result)
            "clearDiagnosticsLog" -> handleClearDiagnosticsLog(result)
            // Android Work Profile (Managed Profile) & Floating ImGui Overlay
            "getWorkProfileStatus" -> handleGetWorkProfileStatus(result)
            "provisionWorkProfile" -> handleProvisionWorkProfile(result)
            "getWorkProfileApps" -> handleGetWorkProfileApps(result)
            "getWorkHostApps" -> handleGetWorkHostApps(result)
            "syncWorkProfileApps" -> handleSyncWorkProfileApps(result)
            "cloneAppToWorkProfile" -> handleCloneAppToWorkProfile(call, result)
            "installApkToWorkProfile" -> handleInstallApkToWorkProfile(call, result)
            "launchWorkProfileApp" -> handleLaunchWorkProfileApp(call, result)
            "uninstallWorkProfileApp" -> handleUninstallWorkProfileApp(call, result)
            "setWorkProfileAppFrozen" -> handleSetWorkProfileAppFrozen(call, result)
            "openWorkPlayStore" -> handleOpenWorkPlayStore(call, result)
            "addWorkGoogleAccount" -> handleAddWorkGoogleAccount(result)
            "openWorkPlayGames" -> handleOpenWorkPlayGames(result)
            "enableWorkGms" -> handleEnableWorkGms(result)
            "repairWorkProfile" -> handleRepairWorkProfile(result)
            "deleteWorkProfile" -> handleDeleteWorkProfile(result)
            "requestOverlayPermission" -> handleRequestOverlayPermission(result)
            "setFloatingOverlayActive" -> handleSetFloatingOverlayActive(call, result)
            else -> result.notImplemented()
        }
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        when (requestCode) {
            REQ_PICK_APK -> {
                val res = pendingApkPickResult
                pendingApkPickResult = null
                if (res != null) {
                    val uri = if (resultCode == Activity.RESULT_OK) data?.data else null
                    if (uri == null) {
                        res.success(null)
                    } else {
                        scope.launch {
                            val localPath = withContext(Dispatchers.IO) {
                                copyUriToCacheApk(uri) ?: uri.toString()
                            }
                            res.success(localPath)
                        }
                    }
                }
                return true
            }
            REQ_STORAGE_SETTINGS -> {
                val res = pendingStorageResult
                pendingStorageResult = null
                res?.success(hasStoragePermission())
                return true
            }
            REQ_MAP_PICKER -> {
                val res = pendingMapResult
                pendingMapResult = null
                if (res == null) return true
                if (resultCode == Activity.RESULT_OK && data != null) {
                    val lat = data.getDoubleExtra("latitude", 0.0)
                    val lng = data.getDoubleExtra("longitude", 0.0)
                    val pkg = data.getStringExtra("pkg") ?: pendingMapPkg
                    val userId = pendingMapUserId
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            val repo = InjectionUtil.getFakeLocationRepository()
                            repo.setPattern(userId, pkg, BLocationManager.OWN_MODE)
                            repo.setLocation(userId, pkg, BLocation(lat, lng))
                        }
                        res.success(
                            mapOf(
                                "saved" to true,
                                "latitude" to lat,
                                "longitude" to lng,
                                "packageName" to pkg
                            )
                        )
                    }
                } else {
                    res.success(null)
                }
                return true
            }
            REQ_WORK_PROVISION -> {
                val res = pendingWorkProvisionResult
                pendingWorkProvisionResult = null
                if (res != null) {
                    val status = WorkProfileManager.getStatus(activity)
                    val ok = resultCode == Activity.RESULT_OK || status.hasWorkProfile
                    val msg = if (ok) {
                        "Android Work Profile ready"
                    } else {
                        "Work Profile setup cancelled or unavailable on this device"
                    }
                    res.success(
                        mapOf(
                            "success" to ok,
                            "msg" to msg,
                            "showDialog" to !ok
                        )
                    )
                }
                return true
            }
            REQ_OVERLAY_PERMISSION -> {
                val res = pendingOverlayPermResult
                pendingOverlayPermResult = null
                res?.success(WorkProfileManager.canDrawOverlays(activity))
                return true
            }
            REQ_GOOGLE_ACCOUNT -> {
                val res = pendingGoogle
                pendingGoogle = null
                if (res != null) {
                    if (resultCode == Activity.RESULT_CANCELED) {
                        res.success(mapOf("success" to false, "msg" to "Sign-in cancelled."))
                    } else if (resultCode == Activity.RESULT_OK) {
                        val type = data?.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE)
                        val name = data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
                        if (type == "com.google" && !name.isNullOrBlank()) {
                            res.success(mapOf("success" to true, "msg" to "Google account selected on this device."))
                        } else {
                            res.success(mapOf("success" to false, "msg" to "Android did not confirm a Google account."))
                        }
                    } else {
                        res.success(mapOf("success" to false, "msg" to "Google sign-in failed. Try again."))
                    }
                }
                return true
            }
        }
        return false
    }

    fun onRequestPermissionsResult(requestCode: Int, grantResults: IntArray): Boolean {
        if (requestCode == REQ_LEGACY_STORAGE) {
            val res = pendingStorageResult
            pendingStorageResult = null
            val granted = grantResults.isNotEmpty() &&
                grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            res?.success(granted)
            return true
        }
        return false
    }

    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private fun handleRequestStoragePermission(result: MethodChannel.Result) {
        if (hasStoragePermission()) {
            result.success(true)
            return
        }
        pendingStorageResult?.success(false)
        pendingStorageResult = result
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${activity.packageName}")
                }
                activity.startActivityForResult(intent, REQ_STORAGE_SETTINGS)
            } catch (_: Throwable) {
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    activity.startActivityForResult(intent, REQ_STORAGE_SETTINGS)
                } catch (e2: Throwable) {
                    pendingStorageResult = null
                    result.error("STORAGE_ERR", e2.message, null)
                }
            }
        } else {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ),
                REQ_LEGACY_STORAGE
            )
        }
    }

    private fun handleGetUsers(result: MethodChannel.Result) {
        scope.launch {
            val users = withContext(Dispatchers.IO) {
                val raw = try {
                    BlackBoxCore.get().users
                } catch (_: Throwable) {
                    emptyList()
                }
                val list = raw.map { u ->
                    val remark = AppManager.mRemarkSharedPreferences
                        .getString("Remark${u.id}", null)
                    val displayName = if (remark.isNullOrBlank()) {
                        if (u.name.isNullOrBlank()) "User ${u.id}" else u.name
                    } else {
                        remark
                    }
                    mapOf("id" to u.id, "name" to displayName)
                }
                if (list.isEmpty()) {
                    val remark = AppManager.mRemarkSharedPreferences
                        .getString("Remark0", "User 0") ?: "User 0"
                    listOf(mapOf("id" to 0, "name" to remark))
                } else {
                    list
                }
            }
            result.success(users)
        }
    }

    private fun handleCreateUser(call: MethodCall, result: MethodChannel.Result) {
        val nextIdArg = call.argument<Int>("userId")
        scope.launch {
            val created = withContext(Dispatchers.IO) {
                val existing = BlackBoxCore.get().users
                val targetId = nextIdArg ?: ((existing.maxOfOrNull { it.id } ?: 0) + 1)
                val info = BlackBoxCore.get().createUser(targetId)
                if (info != null) {
                    val defaultName = "User ${info.id}"
                    AppManager.mRemarkSharedPreferences.edit {
                        putString("Remark${info.id}", defaultName)
                    }
                    mapOf("id" to info.id, "name" to defaultName)
                } else {
                    null
                }
            }
            result.success(created)
        }
    }

    private fun handleDeleteUser(call: MethodCall, result: MethodChannel.Result) {
        val userId = call.argument<Int>("userId") ?: -1
        if (userId <= 0) {
            result.success(false)
            return
        }
        scope.launch {
            withContext(Dispatchers.IO) {
                BlackBoxCore.get().deleteUser(userId)
                AppManager.mRemarkSharedPreferences.edit {
                    remove("Remark$userId")
                }
            }
            result.success(true)
        }
    }

    private fun handleSetUserRemark(call: MethodCall, result: MethodChannel.Result) {
        val userId = call.argument<Int>("userId") ?: 0
        val remark = call.argument<String>("remark")?.trim().orEmpty()
        AppManager.mRemarkSharedPreferences.edit {
            putString("Remark$userId", remark.ifEmpty { "User $userId" })
        }
        result.success(true)
    }

    private fun handleGetVmApps(call: MethodCall, result: MethodChannel.Result) {
        val userId = call.argument<Int>("userId") ?: 0
        scope.launch {
            val apps = awaitLiveData(30_000L) { ld: MutableLiveData<List<top.niunaijun.blackboxa.bean.AppInfo>> ->
                InjectionUtil.getAppsRepository().getVmInstallList(userId, ld)
            }.orEmpty()
            val mapped = withContext(Dispatchers.IO) {
                apps.map { app ->
                    mapOf(
                        "name" to app.name,
                        "packageName" to app.packageName,
                        "sourceDir" to app.sourceDir,
                        "isXpModule" to app.isXpModule,
                        "iconBytes" to drawableToPngBytes(app.packageName, app.icon)
                    )
                }
            }
            result.success(mapped)
        }
    }

    private fun handleGetHostApps(call: MethodCall, result: MethodChannel.Result) {
        val userId = call.argument<Int>("userId") ?: 0
        val forceRefresh = call.argument<Boolean>("forceRefresh") ?: false
        scope.launch {
            val loadingLD = MutableLiveData<Boolean>()
            val apps = awaitLiveData(45_000L) { ld: MutableLiveData<List<top.niunaijun.blackboxa.bean.InstalledAppBean>> ->
                val repo = InjectionUtil.getAppsRepository()
                if (forceRefresh || !repo.hasCachedInstalledList()) {
                    repo.previewInstallList()
                }
                repo.getInstalledAppList(userId, loadingLD, ld)
            }.orEmpty()
            val mapped = withContext(Dispatchers.IO) {
                apps.map { app ->
                    mapOf(
                        "name" to app.name,
                        "packageName" to app.packageName,
                        "sourceDir" to app.sourceDir,
                        "isInstall" to app.isInstall,
                        "iconBytes" to drawableToPngBytes(app.packageName, app.icon)
                    )
                }
            }
            result.success(mapped)
        }
    }

    private fun handleLaunchApk(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: return result.success(false)
        val userId = call.argument<Int>("userId") ?: 0
        scope.launch {
            val (ok, _) = withContext(Dispatchers.IO) {
                InjectionUtil.getAppsRepository().launchApkDetailed(pkg, userId)
            }
            result.success(ok)
        }
    }

    private fun handleLaunchApkDetailed(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: return result.success(
            mapOf("success" to false, "msg" to "Missing packageName", "showDialog" to true)
        )
        val userId = call.argument<Int>("userId") ?: 0
        scope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) {
                InjectionUtil.getAppsRepository().launchApkDetailed(pkg, userId)
            }
            result.success(
                mapOf(
                    "success" to ok,
                    "msg" to msg,
                    "showDialog" to !ok
                )
            )
        }
    }

    private fun handleGetDiagnosticsLog(result: MethodChannel.Result) {
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                top.niunaijun.blackbox.utils.BlackCrashLogger.readLogs()
            }
            result.success(text)
        }
    }

    private fun handleClearDiagnosticsLog(result: MethodChannel.Result) {
        scope.launch {
            withContext(Dispatchers.IO) {
                top.niunaijun.blackbox.utils.BlackCrashLogger.clearLogs()
            }
            result.success(true)
        }
    }

    private fun handleInstallApk(call: MethodCall, result: MethodChannel.Result) {
        val source = call.argument<String>("source") ?: return result.success(
            mapOf("success" to false, "msg" to "Invalid source", "showDialog" to true)
        )
        val userId = call.argument<Int>("userId") ?: 0
        scope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) {
                try {
                    InjectionUtil.getAppsRepository().installApkDirect(source, userId)
                } finally {
                    cleanupTempPickedApk(source)
                }
            }
            result.success(
                mapOf(
                    "success" to ok,
                    "msg" to msg,
                    "showDialog" to !ok
                )
            )
        }
    }

    private fun copyUriToCacheApk(uri: Uri): String? {
        return try {
            val dir = File(App.getContext().cacheDir, "swift_apk_picks")
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, "picked_${System.currentTimeMillis()}.apk")
            App.getContext().contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output, 65536)
                }
            } ?: return null
            if (outFile.exists() && outFile.length() > 0) outFile.absolutePath else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun cleanupTempPickedApk(source: String) {
        try {
            val picksDir = File(App.getContext().cacheDir, "swift_apk_picks").canonicalPath
            val f = File(source)
            if (f.exists() && f.canonicalPath.startsWith(picksDir)) {
                f.delete()
            }
        } catch (_: Throwable) {
        }
    }

    private fun handleUninstallApk(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: return result.success("")
        val userId = call.argument<Int>("userId") ?: 0
        scope.launch {
            val msg = awaitLiveData(45_000L) { ld: MutableLiveData<String> ->
                InjectionUtil.getAppsRepository().unInstall(pkg, userId, ld)
            } ?: ""
            result.success(msg)
        }
    }

    private fun handleClearApkData(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: return result.success("")
        val userId = call.argument<Int>("userId") ?: 0
        scope.launch {
            val msg = awaitLiveData(45_000L) { ld: MutableLiveData<String> ->
                InjectionUtil.getAppsRepository().clearApkData(pkg, userId, ld)
            } ?: ""
            result.success(msg)
        }
    }

    private fun handleStopApk(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: return result.success(false)
        val userId = call.argument<Int>("userId") ?: 0
        scope.launch {
            withContext(Dispatchers.IO) {
                BlackBoxCore.get().stopPackage(pkg, userId)
            }
            result.success(true)
        }
    }

    private fun handleCreateShortcut(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: return result.success(false)
        val label = call.argument<String>("label") ?: pkg
        val userId = call.argument<Int>("userId") ?: 0
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(activity)) {
            result.success(false)
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val appList = BlackBoxCore.get().getInstalledApplications(0, userId)
                val info = appList.firstOrNull { it.packageName == pkg } ?: return@withContext false
                val drawable = info.loadIcon(App.getContext().packageManager)
                val bitmap = drawableToBitmap(drawable, 128) ?: return@withContext false
                val launchIntent = Intent(activity, ShortcutActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .putExtra("pkg", pkg)
                    .putExtra("userId", userId)
                val shortcutInfo = ShortcutInfoCompat.Builder(activity, "$pkg$userId")
                    .setIntent(launchIntent)
                    .setShortLabel(label)
                    .setLongLabel(label)
                    .setIcon(IconCompat.createWithBitmap(bitmap))
                    .build()
                ShortcutManagerCompat.requestPinShortcut(activity, shortcutInfo, null)
            }
            result.success(ok)
        }
    }

    private fun handlePickApkFile(result: MethodChannel.Result) {
        pendingApkPickResult?.success(null)
        pendingApkPickResult = result
        try {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "application/vnd.android.package-archive"
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            activity.startActivityForResult(intent, REQ_PICK_APK)
        } catch (t: Throwable) {
            pendingApkPickResult = null
            result.error("PICK_ERR", t.message, null)
        }
    }

    private fun handleGetGmsUsers(result: MethodChannel.Result) {
        scope.launch {
            val users = awaitLiveData(20_000L) { ld: MutableLiveData<List<top.niunaijun.blackboxa.bean.GmsBean>> ->
                InjectionUtil.getGmsRepository().getGmsInstalledList(ld)
            }.orEmpty()
            val supportGms = withContext(Dispatchers.IO) { BlackBoxCore.get().isSupportGms }
            result.success(
                mapOf(
                    "supported" to supportGms,
                    "users" to users.map {
                        mapOf(
                            "userID" to it.userID,
                            "userName" to it.userName,
                            "isInstalledGms" to it.isInstalledGms
                        )
                    }
                )
            )
        }
    }

    private fun handleInstallGms(call: MethodCall, result: MethodChannel.Result) {
        val userId = call.argument<Int>("userId") ?: 0
        scope.launch {
            val bean = awaitLiveData(120_000L) { ld: MutableLiveData<top.niunaijun.blackboxa.bean.GmsInstallBean> ->
                InjectionUtil.getGmsRepository().installGms(userId, ld)
            }
            result.success(
                mapOf(
                    "userID" to (bean?.userID ?: userId),
                    "success" to (bean?.success ?: false),
                    "msg" to (bean?.msg ?: "GMS install failed")
                )
            )
        }
    }

    private fun handleUninstallGms(call: MethodCall, result: MethodChannel.Result) {
        val userId = call.argument<Int>("userId") ?: 0
        scope.launch {
            val bean = awaitLiveData(60_000L) { ld: MutableLiveData<top.niunaijun.blackboxa.bean.GmsInstallBean> ->
                InjectionUtil.getGmsRepository().uninstallGms(userId, ld)
            }
            result.success(
                mapOf(
                    "userID" to (bean?.userID ?: userId),
                    "success" to (bean?.success ?: false),
                    "msg" to (bean?.msg ?: "GMS uninstall failed")
                )
            )
        }
    }

    private fun handleGetGoogleAccounts(result: MethodChannel.Result) {
        scope.launch {
            val list = awaitLiveData(20_000L) { ld: MutableLiveData<List<top.niunaijun.blackboxa.bean.GoogleAccountUserBean>> ->
                InjectionUtil.getGoogleAccountRepository().getUsers(ld)
            }.orEmpty()
            result.success(
                list.map {
                    mapOf(
                        "userID" to it.userID,
                        "userName" to it.userName,
                        "isInstalledGms" to it.isInstalledGms,
                        "hasLimited" to it.hasLimited,
                        "accounts" to it.accounts
                    )
                }
            )
        }
    }

    // Only Android handles credentials. Never send raw extras or tokens to Flutter or Bcore.
    private fun signInDeviceGoogle(result: MethodChannel.Result) {
        if (pendingGoogle != null) return result.error("busy", "Sign-in already open", null)
        pendingGoogle = result
        fun finish(success: Boolean, message: String) {
            if (pendingGoogle !== result) return
            pendingGoogle = null
            result.success(mapOf("success" to success, "msg" to message))
        }
        try {
            val manager = AccountManager.get(activity)
            if (manager.authenticatorTypes.none { it.type == "com.google" && it.packageName == "com.google.android.gms" }) {
                return finish(false, "Enable Google Play services on this device and try again.")
            }
            val intent = AccountManager.newChooseAccountIntent(
                null,
                null,
                arrayOf("com.google"),
                null,
                null,
                null,
                null
            )
            activity.startActivityForResult(intent, REQ_GOOGLE_ACCOUNT)
        } catch (_: RuntimeException) {
            finish(false, "Cannot open Google sign-in. Check your Android account settings.")
        }
    }

    private fun openSandboxGoogle(call: MethodCall, result: MethodChannel.Result) {
        val userId = call.argument<Int>("userId")
        if (userId == null || userId < 0) return result.error("user", "Invalid sandbox", null)
        scope.launch {
            val bean = withContext(Dispatchers.IO) {
                InjectionUtil.getGoogleAccountRepository().openSandboxGoogle(userId)
            }
            result.success(mapOf("success" to bean.success, "msg" to bean.msg))
        }
    }

    private fun handleOpenPlayGames(call: MethodCall, result: MethodChannel.Result) {
        val userId = call.argument<Int>("userId") ?: 0
        scope.launch {
            val bean = awaitLiveData(30_000L) { ld: MutableLiveData<top.niunaijun.blackboxa.bean.GoogleAccountResultBean> ->
                InjectionUtil.getGoogleAccountRepository().openPlayGames(userId, ld)
            }
            result.success(
                mapOf(
                    "success" to (bean?.success ?: false),
                    "msg" to (bean?.msg ?: ""),
                    "showDialog" to (bean?.showDialog ?: false)
                )
            )
        }
    }

    private fun handleRemoveGoogleAccount(call: MethodCall, result: MethodChannel.Result) {
        val userId = call.argument<Int>("userId") ?: 0
        val accountName = call.argument<String>("accountName") ?: ""
        scope.launch {
            val bean = awaitLiveData(20_000L) { ld: MutableLiveData<top.niunaijun.blackboxa.bean.GoogleAccountResultBean> ->
                InjectionUtil.getGoogleAccountRepository().removeAccount(userId, accountName, ld)
            }
            result.success(
                mapOf(
                    "success" to (bean?.success ?: false),
                    "msg" to (bean?.msg ?: ""),
                    "showDialog" to (bean?.showDialog ?: false)
                )
            )
        }
    }

    private fun handleGetFakeLocationApps(call: MethodCall, result: MethodChannel.Result) {
        val userId = call.argument<Int>("userId") ?: 0
        scope.launch {
            val list = awaitLiveData(30_000L) { ld: MutableLiveData<List<top.niunaijun.blackboxa.bean.FakeLocationBean>> ->
                InjectionUtil.getFakeLocationRepository().getInstalledAppList(userId, ld)
            }.orEmpty()
            val mapped = withContext(Dispatchers.IO) {
                list.map { item ->
                    mapOf(
                        "userID" to item.userID,
                        "name" to item.name,
                        "packageName" to item.packageName,
                        "pattern" to item.fakeLocationPattern,
                        "latitude" to (item.fakeLocation?.latitude ?: 0.0),
                        "longitude" to (item.fakeLocation?.longitude ?: 0.0),
                        "iconBytes" to drawableToPngBytes(item.packageName, item.icon)
                    )
                }
            }
            result.success(mapped)
        }
    }

    private fun handleOpenMapPicker(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: ""
        val userId = call.argument<Int>("userId") ?: 0
        val lat = call.argument<Double>("latitude")
        val lng = call.argument<Double>("longitude")
        pendingMapResult?.success(null)
        pendingMapResult = result
        pendingMapUserId = userId
        pendingMapPkg = pkg
        try {
            val intent = Intent(activity, FollowMyLocationOverlay::class.java).apply {
                putExtra("pkg", pkg)
                if (lat != null && lng != null && (lat != 0.0 || lng != 0.0)) {
                    putExtra("location", BLocation(lat, lng))
                }
            }
            activity.startActivityForResult(intent, REQ_MAP_PICKER)
        } catch (t: Throwable) {
            pendingMapResult = null
            result.error("MAP_ERR", t.message, null)
        }
    }

    private fun handleSetFakeLocation(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: return result.success(false)
        val userId = call.argument<Int>("userId") ?: 0
        val lat = call.argument<Double>("latitude") ?: 0.0
        val lng = call.argument<Double>("longitude") ?: 0.0
        scope.launch {
            withContext(Dispatchers.IO) {
                val repo = InjectionUtil.getFakeLocationRepository()
                repo.setPattern(userId, pkg, BLocationManager.OWN_MODE)
                repo.setLocation(userId, pkg, BLocation(lat, lng))
            }
            result.success(true)
        }
    }

    private fun handleDisableFakeLocation(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: return result.success(false)
        val userId = call.argument<Int>("userId") ?: 0
        scope.launch {
            withContext(Dispatchers.IO) {
                BLocationManager.disableFakeLocation(userId, pkg)
            }
            result.success(true)
        }
    }

    private fun handleGetSettings(result: MethodChannel.Result) {
        val loader = AppManager.mBlackBoxLoader
        result.success(
            mapOf(
                "hideRoot" to loader.hideRoot(),
                "daemonEnable" to loader.daemonEnable(),
                "showShortcutPermissionDialog" to loader.showShortcutPermissionDialog(),
                "adBlock" to loader.adBlockEnabled(),
                "disableFlagSecure" to loader.disableFlagSecure(),
                "imguiMenuEnable" to loader.imguiMenuEnable(),
                "workOverlayAutoStart" to loader.workOverlayAutoStart()
            )
        )
    }

    private fun handleSetSetting(call: MethodCall, result: MethodChannel.Result) {
        val key = call.argument<String>("key") ?: return result.success(false)
        val value = call.argument<Boolean>("value") ?: false
        val loader = AppManager.mBlackBoxLoader
        when (key) {
            "hideRoot" -> loader.invalidHideRoot(value)
            "daemonEnable" -> loader.invalidDaemonEnable(value)
            "showShortcutPermissionDialog" -> loader.invalidShortcutPermissionDialog(value)
            "adBlock" -> loader.invalidAdBlock(value)
            "disableFlagSecure" -> loader.invalidDisableFlagSecure(value)
            "imguiMenuEnable" -> {
                loader.invalidImGuiMenuEnable(value)
                SwiftNative.safeSetMenuEnabled(value)
            }
            "workOverlayAutoStart" -> loader.invalidWorkOverlayAutoStart(value)
            else -> return result.success(false)
        }
        result.success(true)
    }

    private fun handleGetWorkProfileStatus(result: MethodChannel.Result) {
        scope.launch {
            val s = withContext(Dispatchers.IO) {
                WorkProfileManager.getStatus(activity)
            }
            result.success(
                mapOf(
                    "supported" to s.supported,
                    "isInsideWorkProfile" to s.isInsideWorkProfile,
                    "hasWorkProfile" to s.hasWorkProfile,
                    "isSwiftOwnerReady" to s.isSwiftOwnerReady,
                    "profileName" to s.profileName,
                    "overlayPermissionGranted" to s.overlayPermissionGranted,
                    "overlayRunning" to s.overlayRunning,
                    "overlayAutoStart" to s.overlayAutoStart
                )
            )
        }
    }

    private fun handleProvisionWorkProfile(result: MethodChannel.Result) {
        if (!WorkProfileManager.isSupported(activity)) {
            result.success(
                mapOf(
                    "success" to false,
                    "msg" to "This device does not support Android Managed Work Profiles.",
                    "showDialog" to true
                )
            )
            return
        }
        val current = WorkProfileManager.getStatus(activity)
        if (current.hasWorkProfile) {
            result.success(
                mapOf(
                    "success" to true,
                    "msg" to "Work Profile already exists on this device.",
                    "showDialog" to false
                )
            )
            return
        }
        pendingWorkProvisionResult?.success(
            mapOf("success" to false, "msg" to "Superseded", "showDialog" to false)
        )
        pendingWorkProvisionResult = result
        val started = WorkProfileManager.startProvisioning(activity, REQ_WORK_PROVISION)
        if (!started) {
            pendingWorkProvisionResult = null
            result.success(
                mapOf(
                    "success" to false,
                    "msg" to "Failed to start Android Managed Provisioning.",
                    "showDialog" to true
                )
            )
        }
    }

    private fun handleGetWorkProfileApps(result: MethodChannel.Result) {
        scope.launch {
            val mapped = withContext(Dispatchers.IO) {
                WorkProfileManager.getWorkAppsFast(activity).map { app ->
                    mapOf(
                        "name" to app.name,
                        "packageName" to app.packageName,
                        "isFrozen" to app.isFrozen,
                        "isSystem" to app.isSystem,
                        "iconBytes" to drawableToPngBytes("wp_${app.packageName}", app.icon)
                    )
                }
            }
            result.success(mapped)
        }
    }

    private fun handleGetWorkHostApps(result: MethodChannel.Result) {
        scope.launch {
            val mapped = withContext(Dispatchers.IO) {
                val pm = activity.packageManager
                val workPkgs = WorkProfileManager.getWorkAppsFast(activity)
                    .mapTo(HashSet()) { it.packageName }
                val apps = pm.getInstalledApplications(0)
                apps.asSequence()
                    .filter { it.packageName != activity.packageName }
                    .filter { pm.getLaunchIntentForPackage(it.packageName) != null }
                    .map { ai ->
                        val label = runCatching { pm.getApplicationLabel(ai).toString() }
                            .getOrDefault(ai.packageName)
                        val icon = runCatching { ai.loadIcon(pm) }.getOrNull()
                        val installedInWork = workPkgs.contains(ai.packageName)
                        mapOf(
                            "name" to label,
                            "packageName" to ai.packageName,
                            "sourceDir" to (ai.publicSourceDir ?: ai.sourceDir ?: ""),
                            "isInstall" to installedInWork,
                            "iconBytes" to drawableToPngBytes(ai.packageName, icon)
                        )
                    }
                    .sortedWith(
                        compareBy<Map<String, Any?>> { it["isInstall"] == true }
                            .thenBy { (it["name"] as? String)?.lowercase().orEmpty() }
                    )
                    .toList()
            }
            result.success(mapped)
        }
    }

    private fun handleSyncWorkProfileApps(result: MethodChannel.Result) {
        scope.launch {
            val res = WorkProfileManager.syncFrozenAppsFromOwner(activity)
            result.success(
                mapOf("success" to res.ok, "msg" to res.msg, "showDialog" to !res.ok)
            )
        }
    }

    private fun handleCloneAppToWorkProfile(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: return result.success(
            mapOf("success" to false, "msg" to "Missing packageName", "showDialog" to true)
        )
        scope.launch {
            val res = WorkProfileManager.clonePackageToWork(activity, pkg)
            result.success(
                mapOf("success" to res.ok, "msg" to res.msg, "showDialog" to !res.ok)
            )
        }
    }

    private fun handleInstallApkToWorkProfile(call: MethodCall, result: MethodChannel.Result) {
        val source = call.argument<String>("source") ?: return result.success(
            mapOf("success" to false, "msg" to "Missing APK path", "showDialog" to true)
        )
        scope.launch {
            val res = try {
                WorkProfileManager.installApkFileToWork(activity, source)
            } finally {
                withContext(Dispatchers.IO) { cleanupTempPickedApk(source) }
            }
            result.success(
                mapOf("success" to res.ok, "msg" to res.msg, "showDialog" to !res.ok)
            )
        }
    }

    private fun handleLaunchWorkProfileApp(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: return result.success(
            mapOf("success" to false, "msg" to "Missing packageName", "showDialog" to true)
        )
        scope.launch {
            val res = WorkProfileManager.launchWorkApp(activity, pkg)
            result.success(
                mapOf("success" to res.ok, "msg" to res.msg, "showDialog" to !res.ok)
            )
        }
    }

    private fun handleUninstallWorkProfileApp(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: return result.success(
            mapOf("success" to false, "msg" to "Missing packageName", "showDialog" to true)
        )
        scope.launch {
            val res = WorkProfileManager.uninstallWorkApp(activity, pkg)
            result.success(
                mapOf("success" to res.ok, "msg" to res.msg, "showDialog" to !res.ok)
            )
        }
    }

    private fun handleSetWorkProfileAppFrozen(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: return result.success(
            mapOf("success" to false, "msg" to "Missing packageName", "showDialog" to true)
        )
        val freeze = call.argument<Boolean>("freeze") ?: false
        scope.launch {
            val res = WorkProfileManager.setWorkAppFrozen(activity, pkg, freeze)
            result.success(
                mapOf("success" to res.ok, "msg" to res.msg, "showDialog" to !res.ok)
            )
        }
    }

    private fun handleOpenWorkPlayStore(call: MethodCall, result: MethodChannel.Result) {
        val pkg = call.argument<String>("packageName") ?: ""
        scope.launch {
            val res = WorkProfileManager.openWorkPlayStore(activity, pkg)
            result.success(
                mapOf("success" to res.ok, "msg" to res.msg, "showDialog" to !res.ok)
            )
        }
    }

    private fun handleAddWorkGoogleAccount(result: MethodChannel.Result) {
        scope.launch {
            val res = WorkProfileManager.addWorkGoogleAccount(activity)
            result.success(
                mapOf("success" to res.ok, "msg" to res.msg, "showDialog" to !res.ok)
            )
        }
    }

    private fun handleOpenWorkPlayGames(result: MethodChannel.Result) {
        scope.launch {
            val res = WorkProfileManager.openWorkPlayGames(activity)
            result.success(
                mapOf("success" to res.ok, "msg" to res.msg, "showDialog" to !res.ok)
            )
        }
    }

    private fun handleEnableWorkGms(result: MethodChannel.Result) {
        scope.launch {
            val res = WorkProfileManager.enableWorkGms(activity)
            result.success(
                mapOf("success" to res.ok, "msg" to res.msg, "showDialog" to !res.ok)
            )
        }
    }

    private fun handleRepairWorkProfile(result: MethodChannel.Result) {
        scope.launch {
            val res = WorkProfileManager.pingWorkOwner(activity)
            result.success(
                mapOf("success" to res.ok, "msg" to res.msg, "showDialog" to !res.ok)
            )
        }
    }

    private fun handleDeleteWorkProfile(result: MethodChannel.Result) {
        scope.launch {
            val res = WorkProfileManager.wipeWorkProfile(activity)
            result.success(
                mapOf("success" to res.ok, "msg" to res.msg, "showDialog" to !res.ok)
            )
        }
    }

    private fun handleRequestOverlayPermission(result: MethodChannel.Result) {
        if (WorkProfileManager.canDrawOverlays(activity)) {
            result.success(true)
            return
        }
        pendingOverlayPermResult?.success(false)
        pendingOverlayPermResult = result
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${activity.packageName}")
                )
                @Suppress("DEPRECATION")
                activity.startActivityForResult(intent, REQ_OVERLAY_PERMISSION)
            } catch (_: Throwable) {
                pendingOverlayPermResult = null
                result.success(false)
            }
        } else {
            pendingOverlayPermResult = null
            result.success(true)
        }
    }

    private fun handleSetFloatingOverlayActive(call: MethodCall, result: MethodChannel.Result) {
        val active = call.argument<Boolean>("active") ?: false
        val pkg = call.argument<String>("packageName") ?: ""
        if (active) {
            if (!WorkProfileManager.canDrawOverlays(activity)) {
                result.success(false)
                return
            }
            SwiftOverlayService.start(activity, pkg)
            result.success(true)
        } else {
            SwiftOverlayService.stop(activity)
            result.success(false)
        }
    }

    private fun handleGetSwiftEngineStatus(result: MethodChannel.Result) {
        scope.launch {
            val data = withContext(Dispatchers.IO) {
                val rawJson = SwiftNative.safeGetStatusJson()
                val obj = try {
                    JSONObject(rawJson)
                } catch (_: Throwable) {
                    JSONObject()
                }
                val map = mutableMapOf<String, Any?>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    map[k] = obj.opt(k)
                }
                map["swiftLoaded"] = SwiftNative.isSwiftCoreLoaded()
                map["identity"] = SwiftNative.safeGetIdentity()
                map["abi"] = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
                map
            }
            result.success(data)
        }
    }

    private fun handleEvaluateSwiftSecurity(result: MethodChannel.Result) {
        scope.launch {
            withContext(Dispatchers.IO) {
                SwiftNative.safeEvaluateSecurity(true)
            }
            handleGetSwiftEngineStatus(result)
        }
    }

    private suspend fun <T> awaitLiveData(
        timeoutMs: Long,
        block: (MutableLiveData<T>) -> Unit
    ): T? {
        val deferred = CompletableDeferred<T?>()
        val ld = MutableLiveData<T>()
        val observer = object : Observer<T> {
            override fun onChanged(value: T) {
                ld.removeObserver(this)
                if (!deferred.isCompleted) {
                    deferred.complete(value)
                }
            }
        }
        withContext(Dispatchers.Main.immediate) {
            ld.observeForever(observer)
        }
        withContext(Dispatchers.IO) {
            try {
                block(ld)
            } catch (t: Throwable) {
                if (!deferred.isCompleted) {
                    deferred.complete(null)
                }
            }
        }
        return try {
            withTimeoutOrNull(timeoutMs) {
                deferred.await()
            }
        } finally {
            withContext(Dispatchers.Main.immediate) {
                ld.removeObserver(observer)
            }
        }
    }

    private fun drawableToPngBytes(key: String, drawable: Drawable?): ByteArray? {
        if (drawable == null) return null
        iconCache[key]?.let { return it }
        val bitmap = drawableToBitmap(drawable, 72) ?: return null
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 85, out)
        val bytes = out.toByteArray()
        if (iconCache.size > 256) {
            iconCache.clear()
        }
        iconCache[key] = bytes
        return bytes
    }

    private fun drawableToBitmap(drawable: Drawable, size: Int): Bitmap? {
        return try {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            bmp
        } catch (_: Throwable) {
            null
        }
    }
}
