package com.RobinNotBad.BiliClient.activity.anime

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.api.BgmApi
import com.RobinNotBad.BiliClient.model.BgmEpisode
import com.RobinNotBad.BiliClient.model.BgmSubject
import com.RobinNotBad.BiliClient.model.FollowItem
import com.RobinNotBad.BiliClient.util.BgmAccount
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FollowStore
import com.RobinNotBad.BiliClient.util.GlideUtil
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * 番剧详情页：Bangumi 条目信息 + 封面 + 剧集列表，支持追番（状态写回 Bangumi）、
 * 点剧集进选源、右滑看吐槽。
 */
class AnimeDetailActivity : BaseActivity() {

    private var subjectId: Long = 0L
    private var displayTitle: String = ""
    private var subject: BgmSubject? = null

    private val episodes = ArrayList<BgmEpisode>()
    private var episodeAdapter: EpisodeAdapter? = null
    private lateinit var episodeTip: TextView

    /**
     * 右滑打开吐槽页的判定状态。
     *
     * 不用 GestureDetector：它在不同 SDK 里的 onFling 签名会让覆写不稳定；也不挂在 ScrollView 的
     * OnTouchListener 上——手势一旦被子 View（剧集网格 / 滚动内容）消费，监听器就收不到后续事件，
     * 这就是之前「右滑没反应」的原因。放在 Activity.dispatchTouchEvent 里观察原始事件最可靠：
     * 只读不拦截，子 View 的点击、滚动都不受影响。
     */
    private var swipeDownX = 0f
    private var swipeDownY = 0f
    private var swipeDownAt = 0L

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        subjectId = intent.getLongExtra("subjectId", 0L)
        displayTitle = intent.getStringExtra("title") ?: ""

        asyncInflate(R.layout.activity_anime_detail) { _, _ ->
            episodeTip = findViewById(R.id.text_episode_tip)
            val recycler = findViewById<RecyclerView>(R.id.recycler_episodes)
            recycler.layoutManager = GridLayoutManager(this, 4)
            recycler.isNestedScrollingEnabled = false
            episodeAdapter = EpisodeAdapter(episodes) { ep -> openSource(ep.sort.toInt()) }
            recycler.adapter = episodeAdapter

            findViewById<TextView>(R.id.btn_source).setOnClickListener { openSource(0) }
            findViewById<TextView>(R.id.btn_comment).setOnClickListener { openComments() }
            findViewById<TextView>(R.id.btn_follow).setOnClickListener { cycleFollow() }
            setFollowButton()

            if (subjectId <= 0L) {
                MsgUtil.showMsg(getString(R.string.anime_detail_episodes_failed))
                finish()
                return@asyncInflate
            }

            loadDetail()
            loadEpisodes()
        }
    }

    /**
     * 「从右往左滑」进吐槽页：横向位移占主导（|dx| > 纵向 2 倍）、位移足够长、
     * 且不是慢速拖拽时触发。参照 SwipePageLayout 的判定思路（它判的是反向的边缘退出），
     * 这里不改动页面位置，只做「手势 → 打开评论区」，所以不会和剧集网格的点击/滚动打架。
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeDownX = ev.x
                swipeDownY = ev.y
                swipeDownAt = SystemClock.elapsedRealtime()
            }
            MotionEvent.ACTION_UP -> {
                val dx = ev.x - swipeDownX
                val dy = ev.y - swipeDownY
                val elapsed = SystemClock.elapsedRealtime() - swipeDownAt
                if (-dx > SWIPE_MIN_DX && -dx > Math.abs(dy) * 2f && elapsed < SWIPE_MAX_MS) {
                    openComments()
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        if (subjectId > 0L && ::episodeTip.isInitialized) setFollowButton()
    }

    private fun loadDetail() {
        CenterThreadPool.run {
            try {
                val s = BgmApi.subject(subjectId)
                runOnUiThread {
                    subject = s
                    setPageName(s.displayName)
                    findViewById<TextView>(R.id.text_title).text = s.displayName
                    findViewById<TextView>(R.id.text_meta).text = buildMeta(s)
                    findViewById<TextView>(R.id.text_tags).text = s.tags.take(8).joinToString(" · ")
                    findViewById<TextView>(R.id.text_summary).text =
                        s.summary.replace(Regex("<[^>]+>"), "").trim()
                    GlideUtil.request(findViewById<ImageView>(R.id.img_cover), s.cover, R.mipmap.placeholder)
                }
            } catch (e: Exception) {
                Logu.e("AnimeDetail", "加载详情失败：" + e.message)
                runOnUiThread { MsgUtil.showMsg(getString(R.string.anime_detail_episodes_failed)) }
            }
        }
    }

    private fun loadEpisodes() {
        episodeTip.text = getString(R.string.anime_detail_episodes_loading)
        CenterThreadPool.run {
            try {
                val list = BgmApi.episodes(subjectId)
                runOnUiThread {
                    episodes.clear()
                    episodes.addAll(list)
                    episodeAdapter?.notifyDataSetChanged()
                    episodeTip.text = if (episodes.isEmpty())
                        getString(R.string.anime_detail_episodes_empty)
                    else ""
                }
            } catch (e: Exception) {
                Logu.e("AnimeDetail", "加载剧集失败：" + e.message)
                runOnUiThread { episodeTip.text = getString(R.string.anime_detail_episodes_failed) }
            }
        }
    }

    private fun buildMeta(s: BgmSubject): String {
        val parts = ArrayList<String>()
        if (s.score > 0) parts.add(getString(R.string.anime_score_fmt, s.score.toString()))
        if (s.rank in 1..9999) parts.add(getString(R.string.anime_rank_fmt, s.rank))
        if (s.eps > 0) parts.add("全${s.eps}话")
        if (s.date.isNotBlank()) parts.add(s.date)
        return parts.joinToString(" · ")
    }

    private fun cycleFollow() {
        val s = subject ?: return
        val current = FollowStore.statusOf(subjectId)
        val next = if (current in 1..4) current + 1 else if (current == 5) 1 else 1
        FollowStore.upsert(
            FollowItem(
                subjectId = subjectId,
                title = s.displayName,
                cover = s.cover,
                score = s.score,
                status = next,
                updatedAt = System.currentTimeMillis(),
            )
        )
        setFollowButton()
        pushFollow(next)
    }

    /** 登录后把状态写回 Bangumi；失败只提示，不改本地（下次同步还能拉回来）。 */
    private fun pushFollow(status: Int) {
        val acc = BgmAccount.load() ?: return
        CenterThreadPool.run {
            val ok = BgmApi.updateCollection(acc.cookie, subjectId, status)
            if (!ok) {
                Logu.w("AnimeDetail", "写回 Bangumi 追番状态失败")
                runOnUiThread {
                    MsgUtil.showMsg(getString(R.string.anime_follow_push_failed, "接口不可用"))
                }
            }
        }
    }

    private fun setFollowButton() {
        val status = FollowStore.statusOf(subjectId)
        val btn = findViewById<TextView>(R.id.btn_follow) ?: return
        btn.text = when (status) {
            1 -> getString(R.string.anime_follow_wish)
            2 -> getString(R.string.anime_follow_doing)
            3 -> getString(R.string.anime_follow_collect)
            4 -> getString(R.string.anime_follow_hold)
            5 -> getString(R.string.anime_follow_dropped)
            else -> getString(R.string.anime_follow_action)
        }
    }

    /** 打开选源页；[episode] 是 Bangumi 的播放顺序（1 起），0 表示不指定集数。 */
    private fun openSource(episode: Int) {
        if (subjectId <= 0L) return
        val intent = Intent(this, AnimeSourceActivity::class.java)
        intent.putExtra("subjectId", subjectId)
        intent.putExtra("title", subject?.displayName ?: displayTitle)
        // 中文源搜不到时用 Bangumi 原名再搜一次
        subject?.name?.takeIf { it.isNotBlank() }?.let { intent.putExtra("titleAlt", it) }
        if (episode > 0) {
            intent.putExtra("episode", episode)
            // 点剧集：自动按源优先级匹配，命中直接进播放器，不用手动选源
            intent.putExtra("auto", true)
        }
        startActivity(intent)
    }

    private fun openComments() {
        if (subjectId <= 0L) return
        val intent = Intent(this, AnimeCommentActivity::class.java)
        intent.putExtra("subjectId", subjectId)
        intent.putExtra("title", subject?.displayName ?: displayTitle)
        startActivity(intent)
    }

    private inner class EpisodeAdapter(
        private val data: List<BgmEpisode>,
        private val onClick: (BgmEpisode) -> Unit,
    ) : RecyclerView.Adapter<EpisodeAdapter.Holder>() {

        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val label: TextView = view.findViewById(R.id.text_episode)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.cell_anime_episode, parent, false))

        override fun getItemCount(): Int = data.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val ep = data[position]
            // 统一按集号显示：bgm 的 name_cn 常出现多条相同的「第1话」（SP / 本篇重名），
            // 用集号才能保证网格里每格唯一。
            holder.label.text = if (ep.sort > 0) {
                getString(R.string.anime_episode_fmt, ep.sort.toInt().toString())
            } else {
                ep.nameCn.ifBlank { ep.name }
            }
            holder.label.setOnClickListener { onClick(ep) }
        }
    }

    private companion object {
        /** 触发手势的最小横向位移（px），太小会和点按/轻微抖动混淆。 */
        const val SWIPE_MIN_DX = 110f

        /** 超过这个时长还滑过阈值，按「慢速拖拽」处理，不当作右滑手势。 */
        const val SWIPE_MAX_MS = 900L
    }
}
