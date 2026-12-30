package top.niunaijun.blackboxa.work

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ResultReceiver
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Enabled ONLY inside the Work Profile by WorkProfileSetup.finalizeProfileSetup().
 * Receives cross-profile commands from Personal Profile via CrossProfileIntentFilter,
 * runs privileged Profile Owner operations, and replies via ResultReceiver IBinder.
 */
class WorkProfileBridgeActivity : Activity() {

    companion object {
        private const val TAG = "WorkProfileBridge"
        private const val REQ_CONFIRM_INSTALL = 4101
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var resultReceiver: ResultReceiver? = null
    private var resultSent = false
    private var statusText: TextView? = null
    private val userConfirmCancelSignal = CompletableDeferred<Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        @Suppress("DEPRECATION")
        resultReceiver = intent?.getParcelableExtra(WorkProfileContract.EXTRA_RESULT_RECEIVER)
        val command = intent?.getStringExtra(WorkProfileContract.EXTRA_COMMAND).orEmpty()
        val pkg = intent?.getStringExtra(WorkProfileContract.EXTRA_PACKAGE_NAME).orEmpty()

        val dpm = getSystemService(DevicePolicyManager::class.java)
        if (dpm == null || !dpm.isProfileOwnerApp(packageName)) {
            sendAndFinish(false, "Work Profile Owner is not active in this user")
            return
        }

        // Keep policies and filters self-healed on every invocation.
        WorkProfileSetup.finalizeProfileSetup(this)

        when (command) {
            WorkProfileContract.CMD_PING -> {
                sendAndFinish(true, "Work Profile Owner ready")
            }

            WorkProfileContract.CMD_ENABLE_GMS -> {
                scope.launch {
                    val enabled = withContext(Dispatchers.IO) {
                        WorkProfileSetup.enableEssentialGoogleApps(this@WorkProfileBridgeActivity)
                    }
                    sendAndFinish(
                        true,
                        if (enabled.isEmpty()) "Google packages checked" else "Enabled ${enabled.size} Google packages",
                        JSONObject().put("enabled", JSONArray(enabled)).toString()
                    )
                }
            }

            WorkProfileContract.CMD_LIST_WORK_APPS -> {
                scope.launch {
                    val json = withContext(Dispatchers.IO) {
                        WorkProfileInstaller.listWorkAppsJson(this@WorkProfileBridgeActivity)
                    }
                    sendAndFinish(true, "OK", json)
                }
            }

            WorkProfileContract.CMD_SET_HIDDEN -> {
                val freeze = intent.getBooleanExtra(WorkProfileContract.EXTRA_FREEZE, false)
                if (pkg.isBlank()) {
                    sendAndFinish(false, "Missing package name")
                    return
                }
                val admin = WorkProfileAdminReceiver.getComponentName(this)
                val ok = runCatching { dpm.setApplicationHidden(admin, pkg, freeze) }.getOrDefault(false)
                val msg = if (ok) {
                    if (freeze) "Frozen $pkg" else "Unfrozen $pkg"
                } else {
                    "Could not change state for $pkg"
                }
                sendAndFinish(ok, msg)
            }

            WorkProfileContract.CMD_OPEN_PLAY_STORE -> {
                val ok = openPlayStoreInWork(pkg)
                sendAndFinish(
                    ok,
                    if (ok) "Opened Play Store in Work Profile" else "Play Store not available in Work Profile"
                )
            }

            WorkProfileContract.CMD_ADD_GOOGLE_ACCOUNT -> {
                val ok = openAddGoogleAccountInWork()
                sendAndFinish(
                    ok,
                    if (ok) "Opened Work Profile Google Account setup" else "Could not open account settings"
                )
            }

            WorkProfileContract.CMD_OPEN_PLAY_GAMES -> {
                val ok = openPlayGamesInWork()
                sendAndFinish(
                    ok,
                    if (ok) "Opened Play Games in Work Profile" else "Play Games is not installed in Work Profile. Install it from Work Play Store first."
                )
            }

            WorkProfileContract.CMD_WIPE_PROFILE -> {
                sendResult(true, "Removing Work Profile...")
                try {
                    dpm.wipeData(0)
                } catch (t: Throwable) {
                    Log.e(TAG, "wipeData failed", t)
                }
                finish()
            }

            WorkProfileContract.CMD_CLONE_APP -> {
                if (pkg.isBlank()) {
                    sendAndFinish(false, "Missing package name")
                    return
                }
                val apkPaths = intent.getStringArrayListExtra(WorkProfileContract.EXTRA_APK_PATHS).orEmpty()
                val clipUris = extractClipUris(intent)
                showProgressOverlay("Cloning $pkg", "Preparing Work Profile install...")
                scope.launch {
                    val res = WorkProfileInstaller.clonePackage(
                        context = this@WorkProfileBridgeActivity,
                        packageName = pkg,
                        apkPaths = apkPaths,
                        clipUris = clipUris,
                        onProgress = { msg -> runOnUiThread { statusText?.text = msg } },
                        onPendingUserAction = { confirmIntent ->
                            runOnUiThread {
                                runCatching {
                                    @Suppress("DEPRECATION")
                                    startActivityForResult(confirmIntent, REQ_CONFIRM_INSTALL)
                                }.onFailure {
                                    Log.e(TAG, "Failed launching confirm intent", it)
                                    userConfirmCancelSignal.complete(Unit)
                                }
                            }
                        },
                        cancelSignal = userConfirmCancelSignal
                    )
                    sendAndFinish(res.ok, res.message)
                }
            }

            WorkProfileContract.CMD_INSTALL_APK -> {
                val apkPaths = intent.getStringArrayListExtra(WorkProfileContract.EXTRA_APK_PATHS).orEmpty()
                val clipUris = extractClipUris(intent)
                showProgressOverlay("Installing APK", "Streaming APK into Work Profile...")
                scope.launch {
                    val res = WorkProfileInstaller.installExternalApks(
                        context = this@WorkProfileBridgeActivity,
                        apkPaths = apkPaths,
                        clipUris = clipUris,
                        onProgress = { msg -> runOnUiThread { statusText?.text = msg } },
                        onPendingUserAction = { confirmIntent ->
                            runOnUiThread {
                                runCatching {
                                    @Suppress("DEPRECATION")
                                    startActivityForResult(confirmIntent, REQ_CONFIRM_INSTALL)
                                }.onFailure {
                                    userConfirmCancelSignal.complete(Unit)
                                }
                            }
                        },
                        cancelSignal = userConfirmCancelSignal
                    )
                    sendAndFinish(res.ok, res.message)
                }
            }

            WorkProfileContract.CMD_UNINSTALL_APP -> {
                if (pkg.isBlank()) {
                    sendAndFinish(false, "Missing package name")
                    return
                }
                showProgressOverlay("Removing $pkg", "Uninstalling from Work Profile...")
                scope.launch {
                    val res = WorkProfileInstaller.uninstallPackage(
                        context = this@WorkProfileBridgeActivity,
                        packageName = pkg,
                        onPendingUserAction = { confirmIntent ->
                            runOnUiThread {
                                runCatching {
                                    @Suppress("DEPRECATION")
                                    startActivityForResult(confirmIntent, REQ_CONFIRM_INSTALL)
                                }.onFailure {
                                    userConfirmCancelSignal.complete(Unit)
                                }
                            }
                        },
                        cancelSignal = userConfirmCancelSignal
                    )
                    sendAndFinish(res.ok, res.message)
                }
            }

            else -> {
                sendAndFinish(false, "Unknown Work Profile command: $command")
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CONFIRM_INSTALL && resultCode == RESULT_CANCELED) {
            userConfirmCancelSignal.complete(Unit)
        }
    }

    override fun onDestroy() {
        if (!resultSent) {
            sendResult(false, "Work Profile bridge closed unexpectedly")
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun extractClipUris(intent: Intent?): List<Uri> {
        val result = mutableListOf<Uri>()
        val clip = intent?.clipData ?: return result
        for (i in 0 until clip.itemCount) {
            clip.getItemAt(i)?.uri?.let { result.add(it) }
        }
        return result
    }

    private fun openPlayStoreInWork(targetPkg: String): Boolean {
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val admin = WorkProfileAdminReceiver.getComponentName(this)
        runCatching { dpm?.enableSystemApp(admin, "com.android.vending") }
        runCatching { dpm?.setApplicationHidden(admin, "com.android.vending", false) }

        val intent = if (targetPkg.isNotBlank()) {
            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$targetPkg")).apply {
                setPackage("com.android.vending")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            packageManager.getLaunchIntentForPackage("com.android.vending")?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } ?: return false

        return runCatching {
            startActivity(intent)
            true
        }.getOrElse {
            val fallback = packageManager.getLaunchIntentForPackage("com.android.vending")?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            } ?: return false
            runCatching { startActivity(fallback); true }.getOrDefault(false)
        }
    }

    private fun openAddGoogleAccountInWork(): Boolean {
        val intents = listOf(
            Intent(Settings.ACTION_ADD_ACCOUNT).apply {
                putExtra(Settings.EXTRA_ACCOUNT_TYPES, arrayOf("com.google"))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_ADD_ACCOUNT).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_SYNC_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        for (i in intents) {
            if (runCatching { startActivity(i); true }.getOrDefault(false)) {
                return true
            }
        }
        return false
    }

    private fun openPlayGamesInWork(): Boolean {
        val pkg = "com.google.android.play.games"
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val admin = WorkProfileAdminReceiver.getComponentName(this)
        runCatching { dpm?.enableSystemApp(admin, pkg) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { dpm?.installExistingPackage(admin, pkg) }
        }
        runCatching { dpm?.setApplicationHidden(admin, pkg, false) }

        val launch = packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (launch != null && runCatching { startActivity(launch); true }.getOrDefault(false)) {
            return true
        }
        return openPlayStoreInWork(pkg)
    }

    private fun showProgressOverlay(title: String, subtitle: String) {
        val dp = resources.displayMetrics.density
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#88000000"))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding((24 * dp).toInt(), (20 * dp).toInt(), (24 * dp).toInt(), (20 * dp).toInt())
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF0F172A"))
                cornerRadius = 18 * dp
                setStroke((1.5f * dp).toInt(), Color.parseColor("#FF38BDF8"))
            }
        }
        val spinner = ProgressBar(this)
        val titleTv = TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(0, (12 * dp).toInt(), 0, (4 * dp).toInt())
            gravity = Gravity.CENTER
        }
        val subTv = TextView(this).apply {
            text = subtitle
            setTextColor(Color.parseColor("#FF94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
        }
        statusText = subTv
        card.addView(spinner)
        card.addView(titleTv)
        card.addView(subTv)

        val cardLp = FrameLayout.LayoutParams(
            (300 * dp).toInt(),
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        root.addView(card, cardLp)
        setContentView(root)
    }

    private fun sendResult(ok: Boolean, msg: String, dataJson: String? = null) {
        if (resultSent) return
        resultSent = true
        val bundle = Bundle().apply {
            putBoolean(WorkProfileContract.KEY_OK, ok)
            putString(WorkProfileContract.KEY_MSG, msg)
            if (dataJson != null) {
                putString(WorkProfileContract.KEY_DATA_JSON, dataJson)
            }
        }
        runCatching {
            resultReceiver?.send(
                if (ok) WorkProfileContract.RESULT_OK else WorkProfileContract.RESULT_ERROR,
                bundle
            )
        }
    }

    private fun sendAndFinish(ok: Boolean, msg: String, dataJson: String? = null) {
        sendResult(ok, msg, dataJson)
        finish()
    }
}
