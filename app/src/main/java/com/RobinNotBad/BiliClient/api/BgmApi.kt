package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.BgmCalendarDay
import com.RobinNotBad.BiliClient.model.BgmComment
import com.RobinNotBad.BiliClient.model.BgmEpisode
import com.RobinNotBad.BiliClient.model.BgmSubject
import com.RobinNotBad.BiliClient.model.BgmUser
import com.RobinNotBad.BiliClient.model.FollowItem
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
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

    /** 网页站点（吐槽页、登录页）没有反代，只能直连；打不开时对应功能给出提示。 */
    private const val SITE_BASE = "https://bgm.tv"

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

    /**
     * 取字符串字段，并把 JSON 的 null（org.json 的 optString 会返回字面量 "null"）归一成空串。
     *
     * 详情页 meta 里出现字面量 `null` 就是这个原因：bgm 的 `date` 字段对未定档条目是 null。
     */
    private fun str(obj: JSONObject, key: String, fallback: String = ""): String {
        val raw = obj.optString(key, fallback)
        return if (raw == "null" || raw == "undefined") fallback else raw
    }

    fun parseEpisodes(root: JSONObject?): List<BgmEpisode> {
        if (root == null) throw IOException("bgm 剧集返回为空")
        val out = ArrayList<BgmEpisode>()
        val data = root.optJSONArray("data") ?: return out
        for (i in 0 until data.length()) {
            val e = data.optJSONObject(i) ?: continue
            val name = str(e, "name")
            if (name.isEmpty()) continue
            out.add(
                BgmEpisode(
                    id = e.optLong("id", 0L),
                    name = name,
                    nameCn = str(e, "name_cn"),
                    sort = e.optDouble("sort", (out.size + 1).toDouble()),
                    airDate = str(e, "airdate").ifBlank { str(e, "air_date") },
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
        val name = str(obj, "name")
        val nameCn = str(obj, "name_cn")
        if (id <= 0L || (name.isEmpty() && nameCn.isEmpty())) return null

        val rating = obj.optJSONObject("rating")
        val score = rating?.optDouble("score", 0.0) ?: 0.0
        val rank = rating?.optInt("rank", 0) ?: 0
        val ratingTotal = rating?.optInt("total", 0) ?: 0

        val images = obj.optJSONObject("images")
        val cover = images?.let { str(it, "large") } ?: ""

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
            summary = str(obj, "summary"),
            cover = normalizeImageUrl(cover),
            score = score,
            rank = rank,
            ratingTotal = ratingTotal,
            eps = obj.optInt("eps", 0).takeIf { it > 0 }
                ?: obj.optInt("total_episodes", 0),
            date = str(obj, "date"),
            tags = tags,
        )
    }

    // ------------------------------------------------------------------ 图片地址

    /**
     * 图片地址归一：补全协议、把 `lain.bgm.tv` 换到社区图床反代 `bgmimg.anibt.net`。
     *
     * 反代站（bgmapi.anibt.net）把封面改写成 bgmimg，但旧版 API / 吐槽页给的是
     * `//lain.bgm.tv/...` 或 `http://lain.bgm.tv/...`——直连图片站同样依赖能访问 bgm.tv 的网络，
     * 统一换走反代后，没开联网工具也能看到封面和头像。
     */
    fun normalizeImageUrl(url: String?): String {
        if (url.isNullOrBlank()) return ""
        var u = url.trim()
        if (u.startsWith("//")) u = "https:$u"
        u = u.replace("http://", "https://")
        return u.replace("https://lain.bgm.tv/", "https://bgmimg.anibt.net/")
    }

    // ------------------------------------------------------------------ 用户 / 账号

    /** 旧版 API 的用户信息（`GET /user/{uid}`，无需登录）。 */
    fun user(uid: Long): BgmUser? = parseUser(getJson("/user/$uid"))

    fun parseUser(obj: JSONObject?): BgmUser? {
        val user = BgmUser.fromJson(obj) ?: return null
        return user.copy(avatar = normalizeImageUrl(user.avatar))
    }

    /**
     * 读单个条目的收藏状态（旧版 API `GET /collection/{subject_id}`，需要 Cookie）。
     *
     * 返回 1~5 对应 想看/在看/看过/搁置/抛弃，没收藏或解析不到返回 0。
     */
    fun collectionStatus(cookie: String, subjectId: Long): Int {
        val obj = try {
            getJson("/collection/$subjectId", cookieHeaders(cookie))
        } catch (e: Exception) {
            return 0
        }
        return parseCollectionStatus(obj)
    }

    fun parseCollectionStatus(obj: JSONObject?): Int {
        if (obj == null) return 0
        val statusObj = obj.optJSONObject("status")
        val raw = statusObj?.optInt("id", 0) ?: obj.optInt("status", 0)
        return normalizeStatus(raw)
    }

    /**
     * 把追番状态写回 Bangumi（旧版 API `POST /collection/{subject_id}/update`，需要 Cookie）。
     *
     * 返回 true 表示服务端接受了这次写入。失败不抛异常，由调用方提示。
     */
    fun updateCollection(cookie: String, subjectId: Long, status: Int): Boolean {
        val cat = statusCategory(status) ?: return false
        val headerMap = cookieHeaders(cookie)
        for (base in BASES) {
            try {
                AnimeNet.postForm(
                    "$base/collection/$subjectId/update",
                    mapOf("status" to cat),
                    headerMap
                )
                return true
            } catch (e: Exception) {
                // 换下一个反代/官方地址重试
            }
        }
        return false
    }

    /**
     * 拉取某个用户的动画收藏（v0 `GET /v0/users/{username}/collections`）。
     *
     * 公开收藏无需登录；[username] 是登录名（不是昵称），从登录态里取。
     * 返回 (列表, 是否还有下一页)。
     */
    fun userCollections(username: String, offset: Int = 0, limit: Int = 50): Pair<List<FollowItem>, Boolean> {
        if (username.isBlank()) throw IOException("缺少 Bangumi 登录名")
        val path = "/v0/users/${URLEncoder.encode(username, "UTF-8")}/collections" +
            "?subject_type=2&limit=$limit&offset=$offset"
        return parseCollections(getJson(path), offset, limit)
    }

    fun parseCollections(root: JSONObject?, offset: Int, limit: Int): Pair<List<FollowItem>, Boolean> {
        if (root == null) throw IOException("bgm 收藏返回为空")
        val out = ArrayList<FollowItem>()
        val data = root.optJSONArray("data")
        if (data != null) {
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val subject = item.optJSONObject("subject") ?: continue
                val id = item.optLong("subject_id", subject.optLong("id", 0L))
                if (id <= 0L) continue
                val nameCn = subject.optString("name_cn", "")
                val name = subject.optString("name", "")
                val title = nameCn.ifEmpty { name }
                if (title.isEmpty()) continue
                val score = subject.optJSONObject("rating")?.optDouble("score", 0.0)
                    ?: subject.optDouble("score", 0.0)
                out.add(
                    FollowItem(
                        subjectId = id,
                        title = title,
                        cover = normalizeImageUrl(
                            subject.optJSONObject("images")?.optString("large", "")
                        ),
                        score = score,
                        status = normalizeStatus(item.optInt("type", 0)),
                        updatedAt = System.currentTimeMillis(),
                    )
                )
            }
        }
        val total = root.optInt("total", 0)
        return out to (offset + limit < total)
    }

    /** 收藏 type 归一：1~5 直接用（wish/do/collect/on_hold/drop），其它归 0。 */
    fun normalizeStatus(raw: Int): Int = if (raw in 1..5) raw else 0

    /** 本地状态码 → 旧版 API 的 category 字符串。 */
    fun statusCategory(status: Int): String? = when (status) {
        1 -> "wish"
        2 -> "do"
        3 -> "collect"
        4 -> "on_hold"
        5 -> "drop"
        else -> null
    }

    private fun cookieHeaders(cookie: String): Map<String, String> =
        if (cookie.isBlank()) emptyMap() else mapOf("Cookie" to cookie)

    // ------------------------------------------------------------------ 吐槽（HTML）

    /**
     * 拉条目吐槽：`GET https://bgm.tv/subject/{id}/comments`。
     *
     * 吐槽没有公开 API，只能解析网页；站点被墙时抛异常，由页面提示「需要联网工具」。
     */
    fun comments(subjectId: Long, cookie: String? = null): List<BgmComment> {
        val headers = HashMap<String, String>()
        if (!cookie.isNullOrBlank()) headers["Cookie"] = cookie
        val html = AnimeNet.get("$SITE_BASE/subject/$subjectId/comments", headers)
        return parseComments(html)
    }

    /**
     * 解析吐槽页 HTML。
     *
     * 结构依据 26.12.13 抓到的实际页面：每条吐槽是
     * `div#comment_box div.item.clearit[data-item-user]`，里面有 `a.avatar`（背景图）、
     * `a.l`（昵称）、`span.starlight`（星级 class 形如 `starlight stars5`）、
     * 两个 `small.grey`（观看向导、时间）和 `p.comment`（正文）。
     */
    fun parseComments(html: String?): List<BgmComment> {
        if (html.isNullOrBlank()) return emptyList()
        val doc = Jsoup.parse(html)
        val out = ArrayList<BgmComment>()
        for (el in doc.select("div#comment_box div.item[data-item-user]")) {
            val name = el.selectFirst("a.l")?.text()?.trim().orEmpty()
            val text = el.selectFirst("p.comment")?.text()?.trim().orEmpty()
            if (name.isEmpty() && text.isEmpty()) continue
            val avatarStyle = el.selectFirst("a.avatar span.avatarNeue")?.attr("style") ?: ""
            val avatar = Regex("""url\(['"]?([^'")]+)['"]?\)""").find(avatarStyle)?.groupValues?.get(1)
            val starClass = el.selectFirst("span.starlight")?.className() ?: ""
            val stars = Regex("""stars(\d+)""").find(starClass)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val greys = el.select("small.grey").map { it.text().trim() }
            // bgm 的时间是「@ 2026-10-18 12:29」，去掉前缀的 @ 才是干净的日期
            val date = greys.lastOrNull { Regex("""\d{4}-\d{2}-\d{2}""").containsMatchIn(it) }
                ?.removePrefix("@")?.trim() ?: ""
            out.add(
                BgmComment(
                    username = name,
                    avatar = normalizeImageUrl(avatar),
                    stars = stars,
                    date = date,
                    text = text,
                )
            )
        }
        return out
    }
}
