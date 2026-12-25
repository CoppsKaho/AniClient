package com.RobinNotBad.BiliClient.api

import okhttp3.FormBody
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 番剧侧（Bangumi / Kazumi 源 / 第三方弹幕）专用的 HTTP 客户端。
 *
 * 与 B 站共用 NetWorkUtil 的客户端刻意分开：B 站那套不跟随重定向（安全边界，避免把登录
 * Cookie 带到非 B 站主机）、且只收 B 站的 Set-Cookie；而番剧源播放页常常要跳转到 CDN / m3u8，
 * 必须跟随重定向，同时不碰 B 站 Cookie、需要按规则设置 Referer / User-Agent。
 *
 * 本类只做「发请求拿文本 / JSON」，不做任何业务解析；解析放到各自的 `*Api` 里，
 * 保证纯函数可被 JVM 单测覆盖。
 */
object AnimeNet {

    /** 桌面/移动混合 UA，多数采集站与 CDN 都认这个。 */
    const val DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 11; Pixel 5) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/94.0.4606.71 Mobile Safari/537.36"

    /**
     * Animeko 6.4.1 里 Ktor `BrowserUserAgent` 给的默认 UA（Linux 上的 Chromium 70）。
     * 订阅没写 `userAgent` 时采集请求就用它，与 Animeko 实际发出的请求保持一致。
     */
    const val ANIMEKO_BROWSER_UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Ubuntu Chromium/70.0.3538.77 Chrome/70.0.3538.77 Safari/537.36"

    /** Animeko 播放器能力解析视频时用的默认 UA（6.3 以前 `addHeadersToVideo.userAgent` 的默认值）。 */
    const val ANIMEKO_VIDEO_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/58.0.3029.110 Safari/537.3"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(24, TimeUnit.SECONDS)
            .writeTimeout(24, TimeUnit.SECONDS)
            .build()
    }

    private fun builder(url: String, headers: Map<String, String>): Request.Builder {
        val b = Request.Builder().url(url)
            .header("User-Agent", headers["User-Agent"] ?: DEFAULT_UA)
        for ((k, v) in headers) {
            if (!k.equals("User-Agent", ignoreCase = true)) b.header(k, v)
        }
        return b
    }

    /** GET 并返回响应正文文本；非 2xx 抛 [IOException]。 */
    fun get(url: String, headers: Map<String, String> = emptyMap()): String {
        val response = client.newCall(builder(url, headers).get().build()).execute()
        response.use {
            if (!it.isSuccessful()) throw HttpStatusException(it.code(), url, it.body()?.string().orEmpty())
            return it.body()?.string() ?: ""
        }
    }

    /** HTTP 状态码非 2xx 时抛出的异常，带上 [code] 供调用方区分 404 / 429 / 验证页。 */
    class HttpStatusException(val code: Int, val url: String, val body: String = "") :
        IOException("HTTP $code for $url")

    /** GET 并解析成 [JSONObject]。 */
    fun getJson(url: String, headers: Map<String, String> = emptyMap()): JSONObject =
        JSONObject(get(url, headers))

    /** GET 并解析成 [org.json.JSONArray]（如 bgm 的 /calendar 返回的是数组）。 */
    fun getArray(url: String, headers: Map<String, String> = emptyMap()): org.json.JSONArray =
        org.json.JSONArray(get(url, headers))

    /**
     * POST `application/x-www-form-urlencoded`（旧版 API 的收藏更新等表单接口用）。
     */
    fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap()
    ): String {
        val builder = FormBody.Builder()
        for ((k, v) in form) builder.add(k, v)
        val response = client.newCall(builder(url, headers).post(builder.build()).build()).execute()
        response.use {
            if (!it.isSuccessful()) throw HttpStatusException(it.code(), url)
            return it.body()?.string() ?: ""
        }
    }

    /**
     * POST 正文并返回响应文本；非 2xx 抛 [IOException]。
     *
     * [contentType] 例如 `application/json`、`application/x-www-form-urlencoded`。
     */
    fun post(
        url: String,
        body: String,
        contentType: String,
        headers: Map<String, String> = emptyMap()
    ): String {
        val requestBody = RequestBody.create(MediaType.parse(contentType), body)
        val response = client.newCall(builder(url, headers).post(requestBody).build()).execute()
        response.use {
            if (!it.isSuccessful()) throw HttpStatusException(it.code(), url)
            return it.body()?.string() ?: ""
        }
    }

    /**
     * 发请求并按给定 [contentType] 与额外头返回响应正文；[headers] 里的 `Content-Type`
     * 优先，不会被默认值覆盖。
     */
    fun postRaw(
        url: String,
        body: String,
        contentType: String,
        headers: Map<String, String>
    ): String {
        val merged = LinkedHashMap<String, String>()
        for ((k, v) in headers) {
            if (k.equals("Content-Type", ignoreCase = true)) continue
            merged[k] = v
        }
        if (merged.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            merged["User-Agent"] = DEFAULT_UA
        }
        val requestBody = RequestBody.create(MediaType.parse(contentType), body)
        val response = client.newCall(builder(url, merged).post(requestBody).build()).execute()
        response.use {
            if (!it.isSuccessful()) throw HttpStatusException(it.code(), url)
            return it.body()?.string() ?: ""
        }
    }
}
