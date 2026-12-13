package com.RobinNotBad.BiliClient.activity.anime

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.api.BgmApi
import com.RobinNotBad.BiliClient.model.BgmComment
import com.RobinNotBad.BiliClient.util.BgmAccount
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * 番剧吐槽页（详情页右滑进入）。
 *
 * 吐槽没有公开 API：用 [BgmApi.comments] 解析 `bgm.tv/subject/{id}/comments` 的 HTML。
 * 该页在 bgm.tv 主站，**没有反代**，网络打不开主站时给出「需要联网工具」的提示。
 */
class AnimeCommentActivity : BaseActivity() {

    private lateinit var statusTip: TextView
    private lateinit var recycler: RecyclerView
    private var adapter: CommentAdapter? = null
    private val items = ArrayList<BgmComment>()

    private var subjectId: Long = 0L
    private var title: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        subjectId = intent.getLongExtra("subjectId", 0L)
        title = intent.getStringExtra("title") ?: ""
        asyncInflate(R.layout.activity_anime_comment) { _, _ ->
            statusTip = findViewById(R.id.statusTip)
            recycler = findViewById(R.id.recyclerView)
            recycler.layoutManager = LinearLayoutManager(this)
            adapter = CommentAdapter(items)
            recycler.adapter = adapter
            if (title.isNotEmpty()) setPageName(title)
            if (subjectId <= 0L) {
                MsgUtil.showMsg("番剧条目无效")
                finish()
                return@asyncInflate
            }
            load()
        }
    }

    private fun load() {
        statusTip.text = getString(R.string.anime_comment_loading)
        CenterThreadPool.run {
            try {
                val list = BgmApi.comments(subjectId, BgmAccount.load()?.cookie)
                runOnUiThread {
                    items.clear()
                    items.addAll(list)
                    adapter?.notifyDataSetChanged()
                    statusTip.text = if (items.isEmpty())
                        getString(R.string.anime_comment_empty)
                    else
                        getString(R.string.anime_comment_count, items.size)
                }
            } catch (e: Exception) {
                Logu.e("AnimeComment", "加载吐槽失败：" + e.message)
                runOnUiThread {
                    statusTip.text = getString(R.string.anime_comment_need_network)
                    MsgUtil.showMsg(getString(R.string.anime_comment_failed, e.message ?: ""))
                }
            }
        }
    }

    private class CommentAdapter(private val data: List<BgmComment>) :
        RecyclerView.Adapter<CommentAdapter.Holder>() {

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val avatar: ImageView = view.findViewById(R.id.img_avatar)
            val name: TextView = view.findViewById(R.id.text_name)
            val stars: TextView = view.findViewById(R.id.text_stars)
            val date: TextView = view.findViewById(R.id.text_date)
            val content: TextView = view.findViewById(R.id.text_content)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.cell_anime_comment, parent, false))

        override fun getItemCount(): Int = data.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = data[position]
            holder.name.text = item.username
            holder.date.text = item.date
            holder.stars.text = if (item.stars > 0) "★".repeat(item.stars) else ""
            holder.content.text = item.text
            GlideUtil.requestRound(holder.avatar, item.avatar, R.mipmap.placeholder)
        }
    }
}
