package com.RobinNotBad.BiliClient.util

import com.RobinNotBad.BiliClient.model.BgmUser
import org.json.JSONObject

/**
 * Bangumi（bgm.tv）登录态存储。
 *
 * 登录方式是在 WebView 里打开 bgm.tv 登录页，登录成功后把该域下的 Cookie 原样存下来：
 * 旧版 API（`/user/{id}`、`/collection/{id}/update` 等）认 Cookie，比申请 OAuth 应用简单。
 *
 * Cookie 只存在本地 SharedPreferences，退出登录时清掉；**不写日志、不进任何上报**。
 */
object BgmAccount {

    private const val KEY = "bgm_account"

    /** 一份登录态：[cookie] 是 `k=v; k2=v2` 整串，请求时塞进 `Cookie` 头。 */
    data class Account(
        val uid: Long,
        val username: String,
        val nickname: String,
        val avatar: String,
        val cookie: String,
    ) {
        fun toUser(): BgmUser = BgmUser(uid, username, nickname, avatar)
    }

    /** 读当前登录态；没登录返回 null。 */
    fun load(): Account? {
        val raw = SharedPreferencesUtil.getString(KEY, "")
        if (raw.isNullOrEmpty()) return null
        return try {
            val obj = JSONObject(raw)
            val uid = obj.optLong("uid", 0L)
            val cookie = obj.optString("cookie", "")
            if (uid <= 0L || cookie.isEmpty()) return null
            Account(
                uid = uid,
                username = obj.optString("username", ""),
                nickname = obj.optString("nickname", ""),
                avatar = obj.optString("avatar", ""),
                cookie = cookie,
            )
        } catch (e: Exception) {
            null
        }
    }

    /** 登录成功后写入；[user] 可以为空（只拿到 uid 时先存 uid，稍后补资料）。 */
    fun save(uid: Long, cookie: String, user: BgmUser? = null) {
        val json = JSONObject().apply {
            put("uid", uid)
            put("cookie", cookie)
            put("username", user?.username ?: "")
            put("nickname", user?.nickname ?: "")
            put("avatar", user?.avatar ?: "")
        }
        SharedPreferencesUtil.putString(KEY, json.toString())
    }

    /** 用新拉到的用户资料补全（uid 不变）。 */
    fun updateProfile(user: BgmUser?) {
        val current = load() ?: return
        save(current.uid, current.cookie, user)
    }

    /** 退出登录。 */
    fun clear() {
        SharedPreferencesUtil.putString(KEY, "")
    }

    fun isLoggedIn(): Boolean = load() != null

    /** 展示友好的账号名：昵称 → 登录名 → uid。 */
    fun displayName(): String {
        val acc = load() ?: return ""
        return acc.nickname.ifEmpty { acc.username.ifEmpty { acc.uid.toString() } }
    }
}
