package com.RobinNotBad.BiliClient.util

import java.net.URLEncoder

/**
 * Animeko `json-api` 源里的 `{var}` 模板（对照 6.4.1 `JsonApiTemplate`）。
 *
 * 用于请求地址、请求体与条目/剧集页面地址；页面地址还要能从已有地址反推出变量。
 */
object AnimekoTemplate {

    private val VARIABLE = Regex("""\{([A-Za-z_][A-Za-z0-9_]*)\}""")

    enum class Escaping {
        /** 原样代入（页面地址等）。 */
        NONE,

        /** 作为 URL 片段做百分号编码（路径段或查询参数值）。 */
        URL_COMPONENT,

        /** 作为 JSON 字符串内容转义，不含两侧引号。 */
        JSON_STRING,
    }

    /**
     * 代入变量；模板里没有定义的变量原样保留，便于在错误信息里看出缺了什么。
     */
    fun substitute(template: String, variables: Map<String, String>, escaping: Escaping): String {
        if (!template.contains('{')) return template
        return VARIABLE.replace(template) { match ->
            val value = variables[match.groupValues[1]] ?: return@replace match.value
            when (escaping) {
                Escaping.NONE -> value
                Escaping.URL_COMPONENT -> encodeUrlSegment(value)
                Escaping.JSON_STRING -> escapeJsonString(value)
            }
        }
    }

    /** 模板里出现的变量名，按出现顺序去重。 */
    fun variableNames(template: String): List<String> =
        VARIABLE.findAll(template).map { it.groupValues[1] }.distinct().toList()

    /**
     * 从按 [template] 生成的 [text] 里还原变量。
     *
     * 字面部分必须逐字相同；每个变量至少匹配一个字符，前面的变量尽量短
     * （`{a}-{b}` 对 `1-2-3` 得到 `a=1`、`b=2-3`）；同一变量出现多次值必须相同。
     * 模板没有变量时，[text] 必须等于 [template]；不匹配返回 null。
     */
    fun extract(template: String, text: String): Map<String, String>? {
        if (!template.contains('{')) return if (text == template) emptyMap() else null
        val names = ArrayList<String>()
        val pattern = StringBuilder("^")
        var last = 0
        for (match in VARIABLE.findAll(template)) {
            pattern.append(Regex.escape(template.substring(last, match.range.first)))
            pattern.append("(.+?)")
            names.add(match.groupValues[1])
            last = match.range.last + 1
        }
        pattern.append(Regex.escape(template.substring(last))).append('$')
        val match = Regex(pattern.toString()).matchEntire(text) ?: return null
        val out = LinkedHashMap<String, String>()
        for ((index, name) in names.withIndex()) {
            val value = match.groupValues[index + 1]
            val existing = out[name]
            if (existing != null && existing != value) return null
            out[name] = value
        }
        return out
    }

    /**
     * 解析 `Name: Value` 形式的请求头行；空行与没有冒号的行忽略。
     */
    fun parseHeaderLines(text: String): List<Pair<String, String>> = text.lineSequence()
        .mapNotNull { line ->
            val index = line.indexOf(':')
            if (index <= 0) return@mapNotNull null
            val name = line.substring(0, index).trim()
            val value = line.substring(index + 1).trim()
            if (name.isEmpty()) null else name to value
        }.toList()

    /**
     * 合并两组请求头（写在后面的同名头覆盖前面的，与头名大小写无关）。
     */
    fun mergeHeaders(common: List<Pair<String, String>>, specific: List<Pair<String, String>>): List<Pair<String, String>> {
        val merged = LinkedHashMap<String, Pair<String, String>>()
        for (header in common + specific) merged[header.first.lowercase()] = header
        return merged.values.toList()
    }

    /**
     * URL 片段编码。Ktor 的 `appendPathSegments` 把空格编码成 `%20`、
     * 且不把斜杠保留为路径分隔；`URLEncoder` 会把空格变成 `+`，所以再换回来。
     */
    fun encodeUrlSegment(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun escapeJsonString(value: String): String {
        if (value.none { it == '"' || it == '\\' || it < ' ' }) return value
        return buildString(value.length + 8) {
            for (c in value) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    else -> if (c < ' ') {
                        append("\\u")
                        append(c.code.toString(16).padStart(4, '0'))
                    } else {
                        append(c)
                    }
                }
            }
        }
    }
}
