package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.KazumiRule
import org.json.JSONArray
import org.json.JSONObject

/**
 * Kazumi 番剧源规则存储（SharedPreferences + JSON 数组）。
 *
 * 支持从剪贴板 / 文件导入单条 JSON 或 JSON 数组（对应 Kazumi 的「从剪贴板导入」），
 * 按规则 name 去重覆盖。
 */
object KazumiRuleStore {

    private const val KEY = "anime_kazumi_rules"

    /** 读全部规则（保持插入顺序）。 */
    fun load(): List<KazumiRule> {
        val raw = SharedPreferencesUtil.getString(KEY, "[]")
        val arr = try {
            JSONArray(raw)
        } catch (e: Exception) {
            return emptyList()
        }
        val out = ArrayList<KazumiRule>(arr.length())
        for (i in 0 until arr.length()) {
            KazumiRule.fromJson(arr.optJSONObject(i) ?: continue)?.let { out.add(it) }
        }
        return out
    }

    /**
     * 导入一段规则文本：接受单条 JSON、JSON 数组，或 `kazumi://` 链接里带的 JSON。
     * 返回成功导入的条数；解析不出任何规则时抛 [IllegalArgumentException]。
     */
    fun import(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw IllegalArgumentException("规则内容为空")

        val rules = ArrayList<KazumiRule>()

        val obj = try {
            JSONObject(trimmed)
        } catch (e: Exception) {
            null
        }
        if (obj != null) {
            KazumiRule.fromJson(obj)?.let { rules.add(it) }
        } else {
            val arr = try {
                JSONArray(trimmed)
            } catch (e: Exception) {
                null
            }
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    KazumiRule.fromJson(arr.optJSONObject(i) ?: continue)?.let { rules.add(it) }
                }
            }
        }

        if (rules.isEmpty()) throw IllegalArgumentException("没有解析到有效规则")

        val existing = load().toMutableList()
        for (r in rules) {
            val idx = existing.indexOfFirst { it.name == r.name }
            if (idx >= 0) existing[idx] = r else existing.add(r)
        }
        save(existing)
        return rules.size
    }

    /** 删除一条规则（按 name）。 */
    fun remove(name: String) {
        save(load().filterNot { it.name == name })
    }

    private fun save(list: List<KazumiRule>) {
        val arr = JSONArray()
        for (r in list) {
            arr.put(
                JSONObject().apply {
                    put("name", r.name)
                    put("version", r.version)
                    put("baseURL", r.baseURL)
                    put("searchURL", r.searchURL)
                    put("searchList", r.searchList)
                    put("searchName", r.searchName)
                    put("searchResult", r.searchResult)
                    put("chapterRoads", r.chapterRoads)
                    put("chapterResult", r.chapterResult)
                    put("userAgent", r.userAgent)
                    put("referer", r.referer)
                    put("usePost", r.usePost)
                    put("deprecated", r.deprecated)
                }
            )
        }
        SharedPreferencesUtil.putString(KEY, arr.toString())
    }
}
