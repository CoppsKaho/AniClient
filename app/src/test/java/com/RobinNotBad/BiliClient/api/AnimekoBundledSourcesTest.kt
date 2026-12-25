package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.model.AnimekoRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 内置的 Animeko 官方订阅快照（assets/animeko_css1.json）必须能解析出全部源。
 * 25 个源 = 23 个 web-selector + 2 个 json-api；rss 类不在这份订阅里。
 */
class AnimekoBundledSourcesTest {

    private fun assetFile(): File {
        val candidates = listOf(
            File("src/main/assets/animeko_css1.json"),
            File("app/src/main/assets/animeko_css1.json"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("找不到 animeko_css1.json，当前目录：${File(".").absolutePath}")
    }

    @Test
    fun `内置订阅解析出25个源且包含两个json-api`() {
        val rules = AnimekoRule.listFromText(assetFile().readText())
        assertEquals(25, rules.size)
        assertEquals(2, rules.count { it.factoryId == "json-api" })
        assertEquals(23, rules.count { it.factoryId == "web-selector" })
        assertTrue(rules.any { it.name == "稀饭动漫 Next" })
        assertTrue(rules.any { it.name == "AniWatch" })
        // 优先级排序用
        assertTrue(rules.all { it.tier >= 0 })
        // json-api 的两个源都必须带完整配置
        for (rule in rules.filter { it.factoryId == "json-api" }) {
            assertTrue(rule.api != null)
            assertTrue(rule.api!!.search.request.url.isNotBlank())
            assertTrue(rule.api!!.subject.request.url.isNotBlank())
        }
    }
}
