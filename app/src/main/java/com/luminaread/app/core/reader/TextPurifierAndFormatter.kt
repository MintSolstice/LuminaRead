package com.luminaread.app.core.reader

import com.luminaread.app.data.db.ReplaceRuleDao
import com.luminaread.app.data.db.ReplaceRuleEntity
import com.luminaread.app.data.prefs.TextLayoutPreset
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.util.concurrent.ConcurrentHashMap

data class PurifyResult(
    val title: String,
    val text: String,
    val resolvedPreset: TextLayoutPreset,
    val appliedRuleCount: Int,
    val antiTheftReason: String? = null
)

@Serializable
data class LegadoReplaceRuleJson(
    val name: String = "",
    val group: String? = null,
    val pattern: String = "",
    val replacement: String = "",
    val isRegex: Boolean = true,
    val scope: String? = null,
    val excludeScope: String? = null,
    val scopeTitle: Boolean = false,
    val scopeContent: Boolean = true,
    val isEnabled: Boolean = true,
    val order: Int = 0
)

/**
 * LuminaRead v2.0.0 内容净化 + 智能分段与文体分类排版引擎。
 *
 * 核心能力：
 * 1. 结构化 HTML 文本提取（保留 `<p>`/`<br>`/`<div>`/`<li>` 真实段落换行，彻底根治 Jsoup.text() 吞换行问题）；
 * 2. 完整兼容 Legado 3.0 净化规则（支持全局/单书作用域、正则与纯文本、内置精选规则库与 JSON 导入导出）；
 * 3. 防盗章/乱码章高置信度识别（配合备用源自动自愈）；
 * 4. 智能文体识别 + 4 种文体排版（网文爽读 / 出版文学 / 轻小说 / 诗词剧本），治好硬断行与对话粘连。
 */
object TextPurifierAndFormatter {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val ZERO_WIDTH_REGEX = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060\\uFEFF\\u00AD]")
    private val HTML_ENTITY_REGEX = Regex("&(nbsp|emsp|ensp|thinsp|quot|amp|lt|gt|ldquo|rdquo|lsquo|rsquo|mdash|hellip|#\\d+|#x[0-9a-fA-F]+);", RegexOption.IGNORE_CASE)
    private val MULTI_SPACE_REGEX = Regex("[ \\t\\u00A0\\u3000]{2,}")
    private val BLOCK_TAGS = setOf(
        "p", "div", "br", "li", "tr", "blockquote", "pre",
        "h1", "h2", "h3", "h4", "h5", "h6", "section", "article", "header", "footer", "hr"
    )
    private val IGNORED_TAGS = setOf("script", "style", "noscript", "iframe", "svg", "canvas", "form", "button")
    private val HIDDEN_STYLE_REGEX = Regex("(?i)(display\\s*:\\s*none|visibility\\s*:\\s*hidden|opacity\\s*:\\s*0(?:\\D|$)|font-size\\s*:\\s*0)")
    private val AD_CLASS_OR_ID_REGEX = Regex("(?i)(^|[-_\\s])(ad|ads|advert|watermark|copyright|read-tips|chapter-tips|bottem|page-nav|next-prev)($|[-_\\s])")

    private val SENTENCE_END_CHARS = setOf('。', '！', '？', '!', '?', '…', '”', '’', '」', '』', '》', '】', '）', ')', '"', '\'', '：', ':', '—')
    private val DIALOGUE_OPEN_CHARS = setOf('“', '「', '『', '"')
    private val SCRIPT_LINE_REGEX = Regex("^[\\u4e00-\\u9fa5A-Za-z0-9]{1,8}[：:]\\s*.+$")
    private val CHAPTER_HEADING_PREFIX_REGEX = Regex("^第[0-9零一二三四五六七八九十百千万两〇]+[章节回卷部篇话集].*")
    private val DECORATIVE_DIVIDER_REGEX = Regex("^[\\s*\\-=~·•—_★☆◆◇■□●○]{3,}$")
    private val LOOKS_LIKE_HTML_REGEX = Regex("(?i)</?(p|br|div|span|h[1-6]|li|blockquote|article|section|script|style|html|body)\\b")
    private val ADJACENT_QUOTE_SPLIT_REGEX = Regex("([”’」』])\\s*([“‘「『])")
    private val LONG_DIALOGUE_SPLIT_REGEX = Regex("([。！？!?…])\\s*(?=([“「『][^”」』]{8,}[”」』]))")
    private val ELLIPSIS_NORMALIZE_REGEX = Regex("\\.{3,}|。{3,}")
    private val DASH_NORMALIZE_REGEX = Regex("(?<=[\\u4e00-\\u9fff，。！？、”」])[-—]{2,4}(?=[\\u4e00-\\u9fff“「])")
    private val EXCESS_EXCLAIM_REGEX = Regex("[！!]{3,}")
    private val EXCESS_QUESTION_REGEX = Regex("[？?]{3,}")
    private val TITLE_COMPARE_CLEAN_REGEX = Regex("[\\s\\u3000:：、.·\\-—_()（）【】\\[\\]]+")
    private val BARE_U0026_REGEX = Regex("(?<![A-Za-z0-9_])u0026(?![A-Za-z0-9_])")

    // 预编译用户/内置净化规则正则缓存（上限 256，消除每章重复编译 24+ Regex 的 CPU 热点）
    private val compiledRuleRegexCache = ConcurrentHashMap<String, Regex>()

    private fun getOrCompileRuleRegex(pattern: String): Regex {
        compiledRuleRegexCache[pattern]?.let { return it }
        if (compiledRuleRegexCache.size >= 256) {
            compiledRuleRegexCache.clear()
        }
        return Regex(pattern, setOf(RegexOption.MULTILINE)).also { compiled ->
            compiledRuleRegexCache[pattern] = compiled
        }
    }

    private val ANTI_THEFT_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("正在手打中[，,、\\s]*请稍等片刻") to "防盗占位（正在手打中）",
        Regex("内容更新后[，,、\\s]*请重新刷新页面") to "防盗占位（等待刷新）",
        Regex("本章节为防盗章|此章为防盗|防盗章节|订阅比例不足|请支持正版订阅") to "防盗章提示",
        Regex("您尚未登录|登录后即可阅读完整|本章为VIP章节.*请订阅") to "付费/登录拦截页",
        Regex("章节内容获取失败|内容正在加载中，请稍候|请开启JavaScript") to "页面加载失败占位"
    )

    /**
     * 结构化提取 HTML 文本：保留所有块级标签和 `<br>` 的段落换行，剔除脚本/隐藏水印元素。
     */
    fun extractStructuredTextFromHtml(raw: String): String {
        if (raw.isBlank()) return ""
        val normalizedNewlines = raw.replace("\r\n", "\n").replace("\r", "\n")
        val looksLikeHtml = normalizedNewlines.contains('<') &&
            normalizedNewlines.contains('>') &&
            LOOKS_LIKE_HTML_REGEX.containsMatchIn(normalizedNewlines)

        if (!looksLikeHtml) {
            return decodeResidualHtmlEntities(normalizedNewlines)
                .replace('\u00A0', ' ')
                .replace(ZERO_WIDTH_REGEX, "")
        }

        val doc = Jsoup.parseBodyFragment(normalizedNewlines)
        val out = StringBuilder(normalizedNewlines.length)

        fun appendNewlineIfNeeded() {
            if (out.isNotEmpty() && out[out.length - 1] != '\n') {
                out.append('\n')
            }
        }

        fun walk(node: Node) {
            when (node) {
                is TextNode -> {
                    val whole = node.wholeText
                    if (whole.isNotEmpty()) {
                        out.append(whole.replace('\u00A0', ' '))
                    }
                }
                is Element -> {
                    val tag = node.tagName().lowercase()
                    if (tag in IGNORED_TAGS) return
                    val styleAttr = node.attr("style")
                    if (styleAttr.isNotBlank() && HIDDEN_STYLE_REGEX.containsMatchIn(styleAttr)) return
                    val classAndId = "${node.className()} ${node.id()}"
                    if (classAndId.isNotBlank() && AD_CLASS_OR_ID_REGEX.containsMatchIn(classAndId)) return

                    if (tag == "br") {
                        out.append('\n')
                        return
                    }
                    val isBlock = tag in BLOCK_TAGS
                    if (isBlock) appendNewlineIfNeeded()
                    for (child in node.childNodes()) {
                        walk(child)
                    }
                    if (isBlock) appendNewlineIfNeeded()
                }
            }
        }

        walk(doc.body())
        return decodeResidualHtmlEntities(out.toString())
            .replace(ZERO_WIDTH_REGEX, "")
    }

    fun decodeResidualHtmlEntities(text: String): String {
        var work = text
        if (work.contains("\\u00", ignoreCase = true)) {
            work = work
                .replace("\\u0026", "&", ignoreCase = true)
                .replace("\\u003c", "<", ignoreCase = true)
                .replace("\\u003e", ">", ignoreCase = true)
                .replace("\\u0027", "'", ignoreCase = true)
                .replace("\\u0022", "\"", ignoreCase = true)
                .replace("\\u00a0", " ", ignoreCase = true)
        }
        if (work.contains("u0026")) {
            work = BARE_U0026_REGEX.replace(work, "&")
        }
        if (!work.contains('&')) return work
        return HTML_ENTITY_REGEX.replace(work) { m ->
            when (val token = m.groupValues[1].lowercase()) {
                "nbsp", "emsp", "ensp", "thinsp" -> " "
                "quot" -> "\""
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "ldquo" -> "“"
                "rdquo" -> "”"
                "lsquo" -> "‘"
                "rsquo" -> "’"
                "mdash" -> "——"
                "hellip" -> "……"
                else -> {
                    val code = when {
                        token.startsWith("#x") -> token.drop(2).toIntOrNull(16)
                        token.startsWith("#") -> token.drop(1).toIntOrNull(10)
                        else -> null
                    }
                    if (code != null && code in 0x20..0x10FFFF) {
                        String(Character.toChars(code))
                    } else {
                        m.value
                    }
                }
            }
        }
    }

    /**
     * 执行完整净化 + 防盗检测 + 智能分段与分类排版。
     */
    fun purifyAndFormat(
        rawTitle: String,
        rawText: String,
        bookId: String,
        bookTitle: String,
        rules: List<ReplaceRuleEntity>,
        purifyEnabled: Boolean,
        smartTypesettingEnabled: Boolean,
        preset: TextLayoutPreset,
        isOnline: Boolean
    ): PurifyResult {
        var title = decodeResidualHtmlEntities(rawTitle).replace(ZERO_WIDTH_REGEX, "").trim()
        var text = extractStructuredTextFromHtml(rawText)
        var appliedCount = 0

        // 1. 先检查原始文本中的防盗章特征（避免被净化删光后再误判）
        val antiTheftReason = detectAntiTheftOrCorrupted(text)

        // 2. 应用匹配的净化规则
        if (purifyEnabled && rules.isNotEmpty()) {
            val activeRules = rules.filter { it.isEnabled && ruleMatchesBook(it, bookId, bookTitle) }
            for (rule in activeRules) {
                if (rule.pattern.isEmpty()) continue
                if (rule.scopeTitle && title.isNotEmpty()) {
                    val updated = applySingleRule(title, rule)
                    if (updated != title) {
                        title = updated.trim()
                        appliedCount++
                    }
                }
                if (rule.scopeContent && text.isNotEmpty()) {
                    val updated = applySingleRule(text, rule)
                    if (updated != text) {
                        text = updated
                        appliedCount++
                    }
                }
            }
        }

        // 3. 决定文体排版预设
        val resolvedPreset = if (preset == TextLayoutPreset.AUTO) {
            detectStyle(text, isOnline = isOnline)
        } else {
            preset
        }

        // 4. 智能分段与分类重排
        val formattedText = if (smartTypesettingEnabled) {
            formatByPreset(text = text, chapterTitle = title, preset = resolvedPreset)
        } else {
            text.lines()
                .map { it.trim().trim('\u3000') }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
        }

        val finalAntiTheft = antiTheftReason ?: detectAntiTheftOrCorrupted(formattedText)
        return PurifyResult(
            title = title.ifBlank { rawTitle.trim() },
            text = formattedText,
            resolvedPreset = resolvedPreset,
            appliedRuleCount = appliedCount,
            antiTheftReason = finalAntiTheft
        )
    }

    fun detectAntiTheftOrCorrupted(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val sample = if (trimmed.length > 1500) trimmed.take(900) + "\n" + trimmed.takeLast(600) else trimmed
        for ((regex, reason) in ANTI_THEFT_PATTERNS) {
            if (regex.containsMatchIn(sample)) {
                // 正文非常长（>1500 字）且仅含单条小提示，不误判为整章防盗，交给净化规则清除即可
                if (trimmed.length < 900 || reason.contains("手打") || reason.contains("防盗")) {
                    return reason
                }
            }
        }
        val replacementChars = trimmed.count { it == '\uFFFD' }
        if (trimmed.length >= 40 && replacementChars.toFloat() / trimmed.length > 0.08f) {
            return "正文乱码占比过高"
        }
        return null
    }

    /**
     * 自动识别文体（诗词剧本 / 轻小说 / 出版文学 / 网文爽读）。
     */
    fun detectStyle(text: String, isOnline: Boolean): TextLayoutPreset {
        val lines = text.lines().map { it.trim().trim('\u3000') }.filter { it.isNotEmpty() }
        if (lines.size < 4) {
            return if (isOnline) TextLayoutPreset.WEB_NOVEL else TextLayoutPreset.PUBLISHED
        }

        val sample = lines.take(60)
        val scriptCount = sample.count { SCRIPT_LINE_REGEX.matches(it) }
        if (scriptCount.toFloat() / sample.size >= 0.45f) {
            return TextLayoutPreset.POETRY_SCRIPT
        }

        val shortLineCount = sample.count { it.length <= 18 }
        val poemLikeCount = sample.count { line ->
            line.length in 4..20 &&
                !line.startsWith("“") &&
                !line.startsWith("「") &&
                (line.endsWith("，") || line.endsWith("。") || !line.last().let { it in SENTENCE_END_CHARS })
        }
        val avgLen = sample.map { it.length }.average()
        if (avgLen <= 16.0 && poemLikeCount.toFloat() / sample.size >= 0.65f) {
            return TextLayoutPreset.POETRY_SCRIPT
        }

        val dialogueLines = sample.count { it.firstOrNull() in DIALOGUE_OPEN_CHARS }
        if (dialogueLines.toFloat() / sample.size >= 0.42f && avgLen <= 34.0 && shortLineCount.toFloat() / sample.size >= 0.45f) {
            return TextLayoutPreset.LIGHT_NOVEL
        }

        val brokenLineRatio = computeHardWrapRatio(sample)
        if (!isOnline && brokenLineRatio < 0.12f && avgLen >= 58.0) {
            return TextLayoutPreset.PUBLISHED
        }
        return TextLayoutPreset.WEB_NOVEL
    }

    private fun computeHardWrapRatio(lines: List<String>): Float {
        if (lines.size < 3) return 0f
        var broken = 0
        for (i in 0 until lines.lastIndex) {
            val cur = lines[i]
            val next = lines[i + 1]
            if (cur.length >= 16 && cur.last() !in SENTENCE_END_CHARS && next.firstOrNull() !in DIALOGUE_OPEN_CHARS) {
                broken++
            }
        }
        return broken.toFloat() / (lines.size - 1)
    }

    /**
     * 按文体预设重排段落。
     */
    fun formatByPreset(
        text: String,
        chapterTitle: String,
        preset: TextLayoutPreset
    ): String {
        val rawLines = text.replace("\r\n", "\n")
            .replace("\r", "\n")
            .split('\n')
            .map { line ->
                line.replace(ZERO_WIDTH_REGEX, "")
                    .trim()
                    .trim('\u3000')
                    .let { if (preset == TextLayoutPreset.POETRY_SCRIPT) it else MULTI_SPACE_REGEX.replace(it, " ") }
            }
            .filter { it.isNotEmpty() }

        if (rawLines.isEmpty()) return ""

        // 剥离正文开头重复出现的章节标题行（最多检查前 2 行）
        val lines = rawLines.toMutableList()
        val normTitle = normalizeForTitleCompare(chapterTitle)
        if (normTitle.length >= 2) {
            repeat(2) {
                if (lines.isNotEmpty()) {
                    val normFirst = normalizeForTitleCompare(lines.first())
                    if (normFirst == normTitle || (normFirst.length >= 4 && (normFirst == normTitle || normTitle.contains(normFirst) && lines.first().length <= chapterTitle.length + 6))) {
                        lines.removeAt(0)
                    }
                }
            }
        }
        if (lines.isEmpty()) return ""

        return when (preset) {
            TextLayoutPreset.POETRY_SCRIPT -> {
                lines.joinToString("\n")
            }

            TextLayoutPreset.PUBLISHED -> {
                lines.map { normalizePunctuationMild(it) }.joinToString("\n")
            }

            TextLayoutPreset.LIGHT_NOVEL -> {
                val out = ArrayList<String>(lines.size)
                for (line in lines) {
                    val cleaned = normalizePunctuationMild(line)
                    // 轻小说仅拆开明显背靠背粘连的对话（”“ 或 」「）
                    splitAdjacentDialogues(cleaned).forEach { part ->
                        if (part.isNotBlank()) out.add(part)
                    }
                }
                out.joinToString("\n")
            }

            TextLayoutPreset.WEB_NOVEL, TextLayoutPreset.AUTO -> {
                // Step A: 智能合并被硬断行切碎的残句
                val merged = mergeHardWrappedLines(lines)
                // Step B: 拆开粘连对话 & 过长无分段文本智能分节
                val finalParagraphs = ArrayList<String>(merged.size + 8)
                for (para in merged) {
                    val normalized = normalizePunctuationForWebNovel(para)
                    val dialogueSplit = splitAdjacentDialogues(normalized)
                    for (seg in dialogueSplit) {
                        if (seg.length > 260) {
                            splitOverlongParagraph(seg).forEach { p ->
                                if (p.isNotBlank()) finalParagraphs.add(p)
                            }
                        } else if (seg.isNotBlank()) {
                            finalParagraphs.add(seg)
                        }
                    }
                }
                finalParagraphs.joinToString("\n")
            }
        }
    }

    /**
     * 合并因固定列宽或错乱 `<br>` 产生的硬断行残句，保护真实对话、标题和分隔符。
     */
    private fun mergeHardWrappedLines(lines: List<String>): List<String> {
        if (lines.size <= 1) return lines
        val result = ArrayList<String>(lines.size)
        val buf = StringBuilder()

        fun flushBuf() {
            if (buf.isNotEmpty()) {
                result.add(buf.toString().trim())
                buf.setLength(0)
            }
        }

        for (i in lines.indices) {
            val line = lines[i]
            if (buf.isEmpty()) {
                buf.append(line)
                continue
            }
            val prevText = buf.toString()
            val prevLast = prevText.last()
            val nextFirst = line.first()

            val prevIsStructural = DECORATIVE_DIVIDER_REGEX.matches(prevText) ||
                CHAPTER_HEADING_PREFIX_REGEX.matches(prevText) ||
                SCRIPT_LINE_REGEX.matches(prevText)
            val nextIsStructural = DECORATIVE_DIVIDER_REGEX.matches(line) ||
                CHAPTER_HEADING_PREFIX_REGEX.matches(line) ||
                SCRIPT_LINE_REGEX.matches(line) ||
                nextFirst in DIALOGUE_OPEN_CHARS

            val unclosedQuoteInPrev = (prevText.count { it == '“' } > prevText.count { it == '”' }) ||
                (prevText.count { it == '「' } > prevText.count { it == '」' })

            val shouldMerge = !prevIsStructural && !nextIsStructural && (
                unclosedQuoteInPrev ||
                    (prevLast !in SENTENCE_END_CHARS && prevText.length >= 12 &&
                        (prevLast == '，' || prevLast == '、' || prevLast == '；' || prevLast == ',' || isCjkOrAlphaNum(prevLast)))
                )

            if (shouldMerge) {
                // 英文词之间补一个空格，中文直接无缝拼接
                if (prevLast.code < 128 && nextFirst.code < 128 && prevLast.isLetterOrDigit() && nextFirst.isLetterOrDigit()) {
                    buf.append(' ')
                }
                buf.append(line)
            } else {
                flushBuf()
                buf.append(line)
            }
        }
        flushBuf()
        return result
    }

    /**
     * 拆开粘连在同一段里的多人对话（如 `“xxx”“yyy”` 或 `...。 “yyy”`）。
     */
    private fun splitAdjacentDialogues(paragraph: String): List<String> {
        if (paragraph.length < 12) return listOf(paragraph)
        // 情况 1：闭引号紧跟开引号（如 ”“ 或 」「）
        var work = paragraph
            .replace(ADJACENT_QUOTE_SPLIT_REGEX, "$1\n$2")
        // 情况 2：较长段落内，句子结束标点后直接开启全新双引号对话（且对话长度 >= 8）
        if (work.length >= 70) {
            work = work.replace(LONG_DIALOGUE_SPLIT_REGEX, "$1\n")
        }
        return work.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    }

    /**
     * 针对被抓取压成一整大坨（>260字且毫无换行）的段落，按语义句末温和拆分为易读段落。
     */
    private fun splitOverlongParagraph(paragraph: String): List<String> {
        if (paragraph.length <= 260) return listOf(paragraph)
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuote = false
        var i = 0
        while (i < paragraph.length) {
            val ch = paragraph[i]
            if (ch == '“' || ch == '「' || ch == '『') inQuote = true
            if (ch == '”' || ch == '」' || ch == '』') inQuote = false
            cur.append(ch)
            val isBreakPunct = ch == '。' || ch == '！' || ch == '？'
            val nextCh = paragraph.getOrNull(i + 1)
            val closedQuoteRightAfter = isBreakPunct && (nextCh == '”' || nextCh == '」' || nextCh == '』')
            if (closedQuoteRightAfter) {
                cur.append(nextCh)
                inQuote = false
                i++
            }
            if (!inQuote && (isBreakPunct || closedQuoteRightAfter) && cur.length >= 110) {
                out.add(cur.toString().trim())
                cur.setLength(0)
            }
            i++
        }
        if (cur.isNotEmpty()) {
            val tail = cur.toString().trim()
            if (tail.length < 30 && out.isNotEmpty()) {
                out[out.lastIndex] = out.last() + tail
            } else {
                out.add(tail)
            }
        }
        return out
    }

    private fun normalizePunctuationMild(line: String): String {
        var s = line
            .replace(ELLIPSIS_NORMALIZE_REGEX, "……")
            .trim()
        if (s.any { it in '\u4e00'..'\u9fff' }) {
            s = s.replace(DASH_NORMALIZE_REGEX, "——")
        }
        return s
    }

    private fun normalizePunctuationForWebNovel(line: String): String {
        var s = normalizePunctuationMild(line)
        if (s.any { it in '\u4e00'..'\u9fff' }) {
            s = s
                .replace(EXCESS_EXCLAIM_REGEX, "！！")
                .replace(EXCESS_QUESTION_REGEX, "？？")
        }
        // 成对英文双引号转为中文弯引号（仅在包含中文字符的行里转换，避免误伤代码）
        if (s.contains('"') && s.any { it in '\u4e00'..'\u9fff' }) {
            val count = s.count { it == '"' }
            if (count % 2 == 0) {
                val sb = StringBuilder(s.length)
                var open = true
                for (ch in s) {
                    if (ch == '"') {
                        sb.append(if (open) '“' else '”')
                        open = !open
                    } else {
                        sb.append(ch)
                    }
                }
                s = sb.toString()
            }
        }
        return s
    }

    private fun isCjkOrAlphaNum(ch: Char): Boolean =
        ch in '\u4e00'..'\u9fff' || ch.isLetterOrDigit()

    private fun normalizeForTitleCompare(s: String): String =
        s.replace(TITLE_COMPARE_CLEAN_REGEX, "").lowercase()

    fun ruleMatchesBook(rule: ReplaceRuleEntity, bookId: String, bookTitle: String): Boolean {
        val exclude = rule.excludeScope.trim()
        if (exclude.isNotEmpty()) {
            val tokens = exclude.split(',', '，', ';', '；').map { it.trim() }.filter { it.isNotEmpty() }
            if (tokens.any { it.equals(bookId, true) || (bookTitle.isNotBlank() && bookTitle.contains(it, true)) }) {
                return false
            }
        }
        val scope = rule.scope.trim()
        if (scope.isEmpty()) return true
        val tokens = scope.split(',', '，', ';', '；').map { it.trim() }.filter { it.isNotEmpty() }
        return tokens.any { it.equals(bookId, true) || (bookTitle.isNotBlank() && bookTitle.contains(it, true)) }
    }

    fun applySingleRule(input: String, rule: ReplaceRuleEntity): String {
        if (input.isEmpty() || rule.pattern.isEmpty()) return input
        return if (rule.isRegex) {
            runCatching {
                val regex = getOrCompileRuleRegex(rule.pattern)
                regex.replace(input, rule.replacement)
            }.getOrDefault(input)
        } else {
            input.replace(rule.pattern, rule.replacement)
        }
    }

    /**
     * 导入标准 Legado 净化规则 JSON（支持单个对象或 JSON 数组）。
     */
    fun parseLegadoReplaceRulesJson(rawJson: String): Result<List<ReplaceRuleEntity>> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.isNotEmpty()) { "JSON 内容为空" }
        val items: List<LegadoReplaceRuleJson> = if (trimmed.startsWith("[")) {
            json.decodeFromString(trimmed)
        } else {
            listOf(json.decodeFromString(trimmed))
        }
        val now = System.currentTimeMillis()
        items.filter { it.pattern.isNotEmpty() }.mapIndexed { idx, item ->
            ReplaceRuleEntity(
                name = item.name.ifBlank { "导入规则 ${idx + 1}" },
                groupName = item.group?.takeIf { it.isNotBlank() } ?: "外部导入",
                pattern = item.pattern,
                replacement = item.replacement,
                isRegex = item.isRegex,
                scope = item.scope.orEmpty(),
                excludeScope = item.excludeScope.orEmpty(),
                scopeTitle = item.scopeTitle,
                scopeContent = item.scopeContent,
                isEnabled = item.isEnabled,
                isBuiltIn = false,
                orderIndex = item.order.takeIf { it != 0 } ?: (1000 + idx),
                updatedAt = now
            )
        }
    }

    /**
     * 导出为标准 Legado 3.0 净化规则 JSON。
     */
    fun exportLegadoReplaceRulesJson(rules: List<ReplaceRuleEntity>): String {
        val dtos = rules.map { r ->
            LegadoReplaceRuleJson(
                name = r.name,
                group = r.groupName,
                pattern = r.pattern,
                replacement = r.replacement,
                isRegex = r.isRegex,
                scope = r.scope.ifBlank { null },
                excludeScope = r.excludeScope.ifBlank { null },
                scopeTitle = r.scopeTitle,
                scopeContent = r.scopeContent,
                isEnabled = r.isEnabled,
                order = r.orderIndex
            )
        }
        return json.encodeToString(dtos)
    }

    /**
     * 精心整理的 24 条高准确率内置净化规则（覆盖全网主流笔趣阁/顶点/69/起点盗版水印、分页、求票、乱码等，零误伤正文）。
     */
    fun builtInRules(): List<ReplaceRuleEntity> {
        val now = System.currentTimeMillis()
        var idx = 0
        fun rule(
            name: String,
            group: String,
            pattern: String,
            replacement: String = "",
            isRegex: Boolean = true,
            scopeTitle: Boolean = false,
            scopeContent: Boolean = true,
            enabled: Boolean = true
        ) = ReplaceRuleEntity(
            name = name,
            groupName = group,
            pattern = pattern,
            replacement = replacement,
            isRegex = isRegex,
            scopeTitle = scopeTitle,
            scopeContent = scopeContent,
            isEnabled = enabled,
            isBuiltIn = true,
            orderIndex = ++idx,
            updatedAt = now
        )

        return listOf(
            // === 一、站点水印与网址广告 ===
            rule(
                name = "去除整行网址链接与常见域名",
                group = "网址与水印",
                pattern = "(?im)^.*(?:https?://|www\\.|m\\.[a-z0-9-]+\\.(?:com|net|org|cn|cc|la|vip|icu|top|xyz|info|tw|me)|[a-z0-9-]+\\.(?:com|net|org|cn|cc|la|vip|icu|xyz|tw)/).*$"
            ),
            rule(
                name = "去除行内裸网址链接",
                group = "网址与水印",
                pattern = "(?i)(?:https?://\\S+|www\\.[a-z0-9.-]+\\.[a-z]{2,6}(?:/\\S*)?)"
            ),
            rule(
                name = "去除空格拆散的伪装域名",
                group = "网址与水印",
                pattern = "(?im)^.*(?:w\\s*w\\s*w\\s*[.。·]\\s*[a-z0-9\\s]{2,20}[.。·]\\s*(?:c\\s*o\\s*m|c\\s*n|n\\s*e\\s*t|c\\s*c|l\\s*a|v\\s*i\\s*p)).*$"
            ),
            rule(
                name = "去除“记住本站域名/首发地址”广告行",
                group = "网址与水印",
                pattern = "(?im)^.*(?:记住本站|首发域名|永久网址|最新网址|手机版阅读网址|手机用户请浏览|推荐地址|请收藏本站|浏览器搜索|阅读体验更佳).*$"
            ),
            rule(
                name = "去除“天才一秒记住/笔趣阁/顶点/69书吧”水印",
                group = "网址与水印",
                pattern = "(?im)^.{0,40}(?:天才一秒记住|一秒记住本站|一秒记住.*(?:网|阁|吧|\\.com|\\.cn)|笔趣阁|笔趣看|顶点小说|69书吧|飘天文学|铅笔小说|无弹窗小说|全本小说网|免费阅读全文|最快更新.*最新章节).{0,60}$"
            ),
            rule(
                name = "去除括注型站名水印",
                group = "网址与水印",
                pattern = "(?i)[（(\\[【『「][^）)\\]】』」]{0,40}(?:笔趣阁|顶点|书吧|小说网|文学网|首发|无弹窗|免费阅读|最新章节|看书|追书|\\.com|\\.cn|\\.net|\\.cc)[^）)\\]】』」]{0,20}[）)\\]】』」]"
            ),
            rule(
                name = "去除异体全角变形网址",
                group = "网址与水印",
                pattern = "(?im)^.*(?:ωωω|ｗｗｗ|ｃｏｍ|ｂｉｑｕ|ｄｉｎｇｄｉａｎ|６９ｓｈｕ).*$"
            ),

            // === 二、分页、导航与尾注 ===
            rule(
                name = "去除“本章未完，点击下一页”分页提示",
                group = "分页与尾注",
                pattern = "(?im)^.*(?:本章未完|点击下一页|请翻页继续阅读|请点击下一页|下页继续阅读|继续阅读下一章).*$"
            ),
            rule(
                name = "去除网页残留导航栏（上一章/目录/下一章）",
                group = "分页与尾注",
                pattern = "(?im)^\\s*(?:上一章|上一页|返回目录|目录|书页|书签|加入书签|投推荐票|报错|章节错误|下一章|下一页|\\s|→|←|\\||/){2,}\\s*$"
            ),
            rule(
                name = "去除快捷键阅读提示",
                group = "分页与尾注",
                pattern = "(?im)^.*(?:按回车|按\\[?Enter\\]?键|按←键|按→键|键盘左右键|方向键翻页).*$"
            ),
            rule(
                name = "去除“本章完 / 未完待续”尾标",
                group = "分页与尾注",
                pattern = "(?im)^\\s*[（(\\[【]*\\s*(?:本章完|未完待续|待续|完结撒花)\\s*[。.~！!]*\\s*[）)\\]】]*\\s*$"
            ),
            rule(
                name = "去除独立行求月票/求推荐/求打赏尾注",
                group = "分页与尾注",
                pattern = "(?im)^\\s*(?:[（(\\[【].*?)?(?:求月票|求推荐票|求订阅|求收藏|求打赏|求追读|求票票|投月票|投推荐票|感谢.*?(?:打赏|月票|盟主|舵主|推荐票)).{0,80}$"
            ),
            rule(
                name = "去除“喜欢本书请分享/推荐给朋友”",
                group = "分页与尾注",
                pattern = "(?im)^.{0,30}(?:喜欢《.*》请大家收藏|觉得本书不错|分享给您的朋友|把本站推荐给朋友|本书推荐给朋友|加入书架方便下次阅读).{0,50}$"
            ),
            rule(
                name = "去除章节报错/防丢失提示",
                group = "分页与尾注",
                pattern = "(?im)^.{0,30}(?:章节错误.*点此举报|章节缺失.*点此反馈|如果觉得本书.{0,12}好看|请把本站分享给).{0,50}$"
            ),
            rule(
                name = "去除“作者有话说 / PS”附言（默认关，按需开启）",
                group = "分页与尾注",
                pattern = "(?im)^\\s*(?:ps|p\\.s\\.|作者有话说|作者的话|题外话|小剧场)[：:].*$",
                enabled = false
            ),

            // === 三、防盗与乱码清理 ===
            rule(
                name = "去除“正在手打中/重新刷新”提示行",
                group = "防盗与乱码",
                pattern = "(?im)^.*(?:正在手打中|请稍等片刻|内容更新后.*刷新|刷新页面.*获取最新).*$"
            ),
            rule(
                name = "去除“支持正版/防盗”独立提示行",
                group = "防盗与乱码",
                pattern = "(?im)^.*(?:请支持正版|正版订阅|起点中文网首发|纵横中文网首发|番茄小说首发|晋江文学城首发|七猫首发|盗版网站).*$"
            ),
            rule(
                name = "清除孤立替换符与异常控制字符",
                group = "防盗与乱码",
                pattern = "[\\uFFFD\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"
            ),
            rule(
                name = "清理常见盗版插字乱码标签",
                group = "防盗与乱码",
                pattern = "(?i)&(?:nbsp|emsp|ensp|quot|lt|gt|amp);?"
            ),
            rule(
                name = "清理段尾奇怪页码/抓包残片（如 1/2）",
                group = "防盗与乱码",
                pattern = "(?m)^\\s*[（(\\[【]?\\s*\\d+\\s*/\\s*\\d+\\s*[）)\\]】]?\\s*$"
            ),

            // === 四、标题与标点规整 ===
            rule(
                name = "清理章节名中的网址与求票尾巴",
                group = "标题与排版",
                pattern = "(?i)(?:\\s*[（(\\[【][^）)\\]】]*(?:求月票|求订阅|求推荐|万字|更|加更|补更|\\.com|笔趣阁)[^）)\\]】]*[）)\\]】])+$",
                scopeTitle = true,
                scopeContent = false
            ),
            rule(
                name = "清理异常星号/斜杠乱码分隔线",
                group = "标题与排版",
                pattern = "(?m)^\\s*(?:[/\\\\|#]{4,}|\\*{6,})\\s*$"
            ),
            rule(
                name = "清理段首残留 Markdown 引用符",
                group = "标题与排版",
                pattern = "(?m)^\\s*>+\\s*"
            ),
            // === v3.3.0 出版级净化 2.0 扩容（21 条高频网文排版实战规则） ===
            rule(
                name = "去除书友群/QQ群/微信加群引流行",
                group = "网址与水印",
                pattern = "(?im)^.*(?:书友群|读者群|交流群|粉丝群|官方群|QQ群|扣扣群|微信号|微信公众号|关注公众号).*\\d{5,}.*$"
            ),
            rule(
                name = "去除小说站 APP 下载与扫码导流",
                group = "网址与水印",
                pattern = "(?im)^.{0,36}(?:下载.{0,12}(?:小说|追书|免费阅读|本站)(?:APP|客户端|阅读器)|扫码关注(?:公众号|微信号)|点击下载.*(?:APP|客户端)|安装.*阅读软件|去广告版).{0,48}$"
            ),
            rule(
                name = "去除“最新章节请访问/无错小说”广告行",
                group = "网址与水印",
                pattern = "(?im)^.*(?:最新章节请访问|无错小说网|新笔趣阁|思路客|乐文小说|八一中文|燃文小说|书趣阁|起点女生网|纵横中文网免费).*$"
            ),
            rule(
                name = "去除双层书名号/方括号插播站名水印",
                group = "网址与水印",
                pattern = "(?i)[〖『【\\[][^〗』】\\]]{0,32}(?:首发|最新章节|更新最快|无弹窗|书库|小说网|免费看|全文字)[^〗』】\\]]{0,16}[〗』】\\]]"
            ),
            rule(
                name = "去除段尾免费礼物/催更/五星好评求赞行",
                group = "分页与尾注",
                pattern = "(?im)^.*(?:点个催更|免费小礼物|为爱发电|给个五星好评|求五星好评|段评走一走|加书架不迷路|点点催更).*$"
            ),
            rule(
                name = "去除“敬请期待 / 明日加更 / 感谢支持”独立尾注",
                group = "分页与尾注",
                pattern = "(?im)^\\s*[（(\\[【]?(?:下章更精彩|敬请期待|明日继续|明天加更|感谢各位书友的支持|感谢大家一直以来的支持)[。.~！!，,）)\\]】]*\\s*$"
            ),
            rule(
                name = "去除网页加载中/转码提示残片",
                group = "防盗与乱码",
                pattern = "(?im)^\\s*(?:正在加载中|内容加载中|章节加载失败|转码页面|原网页阅读|点击此处查看原文|如果内容显示不全).*$"
            ),
            rule(
                name = "去除盗版源“看正版请到…”整行提示",
                group = "防盗与乱码",
                pattern = "(?im)^.*(?:看正版.*?请到|支持正版阅读|请到.*?看正版|抵制盗版|盗版猖獗).*$"
            ),
            rule(
                name = "清理正文行内孤立“（本章完）”尾标",
                group = "分页与尾注",
                pattern = "[（(\\[【]\\s*(?:本章完|未完待续|全书完)\\s*[）)\\]】]"
            ),
            rule(
                name = "去除纯符号乱码装饰行（连续=/-/_/~）",
                group = "标题与排版",
                pattern = "(?m)^\\s*[=\\-_~·•★☆◆◇■□●○]{5,}\\s*$"
            ),
            rule(
                name = "清理章节名中的分页后缀（1/2、上中下）",
                group = "标题与排版",
                pattern = "(?i)\\s*[（(\\[【]\\s*(?:\\d+\\s*/\\s*\\d+|第\\d+页)\\s*[）)\\]】]\\s*$",
                scopeTitle = true,
                scopeContent = false
            ),
            rule(
                name = "清理章节名中的字数/节日括注",
                group = "标题与排版",
                pattern = "(?i)\\s*[（(\\[【][^）)\\]】]{0,20}(?:大章|二合一|三合一|祝大家|快乐|求追读|求全订|求首订)[^）)\\]】]{0,12}[）)\\]】]\\s*$",
                scopeTitle = true,
                scopeContent = false
            ),
            rule(
                name = "去除正文首行孤立“正文”/“章节内容”占位标签",
                group = "标题与排版",
                pattern = "(?m)^\\s*(?:正文|正文卷|章节内容|内容简介)[：:]*\\s*$"
            ),
            rule(
                name = "清理混入正文的 HTML 残余标签",
                group = "防盗与乱码",
                pattern = "(?i)</?(?:p|div|span|br|font|script|style|a|img|strong|em)[^>]*>"
            ),
            rule(
                name = "清理零宽隐形水印与多余软连字符",
                group = "防盗与乱码",
                pattern = "[\\u200B-\\u200F\\u202A-\\u202E\\u2060\\uFEFF\\u00AD]"
            ),
            rule(
                name = "清理段首误加的全角序号符号杂点",
                group = "标题与排版",
                pattern = "(?m)^\\s*[•●◆■▶▷►]+\\s*"
            ),
            rule(
                name = "去除“手机看书/护眼模式”网站页脚残片",
                group = "网址与水印",
                pattern = "(?im)^\\s*(?:手机看书|电脑版|触屏版|极速版|离线缓存|版权声明|免责声明|联系我们|关于我们|\\||/|·|\\s){2,}\\s*$"
            ),
            rule(
                name = "去除段落末尾插入的网站缩写水印（如 biquge）",
                group = "网址与水印",
                pattern = "(?i)(?:biquge|bqg\\d*|dingdian|piaotian|69shu|xbqg)[a-z0-9.]*"
            ),
            rule(
                name = "清理多余连续半角逗号与句号",
                group = "标题与排版",
                pattern = ",,+",
                replacement = "，"
            ),
            rule(
                name = "规范中文句内误用的英文双连字符为破折号",
                group = "标题与排版",
                pattern = "(?<=[\\u4e00-\\u9fff])--+(?=[\\u4e00-\\u9fff])",
                replacement = "——"
            ),
            rule(
                name = "去除章节末尾“作者碎碎念/本章说引导”（默认关，按需开启）",
                group = "分页与尾注",
                pattern = "(?im)^.*(?:欢迎在评论区|评论区留言|下方留言|本章说|段评区).*$",
                enabled = false
            ),
            rule(
                name = "角色改名示例（默认关闭，可复制改单书生效）",
                group = "自定义",
                pattern = "张三",
                replacement = "李四",
                isRegex = false,
                enabled = false
            )
        )
    }
}

/**
 * 净化规则仓库（内存缓存 + 自动增量同步内置规则库，避免阅读切章时反复查 SQLite）。
 */
class ReplaceRuleRepository(
    private val dao: ReplaceRuleDao
) {
    private val initMutex = Mutex()
    @Volatile
    private var initialized = false
    @Volatile
    private var cachedEnabledRules: List<ReplaceRuleEntity>? = null

    fun observeAll() = dao.observeAll()

    suspend fun ensureBuiltInRulesSeeded() {
        if (initialized) return
        initMutex.withLock {
            if (initialized) return
            val existing = dao.getAll()
            if (existing.isEmpty()) {
                dao.upsertAll(TextPurifierAndFormatter.builtInRules())
            } else {
                // 平滑增量补齐新版本新增的内置规则，绝不覆盖用户已有的规则或开关状态
                val existingNames = existing.map { it.name }.toSet()
                val additions = TextPurifierAndFormatter.builtInRules().filter { it.name !in existingNames }
                if (additions.isNotEmpty()) {
                    dao.upsertAll(additions)
                    cachedEnabledRules = null
                }
            }
            initialized = true
        }
    }

    suspend fun getEnabledRules(): List<ReplaceRuleEntity> {
        ensureBuiltInRulesSeeded()
        cachedEnabledRules?.let { return it }
        return dao.getEnabled().also { cachedEnabledRules = it }
    }

    suspend fun getAllRules(): List<ReplaceRuleEntity> {
        ensureBuiltInRulesSeeded()
        return dao.getAll()
    }

    fun invalidateCache() {
        cachedEnabledRules = null
    }

    suspend fun upsert(rule: ReplaceRuleEntity): Long {
        val id = dao.upsert(rule.copy(updatedAt = System.currentTimeMillis()))
        invalidateCache()
        return id
    }

    suspend fun upsertAll(rules: List<ReplaceRuleEntity>) {
        dao.upsertAll(rules)
        invalidateCache()
    }

    suspend fun setEnabled(id: Long, enabled: Boolean) {
        dao.setEnabled(id, enabled)
        invalidateCache()
    }

    suspend fun setGroupEnabled(groupName: String, enabled: Boolean) {
        dao.setGroupEnabled(groupName, enabled)
        invalidateCache()
    }

    suspend fun deleteById(id: Long) {
        dao.deleteById(id)
        invalidateCache()
    }

    suspend fun restoreBuiltInDefaults() {
        val existing = dao.getAll()
        val existingBuiltInNames = existing.filter { it.isBuiltIn }.map { it.name }.toSet()
        val missing = TextPurifierAndFormatter.builtInRules().filter { it.name !in existingBuiltInNames }
        if (missing.isNotEmpty()) {
            dao.upsertAll(missing)
        }
        invalidateCache()
    }
}
