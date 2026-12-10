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

    /** bgm.tv API v0 根地址。 */
    private const val BASE = "https://api.bgm.tv"

    /** 每页搜索条数（bgm.tv 上限 25）。 */
    private const val SEARCH_LIMIT = 20

    /** 一页搜索结果。[hasNext] 只表示分页，失败抛异常而不是 hasNext=false。 */
    class SearchPage(val items: List<BgmSubject>, val hasNext: Boolean, val total: Int)

    // ------------------------------------------------------------------ 搜索

    /** 按关键词搜番剧（type=2 固定为动画）。 */
    fun search(keyword: String, offset: Int = 0, limit: Int = SEARCH_LIMIT): SearchPage {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val url = "$BASE/v0/search/subjects?type=2&q=$q&limit=$limit&offset=$offset"
        return parseSearch(AnimeNet.getJson(url), limit, offset)
    }

    fun parseSearch(root: JSONObject?, limit: Int, offset: Int): SearchPage {
        if (root == null) throw IOException("bgm 搜索返回为空")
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
        val subject = parseSubject(AnimeNet.getJson("$BASE/v0/subjects/$id"))
            ?: throw IOException("bgm 条目 $id 解析失败")
        return subject
    }

    /** 拉取条目全部剧集（按 sort 升序返回）。 */
    fun episodes(subjectId: Long): List<BgmEpisode> {
        val url = "$BASE/v0/episodes?subject_id=$subjectId&type=0&limit=200&offset=0"
        return parseEpisodes(AnimeNet.getJson(url))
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
                    airDate = e.optString("air_date", ""),
                )
            )
        }
        out.sortBy { it.sort }
        return out
    }

    // ------------------------------------------------------------------ 时间表

    /** 本周放送时间表（含当天条目的评分/封面）。 */
    fun calendar(): List<BgmCalendarDay> = parseCalendar(AnimeNet.getJson("$BASE/calendar"))

    fun parseCalendar(root: JSONObject?): List<BgmCalendarDay> {
        if (root == null) throw IOException("bgm 时间表返回为空")
        // /calendar 返回的是 JSON 数组，但 getJson 已包成 JSONObject，这里兼容两种入口：
        // 直接解析时若传入的是数组，用 optJSONArray 处理不了，因此改为在调用侧传数组。
        throw IOException("日历解析需数组入口")
    }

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
