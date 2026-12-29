package com.luminaread.app.core.ai

data class RecallSnippet(
    val chapterIndex: Int,
    val chapterTitle: String,
    val snippet: String
)

data class BuiltAiRequest(
    val messages: List<AiRequestMessage>,
    val estimatedContextChars: Int,
    val recallCount: Int
)

/**
 * Pure-Kotlin token-saving context builder for LuminaRead AI companion.
 * - Selection queries send only +/- 400 chars around the quoted passage (<= 1200 chars).
 * - Companion chat defaults to the read portion of the current chapter (head+tail capped at <= 3000 chars).
 * - Local keyword recall appends up to 3 compact snippets (<= 140 chars each) strictly from read chapters.
 */
object AiContextBuilder {
    const val MAX_SELECTION_CONTEXT_CHARS = 1200
    const val MAX_RECALL_SNIPPET_CHARS = 140
    const val MAX_RECALL_SNIPPETS = 3

    private val STOPWORDS = setOf(
        "是谁", "什么", "之前", "哪一章", "为什么", "怎么", "一下", "这段", "这句话",
        "帮忙", "解析", "人物", "关系", "伏笔", "关联", "可以", "请问", "这里",
        "那个", "这个", "他们", "自己", "已经", "没有", "不是", "还是", "觉得",
        "后面", "前面", "时候", "因为", "所以", "如果", "但是", "然后", "就是",
        "现在", "出来", "进去", "知道", "明白", "意思", "感觉", "有点", "一下",
        "这段话", "帮我", "总结", "分析", "剧情", "章节", "本书", "小说", "主角",
        "剧透", "结局", "细节", "白话", "直译", "解释"
    )

    private val QUOTED_PATTERN = Regex("[「“\"《『]([^」”\"》』]{2,8})[」”\"》』]")
    private val TOKEN_PATTERN = Regex("[\\p{IsHan}]{2,6}|[A-Za-z][A-Za-z0-9_-]{2,15}")

    fun extractRecallKeywords(question: String, quoteText: String = ""): List<String> {
        val result = LinkedHashSet<String>()
        val combined = listOf(question, quoteText).joinToString(" ")

        // 1. Prioritize explicitly quoted terms (character names, sect names, titles)
        QUOTED_PATTERN.findAll(combined).forEach { m ->
            val term = m.groupValues.getOrNull(1)?.trim().orEmpty()
            if (term.length in 2..6 && term !in STOPWORDS) {
                result.add(term)
            }
            if (result.size >= MAX_RECALL_SNIPPETS) return result.toList()
        }

        // 2. Fall back to question keywords (Chinese 2..6 char chunks / English tokens)
        val cleanedQuestion = question
            .replace(Regex("[，。？！、；：,.?!;:\\s()（）【】\\[\\]]+"), " ")
            .trim()
        cleanedQuestion.split(" ").forEach { part ->
            if (part.isBlank()) return@forEach
            TOKEN_PATTERN.findAll(part).forEach { m ->
                val raw = m.value.trim()
                val trimmed = trimLeadingStopWords(raw)
                if (trimmed.length in 2..6 && trimmed !in STOPWORDS && !isNumericOnly(trimmed)) {
                    result.add(trimmed)
                }
                if (result.size >= MAX_RECALL_SNIPPETS) return result.toList()
            }
        }

        // 3. If still empty and quoteText is short enough, use short quote tokens
        if (result.isEmpty() && quoteText.isNotBlank()) {
            TOKEN_PATTERN.findAll(quoteText.take(80)).forEach { m ->
                val trimmed = trimLeadingStopWords(m.value.trim())
                if (trimmed.length in 2..6 && trimmed !in STOPWORDS && !isNumericOnly(trimmed)) {
                    result.add(trimmed)
                }
                if (result.size >= MAX_RECALL_SNIPPETS) return result.toList()
            }
        }

        return result.toList().take(MAX_RECALL_SNIPPETS)
    }

    private fun trimLeadingStopWords(token: String): String {
        var cur = token
        val prefixes = listOf("请问", "帮我", "结合", "前文", "这段", "关于", "看看", "一下", "那个", "这个", "之前")
        for (p in prefixes) {
            if (cur.startsWith(p) && cur.length - p.length >= 2) {
                cur = cur.removePrefix(p)
            }
        }
        val suffixes = listOf("是谁", "关系", "伏笔", "怎么", "意思", "吗", "呢", "啊", "吧")
        for (s in suffixes) {
            if (cur.endsWith(s) && cur.length - s.length >= 2) {
                cur = cur.removeSuffix(s)
            }
        }
        return cur
    }

    private fun isNumericOnly(text: String): Boolean = text.all { it.isDigit() }

    fun buildSelectionSnippet(
        chapterText: String,
        startOffset: Int,
        endOffset: Int,
        windowChars: Int = 400
    ): String {
        if (chapterText.isBlank()) return ""
        val safeStart = startOffset.coerceIn(0, chapterText.length)
        val safeEnd = endOffset.coerceIn(safeStart, chapterText.length)
        val from = (safeStart - windowChars).coerceAtLeast(0)
        val to = (safeEnd + windowChars).coerceAtMost(chapterText.length)
        var slice = chapterText.substring(from, to).trim()
        if (slice.length > MAX_SELECTION_CONTEXT_CHARS) {
            val head = MAX_SELECTION_CONTEXT_CHARS / 2 - 4
            val tail = MAX_SELECTION_CONTEXT_CHARS - head - 5
            slice = slice.take(head) + "\n…\n" + slice.takeLast(tail)
        }
        return slice
    }

    fun buildScopedReadingContext(
        scope: AiContextScope,
        currentPageText: String,
        currentChapterText: String,
        readEndOffset: Int,
        previousChapters: List<Pair<String, String>> = emptyList()
    ): String {
        return when (scope) {
            AiContextScope.CURRENT_PAGE -> {
                val clean = currentPageText.trim()
                if (clean.length <= scope.maxChars) clean else clean.take(scope.maxChars)
            }

            AiContextScope.CURRENT_CHAPTER, AiContextScope.AGENT_BOOK -> {
                val limit = readEndOffset.coerceIn(0, currentChapterText.length)
                val readText = (if (limit > 0) currentChapterText.take(limit) else currentChapterText).trim()
                val cap = if (scope == AiContextScope.AGENT_BOOK) 2400 else scope.maxChars
                capHeadTail(readText, headChars = 420, tailChars = cap - 430, maxTotal = cap)
            }

            AiContextScope.RECENT_3_CHAPTERS -> {
                val sb = StringBuilder()
                val prevSlice = previousChapters.takeLast(2)
                prevSlice.forEach { (title, text) ->
                    val clean = text.trim()
                    if (clean.isNotEmpty()) {
                        val excerpt = if (clean.length <= 1000) clean else "…${clean.takeLast(999)}"
                        sb.append("【前章·").append(title.ifBlank { "上章" }).append("】\n")
                        sb.append(excerpt).append("\n\n")
                    }
                }
                val limit = readEndOffset.coerceIn(0, currentChapterText.length)
                val readText = (if (limit > 0) currentChapterText.take(limit) else currentChapterText).trim()
                val remaining = (scope.maxChars - sb.length).coerceAtLeast(1200)
                val currentExcerpt = capHeadTail(
                    text = readText,
                    headChars = 400,
                    tailChars = (remaining - 410).coerceAtLeast(800),
                    maxTotal = remaining
                )
                if (currentExcerpt.isNotEmpty()) {
                    sb.append("【当前章已读】\n").append(currentExcerpt)
                }
                val combined = sb.toString().trim()
                if (combined.length <= scope.maxChars) combined else combined.takeLast(scope.maxChars)
            }
        }
    }

    private fun capHeadTail(text: String, headChars: Int, tailChars: Int, maxTotal: Int): String {
        if (text.length <= maxTotal) return text
        val sep = "\n…\n"
        val effectiveHead = headChars.coerceAtLeast(0).coerceAtMost(maxTotal / 3)
        val effectiveTail = tailChars.coerceAtLeast(0).coerceAtMost(maxTotal - effectiveHead - sep.length)
        return text.take(effectiveHead) + sep + text.takeLast(effectiveTail)
    }

    fun formatRecallSnippet(rawText: String, maxChars: Int = MAX_RECALL_SNIPPET_CHARS): String {
        val compact = rawText.replace(Regex("\\s+"), " ").trim()
        return if (compact.length <= maxChars) compact else compact.take(maxChars - 1) + "…"
    }

    fun buildChatMessages(
        bookTitle: String,
        author: String,
        chapterTitle: String,
        persona: AiPersona,
        customSystemPrompt: String,
        scopedContext: String,
        quoteText: String,
        historyMessages: List<AiRequestMessage>,
        maxHistoryTurns: Int,
        userQuestion: String,
        recallSnippets: List<RecallSnippet> = emptyList(),
        bookMemoryDigest: String = "",
        agentToolInstruction: String = ""
    ): BuiltAiRequest {
        val cleanBook = bookTitle.trim().ifBlank { "未知书籍" }
        val cleanAuthor = author.trim()
        val cleanChapter = chapterTitle.trim().ifBlank { "当前章节" }
        val cleanQuote = quoteText.trim()
        val safeTurns = maxHistoryTurns.coerceIn(1, 16)
        // 按倒序对历史消息施加总字符预算（6000 字，单条上限 1400 字），防止长回复历史挤爆上下文报 HTTP 400
        val rawHistory = historyMessages.takeLast(safeTurns * 2)
        val trimmedHistory = ArrayList<AiRequestMessage>(rawHistory.size)
        var historyBudget = 6000
        for (idx in rawHistory.lastIndex downTo 0) {
            val msg = rawHistory[idx]
            if (historyBudget <= 120) break
            val cap = minOf(1400, historyBudget)
            val clipped = if (msg.content.length > cap) msg.content.take(cap) + "…" else msg.content
            trimmedHistory.add(msg.copy(content = clipped))
            historyBudget -= clipped.length
        }
        trimmedHistory.reverse()

        val systemBuilder = StringBuilder()
        systemBuilder.append(persona.resolvePrompt(customSystemPrompt))
        systemBuilder.append("\n\n当前书籍：《").append(cleanBook).append("》")
        if (cleanAuthor.isNotEmpty()) systemBuilder.append("（作者：").append(cleanAuthor).append("）")
        systemBuilder.append("\n当前进度：").append(cleanChapter)

        if (agentToolInstruction.isNotBlank()) {
            systemBuilder.append("\n\n").append(agentToolInstruction.trim())
        }

        if (bookMemoryDigest.isNotBlank()) {
            systemBuilder.append("\n\n【本书已沉淀记忆概要】\n").append(bookMemoryDigest.trim().take(1500))
        }

        if (scopedContext.isNotBlank()) {
            val contextLabel = if (cleanQuote.isNotEmpty()) "【选区前后语境】" else "【当前阅读正文参考】"
            systemBuilder.append("\n\n").append(contextLabel).append("\n").append(scopedContext.trim())
        }

        val cappedRecalls = recallSnippets.take(MAX_RECALL_SNIPPETS)
        if (cappedRecalls.isNotEmpty()) {
            systemBuilder.append("\n\n【本地检索到的前文回忆片段（仅供印证）】")
            cappedRecalls.forEach { r ->
                systemBuilder.append("\n- 《").append(r.chapterTitle.ifBlank { "第${r.chapterIndex + 1}章" })
                    .append("》：").append(formatRecallSnippet(r.snippet))
            }
        }

        val finalUserContent = if (cleanQuote.isNotEmpty()) {
            "我选中了这段原文：\n「${cleanQuote.take(900)}」\n\n我的问题：${userQuestion.trim()}"
        } else {
            userQuestion.trim()
        }

        val messages = buildList {
            add(AiRequestMessage(role = "system", content = systemBuilder.toString()))
            addAll(trimmedHistory)
            add(AiRequestMessage(role = "user", content = finalUserContent))
        }
        val estimatedChars = messages.sumOf { it.content.length }
        return BuiltAiRequest(
            messages = messages,
            estimatedContextChars = estimatedChars,
            recallCount = cappedRecalls.size
        )
    }

    fun estimatePromptChars(
        scope: AiContextScope,
        currentPageLen: Int,
        currentChapterReadLen: Int,
        pendingQuoteLen: Int,
        historyChars: Int = 0
    ): Int {
        val baseSystem = 260
        val contextChars = if (pendingQuoteLen > 0) {
            (pendingQuoteLen + 800).coerceAtMost(MAX_SELECTION_CONTEXT_CHARS)
        } else {
            when (scope) {
                AiContextScope.CURRENT_PAGE -> currentPageLen.coerceAtMost(scope.maxChars)
                AiContextScope.CURRENT_CHAPTER -> currentChapterReadLen.coerceAtMost(scope.maxChars)
                AiContextScope.RECENT_3_CHAPTERS -> (currentChapterReadLen + 2000).coerceAtMost(scope.maxChars)
                AiContextScope.AGENT_BOOK -> currentChapterReadLen.coerceAtMost(2400) + 450
            }
        }
        return baseSystem + contextChars + historyChars.coerceAtMost(4000)
    }
}
