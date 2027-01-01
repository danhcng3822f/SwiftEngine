package top.niunaijun.blackboxa.view.google

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import cbfg.rvadapter.RVAdapter
import com.afollestad.materialdialogs.MaterialDialog
import com.afollestad.materialdialogs.list.listItems
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.bean.GoogleAccountUserBean
import top.niunaijun.blackboxa.databinding.ActivityGoogleAccountBinding
import top.niunaijun.blackboxa.util.InjectionUtil
import top.niunaijun.blackboxa.util.inflate
import top.niunaijun.blackboxa.util.toast
import top.niunaijun.blackboxa.view.base.LoadingActivity
import top.niunaijun.blackboxa.view.gms.GmsManagerActivity


/**
 * Lists the Google accounts of every sandbox user and lets the user add or remove them.
 *
 * Accounts belong to the Android *user*, so this screen is per-user (one row per sandbox user),
 * not per cloned app — the same scope as GmsManagerActivity.
 */
class GoogleAccountActivity : LoadingActivity() {

    private lateinit var viewModel: GoogleAccountViewModel

    private lateinit var mAdapter: RVAdapter<GoogleAccountUserBean>

    private val viewBinding: ActivityGoogleAccountBinding by inflate()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(viewBinding.root)
        initToolbar(viewBinding.toolbarLayout.toolbar, R.string.google_account_manager, true)
        initViewModel()
        initRecyclerView()
    }

    override fun onResume() {
        super.onResume()
        // Reload on every resume. The Google sign-in UI runs inside the clone, so a newly added
        // account only becomes visible when the user comes back to this screen.
        showLoading()
        viewModel.loadUsers()
    }

    private fun initViewModel() {
        viewModel = ViewModelProvider(this, InjectionUtil.getGoogleAccountFactory())[GoogleAccountViewModel::class.java]

        viewModel.mUsersLiveData.observe(this) {
            hideLoading()
            mAdapter.setItems(it)
        }

        viewModel.mResultLiveData.observe(this) { result ->
            if (result == null) {
                return@observe
            }
            hideLoading()
            if (result.showDialog) {
                MaterialDialog(this).show {
                    title(R.string.google_account_manager)
                    message(text = result.msg)
                    positiveButton(R.string.done)
                }
            } else if (result.msg.isNotEmpty()) {
                toast(result.msg)
            }
            viewModel.loadUsers()
        }
    }

    private fun initRecyclerView() {
        mAdapter = RVAdapter<GoogleAccountUserBean>(this, GoogleAccountAdapter())
            .bind(viewBinding.recyclerView)
            .setItemClickListener { _, item, _ ->
                showAccounts(item)
            }
        viewBinding.recyclerView.layoutManager = LinearLayoutManager(this)
    }

    private fun showAccounts(user: GoogleAccountUserBean) {
        val accounts: List<CharSequence> = user.accounts.toList()
        MaterialDialog(this).show {
            title(text = user.userName)
            when {
                accounts.isNotEmpty() -> listItems(items = accounts) { _, index, _ ->
                    confirmRemove(user.userID, accounts[index].toString())
                }
                !user.isInstalledGms && !user.hasLimited -> message(R.string.google_account_need_gms)
                else -> message(R.string.google_account_none)
            }
            if (user.isInstalledGms || user.hasLimited) {
                positiveButton(if (user.isInstalledGms) R.string.google_account_play_store else R.string.google_account_limited) {
                    showLoading()
                    viewModel.openSandboxGoogle(user.userID)
                }
            } else {
                positiveButton(R.string.gms_manager) {
                    GmsManagerActivity.start(this@GoogleAccountActivity)
                }
            }
            if (user.isInstalledGms) {
                neutralButton(R.string.google_account_play_games) {
                    showLoading()
                    viewModel.openPlayGames(user.userID)
                }
            }
            negativeButton(R.string.cancel)
        }
    }

    private fun confirmRemove(userID: Int, accountName: String) {
        MaterialDialog(this).show {
            title(R.string.google_account_manager)
            message(text = getString(R.string.google_account_remove_hint, accountName))
            positiveButton(R.string.done) {
                showLoading()
                viewModel.removeAccount(userID, accountName)
            }
            negativeButton(R.string.cancel)
        }
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, GoogleAccountActivity::class.java))
        }
    }
}
