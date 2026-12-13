package com.RobinNotBad.BiliClient.activity.anime

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.activity.base.BaseActivity
import com.RobinNotBad.BiliClient.activity.player.PlayerActivity
import com.RobinNotBad.BiliClient.api.AnimeNet
import com.RobinNotBad.BiliClient.api.BilibiliDanmakuMatcher
import com.RobinNotBad.BiliClient.api.DanmakuSourceApi
import com.RobinNotBad.BiliClient.api.KazumiRuleEngine
import com.RobinNotBad.BiliClient.api.VideoSniffer
import com.RobinNotBad.BiliClient.model.KazumiEpisode
import com.RobinNotBad.BiliClient.model.KazumiRule
import com.RobinNotBad.BiliClient.model.KazumiSearchItem
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.KazumiRuleStore
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import java.io.File

/**
 * 番剧选源页：来源列表 → 该源搜索结果 → 剧集列表 → 嗅探直链并播放。
 *
 * 三态共用一个 RecyclerView；返回键逐级回退（RULES 再返回才关闭页面）。
 */
class AnimeSourceActivity : BaseActivity() {

    private enum class Mode { RULES, RESULTS, EPISODES }

    private class Row(val title: String, val subtitle: String, val onClick: () -> Unit)

    private lateinit var recycler: RecyclerView
    private lateinit var statusTip: TextView
    private val rows = ArrayList<Row>()
    private var adapter: RowAdapter? = null
    private var mode = Mode.RULES

    private var title: String = ""

    /** 从详情页带过来的目标集数（1 起）；0 表示不指定，只列全部剧集。 */
    private var targetEpisode: Int = 0
    private var rules: List<KazumiRule> = emptyList()

    private var currentRule: KazumiRule? = null
    private var currentResults: List<KazumiSearchItem> = emptyList()
    private var currentEpisodes: List<KazumiEpisode> = emptyList()
    private var currentRoadName: String = ""
    private var currentDetailUrl: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = intent.getStringExtra("title") ?: ""
        targetEpisode = intent.getIntExtra("episode", 0)
        asyncInflate(R.layout.activity_anime_source) { _, _ ->
            recycler = findViewById(R.id.recyclerView)
            statusTip = findViewById(R.id.statusTip)
            recycler.layoutManager = LinearLayoutManager(this)
            adapter = RowAdapter(rows)
            recycler.adapter = adapter
            rules = KazumiRuleStore.load()
            showRules()
        }
    }

    private fun setTip(text: String?) {
        if (text.isNullOrEmpty()) {
            statusTip.visibility = View.GONE
        } else {
            statusTip.text = text
            statusTip.visibility = View.VISIBLE
        }
    }

    private fun replaceRows(newRows: List<Row>) {
        rows.clear()
        rows.addAll(newRows)
        adapter?.notifyDataSetChanged()
    }

    private fun showRules() {
        mode = Mode.RULES
        if (rules.isEmpty()) {
            setTip(getString(R.string.anime_source_no_rules))
            replaceRows(emptyList())
            return
        }
        setTip("共 ${rules.size} 个番剧源，选择一个检索「$title」")
        replaceRows(rules.map { rule ->
            Row(rule.name, if (rule.deprecated) "已废弃 · ${rule.version}" else "v${rule.version}") {
                searchWithRule(rule)
            }
        })
    }

    private fun searchWithRule(rule: KazumiRule) {
        currentRule = rule
        setTip(getString(R.string.anime_play_loading))
        replaceRows(emptyList())
        CenterThreadPool.run {
            try {
                val results = KazumiRuleEngine.search(rule, title)
                runOnUiThread {
                    currentResults = results
                    mode = Mode.RESULTS
                    if (results.isEmpty()) {
                        setTip(getString(R.string.anime_source_empty))
                    } else {
                        setTip("「${rule.name}」搜到 ${results.size} 个结果")
                    }
                    replaceRows(results.map { item ->
                        Row(item.title, item.url) { loadEpisodes(rule, item) }
                    })
                }
            } catch (e: Exception) {
                Logu.e("AnimeSource", "搜索失败：" + e.message)
                runOnUiThread {
                    setTip(getString(R.string.anime_source_empty))
                    MsgUtil.showMsg(getString(R.string.anime_source_empty))
                }
            }
        }
    }

    private fun loadEpisodes(rule: KazumiRule, item: KazumiSearchItem) {
        currentDetailUrl = item.url
        setTip(getString(R.string.anime_play_loading))
        replaceRows(emptyList())
        CenterThreadPool.run {
            try {
                val roads = KazumiRuleEngine.episodes(rule, item.url)
                runOnUiThread {
                    mode = Mode.EPISODES
                    val eps = ArrayList<Row>()
                    val flat = ArrayList<KazumiEpisode>()
                    for (road in roads) {
                        for (ep in road.episodes) {
                            flat.add(ep)
                            eps.add(Row(ep.title, road.name) { playEpisode(rule, ep) })
                        }
                    }
                    if (eps.isEmpty()) {
                        setTip(getString(R.string.anime_episode_empty))
                    } else {
                        setTip("共 ${eps.size} 集，点击播放")
                    }
                    replaceRows(eps)

                    // 详情页点了某一集：源里能对上号就直接播那一集，不再让用户自己翻
                    if (targetEpisode > 0) {
                        val wanted = targetEpisode
                        val matched = flat.firstOrNull { parseEpisodeNumber(it.title) == wanted }
                        if (matched != null) {
                            setTip(getString(R.string.anime_episode_source_tip, wanted))
                            playEpisode(rule, matched)
                        }
                    }
                }
            } catch (e: Exception) {
                Logu.e("AnimeSource", "选集失败：" + e.message)
                runOnUiThread {
                    setTip(getString(R.string.anime_episode_empty))
                    MsgUtil.showMsg(getString(R.string.anime_episode_empty))
                }
            }
        }
    }

    private fun playEpisode(rule: KazumiRule, episode: KazumiEpisode) {
        setTip(getString(R.string.anime_play_loading))
        CenterThreadPool.run {
            try {
                val result = VideoSniffer.resolvePlayUrl(episode.url, rule.headers)
                val danmakuPath = tryFetchDanmaku(rule, episode)
                runOnUiThread {
                    setTip(null)
                    val intent = Intent(this, PlayerActivity::class.java)
                    intent.putExtra("url", result.url)
                    intent.putExtra("title", episode.title)
                    intent.putExtra("danmaku", danmakuPath ?: "")
                    // 采集站 CDN 基本都做防盗链：缺 Referer → 403 → IJK 报 -10000。
                    // 播放器的 PlayerRequestPolicy 对「第三方片源」只认这两个 extra。
                    intent.putExtra("third_party_referer", result.referer)
                    intent.putExtra(
                        "third_party_user_agent",
                        rule.userAgent.ifBlank { AnimeNet.DEFAULT_UA }
                    )
                    startActivity(intent)
                }
            } catch (e: Exception) {
                Logu.e("AnimeSource", "解析播放失败：" + e.message)
                runOnUiThread {
                    setTip(null)
                    MsgUtil.showMsg(getString(R.string.anime_play_failed, e.message ?: ""))
                }
            }
        }
    }

    /**
     * 取弹幕：先试弹弹play（需要 AppId，多数公开环境会 403），失败再退回 B 站番剧弹幕 XML。
     * 两路都失败返回 null，不影响播放。
     */
    private fun tryFetchDanmaku(rule: KazumiRule, episode: KazumiEpisode): String? {
        val epNum = parseEpisodeNumber(episode.title)
        val fromDandan = tryDandanDanmaku(epNum)
        if (fromDandan != null) return fromDandan
        return tryBilibiliDanmaku(epNum)
    }

    /** 弹弹play 弹幕：拉到后落成 B 站 XML 缓存文件。 */
    private fun tryDandanDanmaku(epNum: Int): String? {
        if (epNum <= 0) return null
        return try {
            val candidates = DanmakuSourceApi.search(title, epNum)
            val first = candidates.firstOrNull() ?: return null
            val comments = DanmakuSourceApi.comments(first.id)
            if (comments.isEmpty()) return null
            val xml = DanmakuSourceApi.toBiliXml(comments)
            val dir = File(cacheDir, "anime_danmaku")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "ep_${first.id}.xml")
            file.writeText(xml)
            file.absolutePath
        } catch (e: Exception) {
            Logu.w("AnimeSource", "弹弹play 弹幕获取失败（不影响播放）：" + e.message)
            null
        }
    }

    /** B 站番剧弹幕：按标题+集号匹配到 cid，返回弹幕 XML 地址。 */
    private fun tryBilibiliDanmaku(epNum: Int): String? {
        return try {
            val url = BilibiliDanmakuMatcher.findDanmakuXmlUrl(title, epNum)
            Logu.d("AnimeSource", "B 站弹幕匹配结果：$url")
            url
        } catch (e: Exception) {
            Logu.w("AnimeSource", "B 站弹幕匹配失败（不影响播放）：" + e.message)
            null
        }
    }

    /** 从「第N集 / 第N话 / Ep.N」里抠出集号。 */
    private fun parseEpisodeNumber(text: String): Int {
        val m = Regex("""(\d+)""").find(text) ?: return 0
        return m.groupValues[1].toIntOrNull() ?: 0
    }

    override fun onBackPressed() {
        when (mode) {
            Mode.RULES -> super.onBackPressed()
            Mode.RESULTS -> {
                showRules()
            }
            Mode.EPISODES -> {
                val results = currentResults
                if (results.isEmpty()) {
                    showRules()
                } else {
                    mode = Mode.RESULTS
                    setTip("「${currentRule?.name}」搜到 ${results.size} 个结果")
                    replaceRows(results.map { item ->
                        Row(item.title, item.url) { loadEpisodes(currentRule!!, item) }
                    })
                }
            }
        }
    }

    private class RowAdapter(private val data: List<Row>) : RecyclerView.Adapter<RowAdapter.Holder>() {
        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(R.id.text_row_title)
            val subtitle: TextView = view.findViewById(R.id.text_row_subtitle)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.cell_anime_row, parent, false))

        override fun getItemCount(): Int = data.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val row = data[position]
            holder.title.text = row.title
            holder.subtitle.text = row.subtitle
            holder.itemView.setOnClickListener { row.onClick() }
        }
    }
}
