package com.RobinNotBad.BiliClient.api

/**
 * Animeko 6.4.1 的搜索关键词处理（`MediaSourceEngineHelpers.getSearchKeyword` +
 * `MediaListFilters.removeSpecials`）。
 *
     * 采集站对关键词很挑：带波浪号、季名、空格往往搜不到，所以 Animeko 在搜索前
 * 会按订阅声明去特殊字符，并可只取第一个词。这里照搬同一套规则，保证和 Animeko 发出的
 * 关键词一致。
 */
object AnimekoKeywords {

    /** 这些词在标题里无条件保留（掩码防误删，最后还原）。 */
    private val KEEP_WORDS = listOf("Re：" to "\uE0010\uE002")

    /** 会被替换成空格的字符（Animeko `charsToReplaceWithWhitespace`）。 */
    private const val CHARS_TO_REPLACE: String =
        "。、，·・[]～“”~—-!@#$%^&*()_+{}|\\;':\",.<>/?【】：「」！"

    /** 连续达到这么多个非特殊字符后，特殊字符才开始被替换。 */
    private const val MINIMUM_LENGTH = 2

    private fun isWhitespace(c: Char): Boolean = c == ' ' || c == '\t' || c == '\u3000'

    // 空白不算特殊字符：Animeko 的 charsToDelete/charsToReplaceWithWhitespace 都不含空格
    private fun isSpecial(c: Char): Boolean = CHARS_TO_REPLACE.indexOf(c) >= 0

    /**
     * 搜索前对标题的规范化。
     *
     * @param removeSpecial 去特殊字符并删除「电影 / 剧场版 / OVA」等标记词
     * @param useOnlyFirstWord 只取第一个空格前的词
     */
    fun searchKeyword(subjectName: String, removeSpecial: Boolean, useOnlyFirstWord: Boolean): String {
        val finalName = if (removeSpecial) {
            removeSpecials(subjectName, removeWhitespace = false, replaceNumbers = false, removeMarkers = true)
        } else {
            subjectName
        }
        if (!useOnlyFirstWord) return finalName
        return getFirstWord(finalName)
    }

    private fun getFirstWord(string: String): String {
        if (!string.contains(' ')) return string
        return string.substringBefore(' ').ifBlank { string }
    }

    /**
     * 照搬 `MediaListFilters.removeSpecials`：
     * 1. 无条件保留的掩码词；
     * 2. 删除标记词（电影 / 剧场版 / OVA / OAD / 总集篇，前缀或中缀）；
     * 3. 按位置条件把特殊字符替换成空格（开头无条件处理，之后需先遇到 2 个非特殊字符）；
     * 4. 删除所有空白（本次不需要，保持 false）；
     * 5. 还原掩码词。
     */
    fun removeSpecials(
        string: String,
        removeWhitespace: Boolean,
        replaceNumbers: Boolean,
        removeMarkers: Boolean,
    ): String {
        if (replaceNumbers) {
            // 本 App 目前不替换中文数字（Animeko 的 replaceNumbers 只用于匹配，不用于搜索）
        }
        var result = string
        for ((original, mask) in KEEP_WORDS) result = result.replace(original, mask)
        var s = result
        if (removeMarkers) {
            s = deletePrefix(s, "电影")
            s = deleteInfix(s, "电影")
            s = deletePrefix(s, "剧场版")
            s = deleteInfix(s, "剧场版")
            s = deletePrefix(s, "OVA")
            s = deleteInfix(s, "OVA")
            s = deleteInfix(s, "OAD")
            s = deleteInfix(s, "总集篇")
        }
        s = applyConditionalRules(s)
        if (removeWhitespace) {
            s = s.filterNot { isWhitespace(it) }
        }
        s = s.trim()
        for ((original, mask) in KEEP_WORDS) s = s.replace(mask, original)
        return s
    }

    private fun applyConditionalRules(original: String): String {
        val out = StringBuilder(original.length)
        var nonSpecialCount = 0
        var canProcess = false
        for (c in original) {
            if (isSpecial(c)) {
                if (nonSpecialCount == 0) {
                    // 开头特殊字符无条件处理
                    if (CHARS_TO_REPLACE.indexOf(c) >= 0) out.append(' ')
                    else out.append(c)
                } else if (canProcess) {
                    if (CHARS_TO_REPLACE.indexOf(c) >= 0) out.append(' ') else out.append(c)
                } else {
                    out.append(c)
                }
            } else {
                out.append(c)
                nonSpecialCount++
                if (!canProcess && nonSpecialCount >= MINIMUM_LENGTH) canProcess = true
            }
        }
        return out.toString()
    }

    private fun deletePrefix(text: String, prefix: String): String =
        if (text.startsWith(prefix)) text.substring(prefix.length) else text

    private fun deleteInfix(text: String, infix: String): String = text.replace(infix, "")
}
