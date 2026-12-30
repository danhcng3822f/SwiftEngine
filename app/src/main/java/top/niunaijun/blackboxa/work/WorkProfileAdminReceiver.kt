package top.niunaijun.blackboxa.work

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log

class WorkProfileAdminReceiver : DeviceAdminReceiver() {

    companion object {
        private const val TAG = "WorkProfileAdminRcv"

        fun getComponentName(context: Context): ComponentName {
            return ComponentName(context.applicationContext, WorkProfileAdminReceiver::class.java)
        }
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        Log.i(TAG, "onProfileProvisioningComplete received")
        WorkProfileSetup.finalizeProfileSetup(context)
    }

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        if (WorkProfileSetup.isProfileOwner(context)) {
            WorkProfileSetup.finalizeProfileSetup(context)
        }
    }
}
