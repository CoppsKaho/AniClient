package com.RobinNotBad.BiliClient.api

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Animeko 6.4.1 搜索关键词规则的对照测试。
 *
 * 期望值照 `MediaSourceEngineHelpers.getSearchKeyword` + `MediaListFilters.removeSpecials`
 * 的规则手算，保证本 App 发出的关键词与 Animeko 一致。
 */
class AnimekoKeywordsTest {

    @Test
    fun `去特殊字符并取第一个词`() {
        assertEquals("葬送的芙莉莲", AnimekoKeywords.searchKeyword("葬送的芙莉莲", true, true))
        // 波浪号在遇到两个非特殊字符后被替换为空格，取第一词
        assertEquals("葬送的芙莉莲", AnimekoKeywords.searchKeyword("葬送的芙莉莲 ～●●的魔法～", true, true))
    }

    @Test
    fun `保留空格时去特殊字符`() {
        // 《》 不在 Animeko 的特殊字符表里，原样保留
        assertEquals("《葬送的芙莉莲》", AnimekoKeywords.searchKeyword("《葬送的芙莉莲》", true, true))
        // `Re：` 属于 keepWords，冒号不会被替换
        assertEquals("Re：从零开始的异世界生活", AnimekoKeywords.searchKeyword("Re：从零开始的异世界生活", true, true))
    }

    @Test
    fun `剧场版等标记词被删除`() {
        assertEquals("命运石之门", AnimekoKeywords.searchKeyword("剧场版 命运石之门", true, true))
        assertEquals("命运石之门", AnimekoKeywords.searchKeyword("命运石之门 剧场版", true, true))
        assertEquals("某作品", AnimekoKeywords.searchKeyword("某作品 OVA", true, true))
    }

    @Test
    fun `开关关闭时保留原文`() {
        assertEquals("葬送的芙莉莲", AnimekoKeywords.searchKeyword("葬送的芙莉莲", false, false))
        assertEquals("《葬送的芙莉莲》", AnimekoKeywords.searchKeyword("《葬送的芙莉莲》", false, false))
        // 不去特殊字符但只取首词
        assertEquals("《葬送的芙莉莲》", AnimekoKeywords.searchKeyword("《葬送的芙莉莲》 第二季", false, true))
    }

    @Test
    fun `集号正则没有命名组时用整段匹配`() {
        // 覆盖 Animeko 的 findGroupOrFullText 行为：无 ep 组时返回匹配全文
        val regex = Regex("(\\d+)")
        // 没有 ep 命名组时返回整段原文，不是匹配到的子串
        assertEquals("第12话", AnimekoRuleEngine.findGroupOrFullText(regex, "第12话", "ep"))
        // 集号抽取仍能从中拿到数字
        assertEquals(12, AnimekoRuleEngine.extractSort("(\\d+)", "第12话"))
    }

    @Test
    fun `JSONPath 的数组与标量展开`() {
        val root = org.json.JSONObject(
            """{"data":[{"id":1,"title":"A"},{"id":2,"title":"B"}]}"""
        )
        val items = com.RobinNotBad.BiliClient.util.AnimekoJsonPath.queryNodes(root, "$.data[*]")
        assertEquals(2, items.size)
        assertEquals("1", com.RobinNotBad.BiliClient.util.AnimekoJsonPath.valueAt(items[0], "$.id"))
    }
}
