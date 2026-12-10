package com.RobinNotBad.BiliClient.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 播放页视频直链嗅探测试。
 *
 * 采集站的播放页形态五花八门，直链藏在 video 标签 / m3u8 / JSON 转义 / iframe 里，
 * 嗅探正则写错就「点了播放但一直转圈」，用几种典型 HTML 钉死行为。
 */
class VideoSnifferTest {

    @Test
    fun 直链在video标签() {
        val html = """<html><video src="https://cdn.example.com/a.mp4"></video></html>"""
        assertEquals("https://cdn.example.com/a.mp4", VideoSniffer.findDirectUrl(html))
    }

    @Test
    fun 直链在source标签() {
        val html = """<video><source src="https://cdn.example.com/b.mp4" type="video/mp4"></video>"""
        assertEquals("https://cdn.example.com/b.mp4", VideoSniffer.findDirectUrl(html))
    }

    @Test
    fun m3u8优先于mp4() {
        val html = """
            <script>var url="https://cdn.example.com/a.m3u8";</script>
            <a href="https://cdn.example.com/fallback.mp4">x</a>
        """.trimIndent()
        assertEquals("https://cdn.example.com/a.m3u8", VideoSniffer.findDirectUrl(html))
    }

    @Test
    fun JSON转义的反斜杠被还原() {
        val html = """{"url":"https:\/\/cdn.example.com\/a.m3u8"}"""
        assertEquals("https://cdn.example.com/a.m3u8", VideoSniffer.findDirectUrl(html))
    }

    @Test
    fun unicode转义的集名被解码() {
        // 采集站的集名常被整段 \uXXXX 转义；不解码会变成字面量 \u7b2c01，CDN 直接 404。
        val html = """{"url":"https:\/\/cdn.example.com\/video\/\u7b2c01\u96c6\/index.m3u8"}"""
        assertEquals("https://cdn.example.com/video/第01集/index.m3u8", VideoSniffer.findDirectUrl(html))
    }

    @Test
    fun 找不到直链返回null() {
        assertNull(VideoSniffer.findDirectUrl("<html><body>没有视频</body></html>"))
    }

    @Test
    fun 提取iframe地址() {
        val html = """<iframe src="https://player.example.com/embed?id=1"></iframe>"""
        assertEquals("https://player.example.com/embed?id=1", VideoSniffer.findIframe(html))
    }
}
