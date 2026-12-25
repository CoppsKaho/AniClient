package com.RobinNotBad.BiliClient.util

import org.json.JSONArray
import org.json.JSONObject

/**
 * Animeko 数据源里用到的 JSONPath 子集（`web-selector` 的 json-path-indexed 与
 * `json-api` 的 selectItems / selectName / selectId 等）。
 *
 * 只覆盖订阅里实际出现的写法，不引整库：
 * - `$.list[*].name`、`$.info.rows[*].vod_id`、`$.data.list[*]`
 * - `$.list[*]['name']`、`$.list[*]['url','link']`（多候选：取第一个存在的键）
 * - 顶层就直接是数组时 `$[*].name`、`$[*]`
 * - `$.data[0].id` 这类数组下标
 *
 * 取值结果对齐 Animeko 的 `resolveOrNull(...).items()`：
 * - 数组 → 逐个元素；对象 / 标量 → 视为单个元素；null 或缺失 → 空；
 * - 标量转字符串；数组/对象取其中第一个标量（避免 `$[*]['title','name']` 这类写法取空）。
 */
object AnimekoJsonPath {

    /** 按 [path] 取值并展开成字符串列表（旧调用方与单测用）。 */
    fun query(root: Any?, path: String): List<String> =
        queryNodes(root, path).mapNotNull { scalar(it) }

    /**
     * 按 [path] 取值；每个命中值若为数组则逐个元素展开，为对象/标量则整体作为单个元素。
     * 返回的仍是 org.json 的节点，交给 [scalar] / [items] 再处理。
     */
    fun queryNodes(root: Any?, path: String): List<Any> {
        if (root == null || path.isBlank()) return emptyList()
        val tokens = try {
            parseTokens(path)
        } catch (e: Exception) {
            return emptyList()
        }
        if (tokens.isEmpty()) return emptyList()
        var nodes: List<Any> = listOf(root)
        for (token in tokens) {
            val next = ArrayList<Any>()
            for (node in nodes) {
                when (token) {
                    is Token.Key -> {
                        if (node is JSONObject) addNonNull(next, node.opt(token.name))
                    }
                    is Token.Index -> {
                        if (node is JSONArray && token.index in 0 until node.length()) {
                            addNonNull(next, node.opt(token.index))
                        }
                    }
                    Token.Multi -> expandAll(next, node)
                    is Token.AnyKey -> {
                        if (node is JSONObject) {
                            for (key in token.keys) {
                                val v = node.opt(key)
                                if (v != null && v != JSONObject.NULL) {
                                    addNonNull(next, v)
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
        // 最后一个 token 是 [*] 时值已经逐个元素展开；其它情况若命中值是数组，
        // Animeko 的 items() 会展开，这里保持同样语义。
        val out = ArrayList<Any>()
        for (node in nodes) {
            if (node is JSONArray) {
                for (i in 0 until node.length()) addNonNull(out, node.opt(i))
            } else {
                out.add(node)
            }
        }
        return out
    }

    /** 展开为列表: 数组逐个元素、对象/标量视为单个元素、null/缺失为空。 */
    fun items(node: Any?): List<Any> = when (node) {
        null, JSONObject.NULL -> emptyList()
        is JSONArray -> (0 until node.length()).mapNotNull { i ->
            node.opt(i).takeIf { it != null && it != JSONObject.NULL }
        }
        else -> listOf(node)
    }

    /**
     * 取单个标量的文本。对象/数组取其中第一个标量（对齐 Animeko `stringValueOrNull`），
     * 取不到返回 null。
     */
    fun scalar(node: Any?): String? {
        return when (node) {
            null, JSONObject.NULL -> null
            is String -> node
            is Number -> {
                val d = node.toDouble()
                if (d == d.toLong().toDouble() && !d.isInfinite()) d.toLong().toString() else node.toString()
            }
            is Boolean -> node.toString()
            is JSONArray -> {
                var found: String? = null
                for (i in 0 until node.length()) {
                    found = scalar(node.opt(i))
                    if (found != null) break
                }
                found
            }
            is JSONObject -> {
                var found: String? = null
                for (key in node.keys()) {
                    found = scalar(node.opt(key))
                    if (found != null) break
                }
                found
            }
            else -> null
        }
    }

    /**
     * 相对一个元素按路径取值，返回第一个标量；用于 selectName / selectId / selectSort 等。
     */
    fun valueAt(node: Any?, path: String): String? {
        if (path.isBlank()) return null
        val nodes = queryNodes(node, path)
        for (n in nodes) {
            val s = scalar(n)
            if (s != null) return s
        }
        return null
    }

    private fun addNonNull(target: MutableList<Any>, value: Any?) {
        if (value != null && value != JSONObject.NULL) target.add(value)
    }

    private fun expandAll(target: MutableList<Any>, node: Any?) {
        when (node) {
            is JSONArray -> {
                for (i in 0 until node.length()) addNonNull(target, node.opt(i))
            }
            is JSONObject -> {
                for (key in node.keys()) addNonNull(target, node.opt(key))
            }
            null -> Unit
            else -> target.add(node)
        }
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
