package com.RobinNotBad.BiliClient.api

import java.io.IOException
import java.net.URL

/**
 * 播放页视频直链嗅探。
 *
 * 规则只负责把引擎带到播放页，直链提取在这里做。覆盖采集站最常见的几种形态：
 * `<video src>` / `<source src>`、页面文本里的 m3u8 / mp4 地址（含 JSON 里被
 * `\/` 转义的）、以及 `<iframe>` 嵌套一层播放器。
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

    /** 从一段 HTML 文本里找直链；找不到返回 null（纯函数，可单测）。 */
    fun findDirectUrl(html: String): String? {
        VIDEO_SRC.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let { return clean(it) }
        SOURCE_SRC.find(html)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }?.let { return clean(it) }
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
     * @throws IOException 两层都嗅不到直链
     */
    fun resolvePlayUrl(pageUrl: String, headers: Map<String, String>): PlayResult {
        val html = AnimeNet.get(pageUrl, headers)
        findDirectUrl(html)?.let { return PlayResult(it, pageUrl) }

        val iframe = findIframe(html)
        if (iframe != null) {
            val iframeUrl = resolveUrl(pageUrl, iframe)
            val iframeHtml = AnimeNet.get(iframeUrl, headers)
            findDirectUrl(iframeHtml)?.let { return PlayResult(it, iframeUrl) }
        }
        throw IOException("没有嗅探到视频直链")
    }

    /** 去掉 JSON 转义的反斜杠。 */
    private fun clean(url: String): String = url.replace("\\/", "/")

    /** 相对地址 → 绝对地址。 */
    private fun resolveUrl(base: String, href: String): String = try {
        URL(URL(base), href).toString()
    } catch (e: Exception) {
        href
    }
}
