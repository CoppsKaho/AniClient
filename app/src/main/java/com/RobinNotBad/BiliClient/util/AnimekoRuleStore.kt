package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.AnimekoApiConfig
import com.RobinNotBad.BiliClient.model.AnimekoRule
import org.json.JSONArray
import org.json.JSONObject

/**
 * Animeko 数据源存储（SharedPreferences + JSON 数组），与 [KazumiRuleStore] 平行。
 *
 * 导入接受三种文本：Animeko 订阅整包 `{"mediaSources":[…]}`、单条源对象、源的 JSON 数组；
 * 同名的源导入时覆盖。支持 `web-selector` 与 `json-api` 两种源，`rss` 等类型在解析阶段
 * 已被 [AnimekoRule.fromJson] 过滤掉；json-api 的完整配置以嵌套对象落盘。
 */
object AnimekoRuleStore {

    private const val KEY = "anime_animeko_rules"

    fun load(): List<AnimekoRule> {
        val raw = SharedPreferencesUtil.getString(KEY, "[]")
        val arr = try {
            JSONArray(raw)
        } catch (e: Exception) {
            return emptyList()
        }
        val out = ArrayList<AnimekoRule>(arr.length())
        for (i in 0 until arr.length()) {
            toRule(arr.optJSONObject(i) ?: continue)?.let { out.add(it) }
        }
        return out.sortedBy { it.tier }
    }

    /**
     * 导入一段文本，返回成功导入的条数；解析不出任何可用源时抛 [IllegalArgumentException]。
     */
    fun import(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("源内容为空")

        val sources = ArrayList<JSONObject>()
        val asObject = try {
            JSONObject(trimmed)
        } catch (e: Exception) {
            null
        }
        if (asObject != null) {
            val mediaSources = asObject.optJSONArray("mediaSources")
            if (mediaSources != null) {
                for (i in 0 until mediaSources.length()) {
                    mediaSources.optJSONObject(i)?.let { sources.add(it) }
                }
            } else {
                sources.add(asObject)
            }
        } else {
            val asArray = try {
                JSONArray(trimmed)
            } catch (e: Exception) {
                null
            } ?: throw IllegalArgumentException("不是合法的 JSON")
            for (i in 0 until asArray.length()) {
                asArray.optJSONObject(i)?.let { sources.add(it) }
            }
        }

        val parsed = ArrayList<AnimekoRule>()
        for (source in sources) {
            val rule = AnimekoRule.fromJson(source) ?: continue
            if (!rule.unsupported) parsed.add(rule)
        }
        if (parsed.isEmpty()) {
            throw IllegalArgumentException("没有解析到可用的 Animeko 源（仅支持 web-selector 与 json-api）")
        }

        val existing = load().toMutableList()
        for (r in parsed) {
            val idx = existing.indexOfFirst { it.name == r.name }
            if (idx >= 0) existing[idx] = r else existing.add(r)
        }
        save(existing)
        return parsed.size
    }

    /** 整体替换（订阅刷新时用：保留手动导入的源，只换订阅带来的那些）。 */
    fun replaceAll(list: List<AnimekoRule>) {
        save(list)
    }

    fun remove(name: String) {
        save(load().filterNot { it.name == name })
    }

    private fun save(list: List<AnimekoRule>) {
        val arr = JSONArray()
        for (r in list) {
            arr.put(
                JSONObject().apply {
                    put("name", r.name)
                    put("description", r.description)
                    put("tier", r.tier)
                    put("baseUrl", r.baseUrl)
                    put("searchUrl", r.searchUrl)
                    put("subjectFormat", r.subjectFormat)
                    put("selectNames", r.selectNames)
                    put("selectLinks", r.selectLinks)
                    put("selectLists", r.selectLists)
                    put("linkTemplate", r.linkTemplate)
                    put("searchUserAgent", r.searchUserAgent)
                    put("searchHeaders", JSONObject().apply {
                        for ((k, v) in r.searchHeaders) put(k, v)
                    })
                    put("channelFormat", r.channelFormat)
                    put("selectChannelNames", r.selectChannelNames)
                    put("selectEpisodeLists", r.selectEpisodeLists)
                    put("selectEpisodesFromList", r.selectEpisodesFromList)
                    put("selectEpisodeLinksFromList", r.selectEpisodeLinksFromList)
                    put("selectEpisodes", r.selectEpisodes)
                    put("selectEpisodeLinks", r.selectEpisodeLinks)
                    put("matchEpisodeSortFromName", r.matchEpisodeSortFromName)
                    put("matchVideoUrl", r.matchVideoUrl)
                    put("videoReferer", r.videoReferer)
                    put("videoUserAgent", r.videoUserAgent)
                    put("videoCookies", r.videoCookies)
                    put("factoryId", r.factoryId)
                    put("searchRemoveSpecial", r.searchRemoveSpecial)
                    put("searchUseOnlyFirstWord", r.searchUseOnlyFirstWord)
                    put("searchUseSubjectNamesCount", r.searchUseSubjectNamesCount)
                    put("matchChannelName", r.matchChannelName)
                    put("requestInterval", r.requestInterval)
                    r.api?.let { put("api", it.toJson()) }
                }
            )
        }
        SharedPreferencesUtil.putString(KEY, arr.toString())
    }

    private fun toRule(obj: JSONObject): AnimekoRule? {
        val name = obj.optString("name", "")
        val searchUrl = obj.optString("searchUrl", "")
        val factoryId = obj.optString("factoryId", "web-selector").ifBlank { "web-selector" }
        val api = if (factoryId == "json-api") {
            obj.optJSONObject("api")?.let { AnimekoApiConfig.fromStored(it) } ?: return null
        } else {
            null
        }
        if (name.isBlank() || (searchUrl.isBlank() && api == null)) return null
        val headersObj = obj.optJSONObject("searchHeaders")
        val headers = HashMap<String, String>()
        if (headersObj != null) {
            for (key in headersObj.keys()) headers[key] = headersObj.optString(key, "")
        }
        return AnimekoRule(
            name = name,
            description = obj.optString("description", ""),
            tier = obj.optInt("tier", 4),
            baseUrl = obj.optString("baseUrl", ""),
            searchUrl = searchUrl,
            subjectFormat = obj.optString("subjectFormat", "a"),
            selectNames = obj.optString("selectNames", ""),
            selectLinks = obj.optString("selectLinks", ""),
            selectLists = obj.optString("selectLists", ""),
            linkTemplate = obj.optString("linkTemplate", ""),
            searchUserAgent = obj.optString("searchUserAgent", ""),
            searchHeaders = headers,
            channelFormat = obj.optString("channelFormat", ""),
            selectChannelNames = obj.optString("selectChannelNames", ""),
            selectEpisodeLists = obj.optString("selectEpisodeLists", ""),
            selectEpisodesFromList = obj.optString("selectEpisodesFromList", ""),
            selectEpisodeLinksFromList = obj.optString("selectEpisodeLinksFromList", ""),
            selectEpisodes = obj.optString("selectEpisodes", ""),
            selectEpisodeLinks = obj.optString("selectEpisodeLinks", ""),
            matchEpisodeSortFromName = obj.optString("matchEpisodeSortFromName", ""),
            matchVideoUrl = obj.optString("matchVideoUrl", ""),
            videoReferer = obj.optString("videoReferer", ""),
            videoUserAgent = obj.optString("videoUserAgent", ""),
            videoCookies = obj.optString("videoCookies", ""),
            factoryId = factoryId,
            api = api,
            searchRemoveSpecial = obj.optBoolean("searchRemoveSpecial", true),
            searchUseOnlyFirstWord = obj.optBoolean("searchUseOnlyFirstWord", true),
            searchUseSubjectNamesCount = obj.optInt("searchUseSubjectNamesCount", 1).coerceAtLeast(1),
            matchChannelName = obj.optString("matchChannelName", ""),
            requestInterval = obj.optLong("requestInterval", 0L),
        )
    }
}
