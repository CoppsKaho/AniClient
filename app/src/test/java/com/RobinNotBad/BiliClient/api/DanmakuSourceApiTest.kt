package com.RobinNotBad.BiliClient.api

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 弹弹play 弹幕源解析测试。
 *
 * 弹幕的 time/mode/color 转错，弹幕要么时间错位、要么颜色类型全乱，
 * 钉死「秒→毫秒」与「p 字段拆解」两条关键路径。
 */
class DanmakuSourceApiTest {

    @Test
    fun parseSearch_命中episodes数组() {
        val root = JSONObject(
            """
            {"episodes":[{"episodeId":1001,"animeTitle":"葬送的芙莉莲","episodeTitle":"第5集"}]}
            """.trimIndent()
        )
        val eps = DanmakuSourceApi.parseSearch(root)
        assertEquals(1, eps.size)
        assertEquals(1001L, eps[0].id)
        assertEquals("第5集", eps[0].episodeTitle)
    }

    @Test
    fun parseSearch_episodes空时回退animes() {
        val root = JSONObject(
            """
            {"episodes":[],
             "animes":[{"animeId":1,"animeTitle":"芙莉莲","episodes":[{"episodeId":2002,"episodeTitle":"第1集"}]}]}
            """.trimIndent()
        )
        val eps = DanmakuSourceApi.parseSearch(root)
        assertEquals(1, eps.size)
        assertEquals(2002L, eps[0].id)
        assertEquals("芙莉莲", eps[0].animeTitle)
    }

    @Test
    fun toDanmakuElem_秒转毫秒() {
        val c = JSONObject("""{"cid":1,"p":"12.5,1,16777215,uid123","m":"好耶"}""")
        val e = DanmakuSourceApi.toDanmakuElem(c)!!
        assertEquals(12500, e.progress) // 12.5 秒 = 12500 毫秒
        assertEquals(1, e.mode)
        assertEquals(16777215, e.color)
        assertEquals("好耶", e.content)
    }

    @Test
    fun toDanmakuElem_内容为空_丢弃() {
        assertEquals(null, DanmakuSourceApi.toDanmakuElem(JSONObject("""{"cid":1,"p":"1,1,0,x","m":""}""")))
    }

    @Test
    fun parseComments_转成列表() {
        val root = JSONObject(
            """{"count":2,"comments":[
                {"cid":1,"p":"1.0,1,255,a","m":"甲"},
                {"cid":2,"p":"2.0,5,65280,b","m":"乙"}
            ]}"""
        )
        val list = DanmakuSourceApi.parseComments(root)
        assertEquals(2, list.size)
        assertEquals(1000, list[0].progress)
        assertEquals(5, list[1].mode)
    }

    @Test
    fun toBiliXml_生成合法d标签() {
        val list = listOf(
            com.RobinNotBad.BiliClient.model.DanmakuElem(
                1, 1000, 1, 25, 255, "u", "甲", 0, 0, "", 0, "1", 0, ""
            )
        )
        val xml = DanmakuSourceApi.toBiliXml(list)
        assertTrue(xml.contains("<i>"))
        assertTrue(xml.contains("<d p=\"1000,1,25,255,0,0,u,1\">甲</d>"))
    }

    @Test
    fun toBiliXml_转义特殊字符() {
        val list = listOf(
            com.RobinNotBad.BiliClient.model.DanmakuElem(
                2, 0, 1, 25, 0, "u", "<b>&</b>", 0, 0, "", 0, "2", 0, ""
            )
        )
        val xml = DanmakuSourceApi.toBiliXml(list)
        assertTrue(xml.contains("&lt;b&gt;&amp;&lt;/b&gt;"))
    }
}
