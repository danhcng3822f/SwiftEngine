package top.niunaijun.blackboxa.bean


data class GoogleAccountUserBean(
    val userID: Int,
    val userName: String,
    val isInstalledGms: Boolean,
    val accounts: List<String>,
    val hasLimited: Boolean
)


data class GoogleAccountResultBean(
    val success: Boolean,
    val msg: String,
    val showDialog: Boolean = true
)
