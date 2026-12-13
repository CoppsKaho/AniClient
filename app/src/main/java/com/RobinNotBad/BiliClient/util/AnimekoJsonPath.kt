package com.RobinNotBad.BiliClient.util

import org.json.JSONArray
import org.json.JSONObject

/**
 * Animeko 源里 `selectorSubjectFormatJsonPathIndexed` 用的 JSONPath 子集。
 *
 * Animeko 的 JSON 源实际只用到这几种写法，没必要引一整个 JSONPath 库：
 * - `$.list[*].name`、`$.info.rows[*].vod_id`
 * - `$.list[*]['name']`、`$.list[*]['url','link']`（多候选：取第一个存在的键）
 * - 顶层就直接是数组时 `$[*].name`
 *
 * 取到的值统一转成字符串（数字 id 也是字符串），地址拼接由调用方处理。
 */
object AnimekoJsonPath {

    /** 按 [path] 在 [root] 上取值；路径非法或取不到时返回空列表。 */
    fun query(root: Any?, path: String): List<String> {
        if (root == null || path.isBlank()) return emptyList()
        val tokens = try {
            parseTokens(path)
        } catch (e: Exception) {
            return emptyList()
        }
        var nodes: List<Any> = listOf(root)
        for (token in tokens) {
            val next = ArrayList<Any>()
            for (node in nodes) {
                when (token) {
                    is Token.Key -> {
                        if (node is JSONObject) {
                            val v = node.opt(token.name)
                            if (v != null && v != JSONObject.NULL) next.add(v)
                        }
                    }
                    is Token.Index -> {
                        if (node is JSONArray && token.index in 0 until node.length()) {
                            next.add(node.opt(token.index))
                        }
                    }
                    Token.Multi -> {
                        if (node is JSONArray) {
                            for (i in 0 until node.length()) {
                                val v = node.opt(i)
                                if (v != null && v != JSONObject.NULL) next.add(v)
                            }
                        } else if (node is JSONObject) {
                            // 对象上的 [*] 按值集合处理，用于少见写法
                            for (key in node.keys()) {
                                val v = node.opt(key)
                                if (v != null && v != JSONObject.NULL) next.add(v)
                            }
                        }
                    }
                    is Token.AnyKey -> {
                        if (node is JSONObject) {
                            for (key in token.keys) {
                                val v = node.opt(key)
                                if (v != null && v != JSONObject.NULL) {
                                    next.add(v)
                                    break
                                }
                            }
                        }
                    }
                }
            }
            if (next.isEmpty()) return emptyList()
            nodes = next
        }
        return nodes.mapNotNull { toStringValue(it) }
    }

    private fun toStringValue(node: Any): String? = when (node) {
        is String -> node
        is Number -> {
            val d = node.toDouble()
            if (d == d.toLong().toDouble()) d.toLong().toString() else node.toString()
        }
        is Boolean -> node.toString()
        else -> null
    }

    private sealed class Token {
        data class Key(val name: String) : Token()
        data class Index(val index: Int) : Token()
        data class AnyKey(val keys: List<String>) : Token()
        object Multi : Token()
    }

    /**
     * 把路径拆成 token：`.` 分隔字段，`[n]` 数组下标，`[*]` 数组展开，
     * `['a','b']` 多候选键。开头的 `$` 与结尾的 `.` 都容忍。
     */
    private fun parseTokens(path: String): List<Token> {
        val tokens = ArrayList<Token>()
        var i = 0
        val s = path.trim()
        if (s.startsWith("$")) i++
        while (i < s.length) {
            when (val c = s[i]) {
                '.' -> i++
                '[' -> {
                    val close = s.indexOf(']', i)
                    if (close < 0) throw IllegalArgumentException("JSONPath 括号不匹配：$path")
                    val inner = s.substring(i + 1, close).trim()
                    i = close + 1
                    when {
                        inner == "*" -> tokens.add(Token.Multi)
                        inner.contains("'") || inner.contains("\"") -> {
                            val keys = inner.split(',')
                                .map { it.trim().trim('\'', '"') }
                                .filter { it.isNotEmpty() }
                            if (keys.isEmpty()) throw IllegalArgumentException("JSONPath 缺少键：$path")
                            tokens.add(Token.AnyKey(keys))
                        }
                        else -> tokens.add(Token.Index(inner.toInt()))
                    }
                }
                else -> {
                    val start = i
                    while (i < s.length && s[i] != '.' && s[i] != '[') i++
                    val name = s.substring(start, i).trim()
                    if (name.isNotEmpty()) tokens.add(Token.Key(name))
                }
            }
        }
        return tokens
    }
}
