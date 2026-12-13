package com.RobinNotBad.BiliClient.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 菜单配置测试（番剧 App 版）。
 *
 * 原本这里是哔哩终端 16 项菜单的断言；改成番剧 App 后菜单只剩「番剧 / 追番 / 搜索 / 设置」四项，
 * 测试同步收敛，继续盯住：默认项、固定项齐全、旧配置（含已删除的 B 站 key）降级、容错解析。
 */
class MenuConfigTest {

    private val fixed = listOf("recommend", "search", "settings")

    @Test
    fun defaultEnabled_matchesSpec() {
        // 「我的追番」（follow）排在「番剧」之后；可选私有项（OPTIONAL_ITEMS）在私有构建里
        // 会追加，公开构建里是空列表。
        assertEquals(
            listOf("recommend", MenuConfig.FOLLOW) + fixed.drop(1) + MenuConfig.OPTIONAL_ITEMS + MenuConfig.EXIT,
            MenuConfig.DEFAULT_ENABLED
        )
    }

    @Test
    fun resolve_noOldData_returnsDefaults() {
        assertEquals(MenuConfig.DEFAULT_ENABLED, MenuConfig.resolveEnabledList(null, emptyMap()))
    }

    @Test
    fun resolve_oldSortWithRemovedKeys_fallsBackToDefaults() {
        // 哔哩终端时代的 menu_sort 含大量已删除的 key；新版本认不出这些 key，应整份回退默认。
        val oldSort = "recommend;short_video;popular;bangumi;movie;search;dynamic;myspace;message;local;settings"
        assertEquals(MenuConfig.DEFAULT_ENABLED, MenuConfig.resolveEnabledList(oldSort, emptyMap()))
    }

    @Test
    fun resolve_missingFixedItems_areAppended() {
        val oldSort = "recommend"
        val result = MenuConfig.resolveEnabledList(oldSort, emptyMap())
        assertTrue("固定项必须全部在结果中", MenuConfig.FIXED_ITEMS.all { it in result })
        assertEquals(MenuConfig.EXIT, result.last())
    }

    @Test
    fun serialize_parse_roundTrip() {
        val list = listOf("recommend", "search", "settings")
        assertEquals("recommend;search;settings", MenuConfig.serialize(list))
        assertEquals(list, MenuConfig.parse(MenuConfig.serialize(list)))
    }

    @Test
    fun parse_rejectsBlank() {
        assertNull(MenuConfig.parse(""))
        assertNull(MenuConfig.parse(null))
        assertNull(MenuConfig.parse("   "))
    }

    @Test
    fun parse_rejectsUnknownKey() {
        assertNull(MenuConfig.parse("recommend;bogus"))
    }

    @Test
    fun parse_rejectsDuplicate() {
        assertNull(MenuConfig.parse("recommend;recommend"))
    }

    // ---- 容错解析：本版本不认识的菜单 key（旧/新构建、私有构建特有项）不能连累整份配置 ----

    @Test
    fun parseLenient_dropsUnknownKeysAndDuplicates() {
        assertEquals(
            listOf("settings", "recommend"),
            MenuConfig.parseLenient("settings;bogus;recommend;popular;settings")
        )
    }

    @Test
    fun parseLenient_keepsOptionalPrivateKey() {
        val raw = (listOf("recommend", "search") + MenuConfig.OPTIONAL_ITEMS).joinToString(";")
        assertEquals(listOf("recommend", "search") + MenuConfig.OPTIONAL_ITEMS, MenuConfig.parseLenient(raw))
    }

    @Test
    fun parseLenient_blankOrAllUnknown_returnsNull() {
        assertNull(MenuConfig.parseLenient(null))
        assertNull(MenuConfig.parseLenient("  "))
        assertNull(MenuConfig.parseLenient("bogus;another_bogus"))
    }

    @Test
    fun loadEnabled_unknownKey_keepsUserOrderInsteadOfResettingToDefaults() {
        // 用户真实顺序 + 本版本不认识的 key（模拟从哔哩终端旧配置切过来）
        val stored = "settings;recommend;popular;search"
        var written: String? = null
        val result = MenuConfig.loadEnabled(
            readString = { key -> if (key == SharedPreferencesUtil.MENU_ENABLED) stored else null },
            readBoolean = { null },
            writeString = { _, value -> written = value }
        )
        // follow 是老用户配置里没有的新项：没保存过菜单配置时按规范顺序回填在 recommend 之后
        assertEquals(
            listOf("settings", "recommend", MenuConfig.FOLLOW, "search") + MenuConfig.OPTIONAL_ITEMS + MenuConfig.EXIT,
            result
        )
        assertEquals(MenuConfig.serialize(result), written)
        assertTrue("用户顺序被保留", result.first() == "settings")
    }

    @Test
    fun loadEnabled_withoutFixedItems_stillMigratesToDefaults() {
        var written: String? = null
        val result = MenuConfig.loadEnabled(
            readString = { key ->
                when (key) {
                    SharedPreferencesUtil.MENU_ENABLED -> "bogus_key;recommend"
                    else -> null
                }
            },
            readBoolean = { null },
            writeString = { _, value -> written = value }
        )
        assertEquals(MenuConfig.DEFAULT_ENABLED, result)
        assertEquals(MenuConfig.serialize(MenuConfig.DEFAULT_ENABLED), written)
    }

    @Test
    fun disabledFrom_returnsCanonicalComplement() {
        // 未启用区 = 全量顺序减去已启用项；只剩「继续播放」这个默认关闭的动作项。
        assertEquals(listOf(MenuConfig.RESUME), MenuConfig.disabledFrom(MenuConfig.DEFAULT_ENABLED))
    }
}
