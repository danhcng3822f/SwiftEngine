package top.niunaijun.blackboxa.view.google

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import top.niunaijun.blackboxa.data.GoogleAccountRepository


class GoogleAccountFactory(private val repo: GoogleAccountRepository) :
    ViewModelProvider.NewInstanceFactory() {

    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return GoogleAccountViewModel(repo) as T
    }
}
