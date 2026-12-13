package com.RobinNotBad.BiliClient.model

import org.json.JSONObject

/**
 * Bangumi（bgm.tv）用户信息。
 *
 * 数据来自旧版 API `GET /user/{id}`（Cookie 登录后同样可读），字段和 v0 的 `user` 接近：
 * id / username / nickname / avatar。头像用大图，列表里走圆形裁切。
 */
data class BgmUser(
    /** 用户 id（数字 uid，即 `https://bgm.tv/user/{id}` 的那个数字部分）。 */
    val id: Long,
    /** 登录名（英文/字母数字），v0 的按用户名查询收藏用它。 */
    val username: String,
    /** 昵称（可含 emoji）。 */
    val nickname: String,
    /** 头像大图地址。 */
    val avatar: String,
) {
    /** 展示用名字：昵称优先，其次登录名。 */
    val displayName: String get() = nickname.ifEmpty { username }

    companion object {
        /** 解析旧版 API 的 user 对象；id 无效返回 null。 */
        fun fromJson(obj: JSONObject?): BgmUser? {
            if (obj == null) return null
            val id = obj.optLong("id", 0L)
            if (id <= 0L) return null
            val username = obj.optString("username", "")
            val nickname = obj.optString("nickname", "")
            val avatar = obj.optJSONObject("avatar")?.optString("large", "") ?: ""
            return BgmUser(id, username, nickname, avatar)
        }
    }
}
