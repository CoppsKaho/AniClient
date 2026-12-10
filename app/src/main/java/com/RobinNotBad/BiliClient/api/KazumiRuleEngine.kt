package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.KazumiEpisode
import com.RobinNotBad.BiliClient.model.KazumiRoad
import com.RobinNotBad.BiliClient.model.KazumiRule
import com.RobinNotBad.BiliClient.model.KazumiSearchItem
import com.RobinNotBad.BiliClient.util.KazumiXPath
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.net.URLEncoder

/**
 * Kazumi 规则引擎：规则驱动「搜索 → 选集」。
 *
 * 规则负责把引擎带到最终的播放页，视频直链的嗅探在 [VideoSniffer] 里，二者分离。
 * 所有解析函数只依赖字符串 / [Document]，可被 JVM 单测覆盖；网络请求只走 [AnimeNet]。
 */
object KazumiRuleEngine {

    /** 按关键词搜索，返回作品列表。 */
    fun search(rule: KazumiRule, keyword: String): List<KazumiSearchItem> {
        val q = URLEncoder.encode(keyword, "UTF-8")
        val url = rule.searchURL.replace("@keyword", q)
        val html = AnimeNet.get(url, rule.headers)
        return parseSearch(rule, html, url)
    }

    fun parseSearch(rule: KazumiRule, html: String, pageUrl: String): List<KazumiSearchItem> {
        val doc = Jsoup.parse(html, pageUrl)
        val items = KazumiXPath.select(doc, rule.searchList)
        val out = ArrayList<KazumiSearchItem>()
        for (item in items) {
            val nameEl = KazumiXPath.select(item, rule.searchName).firstOrNull() ?: continue
            val resultEl = KazumiXPath.select(item, rule.searchResult).firstOrNull() ?: continue
            val title = nameEl.text().trim()
            val href = resultEl.absUrl("href")
            if (title.isEmpty() || href.isEmpty()) continue
            out.add(KazumiSearchItem(title, href))
        }
        if (out.isEmpty()) throw IOException("规则「${rule.name}」没有搜到结果（选择器可能失效）")
        return out
    }

    /** 拉取选集页，按线路分组返回剧集。 */
    fun episodes(rule: KazumiRule, detailUrl: String): List<KazumiRoad> {
        val html = AnimeNet.get(detailUrl, rule.headers)
        return parseEpisodes(rule, html, detailUrl)
    }

    fun parseEpisodes(rule: KazumiRule, html: String, pageUrl: String): List<KazumiRoad> {
        val doc = Jsoup.parse(html, pageUrl)
        val roads = KazumiXPath.select(doc, rule.chapterRoads)
        val out = ArrayList<KazumiRoad>()
        var roadIndex = 0
        for (road in roads) {
            roadIndex++
            val eps = ArrayList<KazumiEpisode>()
            for (ep in KazumiXPath.select(road, rule.chapterResult)) {
                val href = ep.absUrl("href")
                if (href.isEmpty()) continue
                val title = ep.text().trim().ifEmpty { "第${eps.size + 1}集" }
                eps.add(KazumiEpisode(title, href))
            }
            if (eps.isNotEmpty()) out.add(KazumiRoad("线路$roadIndex", eps))
        }
        if (out.isEmpty()) throw IOException("规则「${rule.name}」没有解析到剧集")
        return out
    }
}
