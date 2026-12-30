package top.niunaijun.blackboxa.work

import android.app.Activity
import android.os.Bundle

/**
 * Required on Android 12–16 after ManagedProvisioning creates the Work Profile.
 * Finalizes Profile Owner policies and confirms compliance to complete provisioning.
 */
class WorkPolicyComplianceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorkProfileSetup.finalizeProfileSetup(this)
        setResult(RESULT_OK)
        finish()
    }
}
