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
import com.RobinNotBad.BiliClient.api.BgmApi
import com.RobinNotBad.BiliClient.model.BgmSubject
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * 番剧首页：bgm.tv 评分排行榜。
 *
 * 数据来自 `BgmApi.ranking`（一次 20 条，触底续拉）。点卡片进详情页。
 * 「搜索」在菜单里，「番剧源管理」在设置页和搜索页里，首页不再放这两个入口。
 */
class AnimeHomeActivity : InstanceActivity() {

    private lateinit var recycler: RecyclerView
    private lateinit var statusTip: TextView
    private var adapter: AnimeCardAdapter? = null
    private val list = ArrayList<BgmSubject>()

    /** 正在请求时不能重复发（触底会被连续触发好几次）。 */
    private var loading = false
    private var hasNext = true
    private var total = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asyncInflate(R.layout.activity_anime_home) { _, _ ->
            recycler = findViewById(R.id.recyclerView)
            statusTip = findViewById(R.id.statusTip)
            recycler.layoutManager = LinearLayoutManager(this)
            adapter = AnimeCardAdapter(this, list) { subject -> openDetail(subject) }
            recycler.adapter = adapter
            // 点提示条重试：加载失败 / 已到底时，这一行就是唯一的手动入口（没有下拉刷新）。
            statusTip.setOnClickListener { if (!loading) loadPage(reset = true) }
            recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    // dy <= 0 不触发：往回滚不该再请求
                    if (dy <= 0) return
                    val manager = rv.layoutManager as? LinearLayoutManager ?: return
                    if (manager.itemCount == 0) return
                    if (manager.findLastVisibleItemPosition() >= manager.itemCount - 3) loadPage(reset = false)
                }
            })
            loadPage(reset = true)
        }
    }

    override fun onResume() {
        super.onResume()
        // 从详情页追番/取消追番回来，卡片上的「在看/想看」标签要跟着变
        if (::statusTip.isInitialized) adapter?.notifyDataSetChanged()
    }

    /**
     * 拉一页排行榜。
     *
     * @param reset true 表示从第一页重来（首次进入、失败重试），false 表示续拉下一页
     */
    private fun loadPage(reset: Boolean) {
        if (!::statusTip.isInitialized || loading) return
        if (!reset && !hasNext) return
        loading = true
        val offset = if (reset) 0 else list.size
        statusTip.visibility = View.VISIBLE
        statusTip.text = if (reset && list.isEmpty()) getString(R.string.anime_home_loading) else
            getString(R.string.anime_home_loading_more)
        CenterThreadPool.run {
            try {
                val page = BgmApi.ranking(offset)
                runOnUiThread {
                    loading = false
                    if (reset) list.clear()
                    list.addAll(page.items)
                    hasNext = page.hasNext
                    total = page.total
                    adapter?.notifyDataSetChanged()
                    renderTip()
                }
            } catch (e: Exception) {
                Logu.e("AnimeHome", "排行榜加载失败：" + e.message)
                runOnUiThread {
                    loading = false
                    statusTip.text = if (list.isEmpty())
                        getString(R.string.anime_home_failed, e.message ?: "")
                    else
                        getString(R.string.anime_home_failed_more)
                    statusTip.visibility = View.VISIBLE
                    if (reset && list.isEmpty()) MsgUtil.showMsg(getString(R.string.anime_home_failed_toast))
                }
            }
        }
    }

    /** 列表下方的状态行：正常时显示「Bangumi 评分排行 · 共 N 部」，到底了提示一句。 */
    private fun renderTip() {
        statusTip.visibility = View.VISIBLE
        statusTip.text = when {
            list.isEmpty() -> getString(R.string.anime_home_empty)
            !hasNext -> getString(R.string.anime_home_end, list.size)
            else -> getString(R.string.anime_home_rank_tip, total)
        }
    }

    private fun openDetail(subject: BgmSubject) {
        val intent = Intent(this, AnimeDetailActivity::class.java)
        intent.putExtra("subjectId", subject.id)
        intent.putExtra("title", subject.displayName)
        startActivity(intent)
    }
}
