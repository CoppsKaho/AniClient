package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.VideoCard
import com.RobinNotBad.BiliClient.model.Bangumi

/**
 * 用 B 站番剧弹幕给采集站的番剧配弹幕（「反向作用」到番剧上）。
 *
 * 链路：标题搜索聚合接口 → 取 media_bangumi 结果 → `BangumiApi.getBangumi` 拿剧集 cid
 * → 拼 `https://comment.bilibili.com/{cid}.xml`（播放页的 DanmakuFileFetcher 会下载并解析）。
 *
 * 全部失败都静默返回 null：弹幕拿不到不影响播放。B 站搜索有风控，[SearchApi] 内部已做 WBI
 * 签名与旧接口兜底，这里只负责「按集号挑剧集」。
 */
object BilibiliDanmakuMatcher {

    /**
     * @param title 番剧标题（bgm.tv 中文名优先）
     * @param episodeNumber 集号（从 1 起；<=0 时取第一集）
     * @return 弹幕 XML 地址；匹配不到返回 null
     */
    fun findDanmakuXmlUrl(title: String, episodeNumber: Int): String? {
        if (title.isBlank()) return null
        return try {
            val results = SearchApi.search(title, 1) ?: return null
            val cards = ArrayList<VideoCard>()
            SearchApi.getVideosFromSearchResult(results, cards, true)
            val bangumi = cards.firstOrNull { it.type == "media_bangumi" } ?: return null
            if (bangumi.aid <= 0L) return null

            val detail: Bangumi = BangumiApi.getBangumi(bangumi.aid)
            val episodes = ArrayList<Bangumi.Episode>()
            for (section in detail.sectionList.orEmpty()) {
                episodes.addAll(section.episodeList.orEmpty())
            }
            if (episodes.isEmpty()) return null

            val index = if (episodeNumber in 1..episodes.size) episodeNumber - 1 else 0
            val ep = episodes[index]
            if (ep.cid <= 0L) return null
            "https://comment.bilibili.com/${ep.cid}.xml"
        } catch (e: Exception) {
            null
        }
    }
}
