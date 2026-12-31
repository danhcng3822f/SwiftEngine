package top.niunaijun.blackboxa.work

import android.os.Parcel
import android.os.ResultReceiver
import top.niunaijun.blackboxa.BuildConfig

object WorkProfileContract {
    const val ACTION_WORK_COMMAND = BuildConfig.APPLICATION_ID + ".action.WORK_PROFILE_COMMAND"
    const val PERMISSION_WORK_BRIDGE = BuildConfig.APPLICATION_ID + ".permission.WORK_BRIDGE"
    const val FILE_PROVIDER_AUTHORITY = BuildConfig.APPLICATION_ID + ".workfileprovider"

    const val EXTRA_COMMAND = "swift_work_command"
    const val EXTRA_PACKAGE_NAME = "swift_work_package"
    const val EXTRA_APK_PATHS = "swift_work_apk_paths"
    const val EXTRA_RESULT_RECEIVER = "swift_work_result_receiver"
    const val EXTRA_FREEZE = "swift_work_freeze"

    const val CMD_PING = "ping"
    const val CMD_CLONE_APP = "clone_app"
    const val CMD_INSTALL_APK = "install_apk"
    const val CMD_UNINSTALL_APP = "uninstall_app"
    const val CMD_SET_HIDDEN = "set_hidden"
    const val CMD_LIST_WORK_APPS = "list_work_apps"
    const val CMD_OPEN_PLAY_STORE = "open_play_store"
    const val CMD_ADD_GOOGLE_ACCOUNT = "add_google_account"
    const val CMD_OPEN_PLAY_GAMES = "open_play_games"
    const val CMD_ENABLE_GMS = "enable_gms"
    const val CMD_WIPE_PROFILE = "wipe_profile"

    const val RESULT_OK = 1
    const val RESULT_ERROR = 0

    const val KEY_OK = "ok"
    const val KEY_MSG = "msg"
    const val KEY_DATA_JSON = "data_json"

    val ESSENTIAL_GOOGLE_PACKAGES = listOf(
        "com.google.android.gsf",
        "com.google.android.gms",
        "com.android.vending",
        "com.google.android.play.games",
        "com.android.chrome",
        "com.google.android.webview",
    )

    /**
     * Converts a local ResultReceiver subclass into a framework-class ResultReceiver
     * backed by the same IBinder so it unparcels cleanly across Android user profiles.
     */
    fun ResultReceiver.toIpcParcelable(): ResultReceiver {
        val parcel = Parcel.obtain()
        return try {
            writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            ResultReceiver.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }
}
