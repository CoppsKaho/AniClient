package com.RobinNotBad.BiliClient.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * 一条 Animeko（open-ani/animeko）数据源规则。
 *
 * Animeko 的自定义源 JSON 结构是
 * `{"mediaSources":[{"factoryId":"web-selector","version":2,"arguments":{…}}]}`，
 * 和 Kazumi 的 XPath 规则思路相同（搜索→条目→线路→剧集），但选择器用 CSS、字段名和
 * 结构完全不一样，所以单独建模。
 *
 * 只支持 `web-selector`（CSS 选择器 + 网页 API 的 JSONPath 子集）；
 * `json-api` 与新版的 `search/subject/play` 请求式配置暂不支持，导入时跳过。
 */
data class AnimekoRule(
    /** 源名（站点名）。 */
    val name: String,
    /** 描述。 */
    val description: String,
    /** 优先级，0 最高。 */
    val tier: Int,
    /** 站点根地址：相对链接按它拼绝对地址。 */
    val baseUrl: String,
    /** 搜索地址模板，关键词用 `{keyword}` 占位。 */
    val searchUrl: String,
    /** 搜索结果格式：`indexed` / `a` / `json-path-indexed`。 */
    val subjectFormat: String,
    /** `indexed`：标题选择器（CSS）。 */
    val selectNames: String,
    /** `indexed`：链接选择器（CSS）。 */
    val selectLinks: String,
    /** `a`：搜索结果条目选择器（条目自身就是 `<a>` 或包含 `<a>`）。 */
    val selectLists: String,
    /** `json-path-indexed`：结果里取不出完整地址时，用模板拼详情页地址（`{value}` 为取到的值）。 */
    val linkTemplate: String,
    /** 搜索配置里额外指定的 User-Agent。 */
    val searchUserAgent: String,
    /** 搜索配置里额外的请求头。 */
    val searchHeaders: Map<String, String>,
    /** 选集格式：`index-grouped`（多线路） / `no-channel`（单线路）。 */
    val channelFormat: String,
    /** 线路名选择器。 */
    val selectChannelNames: String,
    /** 每条线路的剧集列表容器选择器。 */
    val selectEpisodeLists: String,
    /** 线路容器里每集链接的选择器（相对线路）。 */
    val selectEpisodesFromList: String,
    /** 线路容器里每集链接元素的选择器（为空则直接用容器元素的 href）。 */
    val selectEpisodeLinksFromList: String,
    /** 单线路：剧集元素选择器。 */
    val selectEpisodes: String,
    /** 单线路：每集链接元素选择器（为空则直接用剧集元素的 href）。 */
    val selectEpisodeLinks: String,
    /** 从集名里抠集号的正则（命名组 `ep` 或第 1 组）。 */
    val matchEpisodeSortFromName: String,
    /** 视频直链匹配（嗅探时用）。 */
    val matchVideoUrl: String,
    /** 播放请求要带的 Referer。 */
    val videoReferer: String,
    /** 播放请求要带的 User-Agent。 */
    val videoUserAgent: String,
    /** 播放请求要带的 Cookie。 */
    val videoCookies: String,
    /** 是否为「新版请求式」配置（暂不支持，导入时跳过）。 */
    val unsupported: Boolean = false,
    /** 源类型：`web-selector` / `json-api`。 */
    val factoryId: String = "web-selector",
    /** json-api 源的请求配置；web-selector 为 null。 */
    val api: AnimekoApiConfig? = null,
    /** 搜索关键词是否去特殊字符 / 删标记词（Animeko `searchRemoveSpecial`）。 */
    val searchRemoveSpecial: Boolean = true,
    /** 搜索关键词是否只取第一个词（Animeko `searchUseOnlyFirstWord`）。 */
    val searchUseOnlyFirstWord: Boolean = true,
    /** 最多使用几个标题/别名搜索（Animeko `searchUseSubjectNamesCount`）。 */
    val searchUseSubjectNamesCount: Int = 1,
    /** 线路名匹配正则（Animeko `matchChannelName`，命名组 `ch`）。 */
    val matchChannelName: String = "",
    /** 请求节流间隔（毫秒）。 */
    val requestInterval: Long = 0L,
) {
    /** 采集请求要带的头。 */
    val headers: Map<String, String>
        get() = buildMap {
            val ua = searchUserAgent.ifBlank { api?.userAgent.orEmpty() }
            if (ua.isNotBlank()) put("User-Agent", ua)
            putAll(searchHeaders)
        }

    /** 播放请求要带的头：Referer / UA / Cookie，供 VideoSniffer 与播放器防盗链使用。 */
    val videoHeaders: Map<String, String>
        get() = buildMap {
            if (videoReferer.isNotBlank()) put("Referer", videoReferer)
            if (videoUserAgent.isNotBlank()) put("User-Agent", videoUserAgent)
            if (videoCookies.isNotBlank()) put("Cookie", videoCookies)
        }

    companion object {
        /**
         * 从一条 `mediaSources` 元素解析。
         *
         * 返回 null 表示这条源当前不支持（json-api / 新版请求式配置 / 关键字段缺失），
         * 导入时静默跳过，不影响同一份订阅里的其它源。
         */
        fun fromJson(source: JSONObject): AnimekoRule? {
            val factoryId = source.optString("factoryId", "")
            val args = source.optJSONObject("arguments") ?: return null
            val searchConfig = args.optJSONObject("searchConfig") ?: return null
            if (factoryId == "json-api") return fromJsonApi(source, args, searchConfig)
            if (factoryId != "web-selector") return null
            // web-selector 请求式配置（search/subject 三段式）：当前也未实现。
            if (searchConfig.has("search") && searchConfig.has("subject")) return null

            val subjectFormat = searchConfig.optString("subjectFormatId", "a")
            val channelFormat = searchConfig.optString("channelFormatId", "")

            val searchUrl = searchConfig.optString("searchUrl", "")
            if (searchUrl.isBlank()) return null

            val subjectA = searchConfig.optJSONObject("selectorSubjectFormatA")
            val subjectIndexed = searchConfig.optJSONObject("selectorSubjectFormatIndexed")
            val subjectJson = searchConfig.optJSONObject("selectorSubjectFormatJsonPathIndexed")
            val channelFlattened = searchConfig.optJSONObject("selectorChannelFormatFlattened")
            val channelNoChannel = searchConfig.optJSONObject("selectorChannelFormatNoChannel")

            val selectNames = subjectIndexed?.optString("selectNames", "").orEmpty()
            val selectLinks = subjectIndexed?.optString("selectLinks", "").orEmpty()
            val selectLists = subjectA?.optString("selectLists", "").orEmpty()

            val jsonNames = subjectJson?.optString("selectNames", "").orEmpty()
            val jsonLinks = subjectJson?.optString("selectLinks", "").orEmpty()
            val linkTemplate = when (subjectFormat) {
                "json-path-indexed" -> subjectJson?.optString("linkTemplate", "").orEmpty()
                "indexed" -> subjectIndexed?.optString("linkTemplate", "").orEmpty()
                else -> subjectA?.optString("linkTemplate", "").orEmpty()
            }

            // 关键选择器一个都没有 → 不可能搜到结果，直接判为不可用。
            if (selectNames.isBlank() && selectLists.isBlank() && jsonLinks.isBlank()) return null

            val headersObj = searchConfig.optJSONObject("headers")
            val headers = HashMap<String, String>()
            if (headersObj != null) {
                for (key in headersObj.keys()) headers[key] = headersObj.optString(key, "")
            }
            // 新订阅把关键词/匹配开关放在 autoMatch 里，旧订阅放在 searchConfig 顶层
            val autoMatch = searchConfig.optJSONObject("autoMatch")
            fun flag(key: String, default: Boolean): Boolean = when {
                autoMatch != null && autoMatch.has(key) -> autoMatch.optBoolean(key, default)
                searchConfig.has(key) -> searchConfig.optBoolean(key, default)
                else -> default
            }

            val matchVideo = searchConfig.optJSONObject("matchVideo")
            val addHeaders = matchVideo?.optJSONObject("addHeadersToVideo")

            val baseUrl = searchConfig.optString("rawBaseUrl", "")
                .ifBlank { searchConfig.optString("baseUrl", "") }
                .ifBlank { originOf(searchUrl) }

            return AnimekoRule(
                name = args.optString("name", "").ifBlank { source.optString("id", "") },
                description = args.optString("description", ""),
                tier = args.optInt("tier", 4),
                baseUrl = baseUrl,
                searchUrl = searchUrl,
                subjectFormat = subjectFormat,
                selectNames = selectNames,
                selectLinks = selectLinks,
                selectLists = selectLists,
                linkTemplate = linkTemplate,
                searchUserAgent = searchConfig.optString("userAgent", ""),
                searchHeaders = headers,
                channelFormat = channelFormat,
                selectChannelNames = channelFlattened?.optString("selectChannelNames", "").orEmpty(),
                selectEpisodeLists = channelFlattened?.optString("selectEpisodeLists", "").orEmpty(),
                selectEpisodesFromList = channelFlattened?.optString("selectEpisodesFromList", "").orEmpty(),
                selectEpisodeLinksFromList = channelFlattened?.optString("selectEpisodeLinksFromList", "").orEmpty(),
                selectEpisodes = channelNoChannel?.optString("selectEpisodes", "").orEmpty(),
                selectEpisodeLinks = channelNoChannel?.optString("selectEpisodeLinks", "").orEmpty(),
                matchEpisodeSortFromName = channelFlattened?.optString("matchEpisodeSortFromName", "").orEmpty()
                    .ifBlank { channelNoChannel?.optString("matchEpisodeSortFromName", "").orEmpty() },
                matchVideoUrl = matchVideo?.optString("matchVideoUrl", "").orEmpty(),
                videoReferer = addHeaders?.optString("referer", "").orEmpty(),
                videoUserAgent = addHeaders?.optString("userAgent", "").orEmpty(),
                videoCookies = matchVideo?.optString("cookies", "").orEmpty(),
                // json-path 源只有 search 配置里能取：names/links 都为空时这个源没法用
                unsupported = subjectFormat == "json-path-indexed" && (jsonNames.isBlank() || jsonLinks.isBlank()),
                factoryId = factoryId,
                searchRemoveSpecial = flag("searchRemoveSpecial", true),
                searchUseOnlyFirstWord = flag("searchUseOnlyFirstWord", true),
                searchUseSubjectNamesCount = (if (autoMatch != null && autoMatch.has("searchUseSubjectNamesCount")) {
                    autoMatch.optInt("searchUseSubjectNamesCount", 1)
                } else if (searchConfig.has("searchUseSubjectNamesCount")) {
                    searchConfig.optInt("searchUseSubjectNamesCount", 1)
                } else 1).coerceAtLeast(1),
                matchChannelName = channelFlattened?.optString("matchChannelName", "").orEmpty(),
                requestInterval = searchConfig.optLong("requestInterval", 0L),
            ).let {
                if (it.subjectFormat == "json-path-indexed") {
                    // json-path-indexed 的字段单独存在，复用 indexed 的两个槽位
                    it.copy(
                        selectNames = jsonNames,
                        selectLinks = jsonLinks,
                        linkTemplate = linkTemplate,
                    )
                } else it
            }
        }

        /**
         * 解析 `json-api` 源。搜索/条目/播放三段都必须带请求地址与关键 JSONPath，
         * 否则视为配置不完整（与 Animeko 的 `isValid` 一致）。
         */
        private fun fromJsonApi(
            source: JSONObject,
            args: JSONObject,
            searchConfig: JSONObject,
        ): AnimekoRule? {
            val api = AnimekoApiConfig.fromJson(searchConfig) ?: return null
            val autoMatch = searchConfig.optJSONObject("autoMatch")
            fun flag(key: String, default: Boolean): Boolean {
                if (autoMatch != null && autoMatch.has(key)) return autoMatch.optBoolean(key, default)
                if (searchConfig.has(key)) return searchConfig.optBoolean(key, default)
                return default
            }
            return AnimekoRule(
                name = args.optString("name", "").ifBlank { source.optString("id", "") },
                description = args.optString("description", ""),
                tier = args.optInt("tier", 4),
                baseUrl = api.baseUrl.ifBlank { originOf(api.search.request.url) },
                searchUrl = "",
                subjectFormat = "",
                selectNames = "",
                selectLinks = "",
                selectLists = "",
                linkTemplate = "",
                searchUserAgent = api.userAgent,
                searchHeaders = emptyMap(),
                channelFormat = api.subject.channelFormatId,
                selectChannelNames = api.subject.selectChannelName,
                selectEpisodeLists = "",
                selectEpisodesFromList = "",
                selectEpisodeLinksFromList = "",
                selectEpisodes = "",
                selectEpisodeLinks = "",
                matchEpisodeSortFromName = api.subject.episodes.matchEpisodeSortFromName,
                matchVideoUrl = "",
                videoReferer = api.play.referer,
                videoUserAgent = api.userAgent,
                videoCookies = "",
                factoryId = "json-api",
                api = api,
                searchRemoveSpecial = flag("searchRemoveSpecial", true),
                searchUseOnlyFirstWord = flag("searchUseOnlyFirstWord", true),
                searchUseSubjectNamesCount = (if (autoMatch != null && autoMatch.has("searchUseSubjectNamesCount")) {
                    autoMatch.optInt("searchUseSubjectNamesCount", 1)
                } else if (searchConfig.has("searchUseSubjectNamesCount")) {
                    searchConfig.optInt("searchUseSubjectNamesCount", 1)
                } else 1).coerceAtLeast(1),
                matchChannelName = "",
                requestInterval = api.requestInterval,
            )
        }

        /** 从订阅文本里解析出全部可用源。 */
        fun listFromText(text: String): List<AnimekoRule> {
            val trimmed = text.trim()
            val array = try {
                if (trimmed.startsWith("[")) JSONArray(trimmed)
                else JSONObject(trimmed).optJSONArray("mediaSources")
            } catch (e: Exception) {
                null
            } ?: return emptyList()
            val out = ArrayList<AnimekoRule>(array.length())
            for (i in 0 until array.length()) {
                val source = array.optJSONObject(i) ?: continue
                val rule = fromJson(source) ?: continue
                if (!rule.unsupported) out.add(rule)
            }
            return out
        }

        private fun originOf(url: String): String {
            val m = Regex("^(https?://[^/]+)").find(url) ?: return ""
            return m.groupValues[1]
        }
    }
}
