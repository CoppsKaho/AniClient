package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.AnimekoRule
import com.RobinNotBad.BiliClient.model.KazumiRoad
import com.RobinNotBad.BiliClient.util.AnimekoJsonPath
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Animeko 数据源解析测试：CSS 搜索、JSONPath 搜索、两种选集格式。
 *
 * 用一份贴近真实订阅的 `mediaSources` 结构，覆盖 indexed / a / json-path-indexed
 * 三种搜索结果格式与 index-grouped / no-channel 两种选集格式。
 */
class AnimekoRuleEngineTest {

    private fun rule(json: String): AnimekoRule =
        AnimekoRule.fromJson(JSONObject(json))!!

    private val indexedRule = rule(
        """
        {
          "factoryId":"web-selector","version":2,
          "arguments":{
            "name":"测试源","tier":1,
            "searchConfig":{
              "searchUrl":"https://example.com/search.html?wd={keyword}",
              "rawBaseUrl":"https://example.com",
              "subjectFormatId":"indexed",
              "selectorSubjectFormatIndexed":{
                "selectNames":"div.detail-info > a > h3",
                "selectLinks":"div.detail-info > a"
              },
              "channelFormatId":"index-grouped",
              "selectorChannelFormatFlattened":{
                "selectChannelNames":"div.lines > span",
                "selectEpisodeLists":"div.eps-list",
                "selectEpisodesFromList":"li > a",
                "matchEpisodeSortFromName":"第\\s*(?<ep>.+)\\s*[话集]"
              },
              "matchVideo":{
                "matchVideoUrl":"\\.m3u8",
                "cookies":"quality=1080",
                "addHeadersToVideo":{"referer":"https://example.com/","userAgent":"UA-1"}
              }
            }
          }
        }
        """.trimIndent()
    )

    private val jsonRule = rule(
        """
        {
          "factoryId":"web-selector","version":2,
          "arguments":{
            "name":"JSON 源","tier":2,
            "searchConfig":{
              "searchUrl":"https://api.example.com/suggest?wd={keyword}",
              "rawBaseUrl":"https://www.example.com",
              "subjectFormatId":"json-path-indexed",
              "selectorSubjectFormatJsonPathIndexed":{
                "selectNames":"$.list[*]['name']",
                "selectLinks":"$.list[*]['id']",
                "linkTemplate":"/detail/{value}.html"
              },
              "channelFormatId":"no-channel",
              "selectorChannelFormatNoChannel":{
                "selectEpisodes":".myui-content__list a",
                "matchEpisodeSortFromName":"第\\s*(?<ep>.+)\\s*[话集]"
              }
            }
          }
        }
        """.trimIndent()
    )

    @Test
    fun 源解析_关键字段与不支持类型() {
        assertEquals("测试源", indexedRule.name)
        assertEquals("index-grouped", indexedRule.channelFormat)
        assertEquals("https://example.com", indexedRule.baseUrl)
        assertEquals("https://example.com/", indexedRule.videoReferer)
        assertEquals("quality=1080", indexedRule.videoCookies)

        // json-api 缺少 searchConfig 时跳过
        assertNull(AnimekoRule.fromJson(JSONObject("""{"factoryId":"json-api","arguments":{}}""")))
        // rss 等其它类型跳过
        assertNull(AnimekoRule.fromJson(JSONObject("""{"factoryId":"rss","arguments":{}}""")))
        // 新版请求式配置（search/subject 两段式）跳过
        assertNull(
            AnimekoRule.fromJson(
                JSONObject(
                    """{"factoryId":"web-selector","arguments":{"name":"新","searchConfig":{"search":{},"subject":{},"searchUrl":"https://x/y"}}}"""
                )
            )
        )
    }

    @Test
    fun 搜索_indexed格式按下标配对() {
        val html = """
            <html><body>
            <div class="detail-info"><a href="/detail/1"><h3>葬送的芙莉莲</h3></a></div>
            <div class="detail-info"><a href="/detail/2"><h3>孤独摇滚</h3></a></div>
            </body></html>
        """.trimIndent()
        val items = AnimekoRuleEngine.parseIndexedSearch(indexedRule, html, "https://example.com/search")
        assertEquals(2, items.size)
        assertEquals("葬送的芙莉莲", items[0].title)
        assertEquals("https://example.com/detail/1", items[0].url)
    }

    @Test
    fun 搜索_jsonPath配模板拼详情地址() {
        val body = """{"list":[{"name":"迷宫饭","id":123},{"name":"药屋少女","id":456}]}"""
        val items = AnimekoRuleEngine.parseJsonSearch(jsonRule, body, "https://api.example.com/suggest")
        assertEquals(2, items.size)
        assertEquals("迷宫饭", items[0].title)
        assertEquals("https://www.example.com/detail/123.html", items[0].url)
    }

    @Test
    fun 选集_多线路且集名归一化() {
        val html = """
            <html><body>
            <div class="lines"><span>线路A</span><span>线路B</span></div>
            <div class="eps-list">
              <li><a href="/play/a1">第1集</a></li>
              <li><a href="/play/a2">第2集</a></li>
            </div>
            <div class="eps-list">
              <li><a href="/play/b1">第1集</a></li>
            </div>
            </body></html>
        """.trimIndent()
        val roads = AnimekoRuleEngine.parseEpisodes(indexedRule, html, "https://example.com/detail/1")
        assertEquals(2, roads.size)
        assertEquals("线路A", roads[0].name)
        assertEquals("第1话", roads[0].episodes[0].title)
        assertEquals("https://example.com/play/a1", roads[0].episodes[0].url)
        assertEquals("线路B", roads[1].name)
        assertEquals(1, roads[1].episodes.size)
    }

    @Test
    fun 选集_单线路() {
        val html = """
            <html><body>
            <div class="myui-content__list">
              <a href="/v/1-1-1.html">第1集</a>
              <a href="/v/1-1-2.html">第2集</a>
            </div>
            </body></html>
        """.trimIndent()
        val roads = AnimekoRuleEngine.parseEpisodes(jsonRule, html, "https://www.example.com/detail/9.html")
        assertEquals(1, roads.size)
        assertEquals(2, roads[0].episodes.size)
        assertEquals("第2话", roads[0].episodes[1].title)
        assertEquals("https://www.example.com/v/1-1-2.html", roads[0].episodes[1].url)
    }

    @Test
    fun `搜索_a格式取title属性并应用链接模板`() {
        val aRule = rule(
            """
            {
              "factoryId":"web-selector","version":2,
              "arguments":{"name":"A格式源","searchConfig":{
                "searchUrl":"https://ex.test/search?wd={keyword}",
                "rawBaseUrl":"https://ex.test",
                "subjectFormatId":"a",
                "selectorSubjectFormatA":{"selectLists":"a.result","linkTemplate":"/detail{value}","id":"a"},
                "channelFormatId":"no-channel",
                "selectorChannelFormatNoChannel":{"selectEpisodes":"a.ep","matchEpisodeSortFromName":"第\\s*(?<ep>.+)\\s*[话集]"}
              }}
            }
            """.trimIndent()
        )
        val html = """<a class="result" href="/v/1" title="标题优先">链接文字</a><a class="result" href="/v/2">无 title</a>"""
        val items = AnimekoRuleEngine.parseASearch(aRule, html, "https://ex.test/search")
        assertEquals(2, items.size)
        assertEquals("标题优先", items[0].title)
        assertEquals("https://ex.test/detail/v/1", items[0].url)
        assertEquals("无 title", items[1].title)
    }

    @Test
    fun `搜索_indexed格式应用链接模板`() {
        val indexedWithTpl = rule(
            """
            {
              "factoryId":"web-selector","arguments":{"name":"模板源","searchConfig":{
                "searchUrl":"https://ex.test/s?wd={keyword}","rawBaseUrl":"https://ex.test",
                "subjectFormatId":"indexed",
                "selectorSubjectFormatIndexed":{"selectNames":".name","selectLinks":".link","linkTemplate":"/detail/{value}"},
                "channelFormatId":"no-channel",
                "selectorChannelFormatNoChannel":{"selectEpisodes":"a.ep"}
              }}
            }
            """.trimIndent()
        )
        val html = """<div class="name">A</div><a class="link" href="12.html">go</a>"""
        val items = AnimekoRuleEngine.parseIndexedSearch(indexedWithTpl, html, "https://ex.test/s")
        assertEquals("A", items[0].title)
        assertEquals("https://ex.test/detail/12.html", items[0].url)
    }

    @Test
    fun `选集_线路名按matchChannelName命名组截断`() {
        val groupRule = rule(
            """
            {
              "factoryId":"web-selector","arguments":{"name":"线路正则源","searchConfig":{
                "searchUrl":"https://ex.test/s?wd={keyword}","rawBaseUrl":"https://ex.test",
                "subjectFormatId":"a","selectorSubjectFormatA":{"selectLists":"a.result"},
                "channelFormatId":"index-grouped",
                "selectorChannelFormatFlattened":{
                  "selectChannelNames":"div.source-name",
                  "matchChannelName":"^(?<ch>.+?)(?:\\s*\\d+)?$",
                  "selectEpisodeLists":"div.eps",
                  "selectEpisodesFromList":"a",
                  "matchEpisodeSortFromName":"第\\s*(?<ep>.+)\\s*[话集]"
                }
              }}
            }
            """.trimIndent()
        )
        val html = """
            <div class="source-name">高清线路1</div>
            <div class="source-name">线路B</div>
            <div class="source-name"></div>
            <div class="eps"><a href="/p/1">第1话</a><a href="/p/2">第2话</a></div>
            <div class="eps"><a href="/q/1">第1话</a></div>
        """.trimIndent()
        val roads = AnimekoRuleEngine.parseEpisodes(groupRule, html, "https://ex.test/detail/1")
        // 第三个线路名为空被过滤，前两条线路名按正则的 ch 组截断
        assertEquals(2, roads.size)
        assertEquals("高清线路", roads[0].name)
        assertEquals("线路B", roads[1].name)
        assertEquals("https://ex.test/p/2", roads[0].episodes[1].url)
    }

    @Test
    fun `集号正则无命名组时用整段文本并且电影特判为1`() {
        val movieRule = rule(
            """
            {
              "factoryId":"web-selector","arguments":{"name":"电影源","searchConfig":{
                "searchUrl":"https://ex.test/s?wd={keyword}","rawBaseUrl":"https://ex.test",
                "subjectFormatId":"a","selectorSubjectFormatA":{"selectLists":"a.result"},
                "channelFormatId":"no-channel",
                "selectorChannelFormatNoChannel":{
                  "selectEpisodes":"a.ep","matchEpisodeSortFromName":"(\\d+)"
                }
              }}
            }
            """.trimIndent()
        )
        val html = """<a class="ep" href="/m">正片</a><a class="ep" href="/n">高清版</a><a class="ep" href="/k">第7话</a>"""
        val roads = AnimekoRuleEngine.parseEpisodes(movieRule, html, "https://ex.test/detail")
        assertEquals("第1话", roads[0].episodes[0].title)
        assertEquals("第1话", roads[0].episodes[1].title)
        assertEquals(1, roads[0].episodes[0].sort)
        assertEquals(7, AnimekoRuleEngine.extractSort("(\\d+)", "第7话"))
    }

    @Test
    fun `json-api跨季连号时按首集号折算集数`() {
        // AniWatch 第二季实测站点 number 为 29..38，第一季为 1..28
        val roads = listOf(
            KazumiRoad("线路1", listOf(
                com.RobinNotBad.BiliClient.model.KazumiEpisode("29 那我们走吧", "https://x/29", sort = 29),
                com.RobinNotBad.BiliClient.model.KazumiEpisode("30 南方勇者", "https://x/30", sort = 30),
            ))
        )
        assertEquals(null, AnimekoRuleEngine.matchEpisode(roads, 1, allowOffset = false))
        assertEquals("https://x/29", AnimekoRuleEngine.matchEpisode(roads, 1, allowOffset = true)?.url)
        assertEquals("https://x/30", AnimekoRuleEngine.matchEpisode(roads, 2, allowOffset = true)?.url)
        // 普通从 1 编号的条目不受影响
        val normal = listOf(
            KazumiRoad("线路1", listOf(
                com.RobinNotBad.BiliClient.model.KazumiEpisode("第1话", "https://x/1", sort = 1),
                com.RobinNotBad.BiliClient.model.KazumiEpisode("第2话", "https://x/2", sort = 2),
            ))
        )
        assertEquals("https://x/1", AnimekoRuleEngine.matchEpisode(normal, 1, allowOffset = true)?.url)
    }

    @Test
    fun 集号提取_命名组与中文() {
        assertEquals(12, AnimekoRuleEngine.extractSort("第\\s*(?<ep>.+)\\s*[话集]", "第12话"))
        assertEquals(3, AnimekoRuleEngine.extractSort("EP(\\d+)", "EP03 预告"))
        assertEquals(0, AnimekoRuleEngine.extractSort("第(\\d+)集", "特别篇"))
    }

    @Test
    fun JSONPath_常见写法() {
        val root = JSONObject("""{"info":{"rows":[{"vod_name":"A","vod_id":11},{"vod_name":"B","vod_id":12}]}}""")
        assertEquals(listOf("A", "B"), AnimekoJsonPath.query(root, "$.info.rows[*].vod_name"))
        assertEquals(listOf("11", "12"), AnimekoJsonPath.query(root, "$.info.rows[*]['vod_id']"))
        assertEquals(listOf("11"), AnimekoJsonPath.query(root, "$.info.rows[0]['id','vod_id']"))
        assertTrue(AnimekoJsonPath.query(root, "$.nope[*].x").isEmpty())
    }
}
