package com.RobinNotBad.BiliClient.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Animeko `json-api` 数据源的配置（对应 6.4.1 的 `JsonApiSearchConfig` 及其三个阶段）。
 *
 * 站点通过 HTTP 接口提供搜索、剧集与播放地址，用 JSONPath 从响应里取字段，
 * 地址/请求体/页面地址都是 `{var}` 模板（见 [com.RobinNotBad.BiliClient.util.AnimekoTemplate]）。
 */
data class AnimekoApiConfig(
    /** 站点 API 的基础地址。 */
    val baseUrl: String,
    /** 所有请求附带的请求头，每行一个 `Name: Value`。 */
    val headers: String,
    /** API 请求与播放器请求视频时的 User-Agent，空串表示用默认值。 */
    val userAgent: String,
    /** 两次请求的最小间隔（毫秒）。 */
    val requestInterval: Long,
    val search: SearchStage,
    val subject: SubjectStage,
    val play: PlayStage,
) {
    /** 实际生效的 UA，空串返回 null。 */
    val userAgentOrNull: String? get() = userAgent.trim().ifEmpty { null }

    /** 剧集列表里就带视频地址（`episodes.selectVideoUrl` 非空），播放阶段可以不请求。 */
    val episodeListHasVideoUrl: Boolean
        get() = subject.episodes.selectVideoUrl.isNotBlank()

    data class Request(
        val url: String,
        /** true = POST，false = GET。 */
        val post: Boolean,
        val body: String,
        val headers: String,
    ) {
        val isValid: Boolean get() = url.isNotBlank()
    }

    data class EpisodeFields(
        val selectEpisodes: String,
        val selectName: String,
        val selectId: String,
        val selectSort: String,
        val selectType: String,
        /** 站点类型值 → 类型名（MainStory/SP/OVA/OAD），每行 `站点值=类型`。 */
        val typeMapping: String,
        val matchEpisodeSortFromName: String,
        val nameTemplate: String,
        val episodeUrlTemplate: String,
        val selectVideoUrl: String,
    ) {
        val isValid: Boolean
            get() = selectEpisodes.isNotBlank() && selectName.isNotBlank() && selectId.isNotBlank()

        /**
         * 解析 [typeMapping]。类型名对齐 Animeko 的 `EpisodeType.value`：
         * MainStory / SP / OVA / OAD。
         */
        val episodeTypes: Map<String, String>
            get() = typeMapping.lineSequence().mapNotNull { line ->
                val index = line.indexOf('=')
                if (index <= 0) return@mapNotNull null
                val key = line.substring(0, index).trim().lowercase()
                val value = line.substring(index + 1).trim()
                if (key.isEmpty() || value.isEmpty()) return@mapNotNull null
                key to value
            }.toMap()
    }

    data class SearchStage(
        val request: Request,
        val pageSize: Int,
        val selectItems: String,
        val selectName: String,
        val selectId: String,
        val selectAliases: String,
        val subjectUrlTemplate: String,
    ) {
        val isValid: Boolean
            get() = request.isValid && selectItems.isNotBlank() && selectName.isNotBlank() &&
                    selectId.isNotBlank() && pageSize > 0 && subjectUrlTemplate.contains("{id}")
    }

    data class SubjectStage(
        val request: Request,
        val channelFormatId: String,
        /** grouped：线路数组与线路名 JSONPath。 */
        val selectChannels: String,
        val selectChannelName: String,
        /** declared：声明的线路（名称=匹配值，每行一条，见 [AnimekoDeclaredChannel]）。 */
        val declaredChannels: List<AnimekoDeclaredChannel>,
        val episodes: EpisodeFields,
    ) {
        val isValid: Boolean get() = request.isValid && episodes.isValid
    }

    data class PlayStage(
        val request: Request,
        val selectCandidates: String,
        val selectCandidateChannel: String,
        val selectVideoUrl: String,
        val fallbackToFirstCandidate: Boolean,
        val referer: String,
        val videoHeaders: String,
    ) {
        val isValid: Boolean get() = request.isValid && selectVideoUrl.isNotBlank()
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("baseUrl", baseUrl)
        put("headers", headers)
        put("userAgent", userAgent)
        put("requestInterval", requestInterval)
        put("search", JSONObject().apply {
            put("request", search.request.toJson())
            put("pageSize", search.pageSize)
            put("selectItems", search.selectItems)
            put("selectName", search.selectName)
            put("selectId", search.selectId)
            put("selectAliases", search.selectAliases)
            put("subjectUrlTemplate", search.subjectUrlTemplate)
        })
        put("subject", JSONObject().apply {
            put("request", subject.request.toJson())
            put("channelFormatId", subject.channelFormatId)
            put("selectChannels", subject.selectChannels)
            put("selectChannelName", subject.selectChannelName)
            put("declaredChannels", JSONArray().apply {
                subject.declaredChannels.forEach { channel ->
                    put(JSONObject().apply {
                        put("name", channel.name)
                        put("match", channel.match)
                    })
                }
            })
            put("episodes", JSONObject().apply {
                put("selectEpisodes", subject.episodes.selectEpisodes)
                put("selectName", subject.episodes.selectName)
                put("selectId", subject.episodes.selectId)
                put("selectSort", subject.episodes.selectSort)
                put("selectType", subject.episodes.selectType)
                put("typeMapping", subject.episodes.typeMapping)
                put("matchEpisodeSortFromName", subject.episodes.matchEpisodeSortFromName)
                put("nameTemplate", subject.episodes.nameTemplate)
                put("episodeUrlTemplate", subject.episodes.episodeUrlTemplate)
                put("selectVideoUrl", subject.episodes.selectVideoUrl)
            })
        })
        put("play", JSONObject().apply {
            put("request", play.request.toJson())
            put("selectCandidates", play.selectCandidates)
            put("selectCandidateChannel", play.selectCandidateChannel)
            put("selectVideoUrl", play.selectVideoUrl)
            put("fallbackToFirstCandidate", play.fallbackToFirstCandidate)
            put("referer", play.referer)
            put("videoHeaders", play.videoHeaders)
        })
    }

    private fun Request.toJson(): JSONObject = JSONObject().apply {
        put("url", url)
        put("method", if (post) "POST" else "GET")
        put("body", body)
        put("headers", headers)
    }

    companion object {
        const val DEFAULT_MATCH_EPISODE_SORT = """第\s*(?<ep>.+)\s*[话集]"""
        const val DEFAULT_TYPE_MAPPING = "main=MainStory\nsp=SP\nova=OVA\noad=OAD\nmovie=MainStory\nex=SP"
        const val DEFAULT_NAME_TEMPLATE = "{sort} {name}"

        /** 从一条 `json-api` 源的 `searchConfig` 解析；关键字段缺失返回 null。 */
        fun fromJson(config: JSONObject): AnimekoApiConfig? {
            val searchObj = config.optJSONObject("search") ?: return null
            val subjectObj = config.optJSONObject("subject") ?: return null
            val playObj = config.optJSONObject("play") ?: JSONObject()

            val search = SearchStage(
                request = requestOf(searchObj.optJSONObject("request")),
                pageSize = searchObj.optInt("pageSize", 20),
                selectItems = searchObj.optString("selectItems", "$[*]"),
                selectName = searchObj.optString("selectName", "$.title"),
                selectId = searchObj.optString("selectId", "$.id"),
                selectAliases = searchObj.optString("selectAliases", ""),
                subjectUrlTemplate = searchObj.optString("subjectUrlTemplate", ""),
            )
            if (!search.isValid) return null

            val grouped = subjectObj.optJSONObject("channelFormatGrouped")
            val declared = subjectObj.optJSONObject("channelFormatDeclared")
            val episodesObj = subjectObj.optJSONObject("episodes") ?: JSONObject()
            val subject = SubjectStage(
                request = requestOf(subjectObj.optJSONObject("request")),
                channelFormatId = subjectObj.optString("channelFormatId", "no-channel")
                    .ifBlank { "no-channel" },
                selectChannels = grouped?.optString("selectChannels", "$.lines[*]").orEmpty(),
                selectChannelName = grouped?.optString("selectChannelName", "$.name").orEmpty(),
                declaredChannels = parseDeclaredChannels(declared),
                episodes = EpisodeFields(
                    selectEpisodes = episodesObj.optString("selectEpisodes", "$[*]"),
                    selectName = episodesObj.optString("selectName", "$.title"),
                    selectId = episodesObj.optString("selectId", "$.id"),
                    selectSort = episodesObj.optString("selectSort", "$.episode_number"),
                    selectType = episodesObj.optString("selectType", "$.kind"),
                    typeMapping = episodesObj.optString("typeMapping", DEFAULT_TYPE_MAPPING),
                    matchEpisodeSortFromName = episodesObj.optString(
                        "matchEpisodeSortFromName", DEFAULT_MATCH_EPISODE_SORT
                    ),
                    nameTemplate = episodesObj.optString("nameTemplate", DEFAULT_NAME_TEMPLATE),
                    episodeUrlTemplate = episodesObj.optString("episodeUrlTemplate", ""),
                    selectVideoUrl = episodesObj.optString("selectVideoUrl", ""),
                ),
            )
            if (!subject.isValid) return null
            if (subject.channelFormatId !in setOf("no-channel", "grouped", "declared") ||
                (subject.channelFormatId == "declared" && subject.declaredChannels.isEmpty()) ||
                !subject.episodes.episodeUrlTemplate.contains("{id}")
            ) return null

            val play = PlayStage(
                request = requestOf(playObj.optJSONObject("request")),
                selectCandidates = playObj.optString("selectCandidates", ""),
                selectCandidateChannel = playObj.optString("selectCandidateChannel", ""),
                selectVideoUrl = playObj.optString("selectVideoUrl", "$.url"),
                fallbackToFirstCandidate = playObj.optBoolean("fallbackToFirstCandidate", true),
                referer = playObj.optString("referer", ""),
                videoHeaders = playObj.optString("videoHeaders", ""),
            )

            return AnimekoApiConfig(
                baseUrl = config.optString("baseUrl", ""),
                headers = headersText(config.opt("headers")),
                userAgent = config.optString("userAgent", ""),
                requestInterval = durationMillis(config.opt("requestInterval"), 1000L),
                search = search,
                subject = subject,
                play = play,
            )
        }

        /** 从落盘 JSON 还原（字段名与 [toJson] 一致）。 */
        fun fromStored(obj: JSONObject): AnimekoApiConfig? {
            val search = obj.optJSONObject("search") ?: return null
            val subject = obj.optJSONObject("subject") ?: return null
            val play = obj.optJSONObject("play") ?: JSONObject()
            val episodes = subject.optJSONObject("episodes") ?: JSONObject()
            val searchRequest = storedRequest(search.optJSONObject("request"))
            val subjectRequest = storedRequest(subject.optJSONObject("request"))
            val playRequest = storedRequest(play.optJSONObject("request"))
            val declared = ArrayList<AnimekoDeclaredChannel>()
            subject.optJSONArray("declaredChannels")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name", "")
                    if (name.isNotBlank()) declared.add(AnimekoDeclaredChannel(name, o.optString("match", name)))
                }
            }
            val searchStage = SearchStage(
                request = searchRequest,
                pageSize = search.optInt("pageSize", 20),
                selectItems = search.optString("selectItems", "$[*]"),
                selectName = search.optString("selectName", "$.title"),
                selectId = search.optString("selectId", "$.id"),
                selectAliases = search.optString("selectAliases", ""),
                subjectUrlTemplate = search.optString("subjectUrlTemplate", ""),
            )
            val subjectStage = SubjectStage(
                request = subjectRequest,
                channelFormatId = subject.optString("channelFormatId", "no-channel"),
                selectChannels = subject.optString("selectChannels", "$.lines[*]"),
                selectChannelName = subject.optString("selectChannelName", "$.name"),
                declaredChannels = declared,
                episodes = EpisodeFields(
                    selectEpisodes = episodes.optString("selectEpisodes", "$[*]"),
                    selectName = episodes.optString("selectName", "$.title"),
                    selectId = episodes.optString("selectId", "$.id"),
                    selectSort = episodes.optString("selectSort", "$.episode_number"),
                    selectType = episodes.optString("selectType", "$.kind"),
                    typeMapping = episodes.optString("typeMapping", DEFAULT_TYPE_MAPPING),
                    matchEpisodeSortFromName = episodes.optString(
                        "matchEpisodeSortFromName", DEFAULT_MATCH_EPISODE_SORT
                    ),
                    nameTemplate = episodes.optString("nameTemplate", DEFAULT_NAME_TEMPLATE),
                    episodeUrlTemplate = episodes.optString("episodeUrlTemplate", ""),
                    selectVideoUrl = episodes.optString("selectVideoUrl", ""),
                ),
            )
            if (!searchStage.isValid || !subjectStage.isValid ||
                !subjectStage.episodes.episodeUrlTemplate.contains("{id}")
            ) return null
            return AnimekoApiConfig(
                baseUrl = obj.optString("baseUrl", ""),
                headers = obj.optString("headers", ""),
                userAgent = obj.optString("userAgent", ""),
                requestInterval = obj.optLong("requestInterval", 1000L),
                search = searchStage,
                subject = subjectStage,
                play = PlayStage(
                    request = playRequest,
                    selectCandidates = play.optString("selectCandidates", ""),
                    selectCandidateChannel = play.optString("selectCandidateChannel", ""),
                    selectVideoUrl = play.optString("selectVideoUrl", "$.url"),
                    fallbackToFirstCandidate = play.optBoolean("fallbackToFirstCandidate", true),
                    referer = play.optString("referer", ""),
                    videoHeaders = play.optString("videoHeaders", ""),
                ),
            )
        }

        private fun requestOf(obj: JSONObject?): Request {
            if (obj == null) return Request("", false, "", "")
            val method = obj.optString("method", "GET").trim().uppercase()
            return Request(
                url = obj.optString("url", "").trim(),
                post = method == "POST",
                body = obj.optString("body", ""),
                headers = obj.optString("headers", ""),
            )
        }

        private fun storedRequest(obj: JSONObject?): Request {
            if (obj == null) return Request("", false, "", "")
            return Request(
                url = obj.optString("url", "").trim(),
                post = obj.optString("method", "GET").trim().uppercase() == "POST",
                body = obj.optString("body", ""),
                headers = obj.optString("headers", ""),
            )
        }

        /**
         * 请求头在订阅里是换行字符串；兼容个别老订阅写成 JSON 对象的写法。
         */
        private fun headersText(value: Any?): String = when (value) {
            is JSONObject -> buildString {
                for (key in value.keys()) {
                    if (key.isBlank()) continue
                    append(key).append(": ").append(value.optString(key, "")).append('\n')
                }
            }
            is String -> value
            else -> ""
        }

        private fun parseDeclaredChannels(obj: JSONObject?): List<AnimekoDeclaredChannel> {
            val arr = obj?.optJSONArray("channels") ?: return emptyList()
            val out = ArrayList<AnimekoDeclaredChannel>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name", "")
                if (name.isBlank()) continue
                out.add(AnimekoDeclaredChannel(name, o.optString("match", name).ifBlank { name }))
            }
            return out
        }

        /**
         * `requestInterval` 可能是毫秒数字，也可能被写成 ISO 时长字符串（如 `PT1S`）。
         */
        private fun durationMillis(value: Any?, fallback: Long): Long = when (value) {
            is Number -> value.toLong()
            is String -> {
                val s = value.trim()
                s.toLongOrNull() ?: if (s.startsWith("PT") && s.endsWith("S")) {
                    (s.substring(2, s.length - 1).toDoubleOrNull()?.times(1000))?.toLong() ?: fallback
                } else fallback
            }
            else -> fallback
        }
    }
}

/** `channelFormatDeclared` 里声明的线路：显示名与播放响应里的匹配值。 */
data class AnimekoDeclaredChannel(
    val name: String,
    val match: String,
)
