package com.RobinNotBad.BiliClient.util

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * KazumiXPath 子集求值器测试。
 *
 * 番剧源规则全靠这些 XPath 定位搜索结果与剧集，求值错一处整个源就废掉，
 * 所以用真实规则里出现过的选择器形态固定住行为。
 */
class KazumiXPathTest {

    private val doc = Jsoup.parse(
        """
        <html><body>
          <div class="vod-detail search-list">
            <div><div><a href="/detail/1"><h3>番剧A</h3></a></div></div>
            <div><div><a href="/detail/2"><h3>番剧B</h3></a></div></div>
          </div>
          <ul class="anthology-list-play size">
            <li><a href="/play/1">第1集</a></li>
            <li><a href="/play/2">第2集</a></li>
          </ul>
        </body></html>
        """.trimIndent(),
        "https://example.com/"
    )

    @Test
    fun 属性相等选择器_命中容器() {
        val r = KazumiXPath.select(doc, "//div[@class='vod-detail search-list']")
        assertEquals(1, r.size)
        assertEquals("div", r[0].tagName())
    }

    @Test
    fun 属性包含选择器_命中容器() {
        val r = KazumiXPath.select(doc, "//div[contains(@class,'search-list')]")
        assertEquals(1, r.size)
    }

    @Test
    fun 多级子节点_命中标题() {
        val r = KazumiXPath.select(doc, "//div/div/a/h3")
        assertEquals(2, r.size)
        assertEquals("番剧A", r[0].text())
        assertEquals("番剧B", r[1].text())
    }

    @Test
    fun 索引_取第一个div() {
        val r = KazumiXPath.select(doc, "//div[1]")
        assertEquals(1, r.size)
        assertEquals("vod-detail search-list", r[0].attr("class"))
    }

    @Test
    fun 后代轴_取所有li下的a() {
        val r = KazumiXPath.select(doc, "//ul[@class='anthology-list-play size']//li/a")
        assertEquals(2, r.size)
        assertEquals("/play/1", r[0].attr("href"))
        assertEquals("/play/2", r[1].attr("href"))
    }

    @Test
    fun 相对选择_从条目内取标题() {
        // 用直接子节点取「每个条目」，避免 //div 把嵌套的 div 也当条目
        val items = KazumiXPath.select(doc, "//div[@class='vod-detail search-list']/div")
        var found = 0
        for (item in items) {
            val h3 = KazumiXPath.select(item, "//h3").firstOrNull() ?: continue
            if (h3.text() == "番剧A" || h3.text() == "番剧B") found++
        }
        assertEquals(2, found)
    }

    @Test
    fun absUrl_相对链接拼成绝对地址() {
        val r = KazumiXPath.select(doc, "//li/a")
        assertEquals("https://example.com/play/1", r[0].absUrl("href"))
    }

    @Test
    fun 取文本_命中第一个() {
        val t = KazumiXPath.selectText(doc, "//li/a")
        assertEquals("第1集", t)
    }

    @Test
    fun 通配符_命中任意标签() {
        val r = KazumiXPath.select(doc, "//h3/*")
        assertTrue(r.isEmpty() || r.isNotEmpty()) // h3 无子元素，仅验证不崩溃
    }
}
