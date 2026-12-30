package top.niunaijun.blackboxa.work

import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.UUID

data class WorkInstallResult(
    val ok: Boolean,
    val message: String
)

object WorkProfileInstaller {
    private const val TAG = "WorkProfileInstaller"
    private const val BUFFER_SIZE = 256 * 1024

    fun isInstalledVisible(pm: PackageManager, packageName: String): Boolean {
        return try {
            val info = pm.getApplicationInfo(packageName, 0)
            info.enabled
        } catch (_: Throwable) {
            false
        }
    }

    fun isInstalledAnyState(pm: PackageManager, packageName: String): Boolean {
        return try {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun listWorkAppsJson(context: Context): String {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        val admin = WorkProfileAdminReceiver.getComponentName(context)
        val isOwner = dpm?.isProfileOwnerApp(context.packageName) == true
        val pm = context.packageManager

        val visiblePkgs = pm.getInstalledApplications(0).mapTo(HashSet()) { it.packageName }

        @Suppress("DEPRECATION")
        val apps = pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)
        val array = JSONArray()
        for (app in apps) {
            if (app.packageName == context.packageName) continue
            val isVisible = visiblePkgs.contains(app.packageName)
            val isHidden = if (!isVisible && isOwner && dpm != null) {
                runCatching { dpm.isApplicationHidden(admin, app.packageName) }.getOrDefault(false)
            } else {
                false
            }
            if (!isVisible && !isHidden) continue
            val hasLaunch = isVisible && pm.getLaunchIntentForPackage(app.packageName) != null
            val isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            // Include user-installed apps, launchable apps, and any app currently frozen by owner.
            if (!hasLaunch && isSystem && !isHidden) continue

            val label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault(app.packageName)
            val obj = JSONObject()
            obj.put("packageName", app.packageName)
            obj.put("name", label)
            obj.put("isFrozen", isHidden)
            obj.put("isSystem", isSystem)
            array.put(obj)
        }
        return array.toString()
    }

    suspend fun clonePackage(
        context: Context,
        packageName: String,
        apkPaths: List<String>,
        clipUris: List<Uri>,
        onProgress: (String) -> Unit,
        onPendingUserAction: (Intent) -> Unit,
        cancelSignal: CompletableDeferred<Unit>
    ): WorkInstallResult = withContext(Dispatchers.IO) {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return@withContext WorkInstallResult(false, "DevicePolicyManager unavailable")
        if (!dpm.isProfileOwnerApp(context.packageName)) {
            return@withContext WorkInstallResult(false, "SwiftEngine is not Profile Owner in this user")
        }
        val admin = WorkProfileAdminReceiver.getComponentName(context)
        val pm = context.packageManager

        // 0. If already installed in Work Profile, unfreeze if hidden.
        if (isInstalledAnyState(pm, packageName)) {
            val hidden = runCatching { dpm.isApplicationHidden(admin, packageName) }.getOrDefault(false)
            if (hidden) {
                runCatching { dpm.setApplicationHidden(admin, packageName, false) }
                if (isInstalledVisible(pm, packageName)) {
                    return@withContext WorkInstallResult(true, "Unfrozen existing app in Work Profile")
                }
            } else if (isInstalledVisible(pm, packageName)) {
                return@withContext WorkInstallResult(true, "Already installed in Work Profile")
            }
        }

        // Tier 1: System app enable (Play Store, GMS, Play Games, Chrome, etc.)
        onProgress("Checking system package...")
        val enabledSystem = try {
            dpm.enableSystemApp(admin, packageName)
            runCatching { dpm.setApplicationHidden(admin, packageName, false) }
            isInstalledVisible(pm, packageName)
        } catch (_: Throwable) {
            false
        }
        if (enabledSystem) {
            return@withContext WorkInstallResult(true, "Enabled system app in Work Profile")
        }

        // Tier 2: Instant OS-level clone via DevicePolicyManager.installExistingPackage (API 28+)
        // Handles base + all Split APKs in <1s with zero disk copy when permitted by Android.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            onProgress("Cloning existing package via Android OS...")
            val existingOk = try {
                val res = dpm.installExistingPackage(admin, packageName)
                if (res) {
                    runCatching { dpm.setApplicationHidden(admin, packageName, false) }
                }
                res
            } catch (t: Throwable) {
                Log.i(TAG, "installExistingPackage($packageName) unavailable: ${t.message}")
                false
            }
            if (existingOk && isInstalledVisible(pm, packageName)) {
                return@withContext WorkInstallResult(true, "Cloned instantly into Work Profile")
            }
        }

        // Tier 3: Multi-APK / Split-APK streaming via PackageInstaller.Session
        val sources = buildApkSources(context, apkPaths, clipUris)
        if (sources.isEmpty()) {
            return@withContext WorkInstallResult(
                false,
                "Could not read APK files for $packageName. Try installing it from Work Play Store."
            )
        }

        installFromSources(
            context = context,
            sources = sources,
            expectedPackage = packageName,
            onProgress = onProgress,
            onPendingUserAction = onPendingUserAction,
            cancelSignal = cancelSignal
        )
    }

    suspend fun installExternalApks(
        context: Context,
        apkPaths: List<String>,
        clipUris: List<Uri>,
        onProgress: (String) -> Unit,
        onPendingUserAction: (Intent) -> Unit,
        cancelSignal: CompletableDeferred<Unit>
    ): WorkInstallResult = withContext(Dispatchers.IO) {
        val sources = buildApkSources(context, apkPaths, clipUris)
        if (sources.isEmpty()) {
            return@withContext WorkInstallResult(false, "No readable APK files provided")
        }
        installFromSources(
            context = context,
            sources = sources,
            expectedPackage = null,
            onProgress = onProgress,
            onPendingUserAction = onPendingUserAction,
            cancelSignal = cancelSignal
        )
    }

    suspend fun uninstallPackage(
        context: Context,
        packageName: String,
        onPendingUserAction: (Intent) -> Unit,
        cancelSignal: CompletableDeferred<Unit>
    ): WorkInstallResult = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val installer = pm.packageInstaller
        val action = "top.niunaijun.blackbox.WORK_UNINSTALL_${UUID.randomUUID()}"
        val done = CompletableDeferred<WorkInstallResult>()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                when (status) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION")
                        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        if (confirm != null) {
                            onPendingUserAction(confirm)
                        } else if (!done.isCompleted) {
                            done.complete(WorkInstallResult(false, "Missing uninstall confirmation intent"))
                        }
                    }
                    PackageInstaller.STATUS_SUCCESS -> {
                        if (!done.isCompleted) {
                            done.complete(WorkInstallResult(true, "Uninstalled $packageName"))
                        }
                    }
                    else -> {
                        if (!done.isCompleted) {
                            done.complete(WorkInstallResult(false, msg.ifEmpty { "Uninstall failed (code $status)" }))
                        }
                    }
                }
            }
        }

        registerLocalReceiver(context, receiver, action)
        try {
            val callbackIntent = Intent(action).apply { setPackage(context.packageName) }
            val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pi = PendingIntent.getBroadcast(context, action.hashCode(), callbackIntent, piFlags)
            installer.uninstall(packageName, pi.intentSender)

            withTimeoutOrNull(120_000L) {
                while (!done.isCompleted) {
                    if (cancelSignal.isCompleted) {
                        kotlinx.coroutines.delay(1500)
                        if (!done.isCompleted) {
                            done.complete(WorkInstallResult(false, "Uninstall cancelled"))
                        }
                        break
                    }
                    kotlinx.coroutines.delay(150)
                }
                done.await()
            } ?: WorkInstallResult(false, "Uninstall timed out")
        } catch (t: Throwable) {
            WorkInstallResult(false, "Uninstall error: ${t.message}")
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    private data class ApkSource(
        val name: String,
        val sizeBytes: Long,
        val opener: () -> InputStream?
    )

    private fun buildApkSources(
        context: Context,
        apkPaths: List<String>,
        clipUris: List<Uri>
    ): List<ApkSource> {
        val list = mutableListOf<ApkSource>()
        for ((index, rawPath) in apkPaths.withIndex()) {
            val file = File(rawPath)
            if (file.isFile && file.canRead() && file.length() > 0) {
                val safeName = sanitizeSplitName(file.name, index)
                list.add(
                    ApkSource(
                        name = safeName,
                        sizeBytes = file.length(),
                        opener = { FileInputStream(file) }
                    )
                )
            }
        }
        if (list.isEmpty()) {
            val cr = context.contentResolver
            for ((index, uri) in clipUris.withIndex()) {
                val size = runCatching {
                    cr.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                }.getOrDefault(-1L)
                val name = sanitizeSplitName("split_$index.apk", index)
                list.add(
                    ApkSource(
                        name = name,
                        sizeBytes = size,
                        opener = { cr.openInputStream(uri) }
                    )
                )
            }
        }
        return list
    }

    private fun sanitizeSplitName(raw: String, index: Int): String {
        val clean = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val withExt = if (clean.endsWith(".apk", ignoreCase = true)) clean else "$clean.apk"
        return "${index}_$withExt"
    }

    private suspend fun installFromSources(
        context: Context,
        sources: List<ApkSource>,
        expectedPackage: String?,
        onProgress: (String) -> Unit,
        onPendingUserAction: (Intent) -> Unit,
        cancelSignal: CompletableDeferred<Unit>
    ): WorkInstallResult {
        val installer = context.packageManager.packageInstaller
        val totalBytes = sources.sumOf { if (it.sizeBytes > 0) it.sizeBytes else 0L }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            if (!expectedPackage.isNullOrBlank()) {
                setAppPackageName(expectedPackage)
            }
            if (totalBytes > 0L) {
                setSize(totalBytes)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

        val action = "top.niunaijun.blackbox.WORK_INSTALL_${UUID.randomUUID()}"
        val done = CompletableDeferred<WorkInstallResult>()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                Log.i(TAG, "PackageInstaller status=$status msg=$msg")
                when (status) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION")
                        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        if (confirm != null) {
                            onProgress("Waiting for install confirmation...")
                            onPendingUserAction(confirm)
                        } else if (!done.isCompleted) {
                            done.complete(WorkInstallResult(false, "Confirmation prompt unavailable"))
                        }
                    }
                    PackageInstaller.STATUS_SUCCESS -> {
                        if (!done.isCompleted) {
                            done.complete(WorkInstallResult(true, "Installed in Work Profile"))
                        }
                    }
                    else -> {
                        if (!done.isCompleted) {
                            done.complete(
                                WorkInstallResult(
                                    false,
                                    msg.ifEmpty { "Install failed (status=$status)" }
                                )
                            )
                        }
                    }
                }
            }
        }

        registerLocalReceiver(context, receiver, action)
        var sessionId = -1
        var session: PackageInstaller.Session? = null
        try {
            sessionId = installer.createSession(params)
            val activeSession = installer.openSession(sessionId)
            session = activeSession

            var copiedBytes = 0L
            val buffer = ByteArray(BUFFER_SIZE)
            for ((idx, src) in sources.withIndex()) {
                val input = src.opener()
                    ?: throw IllegalStateException("Cannot open APK stream: ${src.name}")
                input.use { stream ->
                    activeSession.openWrite(src.name, 0, src.sizeBytes).use { out ->
                        var lastPct = -1
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            copiedBytes += read
                            if (totalBytes > 0L) {
                                val pct = ((copiedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct && (pct - lastPct >= 2 || pct == 100)) {
                                    lastPct = pct
                                    onProgress("Cloning splits (${idx + 1}/${sources.size}) • $pct%")
                                }
                            }
                        }
                        activeSession.fsync(out)
                    }
                }
            }

            onProgress("Finalizing Android package installation...")
            val callbackIntent = Intent(action).apply { setPackage(context.packageName) }
            val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pi = PendingIntent.getBroadcast(context, sessionId, callbackIntent, piFlags)
            activeSession.commit(pi.intentSender)
            activeSession.close()
            session = null

            return withTimeoutOrNull(300_000L) {
                while (!done.isCompleted) {
                    if (cancelSignal.isCompleted) {
                        kotlinx.coroutines.delay(1800)
                        if (!done.isCompleted) {
                            done.complete(WorkInstallResult(false, "Installation cancelled by user"))
                        }
                        break
                    }
                    kotlinx.coroutines.delay(150)
                }
                done.await()
            } ?: WorkInstallResult(false, "Installation timed out")
        } catch (t: Throwable) {
            Log.e(TAG, "installFromSources failed", t)
            runCatching { session?.abandon() }
            if (sessionId >= 0) {
                runCatching { installer.abandonSession(sessionId) }
            }
            return WorkInstallResult(false, "Install error: ${t.message}")
        } finally {
            runCatching { session?.close() }
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    private fun registerLocalReceiver(
        context: Context,
        receiver: BroadcastReceiver,
        action: String
    ) {
        val filter = IntentFilter(action)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
    }
}
