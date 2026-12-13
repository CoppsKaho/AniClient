package com.RobinNotBad.BiliClient.activity.anime

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.adapter.AnimeCardAdapter
import com.RobinNotBad.BiliClient.model.BgmSubject
import com.RobinNotBad.BiliClient.util.FollowStore

/**
 * 我的追番（菜单项「追番」）。
 *
 * 数据来自本地 [FollowStore]，不联网；点卡片进详情页。原先这段挂在番剧首页，
 * 首页改成排行榜后单独成页，避免两件事挤在一屏。
 */
class AnimeFollowActivity : InstanceActivity() {

    private lateinit var statusTip: TextView
    private var adapter: AnimeCardAdapter? = null
    private val list = ArrayList<BgmSubject>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asyncInflate(R.layout.activity_anime_follow) { _, _ ->
            statusTip = findViewById(R.id.statusTip)
            val recycler = findViewById<RecyclerView>(R.id.recyclerView)
            recycler.layoutManager = LinearLayoutManager(this)
            adapter = AnimeCardAdapter(this, list) { subject -> openDetail(subject) }
            recycler.adapter = adapter
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
        // onResume 可能早于异步布局完成（statusTip 未初始化 → refresh 直接 return），
        // 所以 onCreate 的 inflate 回调里也会补一次。
        refresh()
    }

    private fun refresh() {
        if (!::statusTip.isInitialized) return
        val follows = FollowStore.load()
        list.clear()
        for (f in follows) {
            list.add(
                BgmSubject(
                    id = f.subjectId,
                    name = f.title,
                    nameCn = f.title,
                    summary = "",
                    cover = f.cover,
                    score = f.score,
                    rank = 0,
                    ratingTotal = 0,
                    eps = 0,
                    date = "",
                    tags = emptyList(),
                )
            )
        }
        adapter?.notifyDataSetChanged()
        statusTip.text = if (list.isEmpty())
            getString(R.string.anime_follow_empty)
        else
            getString(R.string.anime_follow_count, list.size)
    }

    private fun openDetail(subject: BgmSubject) {
        val intent = Intent(this, AnimeDetailActivity::class.java)
        intent.putExtra("subjectId", subject.id)
        intent.putExtra("title", subject.displayName)
        startActivity(intent)
    }
}
