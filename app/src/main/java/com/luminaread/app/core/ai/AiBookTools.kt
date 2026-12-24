package com.luminaread.app.core.ai

import com.luminaread.app.core.model.InBookSearchHit
import com.luminaread.app.data.db.BookAiMemoryEntity
import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.HighlightEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

object BookMemoryKind {
    const val ARCHIVE = "ARCHIVE"
    const val SUMMARY = "SUMMARY"
    const val NOTE = "NOTE"

    fun normalize(raw: String): String = when (raw.trim().uppercase()) {
        ARCHIVE, "WIKI", "GLOBAL", "BOOK_ARCHIVE" -> ARCHIVE
        SUMMARY, "CHAPTER_SUMMARY", "RECAP" -> SUMMARY
        else -> NOTE
    }

    fun label(kind: String): String = when (normalize(kind)) {
        ARCHIVE -> "全书档案"
        SUMMARY -> "分段梗概"
        else -> "随手笔记"
    }
}

/**
 * Pure-Kotlin data bridge between the agentic AI toolbox and book storage
 * (local EPUB/TXT files or offline Room chapter_cache). Never performs network scraping.
 */
interface AiBookDataSource {
    val bookId: String
    val bookTitle: String
    val author: String
    val totalChapters: Int
    val currentChapterIndex: Int
    val currentReadOffset: Int
    val isOnlineBook: Boolean
    val allowSpoiler: Boolean

    suspend fun getChapterTitles(): List<Pair<Int, String>>
    suspend fun getCachedChapterIndices(): Set<Int>
    suspend fun readChapterPlainText(chapterIndex: Int): String?
    suspend fun searchCachedChapters(
        query: String,
        fromChapter: Int,
        toChapter: Int,
        maxHits: Int
    ): List<InBookSearchHit>

    suspend fun getUserHighlights(): List<HighlightEntity>
    suspend fun getUserBookmarks(): List<BookmarkEntity>
    suspend fun getMemories(): List<BookAiMemoryEntity>
    suspend fun upsertMemory(
        kind: String,
        title: String,
        fromChapter: Int,
        toChapter: Int,
        content: String
    )
}

data class AiToolExecutionResult(
    val outputText: String,
    val trace: AiToolTraceItem
)

data class AiBatchSummaryDraft(
    val segmentTitle: String,
    val segmentSummary: String,
    val updatedArchive: String
)

/**
 * Built-in local retrieval & memory toolbox for LuminaRead AI Companion 2.0.
 * - Enforces hard anti-spoiler boundaries (`chapterIndex <= currentChapterIndex` and
 *   `offset <= currentReadOffset` on the current chapter) unless `allowSpoiler == true`.
 * - Strictly reads local files or offline cached chapters (zero surprise network latency).
 * - Supplies both OpenAI JSON-Schema tool definitions and a prompt-based `<tool_call>` fallback.
 */
class AiBookToolbox(
    private val source: AiBookDataSource
) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun maxAllowedChapterIndex(): Int {
        val lastIdx = (source.totalChapters - 1).coerceAtLeast(0)
        return if (source.allowSpoiler) lastIdx else source.currentChapterIndex.coerceIn(0, lastIdx)
    }

    suspend fun execute(call: AiToolCall): AiToolExecutionResult {
        val started = System.currentTimeMillis()
        val args = runCatching {
            val el = json.parseToJsonElement(call.argumentsJson.ifBlank { "{}" })
            el as? JsonObject ?: buildJsonObject {}
        }.getOrElse { buildJsonObject {} }

        val (text, summary, detail, isErr) = try {
            when (call.name.trim()) {
                TOOL_GET_TOC -> execGetToc(args)
                TOOL_SEARCH_TEXT -> execSearchText(args)
                TOOL_READ_CHAPTER -> execReadChapter(args)
                TOOL_READ_NOTES -> execReadNotes(args)
                TOOL_READ_MEMORY -> execReadMemory(args)
                TOOL_SAVE_MEMORY -> execSaveMemory(args)
                else -> Quad(
                    "未知工具：${call.name}。可用工具：$ALL_TOOL_NAMES",
                    "未知工具 ${call.name}",
                    "",
                    true
                )
            }
        } catch (t: Throwable) {
            val msg = t.message ?: "工具执行异常"
            Quad("工具执行失败：$msg", "${displayToolName(call.name)} 失败", msg, true)
        }

        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        return AiToolExecutionResult(
            outputText = text,
            trace = AiToolTraceItem(
                toolName = call.name.trim(),
                summary = summary,
                detail = detail,
                isError = isErr,
                durationMs = elapsed
            )
        )
    }

    private suspend fun execGetToc(args: JsonObject): Quad {
        val titles = source.getChapterTitles()
        if (titles.isEmpty()) {
            return Quad("当前书籍暂无目录数据。", "查看目录（无数据）", "", false)
        }
        val maxIdx = maxAllowedChapterIndex()
        val cached = source.getCachedChapterIndices()
        val kw = args.str("keyword").trim()

        val reqFrom1 = (args.int("from_chapter") ?: 1).coerceAtLeast(1)
        val defaultTo1 = (maxIdx + 1).coerceAtLeast(1)
        val reqTo1 = (args.int("to_chapter") ?: defaultTo1).coerceAtLeast(reqFrom1)

        val fromIdx = (reqFrom1 - 1).coerceIn(0, maxIdx)
        val toIdx = (reqTo1 - 1).coerceIn(fromIdx, maxIdx)

        val scoped = titles.filter { (idx, title) ->
            idx in fromIdx..toIdx && (kw.isEmpty() || title.contains(kw, ignoreCase = true))
        }
        val capped = scoped.take(MAX_TOC_ITEMS_PER_CALL)
        val availableInScope = scoped.count { (idx, _) -> !source.isOnlineBook || idx in cached }

        val sb = StringBuilder()
        sb.append("书籍：《").append(source.bookTitle).append("》")
        if (source.author.isNotBlank()) sb.append(" / ").append(source.author)
        sb.append("\n当前进度：第 ").append(source.currentChapterIndex + 1).append(" / ").append(source.totalChapters).append(" 章")
        if (!source.allowSpoiler) {
            sb.append("（严格防剧透：已锁定仅开放第 1–").append(maxIdx + 1).append(" 章）")
        } else {
            sb.append("（已解锁全书检索）")
        }
        if (source.isOnlineBook) {
            sb.append("\n本地已缓存可读章节：").append(availableInScope).append(" / ").append(scoped.size).append(" 章")
        }
        if (kw.isNotEmpty()) {
            sb.append("\n标题筛选「").append(kw).append("」共命中 ").append(scoped.size).append(" 章")
        }
        sb.append("\n\n目录列表（1-based 章号）：\n")
        if (capped.isEmpty()) {
            sb.append("（该范围无匹配章节）")
        } else {
            capped.forEach { (idx, title) ->
                val isCached = !source.isOnlineBook || idx in cached
                val mark = buildString {
                    if (idx == source.currentChapterIndex) append(" [当前阅读]")
                    if (!isCached) append(" [未缓存]")
                }
                sb.append("第").append(idx + 1).append("章 ").append(title.ifBlank { "无题" }).append(mark).append('\n')
            }
            if (scoped.size > capped.size) {
                sb.append("…（仅展示前 ").append(capped.size).append(" 章，共 ").append(scoped.size)
                    .append(" 章；可缩小 from_chapter/to_chapter 或传 keyword 精准查）")
            }
        }

        val summary = if (kw.isNotEmpty()) {
            "查目录「$kw」命中 ${scoped.size} 章"
        } else {
            "翻目录 第${fromIdx + 1}–${toIdx + 1}章（${capped.size}条）"
        }
        val detail = if (source.isOnlineBook) "本地可读 $availableInScope/${scoped.size} 章" else "共 ${scoped.size} 章"
        return Quad(sb.toString().trim(), summary, detail, false)
    }

    private suspend fun execSearchText(args: JsonObject): Quad {
        val rawQueries = buildList {
            val arr = args["queries"] as? JsonArray
            if (arr != null) {
                arr.forEach { el ->
                    val s = (el as? JsonPrimitive)?.content?.trim().orEmpty()
                    if (s.length >= 2) add(s)
                }
            }
            val single = args.str("query").trim()
            if (single.length >= 2) add(single)
        }.distinct().take(MAX_SEARCH_QUERIES)

        if (rawQueries.isEmpty()) {
            return Quad("请至少提供一个长度 ≥2 的检索关键词（query 或 queries）。", "检索参数为空", "", true)
        }

        val maxIdx = maxAllowedChapterIndex()
        val reqFrom1 = (args.int("from_chapter") ?: 1).coerceAtLeast(1)
        val reqTo1 = (args.int("to_chapter") ?: (maxIdx + 1)).coerceAtLeast(reqFrom1)
        val fromIdx = (reqFrom1 - 1).coerceIn(0, maxIdx)
        val toIdx = (reqTo1 - 1).coerceIn(fromIdx, maxIdx)
        val maxHits = (args.int("max_hits") ?: 8).coerceIn(1, 14)

        val cached = source.getCachedChapterIndices()
        val totalScopeChapters = (toIdx - fromIdx + 1).coerceAtLeast(0)
        val uncachedCount = if (source.isOnlineBook) {
            (fromIdx..toIdx).count { it !in cached }
        } else {
            0
        }

        val allHits = mutableListOf<Pair<String, InBookSearchHit>>()
        val dedupKeys = HashSet<String>()
        val perQueryCap = ((maxHits + rawQueries.size - 1) / rawQueries.size).coerceAtLeast(4)

        for (q in rawQueries) {
            val hits = source.searchCachedChapters(
                query = q,
                fromChapter = fromIdx,
                toChapter = toIdx,
                maxHits = perQueryCap * 2
            )
            var keptForQuery = 0
            for (h in hits) {
                // Hard anti-spoiler filter on current chapter offset
                if (!source.allowSpoiler && h.chapterIndex == source.currentChapterIndex &&
                    source.currentReadOffset > 0 && h.charOffset > source.currentReadOffset
                ) {
                    continue
                }
                val key = "${h.chapterIndex}:${h.charOffset / 120}"
                if (dedupKeys.add(key)) {
                    allHits.add(q to h)
                    keptForQuery++
                    if (keptForQuery >= perQueryCap || allHits.size >= maxHits) break
                }
            }
            if (allHits.size >= maxHits) break
        }

        val sb = StringBuilder()
        sb.append("检索词：").append(rawQueries.joinToString(" / "))
        sb.append("\n检索范围：第 ").append(fromIdx + 1).append("–").append(toIdx + 1).append(" 章")
        if (!source.allowSpoiler) sb.append("（仅已读防剧透）")
        if (uncachedCount > 0) {
            sb.append("\n提示：该范围有 ").append(uncachedCount).append("/").append(totalScopeChapters)
                .append(" 章在线内容尚未离线缓存，本次仅在已缓存章节内检索。")
        }
        sb.append("\n命中结果（").append(allHits.size).append(" 处）：\n")

        if (allHits.isEmpty()) {
            sb.append("未在当前可读正文中找到匹配片段。建议尝试角色简称/别名/事件关键词，或先用 get_book_toc 查章节标题。")
        } else {
            allHits.forEachIndexed { idx, (q, hit) ->
                val cleanSnippet = hit.snippet.replace(Regex("\\s+"), " ").trim().take(230)
                sb.append(idx + 1).append(". 第").append(hit.chapterIndex + 1).append("章《")
                    .append(hit.chapterTitle.ifBlank { "第${hit.chapterIndex + 1}章" })
                    .append("》[词:").append(q).append(" @字偏移").append(hit.charOffset).append("]：")
                    .append(cleanSnippet).append('\n')
            }
            sb.append("\n如需完整前因后果，请调用 read_chapter(chapter_number, keyword/offset) 精读对应章节。")
        }

        val queryLabel = rawQueries.joinToString("、")
        val summary = "检索「$queryLabel」命中 ${allHits.size} 处"
        val detail = "第${fromIdx + 1}–${toIdx + 1}章" + if (uncachedCount > 0) "（跳过未缓存 $uncachedCount 章）" else ""
        return Quad(sb.toString().trim(), summary, detail, false)
    }

    private suspend fun execReadChapter(args: JsonObject): Quad {
        val chNum1 = args.int("chapter_number") ?: args.int("chapter") ?: (source.currentChapterIndex + 1)
        if (chNum1 < 1 || chNum1 > source.totalChapters.coerceAtLeast(1)) {
            return Quad(
                "章号越界：本书共有 ${source.totalChapters} 章，请传入 1..${source.totalChapters}。",
                "读第${chNum1}章（章号越界）",
                "",
                true
            )
        }
        val chIdx = chNum1 - 1
        val maxIdx = maxAllowedChapterIndex()
        if (chIdx > maxIdx) {
            return Quad(
                "防剧透拦截：读者当前仅读到第 ${source.currentChapterIndex + 1} 章，第 ${chNum1} 章尚未阅读，禁止读取。请基于第 1–${maxIdx + 1} 章已有内容作答。",
                "已拦截未读第${chNum1}章（防剧透）",
                "当前进度第${source.currentChapterIndex + 1}章",
                false
            )
        }

        val fullText = source.readChapterPlainText(chIdx)
        if (fullText.isNullOrBlank()) {
            val hint = if (source.isOnlineBook) {
                "第 ${chNum1} 章尚未离线缓存，本地暂不可读（未联网抓取）。你可以说明该章暂未缓存，或引导读者先离线缓存。"
            } else {
                "第 ${chNum1} 章正文为空或无法解析。"
            }
            return Quad(hint, "第${chNum1}章未缓存/不可读", "", false)
        }

        val allowedText = if (!source.allowSpoiler && chIdx == source.currentChapterIndex &&
            source.currentReadOffset in 1 until fullText.length
        ) {
            fullText.take(source.currentReadOffset)
        } else {
            fullText
        }

        val maxChars = (args.int("max_chars") ?: DEFAULT_READ_CHAPTER_CHARS).coerceIn(400, MAX_READ_CHAPTER_CHARS)
        val keyword = args.str("keyword").trim()
        val reqOffset = (args.int("offset") ?: 0).coerceIn(0, allowedText.length)

        val (start, end, matchedKeyword) = if (keyword.isNotEmpty()) {
            val pos = allowedText.indexOf(keyword, ignoreCase = true)
            if (pos >= 0) {
                val before = (maxChars * 0.35f).toInt()
                val s = (pos - before).coerceAtLeast(0)
                val e = (s + maxChars).coerceAtMost(allowedText.length)
                Triple(s, e, true)
            } else {
                val s = reqOffset.coerceIn(0, allowedText.length)
                val e = (s + maxChars).coerceAtMost(allowedText.length)
                Triple(s, e, false)
            }
        } else {
            val s = reqOffset.coerceIn(0, allowedText.length)
            val e = (s + maxChars).coerceAtMost(allowedText.length)
            Triple(s, e, false)
        }

        val slice = allowedText.substring(start, end).trim()
        val title = source.getChapterTitles().firstOrNull { it.first == chIdx }?.second.orEmpty()
        val sb = StringBuilder()
        sb.append("【第").append(chNum1).append("章 ").append(title.ifBlank { "" }).append("】")
        sb.append("（展示字符 ").append(start).append("–").append(end).append(" / 本章可读共 ").append(allowedText.length).append(" 字")
        if (keyword.isNotEmpty() && !matchedKeyword) {
            sb.append("；本章未出现「").append(keyword).append("」，已从偏移 ").append(start).append(" 起展示")
        }
        sb.append("）\n")
        if (start > 0) sb.append("…\n")
        sb.append(slice)
        if (end < allowedText.length) {
            sb.append("\n…（后文还有 ").append(allowedText.length - end).append(" 字，可传 offset=").append(end).append(" 继续读）")
        }

        val summary = buildString {
            append("精读第").append(chNum1).append("章")
            if (keyword.isNotEmpty() && matchedKeyword) append("「$keyword」附近")
            append("（").append(slice.length).append("字）")
        }
        return Quad(sb.toString(), summary, title, false)
    }

    private suspend fun execReadNotes(args: JsonObject): Quad {
        val kw = args.str("keyword").trim()
        val maxIdx = maxAllowedChapterIndex()
        val highlights = source.getUserHighlights()
            .filter { it.chapterIndex <= maxIdx }
            .filter { kw.isEmpty() || it.selectedText.contains(kw, true) || it.note.contains(kw, true) }
            .take(15)
        val bookmarks = source.getUserBookmarks()
            .filter { it.chapterIndex <= maxIdx }
            .filter { kw.isEmpty() || it.snippet.contains(kw, true) || it.chapterTitle.contains(kw, true) }
            .take(10)

        if (highlights.isEmpty() && bookmarks.isEmpty()) {
            return Quad("读者目前在本书可读范围内暂无匹配的划线笔记或书签。", "查看读者笔记（0条）", "", false)
        }

        val sb = StringBuilder()
        if (highlights.isNotEmpty()) {
            sb.append("【读者划线与笔记（").append(highlights.size).append("条）】\n")
            highlights.forEach { h ->
                sb.append("- 第").append(h.chapterIndex + 1).append("章《").append(h.chapterTitle).append("》：「")
                    .append(h.selectedText.replace('\n', ' ').take(100)).append("」")
                if (h.note.isNotBlank()) {
                    sb.append(" 批注：").append(h.note.replace('\n', ' ').take(160))
                }
                sb.append('\n')
            }
        }
        if (bookmarks.isNotEmpty()) {
            sb.append("【读者书签（").append(bookmarks.size).append("条）】\n")
            bookmarks.forEach { b ->
                sb.append("- 第").append(b.chapterIndex + 1).append("章《").append(b.chapterTitle).append("》：")
                    .append(b.snippet.replace('\n', ' ').take(80)).append('\n')
            }
        }
        return Quad(
            sb.toString().trim(),
            "读取读者笔记（划线${highlights.size}/书签${bookmarks.size}）",
            "",
            false
        )
    }

    private suspend fun execReadMemory(args: JsonObject): Quad {
        val kindFilter = args.str("kind").trim().uppercase()
        val maxIdx = maxAllowedChapterIndex()
        val all = source.getMemories()
            .filter { mem ->
                (kindFilter.isEmpty() || mem.kind.equals(kindFilter, ignoreCase = true)) &&
                    (source.allowSpoiler || mem.kind == BookMemoryKind.ARCHIVE || mem.toChapter <= maxIdx)
            }

        if (all.isEmpty()) {
            return Quad(
                "本书尚未建立本地剧情档案或分段梗概。你可以用 get_book_toc / search_book_text / read_chapter 检索原文，并在梳理清楚后调用 save_book_memory 记录关键人物或设定。",
                "查看本书档案（暂无记录）",
                "",
                false
            )
        }

        val sb = StringBuilder()
        sb.append("【本书已沉淀记忆（共 ").append(all.size).append(" 条）】\n")
        all.take(18).forEach { m ->
            sb.append("\n### [").append(BookMemoryKind.label(m.kind)).append("] ").append(m.title)
            if (m.toChapter >= m.fromChapter && (m.fromChapter > 0 || m.toChapter > 0)) {
                sb.append("（第").append(m.fromChapter + 1).append("–").append(m.toChapter + 1).append("章）")
            }
            sb.append('\n').append(m.content.trim().take(1200)).append('\n')
        }
        return Quad(sb.toString().trim(), "读取本书档案（${all.size}条）", "", false)
    }

    private suspend fun execSaveMemory(args: JsonObject): Quad {
        val kind = BookMemoryKind.normalize(args.str("kind").ifBlank { BookMemoryKind.NOTE })
        val title = args.str("title").trim().ifBlank {
            when (kind) {
                BookMemoryKind.ARCHIVE -> "全书核心档案"
                BookMemoryKind.SUMMARY -> "阶段剧情梗概"
                else -> "阅读线索"
            }
        }.take(48)
        val content = args.str("content").trim().take(1800)
        if (content.length < 8) {
            return Quad("记忆内容过短，未保存。", "保存档案跳过（内容过短）", "", true)
        }
        val maxIdx = maxAllowedChapterIndex()
        val from1 = (args.int("from_chapter") ?: 1).coerceAtLeast(1)
        val to1 = (args.int("to_chapter") ?: (source.currentChapterIndex + 1)).coerceAtLeast(from1)
        val fromIdx = (from1 - 1).coerceIn(0, maxIdx)
        val toIdx = (to1 - 1).coerceIn(fromIdx, maxIdx)

        source.upsertMemory(
            kind = kind,
            title = title,
            fromChapter = fromIdx,
            toChapter = toIdx,
            content = content
        )
        return Quad(
            "已保存至本地本书记忆：[${BookMemoryKind.label(kind)}] $title（覆盖至第 ${toIdx + 1} 章）。",
            "已更新档案「$title」",
            "第${fromIdx + 1}–${toIdx + 1}章",
            false
        )
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.content.orEmpty()

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private data class Quad(
        val text: String,
        val summary: String,
        val detail: String,
        val isError: Boolean
    )

    companion object {
        const val TOOL_GET_TOC = "get_book_toc"
        const val TOOL_SEARCH_TEXT = "search_book_text"
        const val TOOL_READ_CHAPTER = "read_chapter"
        const val TOOL_READ_NOTES = "read_user_notes"
        const val TOOL_READ_MEMORY = "read_book_memory"
        const val TOOL_SAVE_MEMORY = "save_book_memory"

        const val MAX_AGENT_ROUNDS = 6
        const val MAX_TOC_ITEMS_PER_CALL = 80
        const val MAX_SEARCH_QUERIES = 4
        const val DEFAULT_READ_CHAPTER_CHARS = 1800
        const val MAX_READ_CHAPTER_CHARS = 2600

        private const val ALL_TOOL_NAMES =
            "$TOOL_GET_TOC, $TOOL_SEARCH_TEXT, $TOOL_READ_CHAPTER, $TOOL_READ_NOTES, $TOOL_READ_MEMORY, $TOOL_SAVE_MEMORY"

        fun displayToolName(name: String): String = when (name) {
            TOOL_GET_TOC -> "翻目录"
            TOOL_SEARCH_TEXT -> "全书检索"
            TOOL_READ_CHAPTER -> "精读章节"
            TOOL_READ_NOTES -> "查读者笔记"
            TOOL_READ_MEMORY -> "查本书档案"
            TOOL_SAVE_MEMORY -> "更新档案"
            else -> name
        }

        /**
         * OpenAI-compatible `tools` JSON schema passed directly in `/chat/completions`.
         */
        fun buildOpenAiToolsJson(): JsonArray = buildJsonArray {
            add(toolSchema(
                name = TOOL_GET_TOC,
                description = "查看本书目录标题、当前阅读进度及各章本地缓存状态（章号从1开始）。查前文事件或找哪一章讲了什么时可先翻目录。",
                properties = buildJsonObject {
                    putJsonObject("from_chapter") {
                        put("type", "integer")
                        put("description", "起始章号（1-based，默认1）")
                    }
                    putJsonObject("to_chapter") {
                        put("type", "integer")
                        put("description", "结束章号（1-based，默认到当前已读章）")
                    }
                    putJsonObject("keyword") {
                        put("type", "string")
                        put("description", "可选：只筛选标题包含该词的章节")
                    }
                }
            ))
            add(toolSchema(
                name = TOOL_SEARCH_TEXT,
                description = "在本地可读章节中检索关键词/人物名/地点/物品，支持一次传多个同义词或别名，返回命中章号和上下文片段。",
                properties = buildJsonObject {
                    putJsonObject("queries") {
                        put("type", "array")
                        put("description", "1~4个关键词或角色别名，如 [\"虞寻\", \"灵清山\"]")
                        putJsonObject("items") { put("type", "string") }
                    }
                    putJsonObject("query") {
                        put("type", "string")
                        put("description", "单个检索词（与 queries 二选一）")
                    }
                    putJsonObject("from_chapter") {
                        put("type", "integer")
                        put("description", "可选起始章号（1-based）")
                    }
                    putJsonObject("to_chapter") {
                        put("type", "integer")
                        put("description", "可选结束章号（1-based）")
                    }
                    putJsonObject("max_hits") {
                        put("type", "integer")
                        put("description", "最多返回条数（1~14，默认8）")
                    }
                }
            ))
            add(toolSchema(
                name = TOOL_READ_CHAPTER,
                description = "按章号（1-based）精读指定章节的正文片段。可传 keyword 直接定位该词前后语境，或传 offset 顺序阅读。",
                properties = buildJsonObject {
                    putJsonObject("chapter_number") {
                        put("type", "integer")
                        put("description", "目标章号（1-based，必填）")
                    }
                    putJsonObject("keyword") {
                        put("type", "string")
                        put("description", "可选：定位本章内该词首次出现位置前后正文")
                    }
                    putJsonObject("offset") {
                        put("type", "integer")
                        put("description", "可选：从第几个字符开始读（默认0）")
                    }
                    putJsonObject("max_chars") {
                        put("type", "integer")
                        put("description", "最多读取字数（400~2600，默认1800）")
                    }
                },
                required = listOf("chapter_number")
            ))
            add(toolSchema(
                name = TOOL_READ_NOTES,
                description = "读取读者在本书保存的高亮划线、批注笔记和书签。",
                properties = buildJsonObject {
                    putJsonObject("keyword") {
                        put("type", "string")
                        put("description", "可选筛选关键词")
                    }
                }
            ))
            add(toolSchema(
                name = TOOL_READ_MEMORY,
                description = "读取本书已保存的本地长期记忆（包括全书核心档案、分段前文梗概、AI随手记）。回答宏观总结或跨章人物问题前建议先查看。",
                properties = buildJsonObject {
                    putJsonObject("kind") {
                        put("type", "string")
                        put("description", "可选：ARCHIVE / SUMMARY / NOTE，留空返回全部")
                    }
                }
            ))
            add(toolSchema(
                name = TOOL_SAVE_MEMORY,
                description = "把通过检索梳理清楚的重要人物设定、主线阶段梗概或关键伏笔保存到本地本书档案，方便后续对话直接复用。",
                properties = buildJsonObject {
                    putJsonObject("kind") {
                        put("type", "string")
                        put("description", "记忆类型：NOTE（单个人物/伏笔/设定条，推荐）、SUMMARY（阶段梗概）或 ARCHIVE（全书总档案）")
                    }
                    putJsonObject("title") {
                        put("type", "string")
                        put("description", "简短标题，如「角色：齐静春」「伏笔：镇压铁锁」")
                    }
                    putJsonObject("content") {
                        put("type", "string")
                        put("description", "精炼准确的记忆正文（建议50~400字，标明出处章号）")
                    }
                    putJsonObject("from_chapter") {
                        put("type", "integer")
                        put("description", "关联起始章号（1-based）")
                    }
                    putJsonObject("to_chapter") {
                        put("type", "integer")
                        put("description", "关联结束章号（1-based）")
                    }
                },
                required = listOf("kind", "title", "content")
            ))
        }

        private fun toolSchema(
            name: String,
            description: String,
            properties: JsonObject,
            required: List<String> = emptyList()
        ): JsonObject = buildJsonObject {
            put("type", "function")
            putJsonObject("function") {
                put("name", name)
                put("description", description)
                putJsonObject("parameters") {
                    put("type", "object")
                    put("properties", properties)
                    if (required.isNotEmpty()) {
                        putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
                    }
                }
            }
        }

        /**
         * Guidance injected into the system prompt when Agentic Book Retrieval mode is active.
         */
        fun buildAgentToolInstruction(
            allowSpoiler: Boolean,
            currentChapterNumber: Int,
            totalChapters: Int,
            cachedCount: Int,
            isOnlineBook: Boolean,
            usePromptFallbackProtocol: Boolean
        ): String = buildString {
            append("【全书自主检索工具说明】\n")
            append("你已接入本书本地检索工具箱（目录、全书搜索、按章精读、读者笔记、本书档案）。")
            append("当前进度：第 ").append(currentChapterNumber).append(" / ").append(totalChapters).append(" 章")
            if (isOnlineBook) {
                append("（本地已离线缓存 ").append(cachedCount).append(" 章，仅缓存章节可本地检索）")
            }
            append("。\n")
            if (!allowSpoiler) {
                append("- 严格防剧透红线：系统已锁定只能检索第 1–").append(currentChapterNumber).append(" 章已读内容，绝不猜测或剧透未读情节。\n")
            } else {
                append("- 读者已主动开启「全书解锁模式」，允许检索已读及未读章节，引用未读章时请标明章号提醒读者。\n")
            }
            append("- 当问题涉及前文人物、过往事件、伏笔或跨章总结时，请主动调用工具查证原文后再回答，并在回答中顺手标出关键出处（如“第18章”），避免凭印象瞎编。\n")
            append("- 如果查清了重要的人物关系、设定或阶段脉络，可顺手调用 `save_book_memory`（kind=NOTE）记入本地档案，省去下次重复检索；简单闲聊无需调用工具。")

            if (usePromptFallbackProtocol) {
                append("\n\n【降级工具调用格式】当前模型端点不支持原生 Function Calling。当你需要调用工具时，请**只输出**以下标签块（可连续多个），不要夹杂最终回答；收到工具结果后再回答：\n")
                append("<tool_call>{\"name\":\"search_book_text\",\"arguments\":{\"queries\":[\"关键词\"]}}</tool_call>\n")
                append("可用工具：")
                append("1. get_book_toc(from_chapter?, to_chapter?, keyword?) ")
                append("2. search_book_text(queries:[...], from_chapter?, to_chapter?, max_hits?) ")
                append("3. read_chapter(chapter_number, keyword?, offset?, max_chars?) ")
                append("4. read_user_notes(keyword?) ")
                append("5. read_book_memory(kind?) ")
                append("6. save_book_memory(kind, title, content, from_chapter?, to_chapter?)")
            }
        }

        private val FALLBACK_CALL_REGEX = Regex(
            "<tool_call>\\s*(\\{[\\s\\S]*?\\})\\s*</tool_call>",
            setOf(RegexOption.IGNORE_CASE)
        )

        /**
         * Parses `<tool_call>{...}</tool_call>` blocks when falling back from native tool calling.
         */
        fun parsePromptFallbackToolCalls(rawAssistantText: String): List<AiToolCall> {
            val parser = Json { ignoreUnknownKeys = true }
            val result = mutableListOf<AiToolCall>()
            FALLBACK_CALL_REGEX.findAll(rawAssistantText).forEachIndexed { idx, m ->
                val rawJson = m.groupValues.getOrNull(1)?.trim().orEmpty()
                runCatching {
                    val obj = parser.parseToJsonElement(rawJson) as? JsonObject ?: return@runCatching
                    val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
                    if (name.isEmpty()) return@runCatching
                    val argsEl = obj["arguments"]
                    val argsStr = when (argsEl) {
                        is JsonObject -> argsEl.toString()
                        is JsonPrimitive -> argsEl.content
                        else -> "{}"
                    }
                    result.add(AiToolCall(id = "fb_${idx + 1}", name = name, argumentsJson = argsStr))
                }
            }
            return result
        }

        fun stripFallbackToolCallTags(rawAssistantText: String): String =
            FALLBACK_CALL_REGEX.replace(rawAssistantText, "").trim()

        /**
         * Builds compact, token-budgeted prompt for manual "一键总结前文 & 更新全书档案".
         */
        fun buildBatchSummaryMessages(
            bookTitle: String,
            author: String,
            existingArchive: String,
            chapters: List<Triple<Int, String, String>> // (0-based idx, title, plainText)
        ): List<AiRequestMessage> {
            val from1 = (chapters.firstOrNull()?.first ?: 0) + 1
            val to1 = (chapters.lastOrNull()?.first ?: 0) + 1
            val perChapterBudget = (10500 / chapters.size.coerceAtLeast(1)).coerceIn(360, 1400)

            val chapterPack = buildString {
                chapters.forEach { (idx, title, text) ->
                    val clean = text.replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim()
                    val condensed = if (clean.length <= perChapterBudget) {
                        clean
                    } else {
                        val head = (perChapterBudget * 0.45f).toInt()
                        val tail = (perChapterBudget - head - 8).coerceAtLeast(120)
                        clean.take(head) + "\n…\n" + clean.takeLast(tail)
                    }
                    append("=== 第").append(idx + 1).append("章 ").append(title.ifBlank { "" }).append(" ===\n")
                    append(condensed).append("\n\n")
                }
            }

            val sys = """
                你是专业的小说阅读档案整理助手。请严格基于提供的已读章节原文进行客观整理，绝不编造未出现的情节。
                输出必须严格使用以下两个 XML 标签分段（不要输出多余开场白或 Markdown 代码块包裹）：
                <segment_summary>
                用简洁分点总结第 ${from1}–${to1} 章的核心剧情推进、关键地点/道具收获、重要冲突与伏笔（约 250~450 字，尽量标注章号）。
                </segment_summary>
                <book_archive>
                将本段新信息与【已有全书档案】融合去重，输出更新后的完整全书核心档案（约 400~900 字），固定包含四小节：
                【核心人物】姓名、身份、立场与最新状态
                【核心设定与底牌】世界观规则、主角当前能力/关键物品
                【主线脉络】截至第 ${to1} 章的故事主线
                【未回收伏笔】尚未揭晓的悬念与线索
                </book_archive>
            """.trimIndent()

            val user = buildString {
                append("书籍：《").append(bookTitle).append("》")
                if (author.isNotBlank()) append("（作者：").append(author).append("）")
                append("\n本次待总结区间：第 ").append(from1).append("–").append(to1).append(" 章（共 ").append(chapters.size).append(" 章）\n\n")
                if (existingArchive.isNotBlank()) {
                    append("【已有全书档案（请在其基础上增量融合更新，不要丢失重要早期信息）】\n")
                    append(existingArchive.trim().take(2400)).append("\n\n")
                } else {
                    append("【已有全书档案】暂无（请从零建立）\n\n")
                }
                append("【待总结章节节选】\n").append(chapterPack)
            }

            return listOf(
                AiRequestMessage(role = "system", content = sys),
                AiRequestMessage(role = "user", content = user)
            )
        }

        fun parseBatchSummaryResponse(
            raw: String,
            fromChapter1: Int,
            toChapter1: Int,
            existingArchive: String
        ): AiBatchSummaryDraft {
            val segRegex = Regex("<segment_summary>([\\s\\S]*?)</segment_summary>", RegexOption.IGNORE_CASE)
            val archRegex = Regex("<book_archive>([\\s\\S]*?)</book_archive>", RegexOption.IGNORE_CASE)
            val seg = segRegex.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val arch = archRegex.find(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val fallbackText = raw.trim()
            val finalSeg = seg.ifBlank { fallbackText.take(1200) }
            val finalArch = arch.ifBlank {
                if (existingArchive.isBlank()) fallbackText.take(1800)
                else (existingArchive.trim() + "\n\n【第${fromChapter1}–${toChapter1}章补充】\n" + finalSeg.take(500)).take(2400)
            }
            return AiBatchSummaryDraft(
                segmentTitle = "第 $fromChapter1–$toChapter1 章梗概",
                segmentSummary = finalSeg,
                updatedArchive = finalArch
            )
        }
    }
}
