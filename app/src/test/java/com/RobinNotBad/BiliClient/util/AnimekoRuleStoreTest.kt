package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.AnimekoRule
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Animeko 源存储：json-api 配置能完整落盘再读回，旧的 web-selector 存档仍可读。
 */
class AnimekoRuleStoreTest {

    @Before
    fun setUp() {
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
    }

    @After
    fun tearDown() {
        SharedPreferencesUtil.sharedPreferences = null
    }

    private val jsonApiSource = """
        {"factoryId":"json-api","arguments":{"name":"测试 API","iconUrl":"",
          "searchConfig":{
            "baseUrl":"https://api.test",
            "headers":"apikey: k\nOrigin: https://web.test",
            "userAgent":"UA-TEST",
            "search":{"request":{"url":"https://api.test/s?q={keyword}","method":"GET"},
              "pageSize":10,"selectItems":"$.list[*]","selectName":"$.name","selectId":"$.id",
              "subjectUrlTemplate":"https://web.test/anime/{id}"},
            "subject":{"request":{"url":"https://api.test/a/{id}","method":"GET"},
              "channelFormatId":"no-channel",
              "episodes":{"selectEpisodes":"$.eps[*]","selectName":"$.title","selectId":"$.id",
                "episodeUrlTemplate":"https://web.test/play/{id}"}},
            "play":{"request":{"url":"https://api.test/p/{id}","method":"POST","body":"{\"id\":{id}}"},
              "selectVideoUrl":"$.url","referer":"https://web.test/"}
          }
        }}
    """.trimIndent()

    @Test
    fun `json-api 源导入后能完整读回`() {
        assertEquals(1, AnimekoRuleStore.import("""{"mediaSources":[$jsonApiSource]}"""))
        val loaded = AnimekoRuleStore.load().single()
        assertEquals("json-api", loaded.factoryId)
        assertNotNull(loaded.api)
        assertEquals("https://api.test", loaded.api!!.baseUrl)
        assertEquals("k", AnimekoTemplate.parseHeaderLines(loaded.api!!.headers).first().second)
        assertEquals("UA-TEST", loaded.api!!.userAgent)
        assertEquals("https://api.test/a/{id}", loaded.api!!.subject.request.url)
        assertTrue(loaded.api!!.play.request.post)
        assertEquals("https://web.test/", loaded.api!!.play.referer)
        // 再次导入同名源覆盖，不重复
        assertEquals(1, AnimekoRuleStore.import("""{"mediaSources":[$jsonApiSource]}"""))
        assertEquals(1, AnimekoRuleStore.load().size)
    }

    @Test
    fun `旧 web-selector 存档字段默认可读`() {
        SharedPreferencesUtil.putString(
            "anime_animeko_rules",
            """[{"name":"旧源","tier":2,"baseUrl":"https://old.test","searchUrl":"https://old.test/s?wd={keyword}","subjectFormat":"a","selectLists":"a.item","channelFormat":"no-channel","selectEpisodes":"a.ep","matchEpisodeSortFromName":"(\\d+)"}]"""
        )
        val loaded = AnimekoRuleStore.load().single()
        assertEquals("旧源", loaded.name)
        assertEquals("web-selector", loaded.factoryId)
        assertEquals(true, loaded.searchRemoveSpecial)
        assertEquals(true, loaded.searchUseOnlyFirstWord)
        assertEquals(1, loaded.searchUseSubjectNamesCount)
        assertEquals("", loaded.matchChannelName)
        assertEquals(0L, loaded.requestInterval)
    }
}
