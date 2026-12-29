package com.luminaread.app.core.source

import com.jayway.jsonpath.Configuration
import com.jayway.jsonpath.JsonPath
import com.jayway.jsonpath.Option
import com.luminaread.app.core.model.BookSourceRule
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.Elements
import org.seimicrawler.xpath.JXDocument
import java.net.URI

/**
 * Legado 3.x compatible rule analyzer supporting:
 * - Chained combinators: `||` (fallback), `%%` (interleave/zip), `&&` (merge)
 * - Default CSS + Legado shorthand (`class.a.0@tag.li@a.0@href`, `tag.div[-1]`, `id.x@tag.p@textNodes`, `text.下一页@href`, `!0`)
 * - XPath (`@XPath:` or leading `//`) via JsoupXpath 2.5.5
 * - JSONPath (`@json:` or leading `$.` / `$[` or implicit JSON path) via JsonPath 3.0.0
 * - Regex post-processing (`##pattern##replacement`, `##pattern##replacement###`), safe legacy single-`#`, and `:regex` all-in-one
 * - Trailing `@Header:{...}` stripping & re-attachment as standard `,{ "headers": {...} }`
 * - Single-brace `{$.id}` JSONPath templates and inline `{{...}}` templates (also expanded inside JS rule prefixes)
 * - Proper JSON serialization when passing structured JSONPath results into `@js:` / `<js>` (`JSON.parse(result)`)
 * - Lazy JS evaluation delegated to [RhinoJsBridge] only when used.
 */
class RuleAnalyzer(
    content: Any?,
    val baseUrl: String? = null,
    private val source: BookSourceRule? = null,
    jsBridge: RhinoJsBridge? = null,
    private val httpFetcher: ((String) -> String)? = null,
    private val prePage: String? = null,
    private val book: RhinoJsBridge.JsBookBridge? = null,
    private val chapter: RhinoJsBridge.JsChapterBridge? = null
) {
    private val rootContent: Any? = content

    // Strictly lazy so non-JS rules never load or initialize Rhino.
    private val lazyJsBridge: RhinoJsBridge by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        jsBridge ?: RhinoJsBridge(httpFetcher = httpFetcher)
    }

    fun getString(rule: String?, isUrl: Boolean = false): String {
        val raw = rule?.trim().orEmpty()
        if (raw.isEmpty() || rootContent == null) return ""

        val (ruleNoHeader, inlineHeaders) = stripTrailingInlineHeader(raw, source?.bookSourceUrl)
        val value = evalPipeline(rootContent, ruleNoHeader, asList = false, isUrl = isUrl)
        val joined = when (value) {
            null -> ""
            is String -> value
            is Element -> elementToString(value, attr = null)
            is List<*> -> value.mapNotNull { itemToString(it) }
                .filter { it.isNotBlank() }
                .joinToString("\n")
            else -> value.toString()
        }.trim()

        val resolved = if (isUrl && joined.isNotBlank()) resolveUrl(joined, baseUrl) else joined
        return if (inlineHeaders.isNotEmpty() && resolved.isNotBlank()) {
            attachHeadersToLines(resolved, inlineHeaders)
        } else {
            resolved
        }
    }

    fun getStringList(rule: String?, isUrl: Boolean = false): List<String> {
        val raw = rule?.trim().orEmpty()
        if (raw.isEmpty() || rootContent == null) return emptyList()

        val (ruleNoHeader, inlineHeaders) = stripTrailingInlineHeader(raw, source?.bookSourceUrl)
        val value = evalPipeline(rootContent, ruleNoHeader, asList = true, isUrl = isUrl)
        val list = when (value) {
            null -> emptyList()
            is List<*> -> value.mapNotNull { itemToString(it)?.trim() }.filter { it.isNotEmpty() }
            is String -> value.lines().map { it.trim() }.filter { it.isNotEmpty() }
            else -> listOfNotNull(itemToString(value)?.trim()).filter { it.isNotEmpty() }
        }
        val resolved = if (isUrl) list.map { resolveUrl(it, baseUrl) }.filter { it.isNotBlank() } else list
        return if (inlineHeaders.isNotEmpty()) {
            resolved.map { attachHeadersToSingle(it, inlineHeaders) }
        } else {
            resolved
        }
    }

    fun getElements(rule: String?): List<Any> {
        val raw = rule?.trim().orEmpty()
        if (raw.isEmpty() || rootContent == null) return emptyList()

        val (ruleNoHeader, _) = stripTrailingInlineHeader(raw, source?.bookSourceUrl)
        // 支持 Legado / 异次元前导 `-`（倒序）与 `+`（正序）列表顺序符
        var reverse = false
        val effectiveRule = if (ruleNoHeader.length > 1 &&
            (ruleNoHeader[0] == '-' || ruleNoHeader[0] == '+') &&
            !ruleNoHeader[1].isWhitespace()
        ) {
            reverse = ruleNoHeader[0] == '-'
            ruleNoHeader.substring(1).trim()
        } else {
            ruleNoHeader
        }

        val value = evalPipeline(rootContent, effectiveRule, asList = true, isUrl = false)
        val list = when (value) {
            null -> emptyList()
            is Elements -> value.toList()
            is List<*> -> value.filterNotNull()
            else -> listOf(value)
        }
        return if (reverse) list.reversed() else list
    }

    private fun evalPipeline(initial: Any?, rule: String, asList: Boolean, isUrl: Boolean): Any? {
        val segments = splitJsSegments(rule)
        var current: Any? = initial
        for (segment in segments) {
            current = when (segment) {
                is RuleSegment.Js -> {
                    val (cleanJs, _) = stripTrailingInlineHeader(segment.code, source?.bookSourceUrl)
                    val expandedJs = expandRulePrefixTemplatesInJs(current, cleanJs)
                    val jsInput = prepareInputForJs(current, expandedJs, asList)
                    val evalResult = lazyJsBridge.eval(
                        script = expandedJs,
                        result = jsInput,
                        baseUrl = baseUrl,
                        source = source,
                        ruleAnalyzer = RuleAnalyzer(
                            content = current,
                            baseUrl = baseUrl,
                            source = source,
                            jsBridge = lazyJsBridge,
                            httpFetcher = httpFetcher,
                            prePage = prePage,
                            book = book,
                            chapter = chapter
                        ),
                        prePage = prePage,
                        book = book,
                        chapter = chapter
                    )
                    evalResult.getOrElse { "" }
                }
                is RuleSegment.Expr -> {
                    if (segment.expr.isBlank()) {
                        current
                    } else {
                        evalExpression(current, segment.expr.trim(), asList = asList, isUrl = isUrl)
                    }
                }
            }
        }
        return current
    }

    /**
     * 将上一步 `Expr` 的输出准确适配给 `@js:` / `<js>`：
     * - Jsoup `Element` / `List<Element>` 原样保留（支持 `Array.from(result)`）
     * - 结构化 JSON（`Map` 或包含 `Map`/`List` 的 `List`）序列化为 JSON 字符串（支持 `JSON.parse(result)`）
     * - 纯标量 `List`：若 JS 使用 `JSON.parse(` 且引用 `result` 则序列化为 JSON 数组；否则按 `\n` 拼接（支持 `result.split("\n")`）
     */
    private fun prepareInputForJs(current: Any?, jsCode: String, asList: Boolean): Any? {
        if (current == null || current is String || current is Number || current is Boolean) return current
        if (current is Element) return current
        if (current is Elements) return current.toList()
        if (current is Map<*, *>) return toJsonString(current)
        if (current is List<*>) {
            val hasElement = current.any { it is Element }
            if (hasElement) return current
            val hasStructured = current.any { it is Map<*, *> || it is List<*> }
            if (hasStructured) return toJsonString(current)
            val wantsJsonParse = jsCode.contains("JSON.parse(") && jsCode.contains("result")
            if (wantsJsonParse) return toJsonString(current)
            if (!asList && current.all { it is String || it is Number || it is Boolean }) {
                return current.mapNotNull { it?.toString() }.filter { it.isNotBlank() }.joinToString("\n")
            }
            // 对于标量列表，当 JS 明确使用 `.split(` 也按 `\n` 拼接
            if (jsCode.contains("result.split(") || jsCode.contains("String(result).split(")) {
                return current.mapNotNull { it?.toString() }.filter { it.isNotBlank() }.joinToString("\n")
            }
            return current
        }
        return current
    }

    /**
     * 仅在 JS 中展开显式带规则前缀的 `{{...}}`（如 `{{$..id}}`、`{{@@.a@href}}`、`{{@json:...}}`、`{{@XPath:...}}`、`{{//...}}`），
     * 绝不误伤普通 JS 对象花括号。
     */
    private fun expandRulePrefixTemplatesInJs(content: Any?, jsCode: String): String {
        if (!jsCode.contains("{{") || !jsCode.contains("}}")) return jsCode
        return JS_RULE_TEMPLATE_REGEX.replace(jsCode) { match ->
            val inner = match.groupValues[1].trim()
            val rawVal: Any? = when {
                inner.startsWith("@@") ->
                    evalExpression(content, inner.removePrefix("@@").trim(), asList = false, isUrl = false)
                inner.startsWith("@json:", ignoreCase = true) ->
                    evalJsonPath(content, inner.substringAfter(':').trim())
                inner.startsWith("$.") || inner.startsWith("$[") ->
                    evalJsonPath(content, inner)
                inner.startsWith("@XPath:", ignoreCase = true) ->
                    evalXPath(content, inner.substringAfter(':').trim())
                inner.startsWith("//") || inner.startsWith(".//") ->
                    evalXPath(content, inner)
                else -> return@replace match.value
            }
            valueToString(rawVal)
        }
    }

    private fun evalExpression(content: Any?, rawExpr: String, asList: Boolean, isUrl: Boolean): Any? {
        if (content == null || rawExpr.isBlank()) return if (asList) emptyList<Any>() else ""

        // 执行并剥离 @put:{key:subRule}，将提取值写入共享变量池供后续详情/目录/正文读取
        val exprAfterPut = PUT_RULE_REGEX.replace(rawExpr) { match ->
            val inner = match.groupValues[1].trim()
            if (inner.isNotEmpty()) {
                for (pair in inner.split(',')) {
                    val colon = pair.indexOf(':')
                    if (colon <= 0) continue
                    val key = pair.substring(0, colon).trim().trim('"', '\'')
                    val subRule = pair.substring(colon + 1).trim().trim('"', '\'')
                    if (key.isNotEmpty() && subRule.isNotEmpty()) {
                        val stored = valueToString(evalExpression(content, subRule, asList = false, isUrl = false))
                        lazyJsBridge.putVar(key, stored)
                    }
                }
            }
            ""
        }
        // 解析独立 `@get:{key}` 直接返回变量值，避免被后续误当作 CSS 选择器查询
        val trimmedAfterPut = exprAfterPut.trim()
        val wholeGetMatch = GET_RULE_REGEX.matchEntire(trimmedAfterPut)
        if (wholeGetMatch != null) {
            val key = wholeGetMatch.groupValues[1].trim().trim('"', '\'')
            val value = lazyJsBridge.getVar(key)
            return if (asList) {
                if (value.isBlank()) emptyList<String>() else listOf(value)
            } else {
                value
            }
        }
        // 解析内嵌 `@get:{key}` 变量读取
        val expr = GET_RULE_REGEX.replace(trimmedAfterPut) { match ->
            val key = match.groupValues[1].trim().trim('"', '\'')
            lazyJsBridge.getVar(key)
        }.trim()
        if (expr.isBlank()) return if (asList) emptyList<Any>() else ""

        // 0. Handle Legado inline `{{...}}` templates (e.g. `https://api/book/{{$._id}}`, `{{@@.tags@text}}`)
        if (expr.contains("{{") && expr.contains("}}")) {
            val (templateCore, regexSpec) = splitRegexSuffixOutsideTemplates(expr)
            val expanded = evalInlineTemplates(content, templateCore)
            val result: Any = if (regexSpec != null) applyRegex(expanded, regexSpec, asList = asList) else expanded
            return if (asList) toListResult(result) else result
        }

        // 0.5 Handle single-brace JSONPath templates (e.g. `https://xapi.xinmanhua.net/chapters/{$.id}/qualitywebs`)
        if (SINGLE_BRACE_JSONPATH_REGEX.containsMatchIn(expr)) {
            val expanded = SINGLE_BRACE_JSONPATH_REGEX.replace(expr) { match ->
                val path = match.groupValues[1].trim()
                valueToString(evalJsonPath(content, path))
            }
            return if (asList) toListResult(expanded) else expanded
        }

        // 1. Handle fallback combinator: ||
        val orParts = splitTopLevel(expr, "||")
        if (orParts.size > 1) {
            for (part in orParts) {
                val res = evalExpression(content, part.trim(), asList = asList, isUrl = isUrl)
                if (!isResultEmpty(res)) return res
            }
            return if (asList) emptyList<Any>() else ""
        }

        // 2. Handle interleave/zip combinator: %%
        val zipParts = splitTopLevel(expr, "%%")
        if (zipParts.size > 1) {
            val lists = zipParts.map { part ->
                toListResult(evalExpression(content, part.trim(), asList = true, isUrl = isUrl))
            }
            val maxSize = lists.maxOfOrNull { it.size } ?: 0
            val zipped = mutableListOf<Any>()
            for (i in 0 until maxSize) {
                for (l in lists) {
                    if (i < l.size) zipped.add(l[i])
                }
            }
            return if (asList) zipped else zipped.mapNotNull(::itemToString).joinToString("\n")
        }

        // 3. Handle merge combinator: &&
        val andParts = splitTopLevel(expr, "&&")
        if (andParts.size > 1) {
            val merged = mutableListOf<Any>()
            for (part in andParts) {
                merged.addAll(toListResult(evalExpression(content, part.trim(), asList = true, isUrl = isUrl)))
            }
            return if (asList) merged else merged.mapNotNull(::itemToString).filter { it.isNotBlank() }.joinToString("\n")
        }

        // 3.5 Legado All-in-One regex rule starting with `:` (excluding `:_H` encrypted markers)
        if (expr.startsWith(":") && !expr.startsWith(":_H")) {
            return evalAllInOneRegex(content, expr.substring(1))
        }

        // 4. Separate trailing regex replacement: ##pattern##replacement(###)
        val (baseRule, regexSpec) = splitRegexSuffix(expr)

        // 5. Evaluate single rule expression
        val rawResult: Any? = when {
            baseRule.isBlank() -> content
            baseRule.startsWith("@XPath:", ignoreCase = true) ->
                evalXPath(content, baseRule.substringAfter(':').trim())
            baseRule.startsWith("//") || baseRule.startsWith(".//") ->
                evalXPath(content, baseRule)
            baseRule.startsWith("@json:", ignoreCase = true) ->
                evalJsonPath(content, baseRule.substringAfter(':').trim())
            baseRule.startsWith("$.") || baseRule.startsWith("$[") ->
                evalJsonPath(content, baseRule)
            baseRule.startsWith("@css:", ignoreCase = true) ->
                evalCssChain(content, baseRule.substringAfter(':').trim(), isUrl = isUrl)
            else -> {
                if (looksLikeJson(content) && isImplicitJsonPath(baseRule)) {
                    val jsonPath = when {
                        baseRule.startsWith("$") -> baseRule
                        baseRule.startsWith("*.") -> "$.${baseRule}"
                        else -> "$.$baseRule"
                    }
                    evalJsonPath(content, jsonPath)
                } else {
                    evalCssChain(content, baseRule, isUrl = isUrl)
                }
            }
        }

        // 6. Apply regex replacement if present
        if (regexSpec != null) {
            return applyRegex(rawResult, regexSpec, asList = asList)
        }
        return rawResult
    }

    private fun evalAllInOneRegex(content: Any?, pattern: String): List<String> {
        if (pattern.isBlank() || content == null) return emptyList()
        val rawText = when (content) {
            is String -> content
            is Element -> content.outerHtml()
            else -> content.toString()
        }
        val regex = getOrCompileDotAllRegex(pattern) ?: return emptyList()
        val matches = regex.findAll(rawText).map { m ->
            if (m.groupValues.size > 1) m.groupValues[1] else m.value
        }.filter { it.isNotBlank() }.toList()
        return matches
    }

    private fun evalXPath(content: Any?, xpath: String): List<Any> {
        if (xpath.isBlank() || content == null) return emptyList()
        val jxDoc = when (content) {
            is Document -> JXDocument.create(content)
            is Element -> JXDocument.create(Elements(content))
            is Elements -> JXDocument.create(content)
            is List<*> -> {
                val elems = Elements()
                content.filterIsInstance<Element>().forEach { elems.add(it) }
                if (elems.isNotEmpty()) JXDocument.create(elems)
                else JXDocument.create(content.joinToString("\n") { it?.toString().orEmpty() })
            }
            else -> JXDocument.create(content.toString())
        }
        return runCatching {
            jxDoc.selN(xpath).mapNotNull { node ->
                when {
                    node.isElement -> node.asElement()
                    node.value() != null -> node.value()
                    else -> node.asString()
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun evalInlineTemplates(content: Any?, template: String): String {
        return INLINE_TEMPLATE_REGEX.replace(template) { match ->
            val inner = match.groupValues[1].trim()
            if (inner.isEmpty()) {
                ""
            } else {
                val rawVal: Any? = when {
                    inner.startsWith("@@") ->
                        evalExpression(content, inner.removePrefix("@@").trim(), asList = false, isUrl = false)
                    inner.startsWith("@json:", ignoreCase = true) ->
                        evalJsonPath(content, inner.substringAfter(':').trim())
                    inner.startsWith("$.") || inner.startsWith("$[") ->
                        evalJsonPath(content, inner)
                    inner.startsWith("@XPath:", ignoreCase = true) ->
                        evalXPath(content, inner.substringAfter(':').trim())
                    inner.startsWith("//") || inner.startsWith(".//") ->
                        evalXPath(content, inner)
                    looksLikeJson(content) && SIMPLE_JSON_KEY_REGEX.matches(inner) ->
                        evalJsonPath(content, "$.$inner")
                    else -> {
                        val exprRes = evalExpression(content, inner, asList = false, isUrl = false)
                        val asStr = valueToString(exprRes)
                        if (asStr.isBlank() && (inner.contains('(') || inner.contains("java.") || inner.contains("source.") || inner.contains("book.") || inner.contains("cookie."))) {
                            lazyJsBridge.eval(
                                script = inner,
                                result = content,
                                baseUrl = baseUrl,
                                source = source,
                                ruleAnalyzer = RuleAnalyzer(
                                    content = content,
                                    baseUrl = baseUrl,
                                    source = source,
                                    jsBridge = lazyJsBridge,
                                    httpFetcher = httpFetcher,
                                    prePage = prePage,
                                    book = book,
                                    chapter = chapter
                                ),
                                prePage = prePage,
                                book = book,
                                chapter = chapter
                            ).getOrElse { "" }
                        } else {
                            exprRes
                        }
                    }
                }
                valueToString(rawVal)
            }
        }
    }

    private fun valueToString(value: Any?): String = when (value) {
        null -> ""
        is String -> value.trim()
        is Element -> elementToString(value, attr = null).trim()
        is List<*> -> value.mapNotNull { itemToString(it)?.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
        else -> value.toString().trim()
    }

    private fun evalJsonPath(content: Any?, path: String): Any? {
        if (path.isBlank() || content == null) return emptyList<Any>()
        val normalizedPath = if (path.startsWith("$")) path else "$.$path"
        return runCatching {
            val ctx = when (content) {
                is Map<*, *>, is List<*> -> JsonPath.using(JSON_PATH_CONFIG).parse(content)
                is String -> JsonPath.using(JSON_PATH_CONFIG).parse(content)
                is Element -> JsonPath.using(JSON_PATH_CONFIG).parse(content.text())
                else -> JsonPath.using(JSON_PATH_CONFIG).parse(content.toString())
            }
            val result = ctx.read<Any?>(normalizedPath)
            when (result) {
                null -> emptyList<Any>()
                is List<*> -> result.filterNotNull()
                else -> listOf(result)
            }
        }.getOrDefault(emptyList<Any>())
    }

    private fun evalCssChain(content: Any?, rule: String, isUrl: Boolean): Any? {
        val startsWithAt = rule.trimStart().startsWith("@")
        val steps = splitByAt(rule)
        if (steps.isEmpty()) return content

        var currentElements: Elements = toElements(content)
        if (currentElements.isEmpty()) return emptyList<Any>()

        val firstTrimmed = steps[0].trim()
        if (startsWithAt && isAttrExtractor(firstTrimmed)) {
            return extractAttribute(currentElements, firstTrimmed, isUrl = isUrl)
        }

        for ((index, rawStep) in steps.withIndex()) {
            val step = rawStep.trim()
            if (step.isEmpty()) continue
            val isLast = index == steps.lastIndex

            // Handle final attribute / text extractor
            if (isLast && isAttrExtractor(step)) {
                return extractAttribute(currentElements, step, isUrl = isUrl)
            }

            // Explicit selector shorthand or standard CSS selector
            currentElements = selectElements(currentElements, step)
            if (currentElements.isEmpty()) return emptyList<Any>()
        }
        return currentElements.toList()
    }

    private fun selectElements(parents: Elements, rawStep: String): Elements {
        val (selectorBody, filterSpec) = splitIndexAndExclude(rawStep)
        val selected = Elements()
        val seen = LinkedHashSet<Element>()

        fun addAllUnique(els: Collection<Element>) {
            for (el in els) {
                if (seen.add(el)) selected.add(el)
            }
        }

        when {
            selectorBody == "children" -> {
                for (p in parents) addAllUnique(p.children())
            }
            selectorBody.startsWith("class.") -> {
                val classSpec = selectorBody.removePrefix("class.").trim()
                val classes = classSpec.split(Regex("\\s+")).filter { it.isNotEmpty() }
                for (p in parents) {
                    if (classes.size == 1) {
                        addAllUnique(p.getElementsByClass(classes[0]))
                    } else if (classes.isNotEmpty()) {
                        val css = classes.joinToString("") { ".$it" }
                        val hit = runCatching { p.select(css) }.getOrNull()
                        if (hit != null) addAllUnique(hit)
                    }
                }
            }
            selectorBody.startsWith("id.") -> {
                val id = selectorBody.removePrefix("id.").trim()
                for (p in parents) {
                    p.getElementById(id)?.let { addAllUnique(listOf(it)) }
                        ?: runCatching { p.select("#$id") }.getOrNull()?.let { addAllUnique(it) }
                }
            }
            selectorBody.startsWith("tag.") -> {
                val tag = selectorBody.removePrefix("tag.").trim()
                for (p in parents) addAllUnique(p.getElementsByTag(tag))
            }
            selectorBody.startsWith("text.") -> {
                val target = selectorBody.removePrefix("text.").trim()
                for (p in parents) {
                    val own = p.getElementsContainingOwnText(target)
                    if (own.isNotEmpty()) addAllUnique(own)
                    else addAllUnique(p.getElementsContainingText(target))
                }
            }
            selectorBody.startsWith("a.") || selectorBody == "a" -> {
                for (p in parents) addAllUnique(p.getElementsByTag("a"))
            }
            else -> {
                for (p in parents) {
                    val hit = runCatching { p.select(selectorBody) }.getOrNull()
                    if (hit != null) addAllUnique(hit)
                }
            }
        }

        return applyIndexFilter(selected, filterSpec)
    }

    private fun extractAttribute(elements: Elements, attr: String, isUrl: Boolean): List<String> {
        val lower = attr.lowercase()
        return when (lower) {
            "text" -> elements.map { it.text().trim() }.filter { it.isNotEmpty() }
            "owntext" -> elements.map { it.ownText().trim() }.filter { it.isNotEmpty() }
            "textnodes" -> elements.flatMap { el -> extractTextNodes(el) }
            "html", "all" -> elements.map { it.html().trim() }.filter { it.isNotEmpty() }
            "outerhtml" -> elements.map { it.outerHtml().trim() }.filter { it.isNotEmpty() }
            else -> elements.mapNotNull { el ->
                val raw = el.attr(attr).trim()
                if (raw.isEmpty()) return@mapNotNull null
                if (isUrl || lower in URL_ATTRS) {
                    resolveUrl(raw, el.baseUri().ifBlank { baseUrl })
                } else {
                    raw
                }
            }.filter { it.isNotEmpty() }
        }
    }

    private fun extractTextNodes(element: Element): List<String> {
        val lines = mutableListOf<String>()
        fun walk(node: Node) {
            when (node) {
                is TextNode -> {
                    val text = node.text().replace('\u00A0', ' ').trim()
                    if (text.isNotEmpty()) lines.add(text)
                }
                is Element -> {
                    if (node.tagName().equals("script", ignoreCase = true) ||
                        node.tagName().equals("style", ignoreCase = true) ||
                        node.tagName().equals("br", ignoreCase = true)
                    ) {
                        return
                    }
                    node.childNodes().forEach(::walk)
                }
            }
        }
        walk(element)
        return lines
    }

    private fun isAttrExtractor(step: String): Boolean {
        val lower = step.lowercase()
        if (lower in KNOWN_EXTRACTORS) return true
        return lower.startsWith("data-") || lower in URL_ATTRS || lower in COMMON_ATTRS
    }

    private fun splitIndexAndExclude(step: String): Pair<String, IndexFilter?> {
        // Legado bracket index syntax: `tag.div[-1]`, `tag.a[0]`, `li[!0]`, `span[!0:1]`
        val bracketMatch = BRACKET_INDEX_REGEX.matchEntire(step)
        if (bracketMatch != null) {
            val body = bracketMatch.groupValues[1].trim()
            val inner = bracketMatch.groupValues[2].trim()
            if (body.isNotEmpty()) {
                if (inner.startsWith("!")) {
                    val indices = inner.substring(1).split(':')
                        .mapNotNull { it.trim().toIntOrNull() }
                        .toSet()
                    if (indices.isNotEmpty()) return body to IndexFilter.Exclude(indices)
                } else {
                    val idx = inner.toIntOrNull()
                    if (idx != null) return body to IndexFilter.Pick(idx)
                }
            }
        }

        // Exclude syntax: `li!0`, `li!0:1`, `li!-1`
        val exclIdx = step.indexOf('!')
        if (exclIdx > 0 && exclIdx < step.length - 1 && !step.contains('[')) {
            val body = step.substring(0, exclIdx)
            val indices = step.substring(exclIdx + 1)
                .split(':')
                .mapNotNull { it.trim().toIntOrNull() }
                .toSet()
            if (indices.isNotEmpty()) {
                return body to IndexFilter.Exclude(indices)
            }
        }

        // Trailing index syntax for Legado shorthand: `class.item.0`, `tag.li.-1`, `a.0`, `div.card.1`
        val lastDot = step.lastIndexOf('.')
        if (lastDot > 0 && lastDot < step.length - 1) {
            val suffix = step.substring(lastDot + 1)
            val idx = suffix.toIntOrNull()
            if (idx != null) {
                return step.substring(0, lastDot) to IndexFilter.Pick(idx)
            }
        }
        return step to null
    }

    private fun applyIndexFilter(elements: Elements, filter: IndexFilter?): Elements {
        if (filter == null || elements.isEmpty()) return elements
        return when (filter) {
            is IndexFilter.Pick -> {
                val realIdx = if (filter.index < 0) elements.size + filter.index else filter.index
                if (realIdx in elements.indices) Elements(elements[realIdx]) else Elements()
            }
            is IndexFilter.Exclude -> {
                val excluded = filter.indices.map { idx ->
                    if (idx < 0) elements.size + idx else idx
                }.toSet()
                val kept = Elements()
                elements.forEachIndexed { i, el ->
                    if (i !in excluded) kept.add(el)
                }
                kept
            }
        }
    }

    private fun applyRegex(rawResult: Any?, spec: RegexSpec, asList: Boolean): Any {
        val regex = getOrCompileDotAllRegex(spec.pattern)
            ?: return rawResult ?: if (asList) emptyList<String>() else ""

        fun transform(input: String): String {
            return runCatching {
                if (spec.replaceFirstOnly) {
                    if (spec.isReplaceMode) {
                        regex.replaceFirst(input, spec.replacement)
                    } else {
                        regex.find(input)?.value.orEmpty()
                    }
                } else {
                    input.replace(regex, spec.replacement)
                }
            }.getOrElse {
                // 畸形替换模板含无效 $9 或孤立反斜杠时自动降级为字面替换，绝不崩书源
                val safeRep = Regex.escapeReplacement(spec.replacement)
                runCatching {
                    if (spec.replaceFirstOnly) regex.replaceFirst(input, safeRep)
                    else input.replace(regex, safeRep)
                }.getOrDefault(input)
            }
        }

        val items = toListResult(rawResult)
            .mapNotNull(::itemToString)
            .map(::transform)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        return if (asList) items else items.joinToString("\n")
    }

    private fun toElements(content: Any?): Elements {
        return when (content) {
            null -> Elements()
            is Document -> Elements(content)
            is Element -> Elements(content)
            is Elements -> content
            is List<*> -> {
                val out = Elements()
                for (item in content) {
                    when (item) {
                        is Element -> out.add(item)
                        is String -> {
                            val parsed = Jsoup.parse(item, baseUrl.orEmpty())
                            out.add(parsed)
                        }
                    }
                }
                out
            }
            is String -> Elements(Jsoup.parse(content, baseUrl.orEmpty()))
            else -> Elements(Jsoup.parse(content.toString(), baseUrl.orEmpty()))
        }
    }

    private fun toListResult(value: Any?): List<Any> = when (value) {
        null -> emptyList()
        is Elements -> value.toList()
        is List<*> -> value.filterNotNull()
        is String -> if (value.isBlank()) emptyList() else listOf(value)
        else -> listOf(value)
    }

    private fun isResultEmpty(value: Any?): Boolean = when (value) {
        null -> true
        is String -> value.isBlank()
        is Collection<*> -> value.isEmpty() || value.all { itemToString(it).isNullOrBlank() }
        else -> false
    }

    private fun itemToString(item: Any?): String? = when (item) {
        null -> null
        is String -> item
        is Element -> elementToString(item, null)
        else -> item.toString()
    }

    private fun elementToString(el: Element, attr: String?): String {
        if (attr != null) return el.attr(attr)
        return el.text()
    }

    private fun looksLikeJson(content: Any?): Boolean {
        if (content is Map<*, *> || content is List<*>) return true
        if (content !is String) return false
        val t = content.trimStart()
        return t.startsWith("{") || t.startsWith("[")
    }

    private sealed interface RuleSegment {
        data class Expr(val expr: String) : RuleSegment
        data class Js(val code: String) : RuleSegment
    }

    private sealed interface IndexFilter {
        data class Pick(val index: Int) : IndexFilter
        data class Exclude(val indices: Set<Int>) : IndexFilter
    }

    private data class RegexSpec(
        val pattern: String,
        val replacement: String,
        val replaceFirstOnly: Boolean,
        val isReplaceMode: Boolean
    )

    companion object {
        private val JSON_PATH_CONFIG: Configuration = Configuration.defaultConfiguration()
            .addOptions(Option.SUPPRESS_EXCEPTIONS)

        private val URL_ATTRS = setOf("href", "src", "data-original", "data-src", "data-lazy-src", "data-url", "action")
        private val COMMON_ATTRS = setOf("alt", "title", "content", "value", "id", "class", "style", "onclick")
        private val KNOWN_EXTRACTORS = setOf("text", "textnodes", "owntext", "html", "outerhtml", "all")
        private val SINGLE_HASH_EXTRACTORS = KNOWN_EXTRACTORS + URL_ATTRS + setOf("title", "content", "value", "onclick")

        private val JS_TAG_REGEX = Regex("<js>([\\s\\S]*?)</js>", RegexOption.IGNORE_CASE)
        // v3.3.0 书源规则正则有界精准编译缓存（上限 256，消灭并发搜书/发现页重复编译正则 CPU 飙升）
        private val dotAllRegexCache = android.util.LruCache<String, Regex>(256)

        private fun getOrCompileDotAllRegex(pattern: String): Regex? {
            if (pattern.isEmpty()) return null
            dotAllRegexCache.get(pattern)?.let { return it }
            return runCatching { Regex(pattern, setOf(RegexOption.DOT_MATCHES_ALL)) }.getOrNull()?.also { compiled ->
                dotAllRegexCache.put(pattern, compiled)
            }
        }
        private val INLINE_TEMPLATE_REGEX = Regex("\\{\\{([\\s\\S]*?)\\}\\}")
        private val JS_RULE_TEMPLATE_REGEX = Regex("\\{\\{\\s*((?:@@|@json:|@xpath:|\\$\\.|\$\\[|//|\\.//)[\\s\\S]*?)\\s*\\}\\}", RegexOption.IGNORE_CASE)
        private val SINGLE_BRACE_JSONPATH_REGEX = Regex("(?<!\\{)\\{(\\$\\.[^{}]+|\\$\\[[^{}]+\\])\\}(?!\\})")
        private val PUT_RULE_REGEX = Regex("@put:\\{([^}]*)\\}", RegexOption.IGNORE_CASE)
        private val GET_RULE_REGEX = Regex("@get:\\{([^}]*)\\}", RegexOption.IGNORE_CASE)
        private val INLINE_HEADER_REGEX = Regex("@Header\\s*:\\s*\\{([^}]*)\\}", RegexOption.IGNORE_CASE)
        private val SIMPLE_JSON_KEY_REGEX = Regex("[A-Za-z0-9_\\.\\[\\]]+")
        private val IMPLICIT_JSON_PATH_REGEX = Regex("^[A-Za-z0-9_*\\$][A-Za-z0-9_.*\\[\\]\\-]*$")
        private val BRACKET_INDEX_REGEX = Regex("^(.+?)\\[(!?[-\\d:]+)]$")

        internal fun stripTrailingInlineHeader(raw: String, hostUrl: String?): Pair<String, Map<String, String>> {
            val match = INLINE_HEADER_REGEX.find(raw) ?: return raw to emptyMap()
            val headerMap = LinkedHashMap<String, String>()
            val body = match.groupValues[1]
            for (pair in body.split(',', ';')) {
                val sep = pair.indexOf(':')
                if (sep <= 0) continue
                val key = pair.substring(0, sep).trim().trim('"', '\'')
                var value = pair.substring(sep + 1).trim().trim('"', '\'')
                if (value.equals("host", ignoreCase = true) && !hostUrl.isNullOrBlank()) {
                    value = hostUrl.trimEnd('/') + "/"
                }
                if (key.isNotBlank() && value.isNotBlank()) {
                    headerMap[key] = value
                }
            }
            val cleaned = raw.removeRange(match.range).trim()
            return cleaned to headerMap
        }

        private fun attachHeadersToSingle(url: String, headers: Map<String, String>): String {
            if (url.isBlank() || url.contains(",{")) return url
            val jsonHeaders = RhinoJsBridge.mapToJson(headers)
            return "$url,{\"headers\":$jsonHeaders}"
        }

        private fun attachHeadersToLines(text: String, headers: Map<String, String>): String {
            return text.lines().joinToString("\n") { line ->
                val t = line.trim()
                if (t.isEmpty()) ""
                else if (t.startsWith("http://", true) || t.startsWith("https://", true) || t.startsWith("//")) {
                    attachHeadersToSingle(t, headers)
                } else {
                    line
                }
            }
        }

        internal fun toJsonString(value: Any?): String = when (value) {
            null -> "null"
            is Boolean, is Number -> value.toString()
            is String -> "\"${RhinoJsBridge.escapeJson(value)}\""
            is Map<*, *> -> {
                val sb = StringBuilder("{")
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(',')
                    first = false
                    sb.append('"').append(RhinoJsBridge.escapeJson(k?.toString().orEmpty())).append("\":")
                    sb.append(toJsonString(v))
                }
                sb.append('}').toString()
            }
            is Collection<*> -> {
                val sb = StringBuilder("[")
                value.forEachIndexed { i, item ->
                    if (i > 0) sb.append(',')
                    sb.append(toJsonString(item))
                }
                sb.append(']').toString()
            }
            else -> "\"${RhinoJsBridge.escapeJson(value.toString())}\""
        }

        private fun isImplicitJsonPath(rule: String): Boolean {
            if (rule.startsWith("$") || rule.startsWith(".")) return true
            if (rule.contains('@') || rule.startsWith("//") || rule.contains(' ')) return false
            if (rule.startsWith("class.") || rule.startsWith("id.") || rule.startsWith("tag.") || rule.startsWith("text.")) {
                return false
            }
            return IMPLICIT_JSON_PATH_REGEX.matches(rule)
        }

        fun resolveUrl(rawUrl: String?, baseUrl: String?): String {
            val raw = rawUrl?.trim().orEmpty()
            if (raw.isEmpty()) return ""
            val optIdx = raw.indexOf(",{")
            if (optIdx > 0) {
                val urlPart = raw.substring(0, optIdx).trim()
                val optSuffix = raw.substring(optIdx)
                val resolvedPart = resolveUrl(urlPart, baseUrl)
                return if (resolvedPart.isNotBlank()) resolvedPart + optSuffix else raw
            }
            if (raw.startsWith("http://", ignoreCase = true) ||
                raw.startsWith("https://", ignoreCase = true) ||
                raw.startsWith("data:", ignoreCase = true)
            ) {
                return raw
            }
            val base = baseUrl?.trim().orEmpty()
            if (raw.startsWith("//")) {
                val scheme = base.substringBefore("://", missingDelimiterValue = "https")
                return "$scheme:$raw"
            }
            if (base.isEmpty()) return raw
            return runCatching {
                URI(base).resolve(raw).toString()
            }.getOrElse {
                if (raw.startsWith("/")) {
                    val uri = runCatching { URI(base) }.getOrNull()
                    if (uri != null && uri.scheme != null && uri.host != null) {
                        val port = if (uri.port > 0) ":${uri.port}" else ""
                        "${uri.scheme}://${uri.host}$port$raw"
                    } else {
                        raw
                    }
                } else {
                    val schemeEnd = base.indexOf("://")
                    val lastSlash = base.lastIndexOf('/')
                    val basePrefix = if (schemeEnd >= 0 && lastSlash <= schemeEnd + 2) {
                        base.trimEnd('/')
                    } else if (lastSlash > 0) {
                        base.substring(0, lastSlash)
                    } else {
                        base.trimEnd('/')
                    }
                    "$basePrefix/$raw"
                }
            }
        }

        private fun splitJsSegments(rule: String): List<RuleSegment> {
            val out = mutableListOf<RuleSegment>()
            var cursor = 0

            while (cursor < rule.length) {
                val tagMatch = JS_TAG_REGEX.find(rule, startIndex = cursor)
                val atJsIdx = findAtJsIndex(rule, cursor)

                when {
                    tagMatch == null && atJsIdx < 0 -> {
                        val tail = rule.substring(cursor)
                        if (tail.isNotEmpty()) out.add(RuleSegment.Expr(tail))
                        break
                    }
                    tagMatch != null && (atJsIdx < 0 || tagMatch.range.first < atJsIdx) -> {
                        if (tagMatch.range.first > cursor) {
                            out.add(RuleSegment.Expr(rule.substring(cursor, tagMatch.range.first)))
                        }
                        out.add(RuleSegment.Js(tagMatch.groupValues[1]))
                        cursor = tagMatch.range.last + 1
                    }
                    else -> {
                        if (atJsIdx > cursor) {
                            out.add(RuleSegment.Expr(rule.substring(cursor, atJsIdx)))
                        }
                        val codeStart = atJsIdx + 4
                        out.add(RuleSegment.Js(rule.substring(codeStart)))
                        break
                    }
                }
            }
            return out
        }

        private fun findAtJsIndex(text: String, startIndex: Int): Int {
            var i = startIndex
            while (i <= text.length - 4) {
                if (text.regionMatches(i, "@js:", 0, 4, ignoreCase = true)) {
                    return i
                }
                i++
            }
            return -1
        }

        private fun splitTopLevel(expr: String, delimiter: String): List<String> {
            val parts = mutableListOf<String>()
            val current = StringBuilder()
            var inSingleQuote = false
            var inDoubleQuote = false
            var bracketDepth = 0
            var parenDepth = 0
            var regexSection = false
            var i = 0

            while (i < expr.length) {
                val c = expr[i]
                if (c == '\\' && i + 1 < expr.length) {
                    current.append(c).append(expr[i + 1])
                    i += 2
                    continue
                }
                if (c == '\'' && !inDoubleQuote && !regexSection) inSingleQuote = !inSingleQuote
                else if (c == '"' && !inSingleQuote && !regexSection) inDoubleQuote = !inDoubleQuote
                else if (!inSingleQuote && !inDoubleQuote && !regexSection) {
                    when (c) {
                        '[' -> bracketDepth++
                        ']' -> if (bracketDepth > 0) bracketDepth--
                        '(' -> parenDepth++
                        ')' -> if (parenDepth > 0) parenDepth--
                    }
                }
                if (expr.regionMatches(i, "##", 0, 2) && !inSingleQuote && !inDoubleQuote) {
                    regexSection = !regexSection
                    current.append("##")
                    i += 2
                    continue
                }

                if (!inSingleQuote && !inDoubleQuote && !regexSection &&
                    bracketDepth == 0 && parenDepth == 0 &&
                    expr.regionMatches(i, delimiter, 0, delimiter.length)
                ) {
                    parts.add(current.toString())
                    current.clear()
                    i += delimiter.length
                    continue
                }
                current.append(c)
                i++
            }
            parts.add(current.toString())
            return parts
        }

        private fun splitByAt(rule: String): List<String> {
            val parts = mutableListOf<String>()
            val current = StringBuilder()
            var inSingleQuote = false
            var inDoubleQuote = false
            var bracketDepth = 0
            var i = 0

            while (i < rule.length) {
                val c = rule[i]
                if (c == '\'' && !inDoubleQuote) inSingleQuote = !inSingleQuote
                else if (c == '"' && !inSingleQuote) inDoubleQuote = !inDoubleQuote
                else if (!inSingleQuote && !inDoubleQuote) {
                    if (c == '[') bracketDepth++
                    else if (c == ']' && bracketDepth > 0) bracketDepth--
                }

                if (c == '@' && !inSingleQuote && !inDoubleQuote && bracketDepth == 0) {
                    if (current.isNotEmpty()) {
                        parts.add(current.toString())
                        current.clear()
                    }
                } else {
                    current.append(c)
                }
                i++
            }
            if (current.isNotEmpty()) parts.add(current.toString())
            return parts
        }

        private fun splitRegexSuffixOutsideTemplates(expr: String): Pair<String, RegexSpec?> {
            var depth = 0
            var i = 0
            var firstOutsideHash = -1
            while (i < expr.length - 1) {
                if (expr[i] == '{' && expr[i + 1] == '{') {
                    depth++
                    i += 2
                    continue
                }
                if (expr[i] == '}' && expr[i + 1] == '}' && depth > 0) {
                    depth--
                    i += 2
                    continue
                }
                if (depth == 0 && expr[i] == '#' && expr[i + 1] == '#') {
                    firstOutsideHash = i
                    break
                }
                i++
            }
            if (firstOutsideHash < 0) return expr to null
            val baseRule = expr.substring(0, firstOutsideHash).trim()
            val tail = expr.substring(firstOutsideHash)
            val (_, spec) = splitRegexSuffix("x$tail")
            return baseRule to spec
        }

        private fun splitRegexSuffix(expr: String): Pair<String, RegexSpec?> {
            val isTripleHash = expr.endsWith("###")
            val core = if (isTripleHash) expr.dropLast(3) else expr
            val firstIdx = core.indexOf("##")
            if (firstIdx < 0) {
                // 严防误伤 CSS `#id`、XPath、JSONPath 规则（修复 v1.11.0 `@css:#chapters-list a` 被截断回归）
                val lowerCore = core.trimStart().lowercase()
                val isProtectedPrefix = lowerCore.startsWith("@css:") ||
                    lowerCore.startsWith("@xpath:") ||
                    lowerCore.startsWith("@json:") ||
                    lowerCore.startsWith("//") ||
                    lowerCore.startsWith(".//") ||
                    lowerCore.startsWith("$.") ||
                    lowerCore.startsWith("$[")
                if (isProtectedPrefix) {
                    return expr to null
                }

                // 兼容异次元 / Legado 2.0 单 `#` 替换语法：仅在合法提取器后紧跟 `#` 或 `text#` 开头时触发
                val lastAt = core.lastIndexOf('@')
                val singleIdx = when {
                    lastAt >= 0 -> {
                        val afterAt = core.substring(lastAt + 1)
                        val hashPos = afterAt.indexOf('#')
                        if (hashPos > 0) {
                            val token = afterAt.substring(0, hashPos).trim().lowercase()
                            if (token in SINGLE_HASH_EXTRACTORS) lastAt + 1 + hashPos else -1
                        } else {
                            -1
                        }
                    }
                    lowerCore.startsWith("text#") -> core.indexOf('#')
                    else -> -1
                }
                if (singleIdx > 0) {
                    val baseRule = core.substring(0, singleIdx).trim()
                    val rest = core.substring(singleIdx + 1)
                    val secondSingle = rest.indexOf('#')
                    return if (secondSingle >= 0) {
                        baseRule to RegexSpec(
                            pattern = rest.substring(0, secondSingle),
                            replacement = rest.substring(secondSingle + 1),
                            replaceFirstOnly = false,
                            isReplaceMode = true
                        )
                    } else {
                        baseRule to RegexSpec(
                            pattern = rest,
                            replacement = "",
                            replaceFirstOnly = false,
                            isReplaceMode = true
                        )
                    }
                }
                return expr to null
            }

            val baseRule = core.substring(0, firstIdx).trim()
            val rest = core.substring(firstIdx + 2)
            val secondIdx = rest.indexOf("##")
            if (secondIdx < 0) {
                return baseRule to RegexSpec(
                    pattern = rest,
                    replacement = "",
                    replaceFirstOnly = isTripleHash,
                    isReplaceMode = !isTripleHash
                )
            }
            val pattern = rest.substring(0, secondIdx)
            val replacement = rest.substring(secondIdx + 2)
            return baseRule to RegexSpec(
                pattern = pattern,
                replacement = replacement,
                replaceFirstOnly = isTripleHash,
                isReplaceMode = true
            )
        }
    }
}
