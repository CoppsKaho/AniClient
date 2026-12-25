package com.RobinNotBad.BiliClient.model

import org.json.JSONObject

/**
 * 一条 Kazumi 番剧源规则。
 *
 * 字段名与 Kazumi 规则 JSON 完全一致（注意 `muliSources` 的拼写是上游如此），
 * 解析时只取 XPath 规则用到的核心字段，其余（useWebview / muliSources 等）
 * 对「采集播放」链路无影响，暂不保留。
 */
data class KazumiRule(
    /** 规则名（站点名）。 */
    val name: String,
    /** 规则版本。 */
    val version: String,
    /** 站点根地址（用于把相对链接拼成绝对地址）。 */
    val baseURL: String,
    /** 搜索地址模板，关键词用 `@keyword` 占位。 */
    val searchURL: String,
    /** 搜索结果条目容器的 XPath。 */
    val searchList: String,
    /** 每个条目里标题的 XPath（相对条目）。 */
    val searchName: String,
    /** 每个条目里跳转链接的 XPath（相对条目，指向 `<a>`）。 */
    val searchResult: String,
    /** 选集页里「线路」容器的 XPath。 */
    val chapterRoads: String,
    /** 每条线路里「剧集链接」的 XPath（相对线路）。 */
    val chapterResult: String,
    /** 请求 User-Agent（空 = 用默认）。 */
    val userAgent: String = "",
    /** 请求 Referer（空 = 不带）。 */
    val referer: String = "",
    /** 搜索走 POST 表单（当前仅 GET 已实现，POST 保留字段位）。 */
    val usePost: Boolean = false,
    /** 是否废弃（导入后仍可用，但列表里标记）。 */
    val deprecated: Boolean = false,
) {
    /** 采集请求要带的头。 */
    val headers: Map<String, String>
        get() = buildMap {
            if (userAgent.isNotBlank()) put("User-Agent", userAgent)
            if (referer.isNotBlank()) put("Referer", referer)
        }

    companion object {
        /** 从规则 JSON 解析；核心字段缺一不可，否则返回 null。 */
        fun fromJson(obj: JSONObject): KazumiRule? {
            val baseURL = obj.optString("baseURL", "")
            val searchURL = obj.optString("searchURL", "")
            val searchList = obj.optString("searchList", "")
            val searchName = obj.optString("searchName", "")
            val searchResult = obj.optString("searchResult", "")
            val chapterRoads = obj.optString("chapterRoads", "")
            val chapterResult = obj.optString("chapterResult", "")
            if (baseURL.isEmpty() || searchURL.isEmpty() || searchList.isEmpty() ||
                searchName.isEmpty() || searchResult.isEmpty() ||
                chapterRoads.isEmpty() || chapterResult.isEmpty()
            ) return null

            return KazumiRule(
                name = obj.optString("name", ""),
                version = obj.optString("version", ""),
                baseURL = baseURL,
                searchURL = searchURL,
                searchList = searchList,
                searchName = searchName,
                searchResult = searchResult,
                chapterRoads = chapterRoads,
                chapterResult = chapterResult,
                userAgent = obj.optString("userAgent", ""),
                referer = obj.optString("referer", ""),
                usePost = obj.optBoolean("usePost", false),
                deprecated = obj.optBoolean("deprecated", false),
            )
        }
    }
}

/** 一条搜索结果（作品名 + 详情/播放页地址）。 */
data class KazumiSearchItem(
    val title: String,
    val url: String,
)

/** 一集（集名 + 播放页地址）。 */
data class KazumiEpisode(
    val title: String,
    val url: String,
    /** json-api 源解析出的集号（0 = 未解析）；网页源一律 0，由标题里抽集号。 */
    val sort: Int = 0,
)

/** 一条线路（若干集）。 */
data class KazumiRoad(
    val name: String,
    val episodes: List<KazumiEpisode>,
)
