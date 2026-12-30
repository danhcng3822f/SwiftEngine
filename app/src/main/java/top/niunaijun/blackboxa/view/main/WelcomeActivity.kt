package top.niunaijun.blackboxa.view.main

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import top.niunaijun.blackboxa.util.InjectionUtil

class WelcomeActivity : AppCompatActivity() {

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        jump()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        previewInstalledAppList()
        jump()
    }

    private fun jump() {
        MainActivity.start(this)
        finish()
    }

    private fun previewInstalledAppList() {
        // Run preload on an app-scoped coroutine so finish() does not cancel ViewModelScope mid-scan.
        sPreloadScope.launch {
            try {
                InjectionUtil.getAppsRepository().previewInstallList()
            } catch (_: Throwable) {
            }
        }
    }

    companion object {
        private val sPreloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}