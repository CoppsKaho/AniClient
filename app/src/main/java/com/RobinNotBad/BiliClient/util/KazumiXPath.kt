package com.RobinNotBad.BiliClient.util

import org.jsoup.nodes.Element

/**
 * Kazumi 规则用到的 XPath 子集求值器（基于 jsoup 的 DOM）。
 *
 * Kazumi 的番剧源规则用 XPath 定位搜索结果 / 线路 / 剧集，选择器形态集中在：
 * `//div[@class='…']`、`//div/div[2]/a/h3`、`.//div[contains(@class,'…')]/a`、
 * `//ul/li/a` 这一档。这里只实现规则里实际出现过的子集，不做完整 XPath 1.0：
 *
 * - 轴：`/`（子节点）、`//`（任意深度后代）、`.` 开头（相对当前节点）、`.//`（相对后任意深度）。
 * - 名称：标签名或 `*`。
 * - 谓词：`[n]`（本步文档序第 n 个）、`[@attr='v']`、`[@attr]`、
 *   `[contains(@attr,'v')]`、`[contains(text(),'v')]`、`[contains(.,'v')]`。
 * - 末段可写 `@attr` 取属性、`text()` 取文本。
 *
 * 索引语义取「本步扁平结果的文档序第 n 个」（即 `(//div)[n]`），与规则里
 * 「复制完整 XPath 再删掉 /html/body」得到的 `//div[1]/div/…` 单链导航一致。
 */
object KazumiXPath {

    private class Step(
        val descendant: Boolean,   // true = //，false = /
        val tag: String,           // 标签名；@attr 时为属性名；text() 时为 "text()"
        val isAttr: Boolean,
        val isText: Boolean,
        val predicates: List<Predicate>,
    )

    private class Predicate(
        val kind: Int,
        val index: Int,
        val a: String,
        val b: String,
    )

    private const val K_INDEX = 0
    private const val K_ATTR_EQ = 1
    private const val K_ATTR_CONTAINS = 2
    private const val K_TEXT_CONTAINS = 3
    private const val K_TEXT_EQ = 4
    private const val K_HAS_ATTR = 5

    // ---------------------------------------------------------------- 解析

    /** 把 XPath 拆成 `(是否后代轴, 段文本)` 序列；`.` 作为相对标记单独成段。 */
    private fun tokenize(s: String): List<Pair<Boolean, String>> {
        val out = ArrayList<Pair<Boolean, String>>()
        var i = 0
        val n = s.length
        while (i < n) {
            val ch = s[i]
            if (ch == '/') {
                val descendant = i + 1 < n && s[i + 1] == '/'
                i += if (descendant) 2 else 1
                val sb = StringBuilder()
                while (i < n && s[i] != '/') { sb.append(s[i]); i++ }
                if (sb.isNotEmpty()) out.add(Pair(descendant, sb.toString()))
            } else {
                val sb = StringBuilder()
                while (i < n && s[i] != '/') { sb.append(s[i]); i++ }
                out.add(Pair(false, sb.toString()))
            }
        }
        return out
    }

    private fun parse(xpath: String): List<Step> {
        val tokens = tokenize(xpath.trim())
        val steps = ArrayList<Step>()
        for ((descendant, text) in tokens) {
            if (text == ".") continue // 相对标记，不影响轴
            val step = parseStep(text, descendant)
            if (step != null) steps.add(step)
        }
        return steps
    }

    private fun parseStep(raw: String, descendant: Boolean): Step? {
        var name = raw
        val predicates = ArrayList<Predicate>()
        var idx = raw.indexOf('[')
        if (idx >= 0) {
            name = raw.substring(0, idx)
            var rest = raw.substring(idx)
            while (rest.startsWith("[")) {
                val close = rest.indexOf(']')
                if (close < 0) break
                predicates.add(parsePredicate(rest.substring(1, close)))
                rest = rest.substring(close + 1)
            }
        }
        val isAttr = name.startsWith("@")
        val isText = name == "text()"
        val tag = if (isAttr) name.substring(1) else name
        if (!isAttr && !isText && tag != "*" && tag.isEmpty()) return null
        return Step(descendant, tag, isAttr, isText, predicates)
    }

    private fun parsePredicate(content: String): Predicate {
        val c = content.trim()
        c.toIntOrNull()?.let { return Predicate(K_INDEX, it, "", "") }
        if (c.startsWith("@")) {
            val eq = c.indexOf('=')
            if (eq > 0) {
                return Predicate(
                    K_ATTR_EQ, 0,
                    c.substring(1, eq).trim(),
                    c.substring(eq + 1).trim().trim('\'', '"')
                )
            }
            return Predicate(K_HAS_ATTR, 0, c.substring(1), "")
        }
        if (c.startsWith("contains(") && c.endsWith(")")) {
            val inner = c.substring("contains(".length, c.length - 1)
            val comma = inner.indexOf(',')
            if (comma > 0) {
                val left = inner.substring(0, comma).trim()
                val right = inner.substring(comma + 1).trim().trim('\'', '"')
                return when {
                    left.startsWith("@") -> Predicate(K_ATTR_CONTAINS, 0, left.substring(1), right)
                    else -> Predicate(K_TEXT_CONTAINS, 0, "", right)
                }
            }
        }
        if (c.startsWith("text()=")) {
            return Predicate(K_TEXT_EQ, 0, "", c.substring("text()=".length).trim().trim('\'', '"'))
        }
        // 未知谓词：当作恒真，避免整条规则失效
        return Predicate(K_HAS_ATTR, 0, "", "")
    }

    // ---------------------------------------------------------------- 求值

    /** 取节点列表（文档序）。末段是 @attr / text() 时忽略它，只取前面的节点。 */
    fun select(root: Element, xpath: String): List<Element> {
        val steps = parse(xpath)
        if (steps.isEmpty()) return emptyList()
        return eval(root, steps.filterNot { it.isAttr || it.isText })
    }

    /** 取第一个匹配元素的属性值；末段是 @attr 时读它，否则返回 null。 */
    fun selectAttr(root: Element, xpath: String): String? {
        val steps = parse(xpath)
        if (steps.isEmpty()) return null
        val last = steps.last()
        if (last.isAttr) {
            val nodes = eval(root, steps.dropLast(1))
            return nodes.firstOrNull()?.attr(last.tag)?.takeIf { it.isNotEmpty() }
        }
        return null
    }

    /** 取第一个匹配元素的文本。 */
    fun selectText(root: Element, xpath: String): String? {
        val steps = parse(xpath)
        if (steps.isEmpty()) return null
        if (steps.last().isText) {
            return eval(root, steps.dropLast(1)).firstOrNull()?.text()
        }
        return eval(root, steps).firstOrNull()?.text()
    }

    /** 从 [root] 出发逐段求节点集。 */
    private fun eval(root: Element, steps: List<Step>): List<Element> {
        if (steps.isEmpty()) return emptyList()
        var nodes = listOf(root)
        for (st in steps) {
            nodes = if (st.descendant) matchDescendants(nodes, st.tag)
            else matchChildren(nodes, st.tag)
            nodes = applyPredicates(nodes, st.predicates)
        }
        return nodes
    }

    private fun matchChildren(context: List<Element>, tag: String): List<Element> {
        val out = ArrayList<Element>()
        for (e in context) {
            for (c in e.children()) {
                if (tag == "*" || c.tagName().equals(tag, ignoreCase = true)) out.add(c)
            }
        }
        return out
    }

    private fun matchDescendants(context: List<Element>, tag: String): List<Element> {
        val out = ArrayList<Element>()
        for (e in context) collectDescendants(e, tag, out)
        return out
    }

    private fun collectDescendants(e: Element, tag: String, out: MutableList<Element>) {
        for (c in e.children()) {
            if (tag == "*" || c.tagName().equals(tag, ignoreCase = true)) out.add(c)
            collectDescendants(c, tag, out)
        }
    }

    private fun applyPredicates(nodes: List<Element>, predicates: List<Predicate>): List<Element> {
        var result = nodes
        for (p in predicates) {
            result = when (p.kind) {
                K_INDEX -> if (p.index in 1..result.size) listOf(result[p.index - 1]) else emptyList()
                K_ATTR_EQ -> result.filter { it.attr(p.a) == p.b }
                K_ATTR_CONTAINS -> result.filter { it.attr(p.a).contains(p.b) }
                K_TEXT_CONTAINS -> result.filter { it.text().contains(p.b) }
                K_TEXT_EQ -> result.filter { it.text() == p.b }
                K_HAS_ATTR -> result.filter { it.hasAttr(p.a) }
                else -> result
            }
        }
        return result
    }
}
