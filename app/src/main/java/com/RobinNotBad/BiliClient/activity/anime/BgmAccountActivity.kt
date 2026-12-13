package com.RobinNotBad.BiliClient.activity.anime

import android.content.Intent
import android.os.Bundle
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.util.BgmAccount
import com.RobinNotBad.BiliClient.util.BgmSync
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * Bangumi 账号页：登录 / 退出登录、展示账号信息、把收藏同步到本地追番。
 *
 * 登录本身在 [BgmLoginActivity]（WebView 网页登录），这里只负责状态展示与同步入口。
 */
class BgmAccountActivity : BaseActivity() {

    private lateinit var avatar: ImageView
    private lateinit var accountText: TextView
    private lateinit var statusTip: TextView
    private lateinit var btnLogin: TextView
    private lateinit var btnSync: TextView

    private val loginLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refreshAccount()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asyncInflate(R.layout.activity_anime_account) { _, _ ->
            avatar = findViewById(R.id.img_avatar)
            accountText = findViewById(R.id.text_account)
            statusTip = findViewById(R.id.statusTip)
            btnLogin = findViewById(R.id.btn_login)
            btnSync = findViewById(R.id.btn_sync)

            btnLogin.setOnClickListener { onLoginClicked() }
            btnSync.setOnClickListener { syncCollections() }
            refreshAccount()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::accountText.isInitialized) refreshAccount()
    }

    private fun refreshAccount() {
        if (!::accountText.isInitialized) return
        val acc = BgmAccount.load()
        if (acc == null) {
            avatar.setImageDrawable(GlideUtil.placeholderDrawable(this, R.mipmap.placeholder))
            accountText.text = getString(R.string.anime_not_logged_in)
            btnLogin.text = getString(R.string.anime_login_action)
            btnSync.visibility = TextView.GONE
            statusTip.text = ""
            return
        }
        GlideUtil.requestRound(avatar, acc.avatar, R.mipmap.placeholder)
        accountText.text = getString(
            R.string.anime_logged_in_fmt,
            acc.nickname.ifEmpty { acc.username.ifEmpty { acc.uid.toString() } },
            acc.uid
        )
        btnLogin.text = getString(R.string.anime_logout_action)
        btnSync.visibility = TextView.VISIBLE
        statusTip.text = getString(R.string.anime_account_entry_desc)
    }

    private fun onLoginClicked() {
        if (BgmAccount.isLoggedIn()) {
            BgmAccount.clear()
            MsgUtil.showMsg(getString(R.string.anime_logout_done))
            refreshAccount()
            return
        }
        loginLauncher.launch(Intent(this, BgmLoginActivity::class.java))
    }

    /** 拉 v0 收藏列表，按 subjectId 合并进本地追番（服务器状态覆盖本地同条目状态）。 */
    private fun syncCollections() {
        if (!BgmAccount.isLoggedIn()) {
            MsgUtil.showMsg(getString(R.string.anime_sync_need_login))
            return
        }
        statusTip.text = getString(R.string.anime_sync_running)
        CenterThreadPool.run {
            try {
                val count = BgmSync.pullCollections()
                runOnUiThread {
                    statusTip.text = getString(R.string.anime_sync_done, count)
                    MsgUtil.showMsg(getString(R.string.anime_sync_done, count))
                }
            } catch (e: Exception) {
                Logu.e("BgmAccount", "同步收藏失败：" + e.message)
                runOnUiThread {
                    statusTip.text = getString(R.string.anime_sync_failed, e.message ?: "")
                    MsgUtil.showMsg(getString(R.string.anime_sync_failed, e.message ?: ""))
                }
            }
        }
    }
}
