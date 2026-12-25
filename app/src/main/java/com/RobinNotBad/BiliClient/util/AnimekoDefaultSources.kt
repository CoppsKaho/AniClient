package com.RobinNotBad.BiliClient.util

/**
 * Animeko 官方订阅链接常量（AniClient 公开版）。
 *
 * 公开仓库出于合规考虑**默认不预装**第三方采集源，只把 Animeko 官方订阅链接提供给用户，
 * 由用户在「番剧源管理」页手动点击「填入官方订阅链接」并导入。导入后按 12 小时周期自动更新。
 */
object AnimekoDefaultSources {

    /** Animeko 官方默认订阅（web-selector + json-api，不含 rss BT 源）。 */
    const val SUBSCRIPTION_URL = "https://sub.creamycake.org/v1/css1.json"
}
