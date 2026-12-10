package com.RobinNotBad.BiliClient.activity.anime

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.InstanceActivity
import com.RobinNotBad.BiliClient.adapter.AnimeCardAdapter
import com.RobinNotBad.BiliClient.model.BgmSubject
import com.RobinNotBad.BiliClient.util.FollowStore

/**
 * 番剧首页：搜索 / 源管理入口 + 我的追番列表。
 *
 * 追番数据来自本地 [FollowStore]，点卡片进详情页。
 */
class AnimeHomeActivity : InstanceActivity() {

    private lateinit var recycler: RecyclerView
    private lateinit var statusTip: TextView
    private var adapter: AnimeCardAdapter? = null
    private val list = ArrayList<BgmSubject>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asyncInflate(R.layout.activity_anime_home) { _, _ ->
            recycler = findViewById(R.id.recyclerView)
            statusTip = findViewById(R.id.statusTip)
            recycler.layoutManager = LinearLayoutManager(this)
            adapter = AnimeCardAdapter(this, list) { subject -> openDetail(subject) }
            recycler.adapter = adapter
            findViewById<TextView>(R.id.btn_search).setOnClickListener {
                startActivity(Intent(this, AnimeSearchActivity::class.java))
            }
            findViewById<TextView>(R.id.btn_rules).setOnClickListener {
                startActivity(Intent(this, AnimeRuleActivity::class.java))
            }
            // onResume 可能早于异步布局完成（::statusTip 未初始化 → refresh 直接 return），
            // 所以在布局装好后再补一次，保证首屏能显示「我的追番」或空状态提示。
            refresh()
        }
    }

    override fun onResume() {
        super.onResume()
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
        if (list.isEmpty()) {
            statusTip.text = "还没有追番。点「搜索」找番剧，进详情页点「追番」。"
        } else {
            statusTip.text = "我的追番（${list.size}）"
        }
        statusTip.visibility = View.VISIBLE
    }

    private fun openDetail(subject: BgmSubject) {
        val intent = Intent(this, AnimeDetailActivity::class.java)
        intent.putExtra("subjectId", subject.id)
        intent.putExtra("title", subject.displayName)
        startActivity(intent)
    }
}
