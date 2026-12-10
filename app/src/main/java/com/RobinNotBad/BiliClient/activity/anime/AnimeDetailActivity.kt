package com.RobinNotBad.BiliClient.activity.anime

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.api.BgmApi
import com.RobinNotBad.BiliClient.model.BgmSubject
import com.RobinNotBad.BiliClient.model.FollowItem
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.FollowStore
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil

/**
 * 番剧详情页：展示 bgm.tv 条目信息，支持追番（点按轮换状态）与进入选源播放。
 */
class AnimeDetailActivity : BaseActivity() {

    private var subjectId: Long = 0L
    private var displayTitle: String = ""
    private var subject: BgmSubject? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        subjectId = intent.getLongExtra("subjectId", 0L)
        displayTitle = intent.getStringExtra("title") ?: ""

        asyncInflate(R.layout.activity_anime_detail) { _, _ ->
            findViewById<TextView>(R.id.btn_source).setOnClickListener { openSource() }
            findViewById<TextView>(R.id.btn_follow).setOnClickListener { cycleFollow() }
            setFollowButton()
            if (subjectId <= 0L) {
                MsgUtil.showMsg("番剧条目无效")
                finish()
                return@asyncInflate
            }
            loadDetail()
        }
    }

    private fun loadDetail() {
        CenterThreadPool.run {
            try {
                val s = BgmApi.subject(subjectId)
                runOnUiThread {
                    subject = s
                    findViewById<TextView>(R.id.text_title).text = s.displayName
                    findViewById<TextView>(R.id.text_meta).text = buildMeta(s)
                    findViewById<TextView>(R.id.text_tags).text = s.tags.take(8).joinToString(" · ")
                    findViewById<TextView>(R.id.text_summary).text =
                        s.summary.replace(Regex("<[^>]+>"), "").trim()
                }
            } catch (e: Exception) {
                Logu.e("AnimeDetail", "加载详情失败：" + e.message)
                runOnUiThread { MsgUtil.showMsg("加载番剧详情失败") }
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

    private fun openSource() {
        if (subjectId <= 0L) return
        val intent = Intent(this, AnimeSourceActivity::class.java)
        intent.putExtra("subjectId", subjectId)
        intent.putExtra("title", subject?.displayName ?: displayTitle)
        startActivity(intent)
    }
}
