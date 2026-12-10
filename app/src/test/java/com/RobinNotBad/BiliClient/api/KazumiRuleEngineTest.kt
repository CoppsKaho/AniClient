package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.KazumiRule
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Kazumi 规则引擎解析测试（搜索 / 选集）。
 *
 * 规则是 JSON 驱动的，搜索与选集全靠 XPath 选择器命中；这里用一条结构清晰的规则
 * + 两段 HTML，验证「搜索结果 → 线路 → 剧集」整条链路。
 */
class KazumiRuleEngineTest {

    private val rule = KazumiRule.fromJson(
        JSONObject(
            """
            {
              "name":"test","version":"1.0",
              "baseURL":"https://example.com/",
              "searchURL":"https://example.com/search?wd=@keyword",
              "searchList":"//div[@class='item']",
              "searchName":"//h3",
              "searchResult":"//a",
              "chapterRoads":"//ul[@class='eps']",
              "chapterResult":"//li/a"
            }
            """.trimIndent()
        )
    )!!

    @Test
    fun 规则解析_核心字段齐全() {
        assertEquals("test", rule.name)
        assertEquals("https://example.com/", rule.baseURL)
        assertNull(KazumiRule.fromJson(JSONObject("""{"name":"x"}"""))) // 缺字段
    }

    @Test
    fun 搜索_命中条目与链接() {
        val html = """
            <html><body>
            <div class="item"><a href="/detail/1"><h3>葬送的芙莉莲</h3></a></div>
            <div class="item"><a href="/detail/2"><h3>孤独摇滚</h3></a></div>
            </body></html>
        """.trimIndent()
        val items = KazumiRuleEngine.parseSearch(rule, html, "https://example.com/search")
        assertEquals(2, items.size)
        assertEquals("葬送的芙莉莲", items[0].title)
        assertEquals("https://example.com/detail/1", items[0].url)
    }

    @Test
    fun 选集_按线路分组() {
        val html = """
            <html><body>
            <ul class="eps">
              <li><a href="/play/1">第1集</a></li>
              <li><a href="/play/2">第2集</a></li>
            </ul>
            </body></html>
        """.trimIndent()
        val roads = KazumiRuleEngine.parseEpisodes(rule, html, "https://example.com/detail/2")
        assertEquals(1, roads.size)
        assertEquals("线路1", roads[0].name)
        assertEquals(2, roads[0].episodes.size)
        assertEquals("第1集", roads[0].episodes[0].title)
        assertEquals("https://example.com/play/1", roads[0].episodes[0].url)
    }
}
