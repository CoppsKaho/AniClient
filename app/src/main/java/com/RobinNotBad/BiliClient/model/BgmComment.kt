package com.RobinNotBad.BiliClient.model

/**
 * Bangumi（bgm.tv）条目下的一条吐槽 / 评论。
 *
 * 吐槽没有公开 API（v0 只有条目、剧集、收藏），只能解析条目吐槽页
 * `https://bgm.tv/subject/{id}/comments` 的 HTML。字段都做了缺省兜底：
 * 拿不到头像 / 星级时列表照样能显示文字。
 */
data class BgmComment(
    /** 发表者昵称。 */
    val username: String,
    /** 头像地址（bgm.tv 可能返回 `//lain.bgm.tv/...` 协议相对地址，解析时已补 https）。 */
    val avatar: String,
    /** 评分星级（bgm.tv 满分 10，拿不到就是 0）。 */
    val stars: Int,
    /** 发表时间文本（原样保留网页上的 "2026-10-18 12:29"）。 */
    val date: String,
    /** 正文（已去 HTML 标签与首尾空白）。 */
    val text: String,
)
