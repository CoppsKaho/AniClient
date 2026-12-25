package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.AnimekoApiConfig
import com.RobinNotBad.BiliClient.model.AnimekoRule
import com.RobinNotBad.BiliClient.util.AnimekoJsonPath
import com.RobinNotBad.BiliClient.util.AnimekoTemplate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** json-api 源：模板、请求准备、搜索/线路/剧集/播放解析。 */
class AnimekoApiEngineTest {

    private fun rule(json: String): AnimekoRule = AnimekoRule.fromJson(JSONObject(json))!!

    private val xifan = rule(
        """
        {
          "id":"xifan-dongman-next","factoryId":"json-api","version":1,
          "arguments":{
            "name":"稀饭动漫 Next","tier":0,
            "searchConfig":{
              "baseUrl":"https://api.xifanacg.com",
              "headers":"apikey: key-1\nAuthorization: Bearer key-1\nOrigin: https://next.xifanacg.com",
              "requestInterval":1000,
              "search":{
                "request":{
                  "url":"https://api.xifanacg.com/rest/v1/rpc/search_animes",
                  "method":"POST",
                  "body":"{\"search_term\":\"{keyword}\",\"page_number\":{page},\"items_per_page\":{pageSize}}"
                },
                "pageSize":50,
                "selectItems":"$[*]","selectName":"$.title","selectId":"$.id",
                "subjectUrlTemplate":"https://next.xifanacg.com/anime/{id}"
              },
              "subject":{
                "request":{
                  "url":"https://api.xifanacg.com/rest/v1/rpc/get_anime_detail",
                  "method":"POST","body":"{\"p_id\":{id}}"
                },
                "channelFormatId":"grouped",
                "channelFormatGrouped":{"selectChannels":"$.sources[*]","selectChannelName":"$.name"},
                "episodes":{
                  "selectEpisodes":"$.episodes[*]","selectName":"$.title","selectId":"$.id",
                  "selectSort":"$.episode_number","selectType":"$.kind",
                  "typeMapping":"main=MainStory\nsp=SP\nova=OVA\noad=OAD\nmovie=MainStory\nex=SP",
                  "nameTemplate":"{sort} {name}",
                  "episodeUrlTemplate":"https://next.xifanacg.com/anime/{subjectId}/play/{id}"
                }
              },
              "play":{
                "request":{
                  "url":"https://api.xifanacg.com/functions/v1/issue-web-playback",
                  "method":"POST","body":"{\"action\":\"fallback\",\"episode_id\":{id}}"
                },
                "selectCandidates":"$.candidates[*]","selectCandidateChannel":"$.source_name",
                "selectVideoUrl":"$.url","fallbackToFirstCandidate":false
              }
            }
          }
        }
        """.trimIndent()
    )

    @Test
    fun `解析 json-api 源并保存关键字段`() {
        assertEquals("json-api", xifan.factoryId)
        assertNotNull(xifan.api)
        assertEquals("https://api.xifanacg.com", xifan.baseUrl)
        assertEquals("https://next.xifanacg.com/anime/{id}", xifan.api!!.search.subjectUrlTemplate)
        assertEquals(50, xifan.api!!.search.pageSize)
        assertEquals("grouped", xifan.api!!.subject.channelFormatId)
        assertFalse(xifan.api!!.play.fallbackToFirstCandidate)
        assertEquals("key-1", AnimekoTemplate.parseHeaderLines(xifan.api!!.headers).first().second)
    }

    @Test
    fun `非 json-api 类型被跳过`() {
        assertNull(AnimekoRule.fromJson(JSONObject("""{"factoryId":"rss","arguments":{"name":"BT"}}""")))
        assertNull(
            AnimekoRule.fromJson(
                JSONObject(
                    """{"factoryId":"json-api","arguments":{"name":"坏源","searchConfig":{"search":{},"subject":{}}}}"""
                )
            )
        )
    }

    @Test
    fun `模板三种转义与反解`() {
        val vars = mapOf("keyword" to "葬送的 芙莉莲", "id" to "12")
        assertEquals(
            "https://a.test/search?q=%E8%91%AC%E9%80%81%E7%9A%84%20%E8%8A%99%E8%8E%89%E8%8E%B2",
            AnimekoTemplate.substitute("https://a.test/search?q={keyword}", vars, AnimekoTemplate.Escaping.URL_COMPONENT)
        )
        assertEquals(
            """{"q":"葬送的 芙莉莲"}""",
            AnimekoTemplate.substitute("""{"q":"{keyword}"}""", vars, AnimekoTemplate.Escaping.JSON_STRING)
        )
        assertEquals("12", AnimekoTemplate.substitute("x/{id}", vars, AnimekoTemplate.Escaping.NONE).substring(2))
        // 反解
        assertEquals(
            mapOf("id" to "12"),
            AnimekoTemplate.extract("https://next.test/anime/{subjectId}/play/{id}", "https://next.test/anime/7/play/12")?.let {
                mapOf("id" to it["id"]!!)
            }
        )
        assertEquals("7", AnimekoTemplate.extract("https://next.test/anime/{id}", "https://next.test/anime/7")?.get("id"))
        assertNull(AnimekoTemplate.extract("https://next.test/anime/{id}", "https://other.test/anime/7"))
    }

    @Test
    fun `请求准备按头名合并并校验严格 JSON`() {
        val config = xifan.api!!
        val base = mapOf("keyword" to "ABC", "page" to "1", "pageSize" to "50")
        val prepared = AnimekoApiEngine.prepareRequest(config, config.search.request, base)!!
        assertTrue(prepared.post)
        assertEquals("https://api.xifanacg.com/rest/v1/rpc/search_animes", prepared.url)
        assertEquals("""{"search_term":"ABC","page_number":1,"items_per_page":50}""", prepared.body)
        assertEquals("key-1", prepared.headers["apikey"])
        assertEquals("application/json", prepared.headers["Accept"])
        assertEquals(AnimeNet.ANIMEKO_BROWSER_UA, prepared.headers["User-Agent"])

        // 非法的 POST body 被拦下
        val bad = config.copy(search = config.search.copy(request = config.search.request.copy(body = """{"id":{id}}""")))
        assertNull(AnimekoApiEngine.prepareRequest(bad, bad.search.request, mapOf("id" to "abc")))

        // 严格 JSON 本身
        assertTrue(AnimekoApiEngine.isStrictJson("""{"a":1,"b":[true,null]}"""))
        assertFalse(AnimekoApiEngine.isStrictJson("""{"a":abc}"""))
        assertFalse(AnimekoApiEngine.isStrictJson(""))
    }

    @Test
    fun `搜索条目与 grouped 线路解析`() {
        val config = xifan.api!!
        val search = org.json.JSONArray(
            """[{"id":26,"title":"葬送的芙莉莲"},{"id":27,"title":"孤独摇滚"}]"""
        )
        val items = AnimekoApiEngine.parseSubjects(search, config.search)
        assertEquals(2, items.size)
        assertEquals("葬送的芙莉莲", items[0].title)
        assertEquals("https://next.xifanacg.com/anime/26", items[0].url)

        val subject = JSONObject(
            """
            {"sources":[
              {"name":"线路A","episodes":[
                {"id":100,"title":"第1话","episode_number":1,"kind":"main"},
                {"id":101,"title":"SP1","episode_number":1,"kind":"sp"}
              ]},
              {"name":"线路B","episodes":[{"id":200,"title":"第1话","episode_number":1,"kind":"main"}]}
            ]}
            """.trimIndent()
        )
        val channels = AnimekoApiEngine.parseChannels(subject, config.subject, "26")
        assertEquals(2, channels.size)
        assertEquals("线路A", channels[0].name)
        assertEquals(2, channels[0].episodes.size)
        assertEquals("https://next.xifanacg.com/anime/26/play/100", channels[0].episodes[0].url)
        assertEquals(1, channels[0].episodes[0].sortInt)
        assertEquals("第1话", channels[0].episodes[0].title)
        // 特别篇不能当成第 1 集（sortInt 为 0，标题保留类型前缀）
        assertEquals(0, channels[0].episodes[1].sortInt)
        assertEquals("SP1 SP1", channels[0].episodes[1].title)
    }

    @Test
    fun `播放候选按线路匹配`() {
        val play = xifan.api!!.play
        val json = JSONObject(
            """
            {"candidates":[
              {"source_name":"线路A","url":"https://cdn.test/a.m3u8"},
              {"source_name":"线路B","url":"https://cdn.test/b.m3u8"}
            ]}
            """.trimIndent()
        )
        assertEquals("https://cdn.test/a.m3u8", AnimekoApiEngine.parseVideo(json, play, "线路A"))
        assertEquals("https://cdn.test/b.m3u8", AnimekoApiEngine.parseVideo(json, play, "线路B"))
        // 无匹配且不允许回退 → null
        assertNull(AnimekoApiEngine.parseVideo(json, play, "线路C"))
        assertTrue(AnimekoApiEngine.parseVideo(json, play.copy(fallbackToFirstCandidate = true), "线路C") == "https://cdn.test/a.m3u8")
    }

    @Test
    fun `AniWatch 单线路与列表直链`() {
        val ani = rule(
            """
            {
              "factoryId":"json-api","arguments":{"name":"AniWatch","hash":"x",
                "searchConfig":{
                  "baseUrl":"https://www.aniwatch.top",
                  "headers":"Cookie: b=b1\nReferer: https://www.aniwatch.top/",
                  "userAgent":"Mozilla/5.0 Chrome/131",
                  "search":{"request":{"url":"https://www.aniwatch.top/api/animes?q={keyword}&page={page}&limit={pageSize}","method":"GET"},
                    "pageSize":20,"selectItems":"$.data.list[*]","selectName":"$.title","selectId":"$.id",
                    "subjectUrlTemplate":"https://www.aniwatch.top/anime/{id}"},
                  "subject":{"request":{"url":"https://www.aniwatch.top/api/animes/{id}/episodes","method":"GET"},
                    "channelFormatId":"no-channel",
                    "episodes":{"selectEpisodes":"$.data[*]","selectName":"$.title","selectId":"$.id","selectSort":"$.number","selectType":"",
                      "nameTemplate":"{sort} {name}","episodeUrlTemplate":"https://www.aniwatch.top/play/{id}"}},
                  "play":{"request":{"url":"https://www.aniwatch.top/api/episodes/{id}","method":"GET"},
                    "selectVideoUrl":"$.data.video_url","referer":"https://www.aniwatch.top/"}
                }
              }
            }
            """.trimIndent()
        )
        val config = ani.api!!
        assertEquals("Mozilla/5.0 Chrome/131", config.userAgentOrNull)
        val channels = AnimekoApiEngine.parseChannels(
            JSONObject("""{"data":[{"id":1,"title":"第1话","number":1},{"id":2,"title":"第2话","number":2}]}"""),
            config.subject, "5",
        )
        assertEquals(1, channels.size)
        assertNull(channels[0].name)
        assertEquals(2, channels[0].episodes.size)
        assertEquals("https://www.aniwatch.top/play/1", channels[0].episodes[0].url)
        val playJson = JSONObject("""{"data":{"video_url":"https://cdn.test/1.m3u8"}}""")
        assertEquals("https://cdn.test/1.m3u8", AnimekoApiEngine.parseVideo(playJson, config.play, null))
        // 单视频响应（没有候选数组）
        val headers = AnimekoApiEngine.videoHeaders(config, mapOf("id" to "1"))
        assertEquals("https://www.aniwatch.top/", headers["Referer"])
        assertEquals("Mozilla/5.0 Chrome/131", headers["User-Agent"])
    }

    @Test
    fun `JSONPath 取单值与 items`() {
        val root = JSONObject("""{"data":{"list":[{"title":"A","id":1}]}}""")
        val items = AnimekoJsonPath.queryNodes(root, "$.data.list[*]")
        assertEquals(1, items.size)
        assertEquals("A", AnimekoJsonPath.valueAt(items[0], "$.title"))
        assertEquals("1", AnimekoJsonPath.valueAt(items[0], "$.id"))
        // 数组值取第一个标量
        assertEquals("x", AnimekoJsonPath.scalar(org.json.JSONArray("""["x","y"]""")))
        assertNull(AnimekoJsonPath.scalar(JSONObject.NULL))
    }
}
