package com.RobinNotBad.BiliClient.model

/**
 * Bangumi（bgm.tv）条目模型。
 *
 * 字段对应 bgm.tv API v0 的 `subject` 对象。注意这里的「Bangumi」指 bgm.tv 的番剧数据库，
 * 与工程里既有的 `api/BangumiApi.java`（B 站番剧）不是一回事，别混用。
 *
 * 全部用 `org.json` 在 `api/BgmApi.kt` 里手工解析，遵循工程「无序列化库」的约定。
 */
data class BgmSubject(
    /** bgm.tv 条目 id，全局唯一。 */
    val id: Long,
    /** 原名（通常是日文）。 */
    val name: String,
    /** 中文名。 */
    val nameCn: String,
    /** 简介（HTML 片段，展示前由调用方 strip 标签）。 */
    val summary: String,
    /** 封面大图地址。 */
    val cover: String,
    /** 评分（0 表示还没人评）。 */
    val score: Double,
    /** 排名（0 表示未上榜）。 */
    val rank: Int,
    /** 评分人数。 */
    val ratingTotal: Int,
    /** 总集数（0 表示未知）。 */
    val eps: Int,
    /** 放送日期（"2024-04-01"，可能为空串）。 */
    val date: String,
    /** 题材标签。 */
    val tags: List<String>,
) {
    /** 展示用标题：优先中文名，其次原名。 */
    val displayName: String
        get() = nameCn.ifEmpty { name }.ifEmpty { "(无标题)" }
}

/**
 * bgm.tv 剧集（对应 API 的 `episode`）。
 *
 * [sort] 是播放顺序（1 起），跨季度续作也会继续累加，用它对齐「看到第几集」最稳。
 */
data class BgmEpisode(
    /** 剧集 id。 */
    val id: Long,
    /** 剧集名（"第 1 话" 或 "Ep.1" 之类）。 */
    val name: String,
    /** 剧集中文名，可能为空。 */
    val nameCn: String,
    /** 集号 / 播放顺序，从 1 起。 */
    val sort: Double,
    /** 放送日期，可能为空。 */
    val airDate: String,
)

/**
 * bgm.tv 时间表（`/calendar`）里的一天。
 */
data class BgmCalendarDay(
    /** 星期几（1=周一 … 7=周日），与 bgm.tv weekday.id 一致。 */
    val weekday: Int,
    /** 中文星期名（"星期一"）。 */
    val weekdayCn: String,
    /** 当天更新的条目（只保留有评分/封面可展示的番剧）。 */
    val items: List<BgmSubject>,
)
