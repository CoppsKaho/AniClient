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
import com.RobinNotBad.BiliClient.api.AnimekoApiEngine
import com.RobinNotBad.BiliClient.api.AnimekoRuleEngine
import com.RobinNotBad.BiliClient.api.BilibiliDanmakuMatcher
import com.RobinNotBad.BiliClient.api.DanmakuSourceApi
import com.RobinNotBad.BiliClient.api.KazumiRuleEngine
import com.RobinNotBad.BiliClient.api.VideoSniffer
import com.RobinNotBad.BiliClient.model.AnimekoRule
import com.RobinNotBad.BiliClient.model.KazumiEpisode
import com.RobinNotBad.BiliClient.model.KazumiRoad
import com.RobinNotBad.BiliClient.model.KazumiRule
import com.RobinNotBad.BiliClient.model.KazumiSearchItem
import com.RobinNotBad.BiliClient.util.AnimekoDefaultSources
import com.RobinNotBad.BiliClient.util.AnimekoRuleStore
import com.RobinNotBad.BiliClient.util.AnimekoSubscriptionRefresher
import com.RobinNotBad.BiliClient.util.AnimekoSubscriptionStore
import com.RobinNotBad.BiliClient.util.CenterThreadPool
import com.RobinNotBad.BiliClient.util.KazumiRuleStore
import com.RobinNotBad.BiliClient.util.Logu
import com.RobinNotBad.BiliClient.util.MsgUtil
import java.io.File

/**
 * 番剧选源页：来源列表 → 该源搜索结果 → 剧集列表 → 嗅探直链并播放。
 *
 * 两种源混排：Kazumi（XPath 规则）和 Animeko（CSS / JSONPath 数据源）。
 * 三态共用一个 RecyclerView；返回键逐级回退（RULES 再返回才关闭页面）。
 */
class AnimeSourceActivity : BaseActivity() {

    private enum class Mode { RULES, RESULTS, EPISODES }

    /** 选源页里的一条「源」：Kazumi 规则或 Animeko 数据源。 */
    private sealed class Source {
        abstract val name: String

        /** 列表副标题：带来源类型，方便区分。 */
        abstract val subtitle: String

        data class Kazumi(val rule: KazumiRule) : Source() {
            override val name: String get() = rule.name
            override val subtitle: String
                get() = if (rule.deprecated) {
                    "Kazumi · " + com.RobinNotBad.BiliClient.BiliTerminal.context!!
                        .getString(R.string.anime_source_deprecated, rule.version)
                } else {
                    "Kazumi · v${rule.version}"
                }
        }

        data class Animeko(val rule: AnimekoRule) : Source() {
            override val name: String get() = rule.name
            override val subtitle: String
                get() = "Animeko · " + com.RobinNotBad.BiliClient.BiliTerminal.context!!
                    .getString(R.string.anime_rule_priority, rule.tier)
        }
    }

    private class Row(val title: String, val subtitle: String, val onClick: () -> Unit)

    private lateinit var recycler: RecyclerView
    private lateinit var statusTip: TextView
    private val rows = ArrayList<Row>()
    private var adapter: RowAdapter? = null
    private var mode = Mode.RULES

    private var title: String = ""

    /** 从详情页带过来的目标集数（1 起）；0 表示不指定，只列全部剧集。 */
    private var targetEpisode: Int = 0
    private var sources: List<Source> = emptyList()

    /** 自动匹配播放：打开页面后按源优先级逐个尝试，命中就直接进播放器。 */
    private var autoPlay = false
    /** 备用标题（Bangumi 原名，中文源搜不到时用）。 */
    private var altTitle = ""
    @Volatile
    private var autoCancelled = false

    private var currentSource: Source? = null
    private var currentResults: List<KazumiSearchItem> = emptyList()
    private var currentRoads: List<KazumiRoad> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = intent.getStringExtra("title") ?: ""
        altTitle = intent.getStringExtra("titleAlt") ?: ""
        targetEpisode = intent.getIntExtra("episode", 0)
        autoPlay = intent.getBooleanExtra("auto", false)
        asyncInflate(R.layout.activity_anime_source) { _, _ ->
            recycler = findViewById(R.id.recyclerView)
            statusTip = findViewById(R.id.statusTip)
            recycler.layoutManager = LinearLayoutManager(this)
            adapter = RowAdapter(rows)
            recycler.adapter = adapter
            AnimekoDefaultSources.ensureInstalled(this)
            reloadSources()
            if (autoPlay && targetEpisode > 0) {
                startAutoPlay()
            } else {
                showRules()
            }
            autoRefreshSubscriptions()
        }
    }

    /** 打开选源页时静默更新过期订阅（12 小时一次），更新完刷新来源列表。 */
    private fun autoRefreshSubscriptions() {
        val now = System.currentTimeMillis()
        if (AnimekoSubscriptionStore.load().none { AnimekoSubscriptionStore.isStale(it, now) }) return
        CenterThreadPool.run {
            val updated = AnimekoSubscriptionRefresher.refreshStale()
            if (updated > 0) {
                runOnUiThread {
                    reloadSources()
                    if (mode == Mode.RULES) showRules()
                }
            }
        }
    }

    private fun reloadSources() {
        val list = ArrayList<Source>()
        // 有优先级的 Animeko 源排前面（按 tier 升序），Kazumi 规则没有优先级信息，排在后面
        AnimekoRuleStore.load().forEach { list.add(Source.Animeko(it)) }
        KazumiRuleStore.load().forEach { list.add(Source.Kazumi(it)) }
        sources = list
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
        if (sources.isEmpty()) {
            setTip(getString(R.string.anime_source_no_rules))
            replaceRows(emptyList())
            return
        }
        setTip(getString(R.string.anime_source_rules_tip, sources.size, title))
        replaceRows(sources.map { source ->
            Row(source.name, source.subtitle) { searchWith(source) }
        })
    }

    // ------------------------------------------------------------- 自动匹配播放

    private fun searchSource(source: Source, keyword: String): List<KazumiSearchItem> = when (source) {
        is Source.Kazumi -> KazumiRuleEngine.search(source.rule, keyword)
        is Source.Animeko -> AnimekoRuleEngine.search(source.rule, keyword)
    }

    private fun episodesSource(source: Source, url: String): List<KazumiRoad> = when (source) {
        is Source.Kazumi -> KazumiRuleEngine.episodes(source.rule, url)
        is Source.Animeko -> AnimekoRuleEngine.episodes(source.rule, url)
    }

    /**
     * 详情页点了某一集：按源优先级（Animeko tier 升序，其次 Kazumi）逐个尝试，
     * 搜索 → 选最像的结果 → 取对应集 → 嗅探直链 → 直接进播放器。
     * 任何一个源失败就静默换下一个，全部失败才退回手动选源。
     */
    private fun startAutoPlay() {
        mode = Mode.RULES
        replaceRows(emptyList())
        setTip(getString(R.string.anime_auto_matching))
        val ordered = sources
        val epWanted = targetEpisode
        val titles = listOf(title, altTitle).filter { it.isNotBlank() }.distinct()
        if (ordered.isEmpty()) {
            setTip(getString(R.string.anime_source_no_rules))
            return
        }
        CenterThreadPool.run {
            var index = 0
            for (source in ordered) {
                if (autoCancelled) return@run
                index++
                runOnUiThread {
                    if (!autoCancelled) setTip(getString(R.string.anime_auto_trying, index, ordered.size, source.name))
                }
                try {
                    var matched: KazumiSearchItem? = null
                    for (keyword in titles) {
                        val results = try {
                            searchSource(source, keyword)
                        } catch (e: Exception) {
                            Logu.w("AnimeSource", "自动匹配：${source.name} 搜「$keyword」失败：" + e.message)
                            continue
                        }
                        matched = pickBestMatch(results, titles)
                        if (matched != null) break
                    }
                    if (matched == null) continue
                    val roads = episodesSource(source, matched.url)
                    val allowOffset = source is Source.Animeko && source.rule.factoryId == "json-api"
                    val episode = AnimekoRuleEngine.matchEpisode(roads, epWanted, allowOffset) ?: continue
                    val played = resolveAndPlay(source, episode)
                    if (played) return@run
                } catch (e: Exception) {
                    Logu.w("AnimeSource", "自动匹配：${source.name} 失败：" + e.message)
                }
            }
            runOnUiThread {
                if (autoCancelled) return@runOnUiThread
                showRules()
                setTip(getString(R.string.anime_auto_failed))
            }
        }
    }

    /**
     * 从搜索结果里挑最像任一候选标题的条目：名字（去空格/标点、忽略大小写）完全相同最好，
     * 互相包含次之；都不沾边的当作搜错作品，返回 null 让自动匹配换下一个源。
     */
    private fun pickBestMatch(results: List<KazumiSearchItem>, keywords: List<String>): KazumiSearchItem? {
        val keys = keywords.map { normalizeName(it) }.filter { it.isNotEmpty() }
        if (keys.isEmpty()) return null
        var best: KazumiSearchItem? = null
        var bestScore = Int.MAX_VALUE
        for (item in results) {
            val name = normalizeName(item.title)
            if (name.isEmpty()) continue
            var score = Int.MAX_VALUE
            for (key in keys) {
                val s = when {
                    name == key -> 0
                    name.contains(key) || key.contains(name) -> 1000 + Math.abs(name.length - key.length)
                    else -> continue
                }
                if (s < score) score = s
            }
            if (score < bestScore) {
                bestScore = score
                best = item
            }
        }
        return best
    }

    private fun normalizeName(text: String): String =
        text.lowercase().replace(Regex("""[\s·・:：!！?？,，.。~～\-—–_'"「」『』【】（）()]"""), "")

    /**
     * 在后台线程解析播放地址并打开播放器；失败直接抛异常，由调用方决定提示还是换源。
     * 返回 true 表示已经启动播放页（自动匹配模式下同时关掉选源页，返回键直接回详情）。
     */
    private fun resolveAndPlay(source: Source, episode: KazumiEpisode): Boolean {
        val direct = (source as? Source.Animeko)?.rule?.takeIf { it.factoryId == "json-api" }?.let {
            AnimekoApiEngine.resolvePlay(it, episode)
        }
        val url: String
        val referer: String
        val extraHeaders: Map<String, String>
        if (direct != null) {
            url = direct.url
            referer = direct.referer
            extraHeaders = direct.headers
        } else {
            val headers = when (source) {
                is Source.Kazumi -> source.rule.headers
                is Source.Animeko -> source.rule.headers + source.rule.videoHeaders
            }
            val result = VideoSniffer.resolvePlayUrl(episode.url, headers)
            url = result.url
            referer = result.referer
            extraHeaders = when (source) {
                is Source.Animeko -> source.rule.videoHeaders
                else -> emptyMap()
            }
        }
        val danmakuPath = tryFetchDanmaku(source, episode)
        runOnUiThread {
            setTip(null)
            val intent = Intent(this, PlayerActivity::class.java)
            intent.putExtra("url", url)
            intent.putExtra("title", episode.title)
            intent.putExtra("danmaku", danmakuPath ?: "")
            // 采集站 CDN 基本都做防盗链：缺 Referer → 403 → IJK 报 -10000。
            // 播放器会接收规则声明的 Referer / UA / Cookie，以及 json-api 的自定义视频头。
            intent.putExtra("third_party_referer", referer)
            intent.putExtra("third_party_user_agent", userAgentOf(source))
            if (extraHeaders.isNotEmpty()) {
                intent.putExtra("third_party_headers", org.json.JSONObject(extraHeaders).toString())
            }
            startActivity(intent)
            if (autoPlay) finish()
        }
        return true
    }

    private fun searchWith(source: Source) {
        currentSource = source
        setTip(getString(R.string.anime_play_loading))
        replaceRows(emptyList())
        CenterThreadPool.run {
            try {
                val results = when (source) {
                    is Source.Kazumi -> KazumiRuleEngine.search(source.rule, title)
                    is Source.Animeko -> AnimekoRuleEngine.search(source.rule, title)
                }
                runOnUiThread {
                    currentResults = results
                    mode = Mode.RESULTS
                    if (results.isEmpty()) {
                        setTip(getString(R.string.anime_source_empty))
                    } else {
                        setTip(getString(R.string.anime_source_results_tip, source.name, results.size))
                    }
                    replaceRows(results.map { item ->
                        Row(item.title, item.url) { loadEpisodes(source, item) }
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

    private fun loadEpisodes(source: Source, item: KazumiSearchItem) {
        setTip(getString(R.string.anime_play_loading))
        replaceRows(emptyList())
        CenterThreadPool.run {
            try {
                val roads = when (source) {
                    is Source.Kazumi -> KazumiRuleEngine.episodes(source.rule, item.url)
                    is Source.Animeko -> AnimekoRuleEngine.episodes(source.rule, item.url)
                }
                runOnUiThread {
                    mode = Mode.EPISODES
                    currentRoads = roads
                    val eps = ArrayList<Row>()
                    val flat = ArrayList<KazumiEpisode>()
                    for (road in roads) {
                        for (ep in road.episodes) {
                            flat.add(ep)
                            eps.add(Row(ep.title, road.name) { playEpisode(source, ep) })
                        }
                    }
                    if (eps.isEmpty()) {
                        setTip(getString(R.string.anime_episode_empty))
                    } else {
                        setTip(getString(R.string.anime_source_episodes_tip, eps.size))
                    }
                    replaceRows(eps)

                    // 详情页点了某一集：源里能对上号就直接播那一集，不再让用户自己翻
                    if (targetEpisode > 0) {
                        val wanted = targetEpisode
                        val allowOffset = source is Source.Animeko && source.rule.factoryId == "json-api"
                        val matched = AnimekoRuleEngine.matchEpisode(roads, wanted, allowOffset)
                        if (matched != null) {
                            setTip(getString(R.string.anime_episode_source_tip, wanted))
                            playEpisode(source, matched)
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

    private fun playEpisode(source: Source, episode: KazumiEpisode) {
        setTip(getString(R.string.anime_play_loading))
        CenterThreadPool.run {
            try {
                resolveAndPlay(source, episode)
            } catch (e: Exception) {
                Logu.e("AnimeSource", "解析播放失败：" + e.message)
                runOnUiThread {
                    setTip(null)
                    MsgUtil.showMsg(getString(R.string.anime_play_failed, e.message ?: ""))
                }
            }
        }
    }

    private fun userAgentOf(source: Source): String = when (source) {
        is Source.Kazumi -> source.rule.userAgent.ifBlank { AnimeNet.DEFAULT_UA }
        is Source.Animeko -> {
            // Animeko 6.4.1：播放器 UA 先用搜索配置的 userAgent，再退回旧 addHeadersToVideo.userAgent，
            // 都为空时用 VideoHeaders 默认的桌面 Chrome 58。
            source.rule.searchUserAgent
                .ifBlank { source.rule.videoUserAgent }
                .ifBlank { source.rule.api?.userAgentOrNull.orEmpty() }
                .ifBlank { AnimeNet.ANIMEKO_VIDEO_UA }
        }
    }

    /**
     * 取弹幕：先试弹弹play（需要 AppId，多数公开环境会 403），失败再退回 B 站番剧弹幕 XML。
     * 两路都失败返回 null，不影响播放。
     */
    private fun tryFetchDanmaku(source: Source, episode: KazumiEpisode): String? {
        val epNum = episodeNumber(episode)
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

    private fun episodeNumber(episode: KazumiEpisode): Int =
        episode.sort.takeIf { it > 0 } ?: parseEpisodeNumber(episode.title)

    override fun onBackPressed() {
        if (autoPlay) {
            autoCancelled = true
            autoPlay = false
            finish()
            return
        }
        when (mode) {
            Mode.RULES -> super.onBackPressed()
            Mode.RESULTS -> showRules()
            Mode.EPISODES -> {
                val results = currentResults
                val source = currentSource
                if (results.isEmpty() || source == null) {
                    showRules()
                } else {
                    mode = Mode.RESULTS
                    setTip(getString(R.string.anime_source_results_tip, source.name, results.size))
                    replaceRows(results.map { item ->
                        Row(item.title, item.url) { loadEpisodes(source, item) }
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
