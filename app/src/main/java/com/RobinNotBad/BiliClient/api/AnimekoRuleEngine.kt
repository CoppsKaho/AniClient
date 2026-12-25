package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.AnimekoRule
import com.RobinNotBad.BiliClient.model.KazumiEpisode
import com.RobinNotBad.BiliClient.model.KazumiRoad
import com.RobinNotBad.BiliClient.model.KazumiSearchItem
import com.RobinNotBad.BiliClient.util.AnimekoJsonPath
import com.RobinNotBad.BiliClient.util.AnimekoTemplate
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Animeko（open-ani）数据源引擎：CSS / JSONPath 规则驱动「搜索 → 选集」。
 *
 * 与 [KazumiRuleEngine] 并列，产物复用 Kazumi 的搜索项 / 剧集模型，选源页可以混排两种源。
 * 视频直链由 [VideoSniffer] 嗅探（json-api 源的直链由 [AnimekoApiEngine] 直接给出）。
 *
 * 行为按 Animeko 6.4.1 的 `SelectorSubjectFormat` / `SelectorChannelFormat` 对齐：
 * - 关键词先过 `MediaListFilters.removeSpecials` 再取第一个词；
 * - `a` 格式取元素自身 `title` 属性（空则 `text()`）与 `href`；
 * - `indexed` 两个选择器的非空结果按下标配对，并应用 `linkTemplate`；
 * - `index-grouped` 的线路名按 `matchChannelName` 命名组 `ch` 截断，无匹配则丢弃该线路；
 * - `selectEpisodeLinksFromList` 按剧集元素下标取链接，否则用剧集元素自身的 `href`；
 * - 集号正则没有 `ep` 命名组时，用整段匹配文本。
 */
object AnimekoRuleEngine {

    /** 搜索前的关键词候选：Animeko 6.4.1 规范化后的主词，再接少量回退。 */
    fun keywordVariants(rule: AnimekoRule, keyword: String): List<String> {
        val raw = keyword.trim()
        if (raw.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        val primary = AnimekoKeywords.searchKeyword(
            raw,
            removeSpecial = rule.searchRemoveSpecial,
            useOnlyFirstWord = rule.searchUseOnlyFirstWord,
        ).trim()
        if (primary.isNotEmpty()) out.add(primary)
        // 回退：规范化后的整个标题 / 首词 / 原文，去重后补充
        val noSpecial = AnimekoKeywords.searchKeyword(raw, removeSpecial = true, useOnlyFirstWord = false).trim()
        if (noSpecial.isNotEmpty()) out.add(noSpecial)
        val firstWord = noSpecial.substringBefore(' ').trim()
        if (firstWord.isNotEmpty()) out.add(firstWord)
        val firstRawWord = raw.substringBefore(' ').trim()
        if (firstRawWord.isNotEmpty()) out.add(firstRawWord)
        out.add(raw)
        return out.toList()
    }

    /**
     * 按关键词搜索，返回作品列表。
     *
     * 先按 Animeko 的关键词规则发一次请求；没有结果或失败时再试几个回退词，
     * 尽量兼容对关键词更挑剔的采集站。
     */
    fun search(rule: AnimekoRule, keyword: String): List<KazumiSearchItem> {
        if (rule.factoryId == "json-api") return AnimekoApiEngine.search(rule, keyword)
        var lastError: Exception? = null
        val variants = keywordVariants(rule, keyword)
        for (candidate in variants) {
            try {
                val encoded = AnimekoTemplate.encodeUrlSegment(candidate)
                val url = rule.searchUrl.replace("{keyword}", encoded)
                val headers = searchHeaders(rule)
                val body = AnimeNet.get(url, headers)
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
        if (lastError != null) throw IOException("源「${rule.name}」搜索失败：${describeFailure(lastError)}", lastError)
        throw IOException("源「${rule.name}」没有搜到结果（选择器可能失效）")
    }

    /** 搜索请求头：UA 兜底为 Animeko 的浏览器 UA，`Accept` 按搜索格式设置。 */
    fun searchHeaders(rule: AnimekoRule): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = rule.headers["User-Agent"] ?: AnimeNet.ANIMEKO_BROWSER_UA
        for ((k, v) in rule.headers) {
            if (!k.equals("User-Agent", ignoreCase = true)) headers[k] = v
        }
        if (headers.keys.none { it.equals("Accept", ignoreCase = true) }) {
            headers["Accept"] = acceptFor(rule)
        }
        return headers
    }

    /** Animeko `acceptSelectorSearch`：JSONPath 源同时收 JSON 与 HTML，其余只要 HTML。 */
    internal fun acceptFor(rule: AnimekoRule): String =
        if (rule.subjectFormat == "json-path-indexed") {
            "application/json, text/html;q=0.9"
        } else {
            "text/html"
        }

    private fun describeFailure(e: Exception): String {
        val status = e as? AnimeNet.HttpStatusException ?: (e.cause as? AnimeNet.HttpStatusException)
        if (status != null && (status.code == 403 || status.code == 503 || status.code == 429) &&
            looksLikeBrowserCheck(status.body)
        ) {
            return "HTTP ${status.code}，该源需要浏览器验证（Cloudflare），当前无法直接访问"
        }
        return e.message ?: "未知错误"
    }

    /** 判断响应是不是 Cloudflare 之类的浏览器验证页。 */
    internal fun looksLikeBrowserCheck(body: String?): Boolean {
        if (body.isNullOrBlank()) return false
        val b = body.lowercase()
        return b.contains("just a moment") || b.contains("cf-chl") || b.contains("cloudflare") &&
                (b.contains("challenge") || b.contains("turnstile") || b.contains("cdn-cgi/challenge"))
    }

    /** 拉取选集页，按线路分组返回剧集。 */
    fun episodes(rule: AnimekoRule, detailUrl: String): List<KazumiRoad> {
        if (rule.factoryId == "json-api") return AnimekoApiEngine.episodes(rule, detailUrl)
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = rule.headers["User-Agent"] ?: AnimeNet.ANIMEKO_BROWSER_UA
        for ((k, v) in rule.headers) {
            if (!k.equals("User-Agent", ignoreCase = true)) headers[k] = v
        }
        if (headers.keys.none { it.equals("Accept", ignoreCase = true) }) {
            headers["Accept"] = "text/html"
        }
        val html = AnimeNet.get(detailUrl, headers)
        return parseEpisodes(rule, html, detailUrl)
    }

    // ------------------------------------------------------------- 搜索结果

    /**
     * `a` 格式：选中的元素**本身**当作 `<a>`。
     * 名称取 `title` 属性（非空优先）否则 `text()`；链接取 `href`；应用 `linkTemplate` 后按 baseUrl 解析。
     */
    fun parseASearch(rule: AnimekoRule, html: String, pageUrl: String): List<KazumiSearchItem> {
        val doc = try {
            Jsoup.parse(html, pageUrl)
        } catch (e: Exception) {
            throw IOException("源「${rule.name}」搜索结果解析失败：${e.message}")
        }
        val out = ArrayList<KazumiSearchItem>()
        for (el in selectOrThrow(rule, doc, rule.selectLists)) {
            val title = el.attr("title").trim().ifEmpty { el.text().trim() }
            val href = absoluteHref(rule, el.attr("href"), pageUrl)
            if (title.isEmpty() || href.isEmpty()) continue
            out.add(KazumiSearchItem(title, href))
        }
        return out
    }

    /** `indexed` 格式：标题与链接两个平行的 CSS 选择器结果，按下标配对并应用 `linkTemplate`。 */
    fun parseIndexedSearch(rule: AnimekoRule, html: String, pageUrl: String): List<KazumiSearchItem> {
        val doc = try {
            Jsoup.parse(html, pageUrl)
        } catch (e: Exception) {
            throw IOException("源「${rule.name}」搜索结果解析失败：${e.message}")
        }
        val names = selectOrThrow(rule, doc, rule.selectNames)
            .mapNotNull { el -> el.text().trim().takeIf { it.isNotEmpty() } }
        val links = selectOrThrow(rule, doc, rule.selectLinks)
            .mapNotNull { el -> el.attr("href").trim().takeIf { it.isNotEmpty() } }
        val out = ArrayList<KazumiSearchItem>(minOf(names.size, links.size))
        for (i in 0 until minOf(names.size, links.size)) {
            val href = absoluteHref(rule, links[i], pageUrl)
            if (href.isEmpty()) continue
            out.add(KazumiSearchItem(names[i], href))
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
            .mapNotNull { it.trim().takeIf { v -> v.isNotEmpty() } }
        val values = AnimekoJsonPath.query(root, rule.selectLinks)
            .mapNotNull { it.trim().takeIf { v -> v.isNotEmpty() } }
        val out = ArrayList<KazumiSearchItem>()
        for (i in 0 until minOf(names.size, values.size)) {
            val href = absoluteHref(rule, values[i], requestUrl)
            if (href.isEmpty()) continue
            out.add(KazumiSearchItem(names[i], href))
        }
        return out
    }

    // ------------------------------------------------------------- 剧集

    fun parseEpisodes(rule: AnimekoRule, html: String, pageUrl: String): List<KazumiRoad> {
        val doc = try {
            Jsoup.parse(html, pageUrl)
        } catch (e: Exception) {
            throw IOException("源「${rule.name}」选集页解析失败：${e.message}")
        }
        val out = if (rule.channelFormat == "no-channel") {
            parseNoChannel(rule, doc, pageUrl)
        } else {
            parseIndexGrouped(rule, doc, pageUrl)
        }
        if (out.isEmpty()) throw IOException("源「${rule.name}」没有解析到剧集")
        return out
    }

    private fun parseNoChannel(rule: AnimekoRule, doc: Document, pageUrl: String): List<KazumiRoad> {
        val elements = selectOrThrow(rule, doc, rule.selectEpisodes)
        val links = selectLinks(rule.selectEpisodeLinks, doc)
        val regex = rule.matchEpisodeSortFromName.takeIf { it.isNotBlank() }?.let {
            try {
                Regex(it)
            } catch (e: Exception) {
                throw IOException("源「${rule.name}」的集号正则无效：${it}")
            }
        }
        val episodes = ArrayList<KazumiEpisode>(elements.size)
        for ((index, el) in elements.withIndex()) {
            val text = el.text()
            val href = absoluteHref(rule, links?.getOrNull(index) ?: el.attr("href"), pageUrl, applyLinkTemplate = false)
            if (href.isEmpty()) continue
            val sort = convertSpecialEpisodes(text, regex?.let { findGroupOrFullText(it, text, "ep") })
            episodes.add(
                KazumiEpisode(
                    title = episodeTitle(text, sort),
                    url = href,
                    sort = parseSortNumber(sort),
                )
            )
        }
        return if (episodes.isEmpty()) emptyList() else listOf(KazumiRoad("线路1", episodes))
    }

    private fun parseIndexGrouped(rule: AnimekoRule, doc: Document, pageUrl: String): List<KazumiRoad> {
        val nameEls = selectOrThrow(rule, doc, rule.selectChannelNames)
        val matchChannel = rule.matchChannelName.takeIf { it.isNotBlank() }?.let {
            try {
                Regex(it)
            } catch (e: Exception) {
                throw IOException("源「${rule.name}」的线路名正则无效：${it}")
            }
        }
        val channelLabels = nameEls.map { el ->
            val text = el.text().trim()
            if (text.isEmpty()) null else {
                val name = if (matchChannel == null) text else findGroupOrFullText(matchChannel, text, "ch")
                name?.let { text to it }
            }
        }
        val lists = selectOrThrow(rule, doc, rule.selectEpisodeLists)
        val regex = rule.matchEpisodeSortFromName.takeIf { it.isNotBlank() }?.let {
            try {
                Regex(it)
            } catch (e: Exception) {
                throw IOException("源「${rule.name}」的集号正则无效：${it}")
            }
        }
        val out = ArrayList<KazumiRoad>()
        val count = minOf(lists.size, channelLabels.size)
        for (i in 0 until count) {
            val channel = channelLabels[i] ?: continue
            val (label, roadName) = channel
            val list = lists[i]
            val links = selectLinks(rule.selectEpisodeLinksFromList, list)
            val episodes = ArrayList<KazumiEpisode>()
            for ((index, el) in list.select(rule.selectEpisodesFromList).withIndex()) {
                val text = el.text()
                val href = absoluteHref(rule, links?.getOrNull(index) ?: el.attr("href"), pageUrl, applyLinkTemplate = false)
                if (href.isEmpty()) continue
                val sort = convertSpecialEpisodes(text, regex?.let { findGroupOrFullText(it, text, "ep") })
                episodes.add(
                    KazumiEpisode(
                        title = episodeTitle(text, sort),
                        url = href,
                        sort = parseSortNumber(sort),
                    )
                )
            }
            if (episodes.isNotEmpty()) {
                // 线路名用正则截出来的 `ch`（为空时退回页面原文）
                out.add(KazumiRoad(roadName.ifBlank { label }.ifBlank { "线路${i + 1}" }, episodes))
            }
        }
        return out
    }

    /** 可选链接选择器：选中元素的 `href`，按元素下标对应剧集。 */
    private fun selectLinks(selector: String?, parent: Element): List<String>? {
        if (selector.isNullOrBlank()) return null
        return try {
            parent.select(selector).mapNotNull { it.attr("href").trim().takeIf { v -> v.isNotEmpty() } }
        } catch (e: Exception) {
            null
        }
    }

    private fun selectOrThrow(rule: AnimekoRule, doc: Document, selector: String): List<Element> {
        if (selector.isBlank()) return emptyList()
        return try {
            doc.select(selector)
        } catch (e: Exception) {
            throw IOException("源「${rule.name}」的选择器无效：$selector")
        }
    }

    /**
     * 把搜索/选集里取到的原始链接变成绝对地址。
     * `linkTemplate` 是搜索条目地址模板，只作用于搜索结果；选集页链接按源 baseUrl 解析。
     */
    private fun absoluteHref(
        rule: AnimekoRule,
        rawHref: String,
        pageUrl: String,
        applyLinkTemplate: Boolean = true,
    ): String {
        val raw = rawHref.trim()
        if (raw.isEmpty()) return ""
        val href = if (applyLinkTemplate && rule.linkTemplate.isNotBlank()) {
            rule.linkTemplate.replace("{value}", raw)
        } else {
            raw
        }
        val base = rule.baseUrl.ifBlank { pageUrl }
        return resolve(base, href).ifBlank { resolve(pageUrl, href) }
    }

    /**
     * Animeko `Regex.findGroupOrFullText`：匹配到命名组 `groupName` 就取该组，
     * 否则返回**整段匹配文本**；完全没匹配到返回 null。
     */
    internal fun findGroupOrFullText(regex: Regex, text: String, groupName: String): String? {
        val match = regex.find(text) ?: return null
        val group = try {
            match.groups[groupName]?.value
        } catch (e: Exception) {
            null
        }
        return group ?: text
    }

    /**
     * Animeko `convertSpecialEpisodes`：非普通数字集号（如「正片」「高清版」「2160P」）
     * 且标题像电影/特别篇时，集号统一成 1。
     */
    internal fun convertSpecialEpisodes(name: String, raw: String?): String {
        val candidate = raw ?: name
        val isNormalNumber = Regex("""^\d+(\.\d+)?$""").matches(candidate.trim())
        return if (!isNormalNumber && looksLikeMovie(name)) "1" else candidate
    }

    private fun looksLikeMovie(name: String): Boolean {
        // 与 Animeko 6.4.1 的 isPossiblyMovie 一致：正片/高清版必须整名相等，分辨率是包含匹配
        if (name == "正片" || name == "高清版") return true
        return name.contains("2160P") || name.contains("1440P") || name.contains("2K") ||
                name.contains("4K") || name.contains("1080P") || name.contains("720P")
    }

    /**
     * 集号正则的兼容入口：命名组 `ep` 优先，其次整段匹配（Animeko 行为），
     * 没有命中返回 0。
     */
    fun extractSort(pattern: String, name: String): Int {
        if (pattern.isBlank() || name.isBlank()) return 0
        val regex = try {
            Regex(pattern)
        } catch (e: Exception) {
            return 0
        }
        val raw = findGroupOrFullText(regex, name, "ep") ?: return 0
        return parseSortNumber(raw)
    }

    /** 从集号文本里抽数字（允许 `SP 12` / `12.5`，取第一个数字串）。 */
    internal fun parseSortNumber(raw: String): Int {
        val digits = Regex("""[0-9]+""").find(raw)?.value ?: return 0
        return digits.toIntOrNull() ?: 0
    }

    /**
     * 剧集显示名：解析出数字集号时统一成「第N话」（与 Bangumi 集号对齐），
     * 解析不出时保留原标题。
     */
    private fun episodeTitle(rawText: String, sort: String): String {
        val number = parseSortNumber(sort)
        if (number > 0) return "第${number}话"
        return rawText.trim().ifBlank { "第1话" }
    }


    /**
     * 在剧集列表里找第 [wanted] 话。
     * 先按集号精确匹配；找不到且 [allowOffset] 为 true（用于 json-api 源）时，
     * 按列表最小正集号折算序号——有些站点跨季条目会连号（例如第二季从第 29 集起编）。
     */
    fun matchEpisode(roads: List<KazumiRoad>, wanted: Int, allowOffset: Boolean = false): KazumiEpisode? {
        if (wanted <= 0) return null
        val flat = roads.flatMap { it.episodes }
        fun numOf(ep: KazumiEpisode): Int = ep.sort.takeIf { it > 0 } ?: episodeNumOf(ep.title)
        val exact = flat.firstOrNull { numOf(it) == wanted }
        if (exact != null) return exact
        if (!allowOffset) return null
        val sorted = flat.filter { it.sort > 0 }.sortedBy { it.sort }
        val base = sorted.firstOrNull()?.sort ?: return null
        // 仅在明显偏离 1 起编（如 29 起）时才折算，避免把特别篇的 1 号误映射到第 1 话
        if (base <= 1) return null
        return sorted.firstOrNull { it.sort - base + 1 == wanted }
    }

    private fun episodeNumOf(title: String): Int {
        val m = Regex("""(\d+)""").find(title) ?: return 0
        return m.groupValues[1].toIntOrNull() ?: 0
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
