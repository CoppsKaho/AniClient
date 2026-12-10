package com.RobinNotBad.BiliClient.model

import org.json.JSONObject

/**
 * 一条本地追番记录（对应 bgm.tv 的一个条目 + 用户观看状态）。
 *
 * 状态码沿用 bgm.tv 的 collection type，便于将来做 Bangumi 追番同步：
 * 1=想看 2=在看 3=看过 4=搁置 5=抛弃。
 */
data class FollowItem(
    /** bgm.tv 条目 id（全局唯一）。 */
    val subjectId: Long,
    /** 标题（中文名优先）。 */
    val title: String,
    /** 封面大图地址。 */
    val cover: String,
    /** 评分（0 表示未开分）。 */
    val score: Double,
    /** 观看状态（1~5）。 */
    val status: Int,
    /** 收藏/更新时刻（毫秒）。 */
    val updatedAt: Long,
) {
    companion object {
        const val STATUS_WISH = 1
        const val STATUS_DOING = 2
        const val STATUS_COLLECT = 3
        const val STATUS_ON_HOLD = 4
        const val STATUS_DROPPED = 5

        fun fromJson(obj: JSONObject): FollowItem? {
            val subjectId = obj.optLong("subjectId", 0L)
            val title = obj.optString("title", "")
            if (subjectId <= 0L || title.isEmpty()) return null
            return FollowItem(
                subjectId = subjectId,
                title = title,
                cover = obj.optString("cover", ""),
                score = obj.optDouble("score", 0.0),
                status = obj.optInt("status", STATUS_WISH).coerceIn(STATUS_WISH, STATUS_DROPPED),
                updatedAt = obj.optLong("updatedAt", 0L),
            )
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("subjectId", subjectId)
        put("title", title)
        put("cover", cover)
        put("score", score)
        put("status", status)
        put("updatedAt", updatedAt)
    }
}
