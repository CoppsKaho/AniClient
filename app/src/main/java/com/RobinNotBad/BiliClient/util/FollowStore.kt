package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.FollowItem
import org.json.JSONArray

/**
 * 本地追番存储（SharedPreferences + JSON 数组）。
 *
 * 追番数据按 bgm.tv 条目 id 去重；状态码沿用 bgm.tv collection type，
 * 以后接 Bangumi 追番同步时可直接对齐。
 */
object FollowStore {

    private const val KEY = "anime_follow_list"

    /** 读全部追番（按更新时间倒序）。 */
    fun load(): List<FollowItem> {
        val raw = SharedPreferencesUtil.getString(KEY, "[]")
        val arr = try {
            JSONArray(raw)
        } catch (e: Exception) {
            return emptyList()
        }
        val out = ArrayList<FollowItem>(arr.length())
        for (i in 0 until arr.length()) {
            FollowItem.fromJson(arr.optJSONObject(i) ?: continue)?.let { out.add(it) }
        }
        out.sortByDescending { it.updatedAt }
        return out
    }

    /** 新增或更新一条（按 subjectId）。 */
    fun upsert(item: FollowItem) {
        val list = load().toMutableList()
        val idx = list.indexOfFirst { it.subjectId == item.subjectId }
        if (idx >= 0) list[idx] = item else list.add(item)
        save(list)
    }

    /** 删除一条。 */
    fun remove(subjectId: Long) {
        save(load().filterNot { it.subjectId == subjectId })
    }

    /** 取某条目的状态；没追过返回 0。 */
    fun statusOf(subjectId: Long): Int =
        load().firstOrNull { it.subjectId == subjectId }?.status ?: 0

    /** 取某条目；不存在返回 null。 */
    fun get(subjectId: Long): FollowItem? =
        load().firstOrNull { it.subjectId == subjectId }

    private fun save(list: List<FollowItem>) {
        val arr = JSONArray()
        for (item in list) arr.put(item.toJson())
        SharedPreferencesUtil.putString(KEY, arr.toString())
    }
}
