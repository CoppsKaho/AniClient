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

    @Test
    fun parseComments_解析昵称头像星级正文与时间() {
        val html = """
            <html><body>
            <div id="comment_box" class="comment-box comment_box_lr">
              <div class="item clearit" data-item-user="856913">
                <a href="/user/856913" class="avatar"><span class="avatarNeue avatarSize32 ll" style="background-image:url('//lain.bgm.tv/pic/user/l/000/85/69/856913.jpg')"></span></a>
                <div class="text_container">
                  <a href="/user/856913" class="l">秀外慧中的维多利加</a>
                  <span class="starstop-s"><span class="starlight stars8"></span></span>
                  <small class="grey"> 看过 </small>
                  <small class="grey">@ 2026-10-18 12:29</small>
                  <p class="comment">第一条吐槽</p>
                </div>
              </div>
              <div class="item clearit" data-item-user="928882">
                <a href="/user/928882" class="avatar"><span class="avatarNeue" style="background-image:url('https://lain.bgm.tv/pic/user/l/2.jpg')"></span></a>
                <a href="/user/928882" class="l">暁の車</a>
                <span class="starlight stars3"></span>
                <small class="grey"> 在看 </small>
                <small class="grey">@ 2026-10-18 12:26</small>
                <p class="comment">第二条</p>
              </div>
            </div>
            </body></html>
        """.trimIndent()
        val list = BgmApi.parseComments(html)
        assertEquals(2, list.size)
        assertEquals("秀外慧中的维多利加", list[0].username)
        assertEquals("第一条吐槽", list[0].text)
        assertEquals("2026-10-18 12:29", list[0].date)
        assertEquals(8, list[0].stars)
        assertEquals("https://bgmimg.anibt.net/pic/user/l/000/85/69/856913.jpg", list[0].avatar)
        assertEquals(3, list[1].stars)
        assertEquals("https://bgmimg.anibt.net/pic/user/l/2.jpg", list[1].avatar)
    }

    @Test
    fun parseComments_空页面返回空列表() {
        assertTrue(BgmApi.parseComments("").isEmpty())
        assertTrue(BgmApi.parseComments(null).isEmpty())
        assertTrue(BgmApi.parseComments("<html><body>没有吐槽</body></html>").isEmpty())
    }

    @Test
    fun parseCollectionStatus_只认1到5() {
        assertEquals(2, BgmApi.parseCollectionStatus(JSONObject("""{"status":{"id":2,"type":"do"}}""")))
        assertEquals(0, BgmApi.parseCollectionStatus(JSONObject("""{"status":{"id":9}}""")))
        assertEquals(0, BgmApi.parseCollectionStatus(null))
    }

    @Test
    fun statusCategory_与旧版API文案对齐() {
        assertEquals("wish", BgmApi.statusCategory(1))
        assertEquals("do", BgmApi.statusCategory(2))
        assertEquals("collect", BgmApi.statusCategory(3))
        assertEquals("on_hold", BgmApi.statusCategory(4))
        assertEquals("drop", BgmApi.statusCategory(5))
        assertNull(BgmApi.statusCategory(0))
    }

    @Test
    fun parseCollections_带分页与图片归一() {
        val root = JSONObject(
            """
            {"total":51,"data":[
              {"subject_id":326,"type":2,
               "subject":{"id":326,"name":"攻殻機動隊","name_cn":"攻壳机动队",
                          "images":{"large":"http://lain.bgm.tv/pic/cover/l/a.jpg"},
                          "rating":{"score":8.9}}}
            ]}
            """.trimIndent()
        )
        val (items, hasNext) = BgmApi.parseCollections(root, 0, 50)
        assertEquals(1, items.size)
        assertEquals("攻壳机动队", items[0].title)
        assertEquals(2, items[0].status)
        assertEquals("https://bgmimg.anibt.net/pic/cover/l/a.jpg", items[0].cover)
        assertTrue(hasNext)
    }

    @Test
    fun normalizeImageUrl_协议相对与旧图床归一() {
        assertEquals("https://bgmimg.anibt.net/a.jpg", BgmApi.normalizeImageUrl("//lain.bgm.tv/a.jpg"))
        assertEquals("https://bgmimg.anibt.net/a.jpg", BgmApi.normalizeImageUrl("http://lain.bgm.tv/a.jpg"))
        assertEquals("https://example.com/a.jpg", BgmApi.normalizeImageUrl("https://example.com/a.jpg"))
        assertEquals("", BgmApi.normalizeImageUrl(null))
    }
}
