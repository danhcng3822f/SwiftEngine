package top.niunaijun.blackboxa.view.main

import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.SwiftNative
import top.niunaijun.blackboxa.app.AppManager
import top.niunaijun.blackboxa.bridge.SwiftMethodBridge
import top.niunaijun.blackboxa.work.WorkProfileSetup

class MainActivity : FlutterActivity() {

    private var bridge: SwiftMethodBridge? = null

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, MainActivity::class.java)
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        try {
            BlackBoxCore.get().onBeforeMainActivityOnCreate(this)
        } catch (_: Throwable) {
        }

        super.onCreate(savedInstanceState)

        try {
            SwiftNative.ensureLoaded()
            SwiftNative.safeSetMenuEnabled(AppManager.mBlackBoxLoader.imguiMenuEnable())
            BlackBoxCore.get().onAfterMainActivityOnCreate(this)
        } catch (_: Throwable) {
        }

        try {
            if (WorkProfileSetup.isProfileOwner(this)) {
                WorkProfileSetup.finalizeProfileSetup(this)
            }
        } catch (_: Throwable) {
        }
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        bridge?.dispose()
        bridge = SwiftMethodBridge(this, flutterEngine.dartExecutor.binaryMessenger)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (bridge?.onActivityResult(requestCode, resultCode, data) == true) {
            return
        }
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        if (bridge?.onRequestPermissionsResult(requestCode, grantResults) == true) {
            return
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    override fun onDestroy() {
        bridge?.dispose()
        bridge = null
        super.onDestroy()
    }

    @Suppress("UNUSED_PARAMETER")
    fun showFloatButton(show: Boolean) {
        // Legacy no-op retained for AppsFragment compile compatibility.
    }

    fun scanUser() {
        // Legacy no-op retained for AppsFragment compile compatibility.
    }
}
