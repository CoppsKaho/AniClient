package com.RobinNotBad.BiliClient.api

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * bgm.tv 番剧数据库解析测试。
 *
 * 评分 / 排名 / 集数这些字段决定「番剧信息与评分」能不能正确展示，
 * 字段名一错就静默显示 0 分，所以钉死几条关键判定。
 */
class BgmApiTest {

    private fun subjectJson(
        id: Long = 1234,
        name: String = "葬送のフリーレン",
        nameCn: String = "葬送的芙莉莲",
        score: Double = 9.1,
        rank: Int = 3,
    ): JSONObject = JSONObject(
        """
        {
          "id":$id,"name":"$name","name_cn":"$nameCn",
          "summary":"简介","eps":28,"date":"2023-09-29",
          "images":{"large":"https://img/c.jpg"},
          "rating":{"score":$score,"rank":$rank,"total":5000},
          "tags":[{"name":"奇幻","count":100},{"name":"冒险","count":99}]
        }
        """.trimIndent()
    )

    @Test
    fun parseSubject_完整条目_字段齐全() {
        val s = BgmApi.parseSubject(subjectJson())!!
        assertEquals(1234L, s.id)
        assertEquals("葬送的芙莉莲", s.nameCn)
        assertEquals("葬送的芙莉莲", s.displayName)
        assertEquals(9.1, s.score, 0.001)
        assertEquals(3, s.rank)
        assertEquals(28, s.eps)
        assertEquals("https://img/c.jpg", s.cover)
        assertEquals(listOf("奇幻", "冒险"), s.tags)
    }

    @Test
    fun parseSubject_中文名缺失_退回原名() {
        val s = BgmApi.parseSubject(subjectJson(nameCn = ""))!!
        assertEquals("葬送のフリーレン", s.displayName)
    }

    @Test
    fun parseSubject_标题全空_返回null() {
        assertNull(BgmApi.parseSubject(subjectJson(name = "", nameCn = "")))
    }

    @Test
    fun parseSearch_分页判定() {
        val root = JSONObject(
            """{"total":50,"limit":20,"offset":0,"data":[${subjectJson()}]}"""
        )
        val page = BgmApi.parseSearch(root, 20, 0)
        assertEquals(1, page.items.size)
        assertTrue(page.hasNext)
        assertEquals(50, page.total)
        // 最后一页：offset+limit >= total
        assertFalse(BgmApi.parseSearch(root, 20, 40).hasNext)
    }

    @Test
    fun parseEpisodes_按sort升序() {
        val root = JSONObject(
            """
            {"data":[
              {"id":2,"name":"第 2 话","sort":2.0},
              {"id":1,"name":"第 1 话","sort":1.0}
            ]}
            """.trimIndent()
        )
        val eps = BgmApi.parseEpisodes(root)
        assertEquals(2, eps.size)
        assertEquals("第 1 话", eps[0].name)
        assertEquals(1.0, eps[0].sort, 0.001)
    }

    @Test
    fun parseCalendarArray_按天分组() {
        val arr = JSONArray(
            """
            [
              {"weekday":{"id":1,"cn":"星期一"},"items":[${subjectJson(id = 1)}]},
              {"weekday":{"id":2,"cn":"星期二"},"items":[${subjectJson(id = 2)}]}
            ]
            """.trimIndent()
        )
        val days = BgmApi.parseCalendarArray(arr)
        assertEquals(2, days.size)
        assertEquals(1, days[0].weekday)
        assertEquals("星期一", days[0].weekdayCn)
        assertEquals(1, days[0].items.size)
    }
}
