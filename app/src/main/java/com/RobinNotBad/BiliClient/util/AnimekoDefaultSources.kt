package com.RobinNotBad.BiliClient.util

import android.content.Context
import com.RobinNotBad.BiliClient.model.AnimekoRule
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Animeko 官方订阅的内置快照。
 *
 * Animeko 6.4.1 安装包默认订阅的 `https://sub.creamycake.org/v1/css1.json`（25 个源：
 * 23 个 web-selector + 2 个 json-api）已随 APK 打进 `assets/animeko_css1.json`。
 * 首次进入番剧源管理页或选源页时自动导入一次，并把订阅 URL 记下来，之后按 12 小时
 * 周期自动更新、也可以手动更新。
 *
 * 用户删除这些源后不会自动恢复：`PREF_KEY` 只在首次安装时写一次。
 * （订阅里的 `bt1.json` 是 rss BT 源，本 App 不支持，不内置也不注册。）
 */
object AnimekoDefaultSources {

    const val SUBSCRIPTION_URL = "https://sub.creamycake.org/v1/css1.json"

    private const val PREF_KEY = "anime_animeko_default_imported"

    /** 读 asset 里的订阅文本。 */
    fun readAsset(context: Context): String {
        val stream = context.assets.open("animeko_css1.json")
        return BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
    }

    /**
     * 幂等安装：读取 asset → 校验能解析出源 → 写入规则库 → 首次注册默认订阅。
     * 写 SharedPreferences 很快，可以在主线程调用；真正解析失败只记日志、不弹窗打扰。
     *
     * @return 首次安装时返回导入的源数量；之前已经装过返回 0。
     */
    fun ensureInstalled(context: Context): Int {
        if (SharedPreferencesUtil.getBoolean(PREF_KEY, false)) return 0
        try {
            val text = readAsset(context)
            val rules = AnimekoRule.listFromText(text)
            if (rules.isEmpty()) {
                Logu.w("AnimekoDefault", "内置订阅里没有可用的源，跳过")
                return 0
            }
            val names = rules.map { it.name }
            AnimekoRuleStore.import(text)
            AnimekoSubscriptionStore.markUpdated(SUBSCRIPTION_URL, names)
            SharedPreferencesUtil.putBoolean(PREF_KEY, true)
            Logu.i("AnimekoDefault", "已内置 Animeko 订阅：${rules.size} 个源")
            return rules.size
        } catch (e: Exception) {
            Logu.e("AnimekoDefault", "内置订阅安装失败：" + e.message)
            return 0
        }
    }

}
