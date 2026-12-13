package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.BgmCalendarDay
import com.RobinNotBad.BiliClient.model.BgmEpisode
import com.RobinNotBad.BiliClient.model.BgmSubject
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/**
 * Bangumi（bgm.tv）番剧数据库 API。
 *
 * 接口走 bgm.tv API v0（`https://api.bgm.tv`），无需鉴权即可查搜索 / 条目 / 剧集 / 时间表。
 * 评分、排名、标签、简介、放送日期都在 subject 对象里，是「番剧信息与评分」的唯一数据源。
 *
 * 参考：https://bangumi.github.io/api/
 *
 * 全部解析抽成 `parse*` 纯函数，方便 JVM 单测覆盖；网络请求只走 [AnimeNet]。
 */
object BgmApi {

    /**
     * bgm.tv API 根地址列表，按顺序尝试。
     *
     * 官方 `api.bgm.tv` 在部分网络下被 DNS 污染 / 连不上（实测解析到 Facebook 的 IP、TLS 被重置），
     * 所以默认走社区维护的反代 `bgmapi.anibt.net`（返回的封面也已被它改写成 `bgmimg.anibt.net` 反代），
     * 反代失败再退官方地址。反代来源：bangumi.tv 社区自建，见 https://bangumi.tv/group/topic/462407
     */
    private val BASES = listOf("https://bgmapi.anibt.net", "https://api.bgm.tv")

    /** 每页搜索条数（bgm.tv 上限 25）。 */
    private const val SEARCH_LIMIT = 20

    /** 一页搜索结果。[hasNext] 只表示分页，失败抛异常而不是 hasNext=false。 */
    class SearchPage(val items: List<BgmSubject>, val hasNext: Boolean, val total: Int)

    // ------------------------------------------------------------------ 搜索

    /**
     * 逐个根地址尝试 GET；全部失败才抛异常（保留最后一次的失败原因）。
     */
    private fun getJson(path: String, headers: Map<String, String> = emptyMap()): JSONObject {
        var lastError: Exception? = null
        for (base in BASES) {
            try {
                return AnimeNet.getJson(base + path, headers)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IOException("bgm 接口不可达", lastError)
    }

    /** 逐个根地址尝试 GET 数组；全部失败才抛异常。 */
    private fun getJsonArray(path: String, headers: Map<String, String> = emptyMap()): JSONArray {
        var lastError: Exception? = null
        for (base in BASES) {
            try {
                return AnimeNet.getArray(base + path, headers)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IOException("bgm 接口不可达", lastError)
    }

    /** 逐个根地址尝试 POST JSON；全部失败才抛异常。 */
    private fun postJson(path: String, body: String): JSONObject {
        var lastError: Exception? = null
        for (base in BASES) {
            try {
                return JSONObject(AnimeNet.post(base + path, body, "application/json"))
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IOException("bgm 接口不可达", lastError)
    }

    /**
     * 按关键词搜番剧（type=2 固定为动画）。
     *
     * 官方搜索是 **POST** `/v0/search/subjects`（body 里放 keyword + filter），不是 GET 参数。
     */
    fun search(keyword: String, offset: Int = 0, limit: Int = SEARCH_LIMIT): SearchPage {
        val body = JSONObject().apply {
            put("keyword", keyword)
            put(
                "filter",
                JSONObject().put("type", JSONArray().put(2))
            )
        }
        return parseSearch(
            postJson("/v0/search/subjects?limit=$limit&offset=$offset", body.toString()),
            limit,
            offset
        )
    }

    fun parseSearch(root: JSONObject?, limit: Int, offset: Int): SearchPage {
        if (root == null) throw IOException("bgm 搜索返回为空")
        return parsePage(root, limit, offset)
    }

    // ------------------------------------------------------------------ 排行榜

    /**
     * 评分排行榜（bgm.tv 浏览接口 `GET /v0/subjects?type=2&sort=rank`）。
     *
     * 和搜索返回的是同一种 `{total, limit, offset, data}` 分页结构，所以直接复用 [SearchPage]；
     * `total` 这里是全站动画条目总数（约 9k），不是命中数。条目里带完整 `rating`
     * （score / rank / total），卡片能直接显示评分与名次。
     */
    fun ranking(offset: Int = 0, limit: Int = SEARCH_LIMIT): SearchPage {
        val path = "/v0/subjects?type=2&sort=rank&limit=$limit&offset=$offset"
        return parseRanking(getJson(path), limit, offset)
    }

    fun parseRanking(root: JSONObject?, limit: Int, offset: Int): SearchPage {
        if (root == null) throw IOException("bgm 排行榜返回为空")
        return parsePage(root, limit, offset)
    }

    /** 搜索 / 排行榜共用的分页解析：`data` 是 subject 数组，`total` 决定还有没有下一页。 */
    private fun parsePage(root: JSONObject, limit: Int, offset: Int): SearchPage {
        val items = ArrayList<BgmSubject>()
        val data = root.optJSONArray("data")
        if (data != null) {
            for (i in 0 until data.length()) {
                val subject = parseSubject(data.optJSONObject(i) ?: continue)
                if (subject != null) items.add(subject)
            }
        }
        val total = root.optInt("total", 0)
        val hasNext = offset + limit < total
        return SearchPage(items, hasNext, total)
    }

    // ------------------------------------------------------------------ 详情

    /** 拉取单个条目完整信息（评分 / 简介 / 标签 / 集数）。 */
    fun subject(id: Long): BgmSubject {
        val subject = parseSubject(getJson("/v0/subjects/$id"))
            ?: throw IOException("bgm 条目 $id 解析失败")
        return subject
    }

    /** 拉取条目全部剧集（按 sort 升序返回）。 */
    fun episodes(subjectId: Long): List<BgmEpisode> {
        val url = "/v0/episodes?subject_id=$subjectId&type=0&limit=200&offset=0"
        return parseEpisodes(getJson(url))
    }

    fun parseEpisodes(root: JSONObject?): List<BgmEpisode> {
        if (root == null) throw IOException("bgm 剧集返回为空")
        val out = ArrayList<BgmEpisode>()
        val data = root.optJSONArray("data") ?: return out
        for (i in 0 until data.length()) {
            val e = data.optJSONObject(i) ?: continue
            val name = e.optString("name", "")
            if (name.isEmpty()) continue
            out.add(
                BgmEpisode(
                    id = e.optLong("id", 0L),
                    name = name,
                    nameCn = e.optString("name_cn", ""),
                    sort = e.optDouble("sort", (out.size + 1).toDouble()),
                    airDate = e.optString("airdate", e.optString("air_date", "")),
                )
            )
        }
        out.sortBy { it.sort }
        return out
    }

    // ------------------------------------------------------------------ 时间表

    /** 本周放送时间表（含当天条目的评分/封面）。 */
    fun calendar(): List<BgmCalendarDay> = parseCalendarArray(getJsonArray("/calendar"))

    /** [root] 应为 `JSONArray`（/calendar 返回数组，单独走数组解析）。 */
    fun parseCalendarArray(root: JSONArray?): List<BgmCalendarDay> {
        if (root == null) throw IOException("bgm 时间表返回为空")
        val out = ArrayList<BgmCalendarDay>()
        for (i in 0 until root.length()) {
            val day = root.optJSONObject(i) ?: continue
            val weekday = day.optJSONObject("weekday")?.optInt("id", 0) ?: 0
            if (weekday <= 0) continue
            val weekdayCn = day.optJSONObject("weekday")?.optString("cn", "") ?: ""
            val items = ArrayList<BgmSubject>()
            val arr = day.optJSONArray("items")
            if (arr != null) {
                for (j in 0 until arr.length()) {
                    val item = arr.optJSONObject(j) ?: continue
                    val s = parseSubject(item)
                    if (s != null) items.add(s)
                }
            }
            out.add(BgmCalendarDay(weekday, weekdayCn, items))
        }
        return out
    }

    // ------------------------------------------------------------------ 解析

    /**
     * 把 subject 对象转成 [BgmSubject]；标题为空返回 null（条目无效）。
     */
    fun parseSubject(obj: JSONObject?): BgmSubject? {
        if (obj == null) return null
        val id = obj.optLong("id", 0L)
        val name = obj.optString("name", "")
        val nameCn = obj.optString("name_cn", "")
        if (id <= 0L || (name.isEmpty() && nameCn.isEmpty())) return null

        val rating = obj.optJSONObject("rating")
        val score = rating?.optDouble("score", 0.0) ?: 0.0
        val rank = rating?.optInt("rank", 0) ?: 0
        val ratingTotal = rating?.optInt("total", 0) ?: 0

        val images = obj.optJSONObject("images")
        val cover = images?.optString("large", "") ?: ""

        val tags = ArrayList<String>()
        val tagArr = obj.optJSONArray("tags")
        if (tagArr != null) {
            for (i in 0 until tagArr.length()) {
                val tag = tagArr.optJSONObject(i)?.optString("name", "") ?: ""
                if (tag.isNotEmpty()) tags.add(tag)
            }
        }

        return BgmSubject(
            id = id,
            name = name,
            nameCn = nameCn,
            summary = obj.optString("summary", ""),
            cover = cover,
            score = score,
            rank = rank,
            ratingTotal = ratingTotal,
            eps = obj.optInt("eps", 0).takeIf { it > 0 }
                ?: obj.optInt("total_episodes", 0),
            date = obj.optString("date", ""),
            tags = tags,
        )
    }
}
