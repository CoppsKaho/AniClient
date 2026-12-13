package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.api.BgmApi
import com.RobinNotBad.BiliClient.model.FollowItem

/**
 * Bangumi 追番同步（把服务器收藏合并进本地 [FollowStore]）。
 *
 * 只负责「拉回来合并」，写回动作在详情页 [com.RobinNotBad.BiliClient.activity.anime.AnimeDetailActivity]。
 * 服务器是权威：同一条目的状态以服务器为准；本地独有的条目保留（用户可能刚追、还没推上去）。
 */
object BgmSync {

    /** 一次最多翻多少条，防接口异常时无限翻页。 */
    private const val MAX_ITEMS = 1000

    /** 返回同步到的条数；未登录抛 [IllegalStateException]。 */
    fun pullCollections(): Int {
        val acc = BgmAccount.load() ?: throw IllegalStateException("未登录 Bangumi")
        if (acc.username.isBlank()) throw IllegalStateException("缺少 Bangumi 登录名，请重新登录")

        val all = ArrayList<FollowItem>()
        var offset = 0
        while (true) {
            val (page, hasNext) = BgmApi.userCollections(acc.username, offset, 50)
            all.addAll(page)
            if (!hasNext || page.isEmpty()) break
            offset += 50
            if (offset >= MAX_ITEMS) break
        }
        for (item in all) FollowStore.upsert(item)
        return all.size
    }
}
