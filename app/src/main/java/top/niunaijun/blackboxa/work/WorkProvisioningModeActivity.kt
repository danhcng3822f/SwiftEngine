package top.niunaijun.blackboxa.work

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Build
import android.os.Bundle

/**
 * Required on Android 12–16 for ManagedProvisioning mode negotiation.
 */
class WorkProvisioningModeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val resultIntent = Intent()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val allowed = intent.getIntegerArrayListExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES
            )
            val chosen = when {
                allowed == null || allowed.contains(DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE) ->
                    DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE
                allowed.isNotEmpty() -> allowed.first()
                else -> DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE
            }
            resultIntent.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE, chosen)
        }
        setResult(RESULT_OK, resultIntent)
        finish()
    }
}
