package com.RobinNotBad.BiliClient.api

import com.RobinNotBad.BiliClient.util.Logu
import java.io.IOException
import java.net.URL

/**
 * 播放页视频直链嗅探。
 *
 * 规则只负责把引擎带到播放页，直链提取在这里做。覆盖采集站最常见的几种形态：
 * `<video src>` / `<source src>`、页面文本里的 m3u8 / mp4 地址（含 JSON 里被
 * `\/` 转义的、以及 unicode 转义的集名）、`player_aaaa` 这类播放器配置里的 `"url"`、
 * 以及 `<iframe>` 嵌套一层播放器。
 */
object VideoSniffer {

    /** 解析出的可直接播放地址 + 请求它需要带的 Referer。 */
    class PlayResult(val url: String, val referer: String)

    // `https?:\\?/\\?/…` 同时匹配 `https://` 与 JSON 转义的 `https:\/\/`
    private val M3U8 = Regex("""https?:\\?/\\?/[^\s"'<>]+\.m3u8[^\s"'<>]*""", RegexOption.IGNORE_CASE)
    private val MP4 = Regex("""https?:\\?/\\?/[^\s"'<>]+\.mp4[^\s"'<>]*""", RegexOption.IGNORE_CASE)
    private val VIDEO_SRC = Regex("""<video[^>]+src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val SOURCE_SRC = Regex("""<source[^>]+src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val IFRAME_SRC = Regex("""<iframe[^>]+src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    // 播放器配置里的 "url":"https:\/\/…\.m3u8"（player_aaaa / DPlayer / cms 常见）
    private val JSON_URL = Regex(
        """"url"\s*:\s*"(https?:\\?/\\?/[^"]+\.(?:m3u8|mp4)[^"]*)"""",
        RegexOption.IGNORE_CASE
    )

    /** 从一段 HTML 文本里找直链；找不到返回 null（纯函数，可单测）。 */
    fun findDirectUrl(html: String): String? {
        VIDEO_SRC.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let { return clean(it) }
        SOURCE_SRC.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let { return clean(it) }
        JSON_URL.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let { return clean(it) }
        M3U8.find(html)?.value?.let { return clean(it) }
        MP4.find(html)?.value?.let { return clean(it) }
        return null
    }

    /** 找第一个 iframe 地址（纯函数，可单测）。 */
    fun findIframe(html: String): String? =
        IFRAME_SRC.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }

    /**
     * 解析播放页：先嗅探，直链没有就跟着 iframe 再嗅一层。
     *
     * @throws IOException 两层都嗅不到直链（异常里带页面大小，方便判断是「没抓到页」还是「抓到了但没匹配上」）
     */
    fun resolvePlayUrl(pageUrl: String, headers: Map<String, String>): PlayResult {
        val html = AnimeNet.get(pageUrl, headers)
        Logu.d("VideoSniffer", "播放页 $pageUrl 取到 ${html.length} 字节")
        findDirectUrl(html)?.let {
            Logu.d("VideoSniffer", "命中直链：${it.take(120)}")
            return PlayResult(it, pageUrl)
        }

        val iframe = findIframe(html)
        if (iframe != null) {
            val iframeUrl = resolveUrl(pageUrl, iframe)
            val iframeHtml = AnimeNet.get(iframeUrl, headers)
            Logu.d("VideoSniffer", "iframe $iframeUrl 取到 ${iframeHtml.length} 字节")
            findDirectUrl(iframeHtml)?.let { return PlayResult(it, iframeUrl) }
        }
        Logu.w("VideoSniffer", "没嗅到直链，页面前 160 字：" + html.take(160).replace("\n", " "))
        throw IOException("没有嗅探到视频直链（页面 ${html.length} 字节）")
    }

    /**
     * 还原 JSON 转义：`\/` → `/`，以及 `\u7b2c01\u96c6` 这类 \uXXXX 转义（集名常被整段转义，
     * 不解码的话 URL 会带上字面量 `\u7b2c01`，CDN 直接 404）。
     */
    private fun clean(url: String): String {
        var s = url.replace("\\/", "/")
        s = Regex("""\\u([0-9a-fA-F]{4})""").replace(s) { m ->
            m.groupValues[1].toInt(16).toChar().toString()
        }
        return s
    }

    /** 相对地址 → 绝对地址。 */
    private fun resolveUrl(base: String, href: String): String = try {
        URL(URL(base), href).toString()
    } catch (e: Exception) {
        href
    }
}
