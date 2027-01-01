package top.niunaijun.blackboxa.view.google

import android.view.View
import android.view.ViewGroup
import cbfg.rvadapter.RVHolder
import cbfg.rvadapter.RVHolderFactory
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.bean.GoogleAccountUserBean
import top.niunaijun.blackboxa.databinding.ItemGoogleAccountBinding
import top.niunaijun.blackboxa.util.getString


class GoogleAccountAdapter : RVHolderFactory() {

    override fun createViewHolder(parent: ViewGroup?, viewType: Int, item: Any): RVHolder<out Any> {
        return UserVH(inflate(R.layout.item_google_account, parent))
    }


    class UserVH(itemView: View) : RVHolder<GoogleAccountUserBean>(itemView) {

        private val binding = ItemGoogleAccountBinding.bind(itemView)

        override fun setContent(item: GoogleAccountUserBean, isSelected: Boolean, payload: Any?) {
            binding.tvTitle.text = item.userName
            binding.tvSummary.text = when {
                item.accounts.isNotEmpty() ->
                    getString(R.string.google_account_count, item.accounts.size.toString())
                !item.isInstalledGms && !item.hasLimited -> getString(R.string.google_account_need_gms)
                else -> getString(R.string.google_account_none)
            }
        }
    }
}
