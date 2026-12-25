package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.AnimekoApiConfig
import com.RobinNotBad.BiliClient.model.AnimekoRule
import com.RobinNotBad.BiliClient.model.KazumiEpisode
import com.RobinNotBad.BiliClient.model.KazumiRoad
import com.RobinNotBad.BiliClient.model.KazumiSearchItem
import com.RobinNotBad.BiliClient.util.AnimekoJsonPath
import com.RobinNotBad.BiliClient.util.AnimekoTemplate
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI

/**
 * Animeko 6.4.1 `json-api` 数据源引擎（搜索 → 条目/线路/剧集 → 播放直链）。
 *
 * 配置见 [AnimekoApiConfig]：三个阶段各自是一个请求模板（GET/POST、地址/请求体/请求头模板）
 * 加一组 JSONPath。纯请求准备与解析函数不碰网络，能被 JVM 单测覆盖。
 */
object AnimekoApiEngine {

    /** 解析好的播放直链与播放器要带的头。 */
    data class DirectPlay(
        val url: String,
        val referer: String,
        val headers: Map<String, String>,
    )

    /** 准备和发送请求的数据。 */
    data class PreparedRequest(
        val url: String,
        val post: Boolean,
        val body: String?,
        val headers: Map<String, String>,
    )

    /** 条目地址 → 条目名（搜索时记下，选集/播放变量模板用）。 */
    private val subjectNames = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 256
    }

    /** 剧集地址 → 播放阶段可用的变量。 */
    private val playVars = object : LinkedHashMap<String, Map<String, String>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, String>>?): Boolean =
            size > 256
    }

    /** 每个源的请求节流：上次请求时间。 */
    private val lastRequestAt = HashMap<String, Long>()

    // ------------------------------------------------------------- 对外入口

    fun search(rule: AnimekoRule, keyword: String): List<KazumiSearchItem> {
        val config = rule.api ?: throw IOException("源「${rule.name}」缺少 json-api 配置")
        val normalized = AnimekoKeywords.searchKeyword(
            keyword.trim(),
            removeSpecial = rule.searchRemoveSpecial,
            useOnlyFirstWord = rule.searchUseOnlyFirstWord,
        ).trim()
        if (normalized.isEmpty()) return emptyList()
        val stage = config.search
        val prepared = prepareRequest(
            config,
            stage.request,
            mapOf("keyword" to normalized, "page" to "1", "pageSize" to stage.pageSize.toString()),
        ) ?: throw IOException("源「${rule.name}」的搜索配置无效")
        val body = execute(rule, prepared)
        if (body.isBlank()) return emptyList()
        val json = parseJson(body)
        return parseSubjects(json, stage)
    }

    fun episodes(rule: AnimekoRule, detailUrl: String): List<KazumiRoad> {
        val config = rule.api ?: throw IOException("源「${rule.name}」缺少 json-api 配置")
        val subjectId = AnimekoTemplate.extract(config.search.subjectUrlTemplate, detailUrl)?.get("id")
            ?: throw IOException("源「${rule.name}」无法从条目地址解析站点 id")
        val subjectName = subjectNames[detailUrl].orEmpty()
        val subjectVars = mapOf("id" to subjectId, "url" to detailUrl, "name" to subjectName)
        val stages = loadSubject(rule, config, subjectVars)
        val out = ArrayList<KazumiRoad>()
        for (channel in stages) {
            val road = ArrayList<KazumiEpisode>()
            for (episode in channel.episodes) {
                playVars[episode.url] = buildPlayVars(subjectId, detailUrl, subjectName, channel.name, channel.match, episode)
                road.add(
                    KazumiEpisode(
                        title = episode.title,
                        url = episode.url,
                        sort = episode.sortInt,
                    )
                )
            }
            if (road.isNotEmpty()) out.add(KazumiRoad(channel.name ?: "线路1", road))
        }
        if (out.isEmpty()) throw IOException("源「${rule.name}」没有解析到剧集")
        return out
    }

    /**
     * 取一集的播放地址。剧集列表自带直链（`selectVideoUrl`）时重取列表读当前地址，
     * 否则发播放阶段请求按线路匹配候选。返回结果带播放器所需的 UA / Referer / 额外头。
     */
    fun resolvePlay(rule: AnimekoRule, episode: KazumiEpisode): DirectPlay {
        val config = rule.api ?: throw IOException("源「${rule.name}」缺少 json-api 配置")
        val vars = playVariables(rule, config, episode)
        var videoUrl: String? = null
        if (config.episodeListHasVideoUrl) {
            videoUrl = videoUrlFromEpisodeList(rule, config, vars, episode.url)
            if (videoUrl == null && !config.play.isValid) {
                throw IOException("源「${rule.name}」这一集没有可用的视频地址")
            }
        }
        if (videoUrl == null) {
            if (!config.play.isValid) throw IOException("源「${rule.name}」的播放配置无效")
            val prepared = prepareRequest(config, config.play.request, vars)
                ?: throw IOException("源「${rule.name}」的播放请求配置无效")
            val body = execute(rule, prepared)
            if (body.isBlank()) throw IOException("源「${rule.name}」播放接口没有返回内容")
            val json = parseJson(body)
            videoUrl = parseVideo(json, config.play, vars["channelMatch"] ?: vars["channel"])
        }
        val finalUrl = videoUrl ?: throw IOException("源「${rule.name}」没有匹配到可播放的线路")
        return DirectPlay(finalUrl, config.play.referer, videoHeaders(config, vars))
    }

    // ------------------------------------------------------------- 请求准备

    /**
     * 代入变量并校验，得到要发送的请求；配置无效或 POST 请求体不是合法 JSON 时返回 null。
     */
    fun prepareRequest(
        config: AnimekoApiConfig,
        request: AnimekoApiConfig.Request,
        variables: Map<String, String>,
    ): PreparedRequest? {
        if (!request.isValid) return null
        val substituted = AnimekoTemplate.substitute(request.url.trim(), variables, AnimekoTemplate.Escaping.URL_COMPONENT)
        val url = if (isAbsoluteUrl(substituted)) {
            substituted
        } else {
            if (config.baseUrl.isBlank()) return null
            computeAbsoluteUrl(config.baseUrl.trim(), substituted) ?: return null
        }
        val merged = AnimekoTemplate.mergeHeaders(
            AnimekoTemplate.parseHeaderLines(config.headers),
            AnimekoTemplate.parseHeaderLines(request.headers),
        ).map { (name, value) ->
            name to AnimekoTemplate.substitute(value, variables, AnimekoTemplate.Escaping.NONE)
        }
        val headers = LinkedHashMap<String, String>()
        for ((name, value) in merged) headers[name] = value
        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            headers["User-Agent"] = config.userAgentOrNull ?: AnimeNet.ANIMEKO_BROWSER_UA
        }
        if (headers.keys.none { it.equals("Accept", ignoreCase = true) }) {
            headers["Accept"] = "application/json"
        }
        val body = if (request.post && request.body.isNotBlank()) {
            val rendered = AnimekoTemplate.substitute(request.body, variables, AnimekoTemplate.Escaping.JSON_STRING)
            val contentTypeHeader = headers.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            val isJson = contentTypeHeader == null ||
                    contentTypeHeader.value.contains("json", ignoreCase = true)
            if (isJson && !isStrictJson(rendered)) return null
            rendered
        } else {
            null
        }
        return PreparedRequest(url, request.post, body, headers)
    }

    /** 实际发送请求：按源节流，429 等一个间隔后重试一次，404 视为「没有」。 */
    private fun execute(rule: AnimekoRule, prepared: PreparedRequest): String {
        throttle(rule)
        return try {
            executeOnce(rule, prepared)
        } catch (e: AnimeNet.HttpStatusException) {
            if (e.code == 429 && rule.requestInterval > 0) {
                Thread.sleep(rule.requestInterval)
                throttle(rule)
                executeOnce(rule, prepared)
            } else if (e.code == 404) {
                ""
            } else if (e.code == 403 || e.code == 503 || e.code == 429) {
                throw IOException("源「${rule.name}」返回 HTTP ${e.code}" +
                        if (AnimekoRuleEngine.looksLikeBrowserCheck(e.body)) "，需要浏览器验证" else "")
            } else {
                throw IOException("源「${rule.name}」请求失败：HTTP ${e.code}")
            }
        }
    }

    private fun executeOnce(rule: AnimekoRule, prepared: PreparedRequest): String {
        if (!prepared.post) return AnimeNet.get(prepared.url, prepared.headers)
        val contentType = prepared.headers.entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value
            ?: "application/json"
        return AnimeNet.postRaw(prepared.url, prepared.body.orEmpty(), contentType, prepared.headers)
    }

    private fun throttle(rule: AnimekoRule) {
        val interval = rule.requestInterval
        if (interval <= 0) return
        val key = rule.name
        synchronized(lastRequestAt) {
            val now = System.currentTimeMillis()
            val last = lastRequestAt[key] ?: 0L
            val wait = interval - (now - last)
            if (last > 0 && wait > 0) {
                try {
                    Thread.sleep(wait)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
            lastRequestAt[key] = System.currentTimeMillis()
        }
    }

    // ------------------------------------------------------------- 解析：搜索

    /** `parseSubjects`：条目数组里每条取 id/name/别名，条目地址由 `{id}` 模板生成。 */
    fun parseSubjects(
        root: Any,
        stage: AnimekoApiConfig.SearchStage,
    ): List<KazumiSearchItem> {
        val out = ArrayList<KazumiSearchItem>()
        for (item in AnimekoJsonPath.queryNodes(root, stage.selectItems)) {
            val id = AnimekoJsonPath.valueAt(item, stage.selectId)?.trim().orEmpty()
            val name = AnimekoJsonPath.valueAt(item, stage.selectName)?.trim().orEmpty()
            if (id.isEmpty() || name.isEmpty()) continue
            val url = AnimekoTemplate.substitute(stage.subjectUrlTemplate, mapOf("id" to id), AnimekoTemplate.Escaping.NONE)
            subjectNames[url] = name
            out.add(KazumiSearchItem(name, url))
        }
        return out
    }

    // ------------------------------------------------------------- 解析：线路与剧集

    data class EpisodeInfo(
        val title: String,
        val url: String,
        val id: String,
        val sortText: String,
        val sortInt: Int,
        val videoUrl: String?,
    )

    data class ChannelInfo(
        val name: String?,
        val match: String?,
        val episodes: List<EpisodeInfo>,
    )

    /** `parseChannels`：按 `channelFormatId` 分出线路与剧集。 */
    fun parseChannels(
        root: Any,
        subject: AnimekoApiConfig.SubjectStage,
        subjectId: String,
    ): List<ChannelInfo> {
        val chapters = when (subject.channelFormatId) {
            "grouped" -> {
                val out = ArrayList<ChannelInfo>()
                for (channelNode in AnimekoJsonPath.queryNodes(root, subject.selectChannels)) {
                    val name = AnimekoJsonPath.valueAt(channelNode, subject.selectChannelName)?.trim().orEmpty()
                    if (name.isEmpty()) continue
                    out.add(
                        ChannelInfo(
                            name = name,
                            match = name,
                            episodes = parseEpisodes(channelNode, subject.episodes, subjectId, name, name),
                        )
                    )
                }
                out
            }
            "declared" -> {
                val out = ArrayList<ChannelInfo>()
                for (declared in subject.declaredChannels) {
                    out.add(
                        ChannelInfo(
                            name = declared.name,
                            match = declared.match,
                            episodes = parseEpisodes(root, subject.episodes, subjectId, declared.name, declared.match),
                        )
                    )
                }
                out
            }
            else -> listOf(
                ChannelInfo(
                    name = null,
                    match = null,
                    episodes = parseEpisodes(root, subject.episodes, subjectId, null, null),
                )
            )
        }
        return chapters
    }

    private fun parseEpisodes(
        node: Any,
        fields: AnimekoApiConfig.EpisodeFields,
        subjectId: String,
        channelName: String?,
        channelMatch: String?,
    ): List<EpisodeInfo> {
        val types = fields.episodeTypes
        val regex = fields.matchEpisodeSortFromName.takeIf { it.isNotBlank() }?.let {
            try {
                Regex(it)
            } catch (e: Exception) {
                null
            }
        }
        val out = ArrayList<EpisodeInfo>()
        for (element in AnimekoJsonPath.queryNodes(node, fields.selectEpisodes)) {
            val id = AnimekoJsonPath.valueAt(element, fields.selectId)?.trim().orEmpty()
            if (id.isEmpty()) continue
            val rawName = AnimekoJsonPath.valueAt(element, fields.selectName)?.trim().orEmpty()
            val siteType = fields.selectType.takeIf { it.isNotBlank() }
                ?.let { AnimekoJsonPath.valueAt(element, it)?.trim()?.lowercase() }
            val type = siteType?.let { types[it] }
            var sortText: String? = fields.selectSort.takeIf { it.isNotBlank() }
                ?.let { AnimekoJsonPath.valueAt(element, it)?.trim() }
                ?.takeIf { it.isNotEmpty() }
            if (sortText == null && rawName.isNotEmpty()) {
                sortText = if (regex == null) rawName else regex.find(rawName)?.let { match ->
                    try {
                        match.groups["ep"]?.value
                    } catch (e: Exception) {
                        null
                    } ?: match.value
                }
            }
            val sort = typeSort(sortText, type, rawName)
            val title = renderName(fields.nameTemplate, rawName, sort, id).ifBlank { id }
            val url = AnimekoTemplate.substitute(
                fields.episodeUrlTemplate,
                mapOf("id" to id, "subjectId" to subjectId),
                AnimekoTemplate.Escaping.NONE,
            )
            val videoUrl = fields.selectVideoUrl.takeIf { it.isNotBlank() }
                ?.let { AnimekoJsonPath.valueAt(element, it)?.trim() }
                ?.takeIf { it.isNotEmpty() && isAbsoluteUrl(it) }
            out.add(
                EpisodeInfo(
                    title = if ((type == null || type == "MainStory") && parseNumber(sort) > 0) {
                        "第${parseNumber(sort)}话"
                    } else {
                        title
                    },
                    url = url,
                    id = id,
                    sortText = sort,
                    sortInt = if (type == null || type == "MainStory") parseNumber(sort) else 0,
                    videoUrl = videoUrl,
                )
            )
        }
        return out
    }

    /**
     * `EpisodeSort`：不在 `typeMapping` 里的类型按正片；非正片在集号前加类型前缀（如 `SP12`）。
     */
    private fun typeSort(sortText: String?, type: String?, rawName: String): String {
        val raw = sortText ?: rawName
        if (type == null || type == "MainStory") return raw
        return if (raw.startsWith(type, ignoreCase = true)) raw else type + raw
    }

    private fun renderName(template: String, rawName: String, sort: String, id: String): String {
        if (template.isBlank()) return rawName
        return AnimekoTemplate.substitute(
            template,
            mapOf("name" to rawName, "sort" to sort.trim(), "id" to id),
            AnimekoTemplate.Escaping.NONE,
        ).trim()
    }

    // ------------------------------------------------------------- 解析：播放

    /** `parseVideo`：按线路匹配值选候选；匹配不到时按 `fallbackToFirstCandidate` 决定。 */
    fun parseVideo(root: Any, stage: AnimekoApiConfig.PlayStage, channelMatch: String?): String? {
        if (stage.selectVideoUrl.isBlank()) return null
        if (stage.selectCandidates.isBlank()) {
            val url = AnimekoJsonPath.valueAt(root, stage.selectVideoUrl)?.trim().orEmpty()
            return url.takeIf { isAbsoluteUrl(it) }
        }
        val candidates = ArrayList<Pair<String?, String>>()
        for (candidate in AnimekoJsonPath.queryNodes(root, stage.selectCandidates)) {
            val url = AnimekoJsonPath.valueAt(candidate, stage.selectVideoUrl)?.trim().orEmpty()
            if (!isAbsoluteUrl(url)) continue
            val match = stage.selectCandidateChannel.takeIf { it.isNotBlank() }
                ?.let { AnimekoJsonPath.valueAt(candidate, it)?.trim() }
            candidates.add(match to url)
        }
        if (candidates.isEmpty()) return null
        if (channelMatch == null || stage.selectCandidateChannel.isBlank()) return candidates[0].second
        val matched = candidates.firstOrNull { it.first.equals(channelMatch, ignoreCase = true) }
        if (matched != null) return matched.second
        if (stage.fallbackToFirstCandidate) return candidates[0].second
        return null
    }

    // ------------------------------------------------------------- 播放上下文

    private fun buildPlayVars(
        subjectId: String,
        subjectUrl: String,
        subjectName: String,
        channel: String?,
        channelMatch: String?,
        episode: EpisodeInfo,
    ): Map<String, String> {
        val vars = LinkedHashMap<String, String>()
        vars["id"] = episode.id
        vars["url"] = episode.url
        vars["name"] = episode.title
        vars["subjectId"] = subjectId
        vars["subjectUrl"] = subjectUrl
        vars["subjectName"] = subjectName
        if (channel != null) vars["channel"] = channel
        if (channelMatch != null) vars["channelMatch"] = channelMatch
        return vars
    }

    private fun playVariables(rule: AnimekoRule, config: AnimekoApiConfig, episode: KazumiEpisode): Map<String, String> {
        playVars[episode.url]?.let { return it }
        // 内存里没有（进程重启或手动传进来的旧剧集）：从页面地址模板反解
        val episodeVars = AnimekoTemplate.extract(config.subject.episodes.episodeUrlTemplate, episode.url)
        val episodeId = episodeVars?.get("id")
            ?: throw IOException("源「${rule.name}」无法从剧集地址解析站点 id，请重新选集")
        val subjectId = episodeVars?.get("subjectId")
            ?: AnimekoTemplate.extract(config.search.subjectUrlTemplate, episode.url)?.get("id")
        val vars = LinkedHashMap<String, String>()
        vars["id"] = episodeId
        vars["url"] = episode.url
        vars["name"] = episode.title
        vars["subjectId"] = subjectId.orEmpty()
        vars["subjectUrl"] = ""
        return vars
    }

    private fun videoUrlFromEpisodeList(
        rule: AnimekoRule,
        config: AnimekoApiConfig,
        vars: Map<String, String>,
        episodeUrl: String,
    ): String? {
        val subjectId = vars["subjectId"].orEmpty()
        if (subjectId.isEmpty()) return null
        val subjectVars = mapOf("id" to subjectId, "url" to vars["subjectUrl"].orEmpty(), "name" to vars["subjectName"].orEmpty())
        val channels = loadSubject(rule, config, subjectVars)
        val channel = vars["channel"]
        for (c in channels) {
            if (channel != null && c.name != channel) continue
            c.episodes.firstOrNull { it.url == episodeUrl }?.let { return it.videoUrl }
        }
        return null
    }

    private fun loadSubject(
        rule: AnimekoRule,
        config: AnimekoApiConfig,
        vars: Map<String, String>,
    ): List<ChannelInfo> {
        val prepared = prepareRequest(config, config.subject.request, vars)
            ?: throw IOException("源「${rule.name}」的条目配置无效")
        val body = execute(rule, prepared)
        if (body.isBlank()) throw IOException("源「${rule.name}」条目接口没有返回内容")
        val json = parseJson(body)
        return parseChannels(json, config.subject, vars["id"].orEmpty())
    }

    /** 播放器请求视频时的头：UA、referer、play.videoHeaders（变量代入、去控制字符）；不含接口密钥。 */
    fun videoHeaders(config: AnimekoApiConfig, variables: Map<String, String>): Map<String, String> {
        val merged = LinkedHashMap<String, String>()
        merged["User-Agent"] = config.userAgentOrNull ?: AnimeNet.ANIMEKO_VIDEO_UA
        val referer = config.play.referer.trim()
        if (referer.isNotEmpty()) merged["Referer"] = referer
        for ((name, template) in AnimekoTemplate.parseHeaderLines(config.play.videoHeaders)) {
            val value = AnimekoTemplate.substitute(template, variables, AnimekoTemplate.Escaping.NONE)
            if (value.any { it < ' ' || it == '\u007f' }) continue
            merged[name] = value
        }
        return merged
    }

    // ------------------------------------------------------------- 工具

    private fun parseJson(body: String): Any {
        val trimmed = body.trimStart()
        return try {
            if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
        } catch (e: Exception) {
            throw IOException("接口返回的不是 JSON")
        }
    }

    private fun parseNumber(raw: String): Int {
        val digits = Regex("""[0-9]+""").find(raw)?.value ?: return 0
        return digits.toIntOrNull() ?: 0
    }

    private fun isAbsoluteUrl(url: String): Boolean =
        url.startsWith("http://", true) || url.startsWith("https://", true)

    /** 相对地址按 baseUrl 解析（`/x` 与 `x` 都按站点根拼）。 */
    internal fun computeAbsoluteUrl(baseUrl: String, relative: String): String? {
        if (isAbsoluteUrl(relative)) return relative
        if (baseUrl.isBlank()) return null
        return try {
            val base = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
            URI(base).resolve(relative).toString()
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 严格 JSON 校验（`Json.parseToJsonElement` 加上裸字面量检查）：
     * `{"id": abc}` 这类代入出错的请求体在发送前就被拦下。
     */
    fun isStrictJson(text: String): Boolean {
        return try {
            val v = StrictJsonParser(text).parse()
            v
        } catch (e: Exception) {
            false
        }
    }

    /** 最小严格 JSON 解析器：只为校验，不保留结果。 */
    private class StrictJsonParser(private val s: String) {
        private var i = 0

        fun parse(): Boolean {
            skipWs()
            value()
            skipWs()
            return i == s.length
        }

        private fun value() {
            if (i >= s.length) throw IllegalArgumentException("json 提前结束")
            when (s[i]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true")
                'f' -> literal("false")
                'n' -> literal("null")
                else -> number()
            }
        }

        private fun obj() {
            expect('{')
            skipWs()
            if (peek('}')) {
                i++
                return
            }
            while (true) {
                skipWs()
                string()
                skipWs()
                expect(':')
                skipWs()
                value()
                skipWs()
                if (peek(',')) {
                    i++
                    continue
                }
                expect('}')
                return
            }
        }

        private fun array() {
            expect('[')
            skipWs()
            if (peek(']')) {
                i++
                return
            }
            while (true) {
                skipWs()
                value()
                skipWs()
                if (peek(',')) {
                    i++
                    continue
                }
                expect(']')
                return
            }
        }

        private fun string() {
            expect('"')
            while (i < s.length) {
                val c = s[i++]
                when {
                    c == '"' -> return
                    c == '\\' -> {
                        if (i >= s.length) throw IllegalArgumentException("转义不完整")
                        val e = s[i++]
                        if (e == 'u') {
                            if (i + 4 > s.length) throw IllegalArgumentException("\\u 不完整")
                            i += 4
                        } else if (e !in "\"\\/bfnrt") {
                            throw IllegalArgumentException("非法转义")
                        }
                    }
                    c < ' ' -> throw IllegalArgumentException("字符串内出现控制字符")
                }
            }
            throw IllegalArgumentException("字符串未结束")
        }

        private fun number() {
            val start = i
            if (peek('-')) i++
            if (i >= s.length) throw IllegalArgumentException("数字不完整")
            if (s[i] == '0') {
                i++
            } else {
                if (s[i] !in '1'..'9') throw IllegalArgumentException("非法数字")
                while (i < s.length && s[i] in '0'..'9') i++
            }
            if (i < s.length && s[i] == '.') {
                i++
                if (i >= s.length || s[i] !in '0'..'9') throw IllegalArgumentException("小数不完整")
                while (i < s.length && s[i] in '0'..'9') i++
            }
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                i++
                if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                if (i >= s.length || s[i] !in '0'..'9') throw IllegalArgumentException("指数不完整")
                while (i < s.length && s[i] in '0'..'9') i++
            }
            if (i == start) throw IllegalArgumentException("非法字面量")
        }

        private fun literal(word: String) {
            if (!s.startsWith(word, i)) throw IllegalArgumentException("非法字面量")
            i += word.length
        }

        private fun expect(c: Char) {
            if (i >= s.length || s[i] != c) throw IllegalArgumentException("缺少 $c")
            i++
        }

        private fun peek(c: Char): Boolean = i < s.length && s[i] == c

        private fun skipWs() {
            while (i < s.length && s[i] in " \t\r\n") i++
        }
    }
}
