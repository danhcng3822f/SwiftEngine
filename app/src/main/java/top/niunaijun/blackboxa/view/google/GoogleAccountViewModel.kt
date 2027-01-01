package top.niunaijun.blackboxa.view.google

import androidx.lifecycle.MutableLiveData
import top.niunaijun.blackboxa.bean.GoogleAccountResultBean
import top.niunaijun.blackboxa.bean.GoogleAccountUserBean
import top.niunaijun.blackboxa.data.GoogleAccountRepository
import top.niunaijun.blackboxa.view.base.BaseViewModel


class GoogleAccountViewModel(private val mRepo: GoogleAccountRepository) : BaseViewModel() {

    val mUsersLiveData = MutableLiveData<List<GoogleAccountUserBean>>()

    val mResultLiveData = MutableLiveData<GoogleAccountResultBean>()

    fun loadUsers() {
        launchOnUI {
            mRepo.getUsers(mUsersLiveData)
        }
    }

    fun openSandboxGoogle(userID: Int) {
        launchOnUI {
            mResultLiveData.postValue(mRepo.openSandboxGoogle(userID))
        }
    }

    fun removeAccount(userID: Int, accountName: String) {
        launchOnUI {
            mRepo.removeAccount(userID, accountName, mResultLiveData)
        }
    }

    fun openPlayGames(userID: Int) {
        launchOnUI {
            mRepo.openPlayGames(userID, mResultLiveData)
        }
    }
}
