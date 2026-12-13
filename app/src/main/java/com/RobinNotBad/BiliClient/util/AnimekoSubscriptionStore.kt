package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.AnimeNet
import com.RobinNotBad.BiliClient.model.AnimekoRule
import org.json.JSONArray
import org.json.JSONObject

/**
 * Animeko 订阅源（一个 URL 对应一份 `{"mediaSources":[…]}` 订阅）的本地记录。
 *
 * 记下每次更新的时间与该订阅包含的源名，刷新时只替换这些同名源，用户手动导入的其它源不受影响。
 */
object AnimekoSubscriptionStore {

    private const val KEY = "anime_animeko_subscriptions"

    /** 自动更新的最短间隔：12 小时。 */
    const val AUTO_REFRESH_INTERVAL_MS = 12 * 60 * 60 * 1000L

    data class Subscription(
        val url: String,
        /** 上次成功更新的时间戳（0 = 从未更新）。 */
        val updatedAt: Long,
        /** 上次更新时这份订阅带来的源名。 */
        val sourceNames: List<String>,
    )

    fun load(): List<Subscription> {
        val raw = SharedPreferencesUtil.getString(KEY, "[]")
        val arr = try {
            JSONArray(raw)
        } catch (e: Exception) {
            return emptyList()
        }
        val out = ArrayList<Subscription>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val url = obj.optString("url", "")
            if (url.isBlank()) continue
            val names = ArrayList<String>()
            val nameArr = obj.optJSONArray("sourceNames")
            if (nameArr != null) {
                for (j in 0 until nameArr.length()) {
                    val n = nameArr.optString(j, "")
                    if (n.isNotBlank()) names.add(n)
                }
            }
            out.add(Subscription(url, obj.optLong("updatedAt", 0L), names))
        }
        return out
    }

    fun find(url: String): Subscription? = load().firstOrNull { it.url == url }

    /** 记录 / 更新一条订阅（按 URL 去重）。 */
    fun markUpdated(url: String, sourceNames: List<String>) {
        val list = load().toMutableList()
        val idx = list.indexOfFirst { it.url == url }
        val sub = Subscription(url, System.currentTimeMillis(), sourceNames)
        if (idx >= 0) list[idx] = sub else list.add(sub)
        save(list)
    }

    fun remove(url: String) {
        save(load().filterNot { it.url == url })
    }

    /** 这条订阅是否该自动更新。 */
    fun isStale(sub: Subscription, now: Long = System.currentTimeMillis()): Boolean =
        now - sub.updatedAt >= AUTO_REFRESH_INTERVAL_MS

    private fun save(list: List<Subscription>) {
        val arr = JSONArray()
        for (sub in list) {
            arr.put(
                JSONObject().apply {
                    put("url", sub.url)
                    put("updatedAt", sub.updatedAt)
                    val names = JSONArray()
                    sub.sourceNames.forEach { names.put(it) }
                    put("sourceNames", names)
                }
            )
        }
        SharedPreferencesUtil.putString(KEY, arr.toString())
    }
}

/**
 * 订阅刷新：拉订阅 JSON → 换成新的源列表 → 只替换这份订阅上次带来的同名源。
 *
 * 放到单独的对象里是因为「番剧源管理」页（手动按钮）和选源页（打开时自动更新）都要用，
 * 而且刷新要在后台线程跑。
 */
object AnimekoSubscriptionRefresher {

    /**
     * 刷新一份订阅，返回这次更新得到的源数量。
     *
     * 失败（网络 / 格式）直接抛异常，由调用方决定是提示还是静默。
     */
    fun refresh(sub: AnimekoSubscriptionStore.Subscription): Int {
        val text = AnimeNet.get(sub.url)
        val rules = AnimekoRule.listFromText(text)
        if (rules.isEmpty()) throw IllegalArgumentException("订阅里没有可用的 Animeko 源")
        apply(sub, rules)
        return rules.size
    }

    /** 自动更新：只刷新过期（默认 12 小时）的订阅，返回刷新成功的份数。 */
    fun refreshStale(): Int {
        val now = System.currentTimeMillis()
        var count = 0
        for (sub in AnimekoSubscriptionStore.load()) {
            if (!AnimekoSubscriptionStore.isStale(sub, now)) continue
            try {
                refresh(sub)
                count++
            } catch (e: Exception) {
                Logu.w("AnimekoSub", "订阅更新失败（${sub.url}）：" + e.message)
            }
        }
        return count
    }

    /** 手动更新全部订阅，返回成功份数；最后一条失败原因通过 [lastError] 交回。 */
    @Volatile
    var lastError: String? = null
        private set

    fun refreshAll(): Int {
        lastError = null
        var count = 0
        for (sub in AnimekoSubscriptionStore.load()) {
            try {
                refresh(sub)
                count++
            } catch (e: Exception) {
                Logu.w("AnimekoSub", "订阅更新失败（${sub.url}）：" + e.message)
                lastError = e.message ?: "未知错误"
            }
        }
        return count
    }

    private fun apply(
        sub: AnimekoSubscriptionStore.Subscription,
        rules: List<AnimekoRule>,
    ) {
        val current = AnimekoRuleStore.load()
        val kept = current.filterNot { it.name in sub.sourceNames }
        val merged = kept.toMutableList()
        for (rule in rules) {
            val idx = merged.indexOfFirst { it.name == rule.name }
            if (idx >= 0) merged[idx] = rule else merged.add(rule)
        }
        AnimekoRuleStore.replaceAll(merged)
        AnimekoSubscriptionStore.markUpdated(sub.url, rules.map { it.name })
    }
}
