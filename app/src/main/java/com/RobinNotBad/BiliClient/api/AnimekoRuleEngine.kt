package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.AnimekoRule
import com.RobinNotBad.BiliClient.model.KazumiEpisode
import com.RobinNotBad.BiliClient.model.KazumiRoad
import com.RobinNotBad.BiliClient.model.KazumiSearchItem
import com.RobinNotBad.BiliClient.util.AnimekoJsonPath
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/**
 * Animeko（open-ani）数据源引擎：CSS / JSONPath 规则驱动「搜索 → 选集」。
 *
 * 与 [KazumiRuleEngine] 并列，产物复用 Kazumi 的搜索项 / 剧集模型，选源页可以混排两种源。
 * 视频直链依旧交给 [VideoSniffer] 嗅探，二者分离；解析函数只吃字符串，能被 JVM 单测覆盖。
 *
 * 映射关系（Animeko 字段 → 本类行为）：
 * - `searchConfig.searchUrl`（`{keyword}` 占位）→ 搜索请求；
 * - `selectorSubjectFormatA/Indexed/JsonPathIndexed` → 搜索结果列表；
 * - `selectorChannelFormatFlattened/NoChannel` → 线路与剧集；
 * - `matchVideo.addHeadersToVideo` / `cookies` → 播放请求头（防盗链）。
 */
object AnimekoRuleEngine {

    /**
     * 按关键词搜索，返回作品列表。
     *
     * 采集站对关键词很挑：带季名、书名号、空格往往搜不到。这里按 Animeko 的
     * `searchRemoveSpecial` / `searchUseOnlyFirstWord` 思路准备几个候选词，
     * 依次尝试直到有结果为止（原始词优先，尽量保持精确）。
     */
    fun search(rule: AnimekoRule, keyword: String): List<KazumiSearchItem> {
        var lastError: Exception? = null
        for (candidate in keywordVariants(keyword)) {
            try {
                val encoded = URLEncoder.encode(candidate, "UTF-8")
                val url = rule.searchUrl.replace("{keyword}", encoded)
                val body = AnimeNet.get(url, rule.headers)
                val results = when (rule.subjectFormat) {
                    "json-path-indexed" -> parseJsonSearch(rule, body, url)
                    "indexed" -> parseIndexedSearch(rule, body, url)
                    else -> parseASearch(rule, body, url)
                }
                if (results.isNotEmpty()) return results
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (lastError != null) throw IOException("源「${rule.name}」搜索失败：${lastError.message}", lastError)
        throw IOException("源「${rule.name}」没有搜到结果（选择器可能失效）")
    }

    /** 关键词候选：原文 → 去括号/标点 → 第一小节（空格或标点前）→ 去季名。按顺序去重。 */
    fun keywordVariants(keyword: String): List<String> {
        val raw = keyword.trim()
        if (raw.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        out.add(raw)
        // 去掉括号里的注释和标点：『葬送的芙莉莲 ～●●的魔法～』→『葬送的芙莉莲』
        val noBracket = raw.replace(Regex("""[（(【\[「『].*?[）)】\]」』]"""), " ")
            .replace(Regex("""[·・:：!！?？,，.。~～\-—–_'"]"""), " ")
            .replace(Regex("""\s+"""), " ").trim()
        if (noBracket.isNotEmpty()) out.add(noBracket)
        val firstToken = noBracket.split(' ').firstOrNull()?.trim().orEmpty()
        if (firstToken.isNotEmpty()) out.add(firstToken)
        // 去掉「第二季 / 第2期 / Season 2」这类后缀
        val noSeason = raw.replace(Regex("""\s*(第[一二三四五六七八九十0-9]+[季期]|Season\s*\d+|S\d+).*$""", RegexOption.IGNORE_CASE), "").trim()
        if (noSeason.isNotEmpty()) out.add(noSeason)
        return out.filter { it.isNotBlank() }
    }

    /** 拉取选集页，按线路分组返回剧集。 */
    fun episodes(rule: AnimekoRule, detailUrl: String): List<KazumiRoad> {
        val html = AnimeNet.get(detailUrl, rule.headers)
        return parseEpisodes(rule, html, detailUrl)
    }

    // ------------------------------------------------------------- 搜索结果

    /** `a` 格式：每个结果条目本身（或其中的链接）是可点击的 `<a>`。 */
    fun parseASearch(rule: AnimekoRule, html: String, pageUrl: String): List<KazumiSearchItem> {
        val doc = Jsoup.parse(html, pageUrl)
        val out = ArrayList<KazumiSearchItem>()
        for (el in doc.select(rule.selectLists)) {
            val title = el.text().trim()
            val href = linkOf(el, null)
            if (title.isEmpty() || href.isEmpty()) continue
            out.add(KazumiSearchItem(title, href))
        }
        return out
    }

    /** `indexed` 格式：标题与链接是两个平行的 CSS 选择器结果，按下标配对。 */
    fun parseIndexedSearch(rule: AnimekoRule, html: String, pageUrl: String): List<KazumiSearchItem> {
        val doc = Jsoup.parse(html, pageUrl)
        val names = doc.select(rule.selectNames)
        val links = doc.select(rule.selectLinks)
        val out = ArrayList<KazumiSearchItem>()
        for (i in 0 until minOf(names.size, links.size)) {
            val title = names[i].text().trim()
            val href = linkOf(links[i], null)
            if (title.isEmpty() || href.isEmpty()) continue
            out.add(KazumiSearchItem(title, href))
        }
        return out
    }

    /** `json-path-indexed` 格式：搜索接口返回 JSON，用 JSONPath 取标题与条目 id。 */
    fun parseJsonSearch(rule: AnimekoRule, body: String, requestUrl: String): List<KazumiSearchItem> {
        val root: Any = try {
            val trimmed = body.trimStart()
            if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
        } catch (e: Exception) {
            throw IOException("搜索接口返回的不是 JSON")
        }
        val names = AnimekoJsonPath.query(root, rule.selectNames)
        val values = AnimekoJsonPath.query(root, rule.selectLinks)
        val out = ArrayList<KazumiSearchItem>()
        for (i in 0 until minOf(names.size, values.size)) {
            val title = names[i].trim()
            if (title.isEmpty()) continue
            val href = if (rule.linkTemplate.isBlank()) {
                resolve(rule.baseUrl, values[i])
            } else {
                resolve(rule.baseUrl, rule.linkTemplate.replace("{value}", values[i]))
            }
            if (href.isEmpty()) continue
            out.add(KazumiSearchItem(title, href))
        }
        return out
    }

    // ------------------------------------------------------------- 剧集

    fun parseEpisodes(rule: AnimekoRule, html: String, pageUrl: String): List<KazumiRoad> {
        val doc = Jsoup.parse(html, pageUrl)
        val out = if (rule.channelFormat == "no-channel") {
            parseNoChannel(rule, doc)
        } else {
            parseIndexGrouped(rule, doc)
        }
        if (out.isEmpty()) throw IOException("源「${rule.name}」没有解析到剧集")
        return out
    }

    private fun parseNoChannel(rule: AnimekoRule, doc: Document): List<KazumiRoad> {
        val episodes = ArrayList<KazumiEpisode>()
        for (el in doc.select(rule.selectEpisodes)) {
            val href = linkOf(el, rule.selectEpisodeLinks)
            if (href.isEmpty()) continue
            episodes.add(KazumiEpisode(titleOf(rule, el.text().trim(), episodes.size + 1), href))
        }
        return if (episodes.isEmpty()) emptyList() else listOf(KazumiRoad("线路1", episodes))
    }

    private fun parseIndexGrouped(rule: AnimekoRule, doc: Document): List<KazumiRoad> {
        val channelNames = if (rule.selectChannelNames.isBlank()) emptyList() else doc.select(rule.selectChannelNames)
        val lists = doc.select(rule.selectEpisodeLists)
        val out = ArrayList<KazumiRoad>()
        for (i in lists.indices) {
            val roadName = channelNames.getOrNull(i)?.text()?.trim()?.ifEmpty { null } ?: "线路${i + 1}"
            val episodes = ArrayList<KazumiEpisode>()
            for (el in lists[i].select(rule.selectEpisodesFromList)) {
                val href = linkOf(el, rule.selectEpisodeLinksFromList)
                if (href.isEmpty()) continue
                episodes.add(KazumiEpisode(titleOf(rule, el.text().trim(), episodes.size + 1), href))
            }
            if (episodes.isNotEmpty()) out.add(KazumiRoad(roadName, episodes))
        }
        return out
    }

    // ------------------------------------------------------------- 工具

    /**
     * 取一个元素指向的链接：
     * - [selector] 非空时先在该元素里找；找不到再退回元素本身；
     * - 元素自身是 `<a>` 或内部有 `<a>` 时取它的 href；
     * - 相对地址已按页面地址补成绝对地址（jsoup 在 parse 时带 baseUri）。
     */
    private fun linkOf(el: Element, selector: String?): String {
        val target = if (!selector.isNullOrBlank()) {
            el.selectFirst(selector) ?: el.selectFirst("a")
        } else if (el.tagName() == "a") {
            el
        } else {
            el.selectFirst("a")
        }
        val href = target?.absUrl("href").orEmpty().ifBlank { el.absUrl("href") }
        return href.trim()
    }

    /**
     * 剧集名：Animeko 源里集名格式五花八门，这里统一成「第N话」以方便和 Bangumi 集号对上；
     * 抠不出集号时保留原始文本，再不行兜底成「第N集」。
     */
    private fun titleOf(rule: AnimekoRule, rawText: String, fallbackSort: Int): String {
        val sort = extractSort(rule.matchEpisodeSortFromName, rawText)
        if (sort > 0) return "第${sort}话"
        if (rawText.isNotBlank()) return rawText
        return "第${fallbackSort}集"
    }

    /** 用源自带的正则抠集号（命名组 `ep` 优先，其次第 1 组）；允许小数点集号取整。 */
    fun extractSort(pattern: String, name: String): Int {
        if (pattern.isBlank() || name.isBlank()) return 0
        val regex = try {
            Regex(pattern)
        } catch (e: Exception) {
            return 0
        }
        val match = regex.find(name) ?: return 0
        // 没写 (?<ep>…) 的规则直接取第 1 组：groupValues["ep"] 在没有该命名组时会抛异常。
        val raw = (if (pattern.contains("(?<ep>")) {
            match.groups["ep"]?.value ?: ""
        } else {
            match.groupValues.getOrNull(1) ?: ""
        }).trim()
        if (raw.isEmpty()) return 0
        val digits = Regex("[0-9]+").find(raw)?.value ?: return 0
        return digits.toIntOrNull() ?: 0
    }

    /** 相对地址补全：[base] 为空或 [href] 已是绝对地址时原样返回。 */
    fun resolve(base: String, href: String): String {
        val h = href.trim()
        if (h.isEmpty()) return ""
        if (h.startsWith("http://", true) || h.startsWith("https://", true)) return h
        if (base.isBlank()) return h
        return try {
            java.net.URI(base).resolve(h).toString()
        } catch (e: Exception) {
            base.trimEnd('/') + "/" + h.trimStart('/')
        }
    }
}
