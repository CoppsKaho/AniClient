package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.DanmakuElem
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/**
 * 第三方弹幕源：弹弹play（DandanPlay）。
 *
 * 弹弹play 按「番名 + 集数」搜到 episodeId，再拉评论 JSON，转成工程已有的
 * [DanmakuElem]（毫秒时间戳，与 B 站弹幕同一模型），上层可直接灌进
 * DanmakuFlameMaster 或先转成 B 站 XML（[toBiliXml]）走现成的 XML 解析器。
 *
 * 参考：https://api.dandanplay.net/
 */
object DanmakuSourceApi {

    /** 搜索命中的一集。 */
    class Episode(val id: Long, val animeTitle: String, val episodeTitle: String)

    private const val SEARCH_URL = "https://api.dandanplay.net/api/v2/search/episodes"

    /** 用番名 + 集号搜弹幕，返回候选集列表（第一个通常是正集）。 */
    fun search(title: String, episodeNumber: Int): List<Episode> {
        val anime = URLEncoder.encode(title, "UTF-8")
        val url = "$SEARCH_URL?anime=$anime&episode=$episodeNumber"
        return parseSearch(AnimeNet.getJson(url))
    }

    fun parseSearch(root: JSONObject?): List<Episode> {
        if (root == null) return emptyList()
        val out = ArrayList<Episode>()
        val episodes = root.optJSONArray("episodes")
        if (episodes != null) {
            for (i in 0 until episodes.length()) {
                val e = episodes.optJSONObject(i) ?: continue
                out.add(
                    Episode(
                        id = e.optLong("episodeId", 0L),
                        animeTitle = e.optString("animeTitle", ""),
                        episodeTitle = e.optString("episodeTitle", ""),
                    )
                )
            }
        }
        // episodes 为空时，回退到 animes[].episodes[] 里找
        if (out.isEmpty()) {
            val animes = root.optJSONArray("animes")
            if (animes != null) {
                for (i in 0 until animes.length()) {
                    val animeObj = animes.optJSONObject(i) ?: continue
                    val animeTitle = animeObj.optString("animeTitle", "")
                    val eps = animeObj.optJSONArray("episodes")
                    if (eps == null) continue
                    for (j in 0 until eps.length()) {
                        val e = eps.optJSONObject(j) ?: continue
                        out.add(
                            Episode(
                                id = e.optLong("episodeId", 0L),
                                animeTitle = animeTitle,
                                episodeTitle = e.optString("episodeTitle", ""),
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    /** 拉取一集的全部弹幕。 */
    fun comments(episodeId: Long): List<DanmakuElem> {
        val url = "https://api.dandanplay.net/api/v2/comment/$episodeId"
        return parseComments(AnimeNet.getJson(url))
    }

    fun parseComments(root: JSONObject?): List<DanmakuElem> {
        if (root == null) return emptyList()
        val out = ArrayList<DanmakuElem>()
        val comments = root.optJSONArray("comments") ?: return out
        for (i in 0 until comments.length()) {
            val c = comments.optJSONObject(i) ?: continue
            val elem = toDanmakuElem(c)
            if (elem != null) out.add(elem)
        }
        return out
    }

    /**
     * 把弹弹play 的一条评论转成 [DanmakuElem]。
     *
     * 评论格式：`{cid, p:"time,mode,color,uid", m:"content"}`，time 单位秒。
     */
    fun toDanmakuElem(c: JSONObject): DanmakuElem? {
        val content = c.optString("m", "")
        if (content.isEmpty()) return null
        val p = c.optString("p", "").split(",")
        if (p.size < 4) return null
        val timeSec = p[0].toDoubleOrNull() ?: return null
        val mode = p[1].toIntOrNull() ?: 1
        val color = p[2].toIntOrNull() ?: 0xFFFFFF
        val uid = p[3]
        return DanmakuElem(
            c.optLong("cid", 0L),
            (timeSec * 1000).toInt(),
            mode,
            25, // 标准字号
            color,
            uid, // midHash 复用 uid
            content,
            System.currentTimeMillis() / 1000,
            0, "", 0, "", 0, "",
        )
    }

    /**
     * 把一批弹幕转成 B 站 XML（`<i><d p="…">…</d></i>`）。
     *
     * `p` = progress(ms),mode,fontsize,color,ctime,pool,midHash,dmid，
     * 与 DanmakuFlameMaster 的 `BiliDanmukuParser` 输入格式一致。
     */
    fun toBiliXml(elems: List<DanmakuElem>): String {
        val sb = StringBuilder()
        sb.append("<i>\n")
        for (e in elems) {
            val p = "${e.progress},${e.mode},${e.fontsize},${e.color},${e.ctime},${e.pool},${escape(e.midHash)},${e.id}"
            sb.append("<d p=\"").append(p).append("\">").append(escape(e.content)).append("</d>\n")
        }
        sb.append("</i>")
        return sb.toString()
    }

    private fun escape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
