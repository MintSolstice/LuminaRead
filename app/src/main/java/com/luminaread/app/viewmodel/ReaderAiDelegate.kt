package com.luminaread.app.viewmodel

import com.luminaread.app.core.ai.AiBookDataSource
import com.luminaread.app.core.ai.AiBookToolbox
import com.luminaread.app.core.ai.AiContextBuilder
import com.luminaread.app.core.ai.AiContextScope
import com.luminaread.app.core.ai.AiProfileCodec
import com.luminaread.app.core.ai.AiQuickAction
import com.luminaread.app.core.ai.AiRequestMessage
import com.luminaread.app.core.ai.AiToolCallAccumulator
import com.luminaread.app.core.ai.AiToolTraceCodec
import com.luminaread.app.core.ai.AiToolTraceItem
import com.luminaread.app.core.ai.BookMemoryKind
import com.luminaread.app.core.ai.OpenAiCompatibleClient
import com.luminaread.app.core.ai.RecallSnippet
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.ChapterContent
import com.luminaread.app.core.model.InBookSearchHit
import com.luminaread.app.core.model.PageElement
import com.luminaread.app.core.model.PageModel
import com.luminaread.app.core.model.TextSelectionRange
import com.luminaread.app.data.db.AiChatMessageEntity
import com.luminaread.app.data.db.BookAiMemoryEntity
import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.HighlightEntity
import com.luminaread.app.ui.theme.ReaderThemes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 阅读器 AI 伴读、Agentic 全书检索与本书档案委托类。
 *
 * 将高频流式吐字 / 思考过程 / 工具状态彻底隔离到 3 个独立 [StateFlow] 中，
 * 避免每 40ms 拷贝更新主 [ReaderUiState]，从而保证分屏边看边聊时正文画布 0 重组。
 */
internal class ReaderAiDelegate(
    private val scope: CoroutineScope,
    private val services: AppServices,
    private val _uiState: MutableStateFlow<ReaderUiState>,
    private val currentPageProvider: () -> PageModel?,
    private val chapterCacheProvider: (Int) -> ChapterContent?,
    private val fetchChapterContentProvider: suspend (Int) -> ChapterContent?
) {

    private val bookmarkDao = services.container.database.bookmarkDao()
    private val highlightDao = services.container.database.highlightDao()
    private val chapterCacheDao = services.container.database.chapterCacheDao()
    private val aiChatDao = services.container.database.aiChatDao()
    private val bookAiMemoryDao = services.container.database.bookAiMemoryDao()

    private val _aiStreamingTextFlow = MutableStateFlow("")
    val aiStreamingTextFlow: StateFlow<String> = _aiStreamingTextFlow.asStateFlow()

    private val _aiStreamingReasoningFlow = MutableStateFlow("")
    val aiStreamingReasoningFlow: StateFlow<String> = _aiStreamingReasoningFlow.asStateFlow()

    private val _aiActiveToolStatusFlow = MutableStateFlow<String?>(null)
    val aiActiveToolStatusFlow: StateFlow<String?> = _aiActiveToolStatusFlow.asStateFlow()

    private var aiStreamJob: Job? = null
    private var aiObserveJob: Job? = null
    private var aiMemoryObserveJob: Job? = null
    private var aiSummaryJob: Job? = null
    private var aiTopicInitializedForBook: String? = null

    private fun clearStreamingFlows() {
        _aiStreamingTextFlow.value = ""
        _aiStreamingReasoningFlow.value = ""
        _aiActiveToolStatusFlow.value = null
    }

    fun resetForNewBook() {
        aiStreamJob?.cancel()
        aiStreamJob = null
        aiObserveJob?.cancel()
        aiObserveJob = null
        aiMemoryObserveJob?.cancel()
        aiMemoryObserveJob = null
        aiSummaryJob?.cancel()
        aiSummaryJob = null
        aiTopicInitializedForBook = null
        clearStreamingFlows()
    }

    fun observeForBook(bookId: String) {
        aiObserveJob?.cancel()
        aiObserveJob = scope.launch {
            aiChatDao.observeForBook(bookId).collect { list ->
                _uiState.update { cur ->
                    val nextTopic = if (aiTopicInitializedForBook != bookId) {
                        aiTopicInitializedForBook = bookId
                        list.maxOfOrNull { it.topicId } ?: 1L
                    } else {
                        cur.aiCurrentTopicId
                    }
                    cur.copy(
                        aiMessages = list,
                        aiCurrentTopicId = nextTopic
                    )
                }
            }
        }
        aiMemoryObserveJob?.cancel()
        aiMemoryObserveJob = scope.launch {
            bookAiMemoryDao.observeForBook(bookId)
                .flowOn(Dispatchers.IO)
                .conflate()
                .collect { memories ->
                    _uiState.update { it.copy(aiBookMemories = memories) }
                }
        }
    }

    fun cancelAll() {
        aiStreamJob?.cancel()
        aiObserveJob?.cancel()
        aiMemoryObserveJob?.cancel()
        aiSummaryJob?.cancel()
        clearStreamingFlows()
    }

    fun setAiPendingQuote(range: TextSelectionRange?) {
        _uiState.update { it.copy(aiPendingQuote = range, aiError = null) }
        refreshAiContextEstimate()
    }

    fun clearAiPendingQuote() {
        _uiState.update { it.copy(aiPendingQuote = null) }
        refreshAiContextEstimate()
    }

    fun setAiContextScope(contextScope: AiContextScope) {
        _uiState.update { it.copy(aiContextScope = contextScope) }
        refreshAiContextEstimate()
    }

    fun toggleAiAllowSpoilerTools() {
        val next = !_uiState.value.aiAllowSpoilerTools
        _uiState.update {
            it.copy(
                aiAllowSpoilerTools = next,
                toastMessage = if (next) {
                    "已解锁全书检索（允许 AI 查阅未读章节）"
                } else {
                    "已恢复严格防剧透（仅检索到当前已读进度）"
                }
            )
        }
    }

    fun clearAiError() {
        _uiState.update { it.copy(aiError = null) }
    }

    fun refreshAiContextEstimate() {
        val state = _uiState.value
        val ch = state.currentChapterContent
        val pageTextLen = currentPageProvider()?.let { extractPagePlainText(it).length } ?: 0
        val readLen = (state.currentCharOffset + pageTextLen)
            .coerceIn(0, ch?.plainText?.length ?: 0)
            .let { if (it > 0) it else ch?.plainText?.length ?: 0 }
        val cfg = state.effectiveConfig
        val historyChars = state.aiMessages
            .filter { it.topicId == state.aiCurrentTopicId }
            .takeLast(cfg.aiMaxHistoryTurns.coerceIn(1, 16) * 2)
            .sumOf { it.content.length }
        val estimate = AiContextBuilder.estimatePromptChars(
            scope = state.aiContextScope,
            currentPageLen = pageTextLen,
            currentChapterReadLen = readLen,
            pendingQuoteLen = state.aiPendingQuote?.selectedText?.length ?: 0,
            historyChars = historyChars
        )
        _uiState.update { it.copy(aiEstimatedContextChars = estimate) }
    }

    fun startNewAiTopic() {
        stopAiStreaming()
        val state = _uiState.value
        val nextTopic = (state.aiMessages.maxOfOrNull { it.topicId } ?: state.aiCurrentTopicId) + 1L
        _uiState.update {
            it.copy(
                aiCurrentTopicId = nextTopic,
                aiError = null,
                aiLastRecallCount = 0,
                toastMessage = "已开启新话题，不再携带旧对话上下文"
            )
        }
        refreshAiContextEstimate()
    }

    fun stopAiStreaming() {
        val activeJob = aiStreamJob
        aiStreamJob = null
        // 仅取消流式协程并立即更新 UI，部分回复统一在 sendAiMessage 的 CancellationException 分支单点落库，彻底杜绝双写竞态并保留 quoteText
        activeJob?.cancel()
        clearStreamingFlows()
        _uiState.update {
            it.copy(
                aiIsStreaming = false,
                aiStreamingContent = "",
                aiStreamingReasoning = "",
                aiStreamingPhase = "",
                aiStreamingToolTraces = emptyList()
            )
        }
    }

    fun retryLastAiMessage() {
        val state = _uiState.value
        if (state.aiIsStreaming) return
        val topicMessages = state.aiMessages.filter { it.topicId == state.aiCurrentTopicId }
        val lastMsg = topicMessages.lastOrNull()
        if (lastMsg != null && lastMsg.role == "user") {
            sendAiMessage(
                userInput = lastMsg.content,
                quickAction = null,
                reuseLastUserMessageId = lastMsg.id,
                overrideQuoteText = lastMsg.quoteText
            )
        } else {
            _uiState.update { it.copy(aiError = null) }
        }
    }

    fun sendAiMessage(
        userInput: String,
        quickAction: AiQuickAction? = null,
        reuseLastUserMessageId: Long? = null,
        overrideQuoteText: String? = null
    ) {
        val trimmedInput = userInput.trim().ifBlank { quickAction?.promptTemplate.orEmpty() }
        if (trimmedInput.isEmpty()) return

        val state = _uiState.value
        if (state.aiIsStreaming) return

        val cfg = state.effectiveConfig
        val profiles = AiProfileCodec.decodeProfiles(cfg.aiProfilesJson)
        val profile = AiProfileCodec.resolveActiveProfile(profiles, cfg.aiActiveProfileId)
        if (profile == null) {
            _uiState.update { it.copy(aiError = "尚未配置 AI 模型与 API Key，请点击「去配置」添加") }
            return
        }
        if (profile.baseUrl.isBlank() || profile.model.isBlank()) {
            _uiState.update { it.copy(aiError = "当前方案缺少 Base URL 或模型名称，请检查配置") }
            return
        }
        if (profile.apiKey.isBlank() && !AiProfileCodec.isLocalEndpoint(profile.baseUrl)) {
            _uiState.update { it.copy(aiError = "当前方案未填写 API Key，请点击「去配置」补全") }
            return
        }

        val quoteRange = state.aiPendingQuote
        val quoteText = (overrideQuoteText ?: quoteRange?.selectedText.orEmpty()).trim()
        val bookId = state.bookId
        val topicId = state.aiCurrentTopicId
        val chIndex = state.currentChapterIndex
        val chContent = state.currentChapterContent
        val chTitle = chContent?.title ?: "第 ${chIndex + 1} 章"
        val charOffset = quoteRange?.startOffset ?: state.currentCharOffset
        val contextScope = state.aiContextScope
        val allowSpoiler = state.aiAllowSpoilerTools
        val persona = AiProfileCodec.parsePersona(cfg.aiPersona)
        val pageText = currentPageProvider()?.let { extractPagePlainText(it) }.orEmpty()
        val isOnlineOrWeb = state.bookEntity?.originType == BookOriginType.ONLINE.name ||
            state.bookEntity?.originType == BookOriginType.WEB_ARTICLE.name
        val useAgentTools = contextScope == AiContextScope.AGENT_BOOK

        _aiStreamingTextFlow.value = ""
        _aiStreamingReasoningFlow.value = ""
        _aiActiveToolStatusFlow.value = if (useAgentTools) "分析问题并准备检索…" else null

        _uiState.update {
            it.copy(
                aiPendingQuote = null,
                aiError = null,
                aiIsStreaming = true,
                aiStreamingContent = "",
                aiStreamingReasoning = "",
                aiStreamingPhase = "",
                aiStreamingToolTraces = emptyList()
            )
        }

        aiStreamJob = scope.launch {
            val contentBuf = StringBuilder()
            val reasoningBuf = StringBuilder()
            val collectedTraces = mutableListOf<AiToolTraceItem>()
            var lastUiEmitMs = 0L
            try {
                // 1. Snapshot prior history before inserting the new user message (重试时排除正在重发的那条用户消息，防重复堆叠)
                val priorHistory = withContext(Dispatchers.IO) {
                    aiChatDao.getForTopic(bookId, topicId)
                        .filter { reuseLastUserMessageId == null || it.id != reuseLastUserMessageId }
                        .map { msg ->
                            AiRequestMessage(
                                role = if (msg.role == "assistant") "assistant" else "user",
                                content = if (msg.role == "user" && msg.quoteText.isNotBlank()) {
                                    "我选中了这段原文：\n「${msg.quoteText.take(600)}」\n\n我的问题：${msg.content}"
                                } else {
                                    msg.content
                                }
                            )
                        }
                }

                // 2. Persist user message immediately so the UI shows it right away (原地重试不重复入库)
                if (reuseLastUserMessageId == null) {
                    withContext(Dispatchers.IO) {
                        aiChatDao.insert(
                            AiChatMessageEntity(
                                bookId = bookId,
                                topicId = topicId,
                                role = "user",
                                content = trimmedInput,
                                quoteText = quoteText,
                                chapterIndex = chIndex,
                                chapterTitle = chTitle,
                                charOffset = charOffset,
                                modelLabel = profile.name.ifBlank { profile.model }
                            )
                        )
                    }
                }

                // 3. Build context + book memory digest + toolbox data source
                val chText = chContent?.plainText.orEmpty()
                val readEndOffset = (charOffset + pageText.length).coerceIn(0, chText.length)
                    .let { if (it > 0) it else chText.length }

                val dataSource = createAiBookDataSource(
                    state = state,
                    readEndOffset = readEndOffset,
                    allowSpoiler = allowSpoiler
                )
                val cachedCount = withContext(Dispatchers.IO) { dataSource.getCachedChapterIndices().size }
                val memoryDigest = withContext(Dispatchers.IO) {
                    buildBookMemoryDigest(
                        memories = bookAiMemoryDao.getForBook(bookId),
                        maxChapterIndex = chIndex,
                        allowSpoiler = allowSpoiler,
                        maxChars = if (useAgentTools) 1400 else 800
                    )
                }

                val scopedContext = withContext(Dispatchers.IO) {
                    if (quoteRange != null && chText.isNotBlank()) {
                        AiContextBuilder.buildSelectionSnippet(
                            chapterText = chText,
                            startOffset = quoteRange.startOffset,
                            endOffset = quoteRange.endOffset
                        )
                    } else {
                        val prevChapters = if (contextScope == AiContextScope.RECENT_3_CHAPTERS && chIndex > 0) {
                            buildList {
                                val fromIdx = (chIndex - 2).coerceAtLeast(0)
                                for (idx in fromIdx until chIndex) {
                                    val prevCh = fetchChapterContentProvider(idx)
                                    if (prevCh != null && prevCh.plainText.isNotBlank()) {
                                        add(prevCh.title to prevCh.plainText)
                                    }
                                }
                            }
                        } else {
                            emptyList()
                        }
                        AiContextBuilder.buildScopedReadingContext(
                            scope = contextScope,
                            currentPageText = pageText,
                            currentChapterText = chText,
                            readEndOffset = readEndOffset,
                            previousChapters = prevChapters
                        )
                    }
                }

                val recalls = withContext(Dispatchers.IO) {
                    if (!useAgentTools && cfg.aiLocalRecallEnabled) {
                        val keywords = AiContextBuilder.extractRecallKeywords(trimmedInput, quoteText)
                        searchLocalRecallSnippets(
                            bookId = bookId,
                            isOnline = isOnlineOrWeb,
                            keywords = keywords,
                            maxChapterIndex = chIndex
                        )
                    } else {
                        emptyList()
                    }
                }

                fun buildInitialRequest(useFallbackProtocol: Boolean) = AiContextBuilder.buildChatMessages(
                    bookTitle = state.bookEntity?.title.orEmpty(),
                    author = state.bookEntity?.author.orEmpty(),
                    chapterTitle = chTitle,
                    persona = persona,
                    customSystemPrompt = cfg.aiCustomSystemPrompt,
                    scopedContext = scopedContext,
                    quoteText = quoteText,
                    historyMessages = priorHistory,
                    maxHistoryTurns = cfg.aiMaxHistoryTurns,
                    userQuestion = trimmedInput,
                    recallSnippets = recalls,
                    bookMemoryDigest = memoryDigest,
                    agentToolInstruction = if (useAgentTools) {
                        AiBookToolbox.buildAgentToolInstruction(
                            allowSpoiler = allowSpoiler,
                            currentChapterNumber = chIndex + 1,
                            totalChapters = dataSource.totalChapters.coerceAtLeast(chIndex + 1),
                            cachedCount = cachedCount,
                            isOnlineBook = isOnlineOrWeb,
                            usePromptFallbackProtocol = useFallbackProtocol
                        )
                    } else {
                        ""
                    }
                )

                val initialBuilt = buildInitialRequest(useFallbackProtocol = false)
                _uiState.update {
                    it.copy(
                        aiLastRecallCount = initialBuilt.recallCount,
                        aiEstimatedContextChars = initialBuilt.estimatedContextChars
                    )
                }

                // 4. Execute either single-shot streaming or multi-round Agentic Tool Loop
                if (!useAgentTools) {
                    services.aiClient.streamChat(profile, initialBuilt.messages).collect { delta ->
                        if (delta.reasoningDelta.isNotEmpty()) reasoningBuf.append(delta.reasoningDelta)
                        if (delta.contentDelta.isNotEmpty()) contentBuf.append(delta.contentDelta)
                        val now = System.currentTimeMillis()
                        if (now - lastUiEmitMs >= 40L) {
                            lastUiEmitMs = now
                            _aiStreamingTextFlow.value = contentBuf.toString()
                            _aiStreamingReasoningFlow.value = reasoningBuf.toString()
                        }
                    }
                    _aiStreamingTextFlow.value = contentBuf.toString()
                    _aiStreamingReasoningFlow.value = reasoningBuf.toString()
                } else {
                    val toolbox = AiBookToolbox(dataSource)
                    val openAiTools = AiBookToolbox.buildOpenAiToolsJson()
                    var useFallbackProtocol = false
                    val conversation = initialBuilt.messages.toMutableList()

                    var round = 0
                    while (round < AiBookToolbox.MAX_AGENT_ROUNDS) {
                        round++
                        val roundContent = StringBuilder()
                        val roundReasoning = StringBuilder()
                        val toolAcc = AiToolCallAccumulator()

                        _aiActiveToolStatusFlow.value =
                            if (round == 1) "思考是否需要检索前文…" else "整理检索结果中…"

                        var needFallbackRetry = false
                        try {
                            services.aiClient.streamChat(
                                profile = profile,
                                messages = conversation,
                                tools = if (useFallbackProtocol) null else openAiTools
                            ).collect { delta ->
                                if (delta.reasoningDelta.isNotEmpty()) {
                                    roundReasoning.append(delta.reasoningDelta)
                                    reasoningBuf.append(delta.reasoningDelta)
                                }
                                if (delta.toolCallDeltas.isNotEmpty()) {
                                    toolAcc.append(delta.toolCallDeltas)
                                }
                                if (delta.contentDelta.isNotEmpty()) {
                                    roundContent.append(delta.contentDelta)
                                }
                                val now = System.currentTimeMillis()
                                if (now - lastUiEmitMs >= 40L) {
                                    lastUiEmitMs = now
                                    val rawRound = roundContent.toString()
                                    val hideTag = useFallbackProtocol && rawRound.contains("<tool_call", ignoreCase = true)
                                    val visibleContent = when {
                                        toolAcc.hasToolCalls() -> ""
                                        hideTag -> rawRound.substringBefore("<tool_call").trim()
                                        else -> rawRound
                                    }
                                    val livePhase = when {
                                        toolAcc.hasToolCalls() || hideTag -> "准备调用全书检索工具…"
                                        visibleContent.isNotEmpty() -> null
                                        else -> _aiActiveToolStatusFlow.value
                                    }
                                    _aiStreamingTextFlow.value = visibleContent
                                    _aiStreamingReasoningFlow.value = reasoningBuf.toString()
                                    _aiActiveToolStatusFlow.value = livePhase
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            if (!useFallbackProtocol && round == 1 &&
                                OpenAiCompatibleClient.isUnsupportedToolsError(t.message.orEmpty())
                            ) {
                                useFallbackProtocol = true
                                needFallbackRetry = true
                                conversation.clear()
                                conversation.addAll(buildInitialRequest(useFallbackProtocol = true).messages)
                                collectedTraces.add(
                                    AiToolTraceItem(
                                        toolName = "protocol_fallback",
                                        summary = "模型不支持原生工具，已自动切换兼容检索协议"
                                    )
                                )
                                _aiActiveToolStatusFlow.value = "切换兼容检索模式重试…"
                                _uiState.update {
                                    it.copy(aiStreamingToolTraces = collectedTraces.toList())
                                }
                            } else {
                                throw t
                            }
                        }

                        if (needFallbackRetry) {
                            round--
                            continue
                        }

                        val rawText = roundContent.toString()
                        val calls = if (!useFallbackProtocol) {
                            toolAcc.buildCalls()
                        } else {
                            AiBookToolbox.parsePromptFallbackToolCalls(rawText)
                        }

                        if (calls.isEmpty()) {
                            contentBuf.clear()
                            contentBuf.append(
                                if (useFallbackProtocol) AiBookToolbox.stripFallbackToolCallTags(rawText) else rawText
                            )
                            _aiStreamingTextFlow.value = contentBuf.toString()
                            _aiStreamingReasoningFlow.value = reasoningBuf.toString()
                            _aiActiveToolStatusFlow.value = null
                            break
                        }

                        // Record assistant tool-call turn and execute each requested local tool
                        if (!useFallbackProtocol) {
                            conversation.add(
                                AiRequestMessage(
                                    role = "assistant",
                                    content = rawText.trim(),
                                    toolCalls = calls
                                )
                            )
                        } else {
                            conversation.add(AiRequestMessage(role = "assistant", content = rawText.trim()))
                        }

                        val fallbackResultPack = StringBuilder()
                        val existingToolChars = conversation.filter { it.role == "tool" }.sumOf { it.content.length }
                        var remainingToolBudget = (16_000 - existingToolChars).coerceAtLeast(1_200)
                        for (call in calls) {
                            _aiStreamingTextFlow.value = ""
                            _aiActiveToolStatusFlow.value = "正在${AiBookToolbox.displayToolName(call.name)}…"
                            val res = withContext(Dispatchers.IO) { toolbox.execute(call) }
                            collectedTraces.add(res.trace)
                            _uiState.update {
                                it.copy(aiStreamingToolTraces = collectedTraces.toList())
                            }
                            val boundedOutput = if (res.outputText.length > remainingToolBudget) {
                                res.outputText.take(remainingToolBudget) + "\n…（已按上下文预算截断）"
                            } else {
                                res.outputText
                            }
                            remainingToolBudget = (remainingToolBudget - boundedOutput.length).coerceAtLeast(400)
                            if (!useFallbackProtocol) {
                                conversation.add(
                                    AiRequestMessage(
                                        role = "tool",
                                        content = boundedOutput,
                                        toolCallId = call.id,
                                        toolName = call.name
                                    )
                                )
                            } else {
                                fallbackResultPack.append("<tool_result name=\"").append(call.name).append("\">\n")
                                    .append(boundedOutput).append("\n</tool_result>\n\n")
                            }
                        }
                        if (useFallbackProtocol) {
                            conversation.add(
                                AiRequestMessage(
                                    role = "user",
                                    content = fallbackResultPack.toString().trim() +
                                        "\n\n请基于以上工具检索结果回答我刚才的问题；如信息仍不足可继续输出 <tool_call>。"
                                )
                            )
                        }

                        // Safety cap reached: force one final answer without tools
                        if (round >= AiBookToolbox.MAX_AGENT_ROUNDS) {
                            _aiActiveToolStatusFlow.value = "检索轮次已达上限，正在汇总回答…"
                            conversation.add(
                                AiRequestMessage(
                                    role = "user",
                                    content = "检索步骤已达到上限，请直接根据目前查到的全部资料给我清晰回答。"
                                )
                            )
                            val finalBuf = StringBuilder()
                            services.aiClient.streamChat(profile, conversation, tools = null).collect { delta ->
                                if (delta.reasoningDelta.isNotEmpty()) reasoningBuf.append(delta.reasoningDelta)
                                if (delta.contentDelta.isNotEmpty()) finalBuf.append(delta.contentDelta)
                                val now = System.currentTimeMillis()
                                if (now - lastUiEmitMs >= 40L) {
                                    lastUiEmitMs = now
                                    _aiStreamingTextFlow.value = finalBuf.toString()
                                    _aiStreamingReasoningFlow.value = reasoningBuf.toString()
                                    _aiActiveToolStatusFlow.value = null
                                }
                            }
                            contentBuf.clear()
                            contentBuf.append(finalBuf.toString())
                            _aiStreamingTextFlow.value = contentBuf.toString()
                            _aiStreamingReasoningFlow.value = reasoningBuf.toString()
                            _aiActiveToolStatusFlow.value = null
                        }
                    }
                }

                val finalContent = contentBuf.toString().trim()
                val finalReasoning = reasoningBuf.toString().trim()
                val traceJson = AiToolTraceCodec.encode(collectedTraces)
                if (finalContent.isNotEmpty() || finalReasoning.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        aiChatDao.insert(
                            AiChatMessageEntity(
                                bookId = bookId,
                                topicId = topicId,
                                role = "assistant",
                                content = finalContent.ifEmpty { "（模型未返回正文，可展开思考过程查看）" },
                                reasoning = finalReasoning,
                                quoteText = quoteText,
                                chapterIndex = chIndex,
                                chapterTitle = chTitle,
                                charOffset = charOffset,
                                modelLabel = profile.model,
                                toolTraceJson = traceJson
                            )
                        )
                    }
                } else {
                    _uiState.update { it.copy(aiError = "模型返回为空，请检查模型名或重试") }
                }
            } catch (ce: CancellationException) {
                val partial = contentBuf.toString().trim()
                if (partial.isNotEmpty()) {
                    withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                        aiChatDao.insert(
                            AiChatMessageEntity(
                                bookId = bookId,
                                topicId = topicId,
                                role = "assistant",
                                content = partial,
                                reasoning = reasoningBuf.toString().trim(),
                                quoteText = quoteText,
                                chapterIndex = chIndex,
                                chapterTitle = chTitle,
                                charOffset = charOffset,
                                modelLabel = profile.model,
                                toolTraceJson = AiToolTraceCodec.encode(collectedTraces)
                            )
                        )
                    }
                }
                throw ce
            } catch (t: Throwable) {
                val partial = contentBuf.toString().trim()
                if (partial.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        aiChatDao.insert(
                            AiChatMessageEntity(
                                bookId = bookId,
                                topicId = topicId,
                                role = "assistant",
                                content = partial,
                                reasoning = reasoningBuf.toString().trim(),
                                quoteText = quoteText,
                                chapterIndex = chIndex,
                                chapterTitle = chTitle,
                                charOffset = charOffset,
                                modelLabel = profile.model,
                                toolTraceJson = AiToolTraceCodec.encode(collectedTraces)
                            )
                        )
                    }
                }
                _uiState.update {
                    it.copy(aiError = "AI 回复中断：${t.message ?: "网络异常"}")
                }
            } finally {
                clearStreamingFlows()
                _uiState.update {
                    it.copy(
                        aiIsStreaming = false,
                        aiStreamingContent = "",
                        aiStreamingReasoning = "",
                        aiStreamingPhase = "",
                        aiStreamingToolTraces = emptyList()
                    )
                }
            }
        }
    }

    private fun createAiBookDataSource(
        state: ReaderUiState,
        readEndOffset: Int,
        allowSpoiler: Boolean
    ): AiBookDataSource {
        val bookId = state.bookId
        val entity = state.bookEntity
        val isOnlineOrWeb = entity?.originType == BookOriginType.ONLINE.name ||
            entity?.originType == BookOriginType.WEB_ARTICLE.name
        val total = maxOf(
            state.onlineChapters.size,
            state.parsedBook?.spine?.size ?: 0,
            entity?.chapterCount ?: 0,
            state.currentChapterIndex + 1
        )
        return object : AiBookDataSource {
            override val bookId: String = bookId
            override val bookTitle: String = entity?.title.orEmpty()
            override val author: String = entity?.author.orEmpty()
            override val totalChapters: Int = total
            override val currentChapterIndex: Int = state.currentChapterIndex
            override val currentReadOffset: Int = readEndOffset
            override val isOnlineBook: Boolean = isOnlineOrWeb
            override val allowSpoiler: Boolean = allowSpoiler

            override suspend fun getChapterTitles(): List<Pair<Int, String>> {
                if (state.onlineChapters.isNotEmpty()) {
                    return state.onlineChapters.map { it.index to it.title }
                }
                val spine = state.parsedBook?.spine
                if (!spine.isNullOrEmpty()) {
                    return spine.map { it.index to it.title }
                }
                return chapterCacheDao.getCachedSummaries(bookId).map { it.chapterIndex to it.title }
            }

            override suspend fun getCachedChapterIndices(): Set<Int> {
                return if (!isOnlineOrWeb) {
                    (0 until total).toSet()
                } else {
                    chapterCacheDao.getCachedIndices(bookId).toSet()
                }
            }

            override suspend fun readChapterPlainText(chapterIndex: Int): String? {
                if (chapterIndex == state.currentChapterIndex && !state.currentChapterContent?.plainText.isNullOrBlank()) {
                    return state.currentChapterContent.plainText
                }
                chapterCacheProvider(chapterIndex)?.plainText?.takeIf { it.isNotBlank() }?.let { return it }
                return if (isOnlineOrWeb) {
                    // 仅读本地 Room 离线缓存，绝不阻塞去外网抓取
                    chapterCacheDao.getChapter(bookId, chapterIndex)?.plainText?.takeIf { it.isNotBlank() }
                } else {
                    services.epubParser.parseChapter(bookId, chapterIndex).getOrNull()?.plainText?.takeIf { it.isNotBlank() }
                }
            }

            override suspend fun searchCachedChapters(
                query: String,
                fromChapter: Int,
                toChapter: Int,
                maxHits: Int
            ): List<InBookSearchHit> {
                val trimmed = query.trim()
                if (trimmed.isEmpty() || maxHits <= 0) return emptyList()
                val hits = mutableListOf<InBookSearchHit>()
                if (isOnlineOrWeb) {
                    val likePattern = "%" + escapeSqlLike(trimmed) + "%"
                    val slices = chapterCacheDao.searchTextSlices(
                        bookId = bookId,
                        fromChapter = fromChapter,
                        toChapter = toChapter,
                        likePattern = likePattern,
                        limit = (maxHits * 2).coerceAtMost(40)
                    )
                    for (slice in slices) {
                        if (hits.size >= maxHits) break
                        extractHitsFromChapterText(
                            chapterIndex = slice.chapterIndex,
                            chapterTitle = slice.title,
                            text = slice.plainText,
                            query = trimmed,
                            maxPerChapter = 2,
                            remainingBudget = maxHits - hits.size,
                            out = hits
                        )
                    }
                } else {
                    val spine = state.parsedBook?.spine.orEmpty()
                    for (meta in spine) {
                        if (hits.size >= maxHits) break
                        if (meta.index !in fromChapter..toChapter) continue
                        val text = readChapterPlainText(meta.index) ?: continue
                        extractHitsFromChapterText(
                            chapterIndex = meta.index,
                            chapterTitle = meta.title,
                            text = text,
                            query = trimmed,
                            maxPerChapter = 2,
                            remainingBudget = maxHits - hits.size,
                            out = hits
                        )
                    }
                }
                return hits
            }

            override suspend fun getUserHighlights(): List<HighlightEntity> =
                highlightDao.getForBook(bookId)

            override suspend fun getUserBookmarks(): List<BookmarkEntity> =
                bookmarkDao.getForBook(bookId)

            override suspend fun getMemories(): List<BookAiMemoryEntity> =
                bookAiMemoryDao.getForBook(bookId)

            override suspend fun upsertMemory(
                kind: String,
                title: String,
                fromChapter: Int,
                toChapter: Int,
                content: String
            ) {
                val normKind = BookMemoryKind.normalize(kind)
                val existing = if (normKind == BookMemoryKind.ARCHIVE) {
                    bookAiMemoryDao.getByKind(bookId, BookMemoryKind.ARCHIVE).firstOrNull()
                } else {
                    bookAiMemoryDao.findByKindAndTitle(bookId, normKind, title)
                }
                bookAiMemoryDao.upsert(
                    BookAiMemoryEntity(
                        id = existing?.id ?: 0L,
                        bookId = bookId,
                        kind = normKind,
                        title = if (normKind == BookMemoryKind.ARCHIVE) "全书核心档案" else title,
                        fromChapter = if (normKind == BookMemoryKind.ARCHIVE) 0 else fromChapter,
                        toChapter = maxOf(existing?.toChapter ?: 0, toChapter),
                        content = content,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    private fun extractHitsFromChapterText(
        chapterIndex: Int,
        chapterTitle: String,
        text: String,
        query: String,
        maxPerChapter: Int,
        remainingBudget: Int,
        out: MutableList<InBookSearchHit>
    ) {
        if (text.isBlank() || remainingBudget <= 0) return
        val lowerText = text.lowercase()
        val lowerQuery = query.lowercase()
        var from = 0
        var added = 0
        while (added < maxPerChapter && added < remainingBudget) {
            val idx = lowerText.indexOf(lowerQuery, from)
            if (idx < 0) break
            val start = (idx - 90).coerceAtLeast(0)
            val end = (idx + query.length + 130).coerceAtMost(text.length)
            out.add(
                InBookSearchHit(
                    chapterIndex = chapterIndex,
                    chapterTitle = chapterTitle,
                    charOffset = idx,
                    matchLength = query.length,
                    snippet = text.substring(start, end)
                )
            )
            added++
            from = idx + query.length
        }
    }

    private fun escapeSqlLike(raw: String): String =
        raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private fun buildBookMemoryDigest(
        memories: List<BookAiMemoryEntity>,
        maxChapterIndex: Int,
        allowSpoiler: Boolean,
        maxChars: Int
    ): String {
        if (memories.isEmpty()) return ""
        val visible = memories.filter { m ->
            allowSpoiler || m.kind == BookMemoryKind.ARCHIVE || m.toChapter <= maxChapterIndex
        }
        if (visible.isEmpty()) return ""

        val sb = StringBuilder()
        val archive = visible.firstOrNull { it.kind == BookMemoryKind.ARCHIVE }
        if (archive != null) {
            sb.append("【全书核心档案（至第").append(archive.toChapter + 1).append("章）】\n")
            sb.append(archive.content.trim().take(900)).append("\n")
        }
        val notes = visible.filter { it.kind == BookMemoryKind.NOTE }.take(4)
        if (notes.isNotEmpty() && sb.length < maxChars - 140) {
            sb.append("\n【近期随手线索】\n")
            notes.forEach { n ->
                val line = "- ${n.title}：${n.content.replace(Regex("\\s+"), " ").trim().take(120)}\n"
                if (sb.length + line.length <= maxChars) sb.append(line)
            }
        }
        val summaries = visible.filter { it.kind == BookMemoryKind.SUMMARY }
        if (summaries.isNotEmpty() && sb.length < maxChars - 120) {
            val coveredMax = summaries.maxOf { it.toChapter } + 1
            sb.append("\n（另有 ").append(summaries.size).append(" 段前文梗概覆盖至第 ")
                .append(coveredMax).append(" 章，需要细节时可调用 read_book_memory 查看）")
        }
        return sb.toString().trim().take(maxChars)
    }

    /**
     * 手动触发：将尚未总结的已读本地章节按批（默认最多15章）压缩为「分段梗概」并增量融合进「全书核心档案」。
     * 绝不在后台静默触发，由用户自主掌控 API 消耗。
     */
    fun summarizeReadChapters(maxBatchChapters: Int = 15) {
        val state = _uiState.value
        if (state.aiIsSummarizing) return

        val cfg = state.effectiveConfig
        val profiles = AiProfileCodec.decodeProfiles(cfg.aiProfilesJson)
        val profile = AiProfileCodec.resolveActiveProfile(profiles, cfg.aiActiveProfileId)
        if (profile == null || profile.baseUrl.isBlank() || profile.model.isBlank()) {
            _uiState.update { it.copy(aiError = "请先配置 AI 模型后再生成前文总结") }
            return
        }
        if (profile.apiKey.isBlank() && !AiProfileCodec.isLocalEndpoint(profile.baseUrl)) {
            _uiState.update { it.copy(aiError = "当前方案未填写 API Key，请先在配置中补全") }
            return
        }

        val bookId = state.bookId
        val maxReadIdx = state.currentChapterIndex.coerceAtLeast(0)
        val isOnlineOrWeb = state.bookEntity?.originType == BookOriginType.ONLINE.name ||
            state.bookEntity?.originType == BookOriginType.WEB_ARTICLE.name

        _uiState.update {
            it.copy(
                aiIsSummarizing = true,
                aiSummaryProgressText = "正在扫描已读章节…",
                aiError = null
            )
        }

        aiSummaryJob = scope.launch {
            try {
                val existingMemories = withContext(Dispatchers.IO) { bookAiMemoryDao.getForBook(bookId) }
                val existingArchive = existingMemories.firstOrNull { it.kind == BookMemoryKind.ARCHIVE }
                val coveredRanges = existingMemories
                    .filter { it.kind == BookMemoryKind.SUMMARY }
                    .map { it.fromChapter..it.toChapter }

                fun isCovered(idx: Int): Boolean = coveredRanges.any { idx in it }

                val chaptersToProcess = withContext(Dispatchers.IO) {
                    val result = mutableListOf<Triple<Int, String, String>>()
                    if (isOnlineOrWeb) {
                        val cachedSlices = chapterCacheDao.getTextSlicesInRange(bookId, 0, maxReadIdx)
                        for (s in cachedSlices) {
                            if (isCovered(s.chapterIndex)) continue
                            if (s.plainText.isBlank()) continue
                            result.add(Triple(s.chapterIndex, s.title, s.plainText))
                            if (result.size >= maxBatchChapters) break
                        }
                    } else {
                        val spine = state.parsedBook?.spine.orEmpty()
                        for (meta in spine) {
                            if (meta.index > maxReadIdx) break
                            if (isCovered(meta.index)) continue
                            val text = services.epubParser.parseChapter(bookId, meta.index)
                                .getOrNull()?.plainText.orEmpty()
                            if (text.isBlank()) continue
                            result.add(Triple(meta.index, meta.title, text))
                            if (result.size >= maxBatchChapters) break
                        }
                    }
                    result
                }

                if (chaptersToProcess.isEmpty()) {
                    val hint = if (isOnlineOrWeb) {
                        "第 1–${maxReadIdx + 1} 章里所有已缓存章节均已总结（未缓存章节请先离线缓存）"
                    } else {
                        "已读的第 1–${maxReadIdx + 1} 章均已完成前文总结"
                    }
                    _uiState.update { it.copy(toastMessage = hint) }
                    return@launch
                }

                val fromIdx = chaptersToProcess.first().first
                val toIdx = chaptersToProcess.last().first
                _uiState.update {
                    it.copy(
                        aiSummaryProgressText = "正在总结第 ${fromIdx + 1}–${toIdx + 1} 章（共 ${chaptersToProcess.size} 章）…"
                    )
                }

                val messages = AiBookToolbox.buildBatchSummaryMessages(
                    bookTitle = state.bookEntity?.title.orEmpty(),
                    author = state.bookEntity?.author.orEmpty(),
                    existingArchive = existingArchive?.content.orEmpty(),
                    chapters = chaptersToProcess
                )

                val outputBuf = StringBuilder()
                services.aiClient.streamChat(
                    profile = profile,
                    messages = messages,
                    tools = null,
                    maxTokensOverride = maxOf(profile.maxTokens, 2000).coerceAtMost(4096)
                ).collect { delta ->
                    if (delta.contentDelta.isNotEmpty()) outputBuf.append(delta.contentDelta)
                }

                val rawOutput = outputBuf.toString().trim()
                if (rawOutput.isEmpty()) {
                    _uiState.update { it.copy(aiError = "总结返回为空，请稍后重试") }
                    return@launch
                }

                val draft = AiBookToolbox.parseBatchSummaryResponse(
                    raw = rawOutput,
                    fromChapter1 = fromIdx + 1,
                    toChapter1 = toIdx + 1,
                    existingArchive = existingArchive?.content.orEmpty()
                )

                val expectedSpan = (toIdx - fromIdx + 1).coerceAtLeast(1)
                val hasUncachedGaps = chaptersToProcess.size < expectedSpan
                val displaySegTitle = if (hasUncachedGaps) {
                    "${draft.segmentTitle}（覆盖已缓存 ${chaptersToProcess.size}/$expectedSpan 章）"
                } else {
                    draft.segmentTitle
                }
                withContext(Dispatchers.IO) {
                    val existingSeg = bookAiMemoryDao.findByKindAndTitle(
                        bookId = bookId,
                        kind = BookMemoryKind.SUMMARY,
                        title = displaySegTitle
                    )
                    bookAiMemoryDao.upsert(
                        BookAiMemoryEntity(
                            id = existingSeg?.id ?: 0L,
                            bookId = bookId,
                            kind = BookMemoryKind.SUMMARY,
                            title = displaySegTitle,
                            fromChapter = fromIdx,
                            toChapter = toIdx,
                            content = draft.segmentSummary,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    bookAiMemoryDao.upsert(
                        BookAiMemoryEntity(
                            id = existingArchive?.id ?: 0L,
                            bookId = bookId,
                            kind = BookMemoryKind.ARCHIVE,
                            title = "全书核心档案",
                            fromChapter = 0,
                            toChapter = maxOf(existingArchive?.toChapter ?: 0, toIdx),
                            content = draft.updatedArchive,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }

                val summaryDoneToast = if (hasUncachedGaps) {
                    "已完成第 ${fromIdx + 1}–${toIdx + 1} 章里 ${chaptersToProcess.size} 个已缓存章节的总结"
                } else {
                    "已完成第 ${fromIdx + 1}–${toIdx + 1} 章总结并更新全书档案"
                }
                _uiState.update {
                    it.copy(toastMessage = summaryDoneToast)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.update { it.copy(aiError = "总结前文失败：${t.message ?: "网络异常"}") }
            } finally {
                _uiState.update {
                    it.copy(
                        aiIsSummarizing = false,
                        aiSummaryProgressText = ""
                    )
                }
            }
        }
    }

    fun stopAiSummarizing() {
        aiSummaryJob?.cancel()
        aiSummaryJob = null
        _uiState.update {
            it.copy(
                aiIsSummarizing = false,
                aiSummaryProgressText = "",
                toastMessage = "已停止前文总结"
            )
        }
    }

    fun saveManualBookMemory(
        id: Long?,
        kind: String,
        title: String,
        content: String,
        fromChapter: Int,
        toChapter: Int
    ) {
        val state = _uiState.value
        val cleanTitle = title.trim()
        val cleanContent = content.trim()
        if (state.bookId.isBlank() || cleanTitle.isEmpty() || cleanContent.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val normKind = BookMemoryKind.normalize(kind)
            bookAiMemoryDao.upsert(
                BookAiMemoryEntity(
                    id = id ?: 0L,
                    bookId = state.bookId,
                    kind = normKind,
                    title = cleanTitle.take(48),
                    fromChapter = fromChapter.coerceAtLeast(0),
                    toChapter = toChapter.coerceAtLeast(fromChapter.coerceAtLeast(0)),
                    content = cleanContent.take(2400),
                    updatedAt = System.currentTimeMillis()
                )
            )
            _uiState.update { it.copy(toastMessage = "已保存本书档案") }
        }
    }

    fun deleteBookMemory(id: Long) {
        scope.launch(Dispatchers.IO) {
            bookAiMemoryDao.deleteById(id)
        }
    }

    fun clearBookMemories() {
        val bookId = _uiState.value.bookId
        if (bookId.isBlank()) return
        scope.launch(Dispatchers.IO) {
            bookAiMemoryDao.deleteForBook(bookId)
        }
        _uiState.update { it.copy(toastMessage = "已清空本书 AI 档案与前文总结") }
    }

    private suspend fun searchLocalRecallSnippets(
        bookId: String,
        isOnline: Boolean,
        keywords: List<String>,
        maxChapterIndex: Int
    ): List<RecallSnippet> {
        if (keywords.isEmpty()) return emptyList()
        val picked = mutableListOf<RecallSnippet>()
        val seenKeys = mutableSetOf<String>()

        for (kw in keywords) {
            if (picked.size >= AiContextBuilder.MAX_RECALL_SNIPPETS) break
            val hits = if (isOnline) {
                chapterCacheDao.getChaptersForBook(bookId)
                    .filter { it.chapterIndex <= maxChapterIndex }
                    .flatMap { ch ->
                        val found = mutableListOf<InBookSearchHit>()
                        val idx = ch.plainText.indexOf(kw, ignoreCase = true)
                        if (idx >= 0) {
                            val start = (idx - 42).coerceAtLeast(0)
                            val end = (idx + kw.length + 80).coerceAtMost(ch.plainText.length)
                            found.add(
                                InBookSearchHit(
                                    chapterIndex = ch.chapterIndex,
                                    chapterTitle = ch.title,
                                    charOffset = idx,
                                    matchLength = kw.length,
                                    snippet = ch.plainText.substring(start, end)
                                )
                            )
                        }
                        found
                    }
            } else {
                services.epubParser.searchInBook(bookId, kw, 24)
                    .filter { it.chapterIndex <= maxChapterIndex }
            }

            if (hits.isEmpty()) continue
            val candidates = if (hits.size == 1) listOf(hits.first()) else listOf(hits.first(), hits.last())
            for (h in candidates) {
                if (picked.size >= AiContextBuilder.MAX_RECALL_SNIPPETS) break
                val dedupKey = "${h.chapterIndex}:${h.charOffset / 40}"
                if (seenKeys.add(dedupKey)) {
                    picked.add(
                        RecallSnippet(
                            chapterIndex = h.chapterIndex,
                            chapterTitle = h.chapterTitle,
                            snippet = AiContextBuilder.formatRecallSnippet(h.snippet)
                        )
                    )
                }
            }
        }
        return picked
    }

    private fun extractPagePlainText(page: PageModel): String {
        val sb = StringBuilder()
        page.columns.forEach { col ->
            col.elements.forEach { el ->
                if (el is PageElement.TextRun) {
                    val t = el.text.trim()
                    if (t.isNotEmpty()) sb.append(t).append('\n')
                }
            }
        }
        return sb.toString().trim()
    }

    fun saveAiReplyAsNote(message: AiChatMessageEntity) {
        val state = _uiState.value
        val snippet = message.quoteText.trim().ifBlank { "AI 伴读笔记" }
        val chLen = state.currentChapterContent?.plainText?.length ?: 0
        val safeStart = message.charOffset.coerceIn(0, chLen.coerceAtLeast(0))
        val safeEnd = (safeStart + snippet.length).coerceIn(safeStart, maxOf(safeStart, chLen))
        scope.launch {
            highlightDao.insert(
                HighlightEntity(
                    bookId = state.bookId,
                    chapterIndex = message.chapterIndex,
                    chapterTitle = message.chapterTitle.ifBlank { "第 ${message.chapterIndex + 1} 章" },
                    startOffset = safeStart,
                    endOffset = safeEnd,
                    selectedText = snippet.take(160),
                    note = message.content,
                    colorHex = ReaderThemes.HighlightColors.getOrElse(1) { ReaderThemes.HighlightColors.first() }.second
                )
            )
            _uiState.update { it.copy(toastMessage = "已转存为本书笔记") }
        }
    }

    fun deleteAiMessage(id: Long) {
        scope.launch(Dispatchers.IO) {
            val allForBook = _uiState.value.aiMessages
            val target = allForBook.firstOrNull { it.id == id }
            if (target != null) {
                val book = services.container.database.bookDao().getById(target.bookId)
                val syncKey = book?.syncKey?.takeIf { it.isNotBlank() }
                    ?: book?.let { com.luminaread.app.core.sync.BookFingerprintMatcher.computeForBook(it) }
                if (!syncKey.isNullOrBlank()) {
                    val entityKey = com.luminaread.app.core.sync.BookFingerprintMatcher.aiMessageKey(
                        syncKey, target.topicId, target.role, target.createdAt, target.content
                    )
                    services.syncEngine.recordDeletionTombstone(
                        com.luminaread.app.core.sync.SyncEntityTypes.AI_MESSAGE,
                        entityKey
                    )
                }
            }
            aiChatDao.deleteById(id)
        }
    }

    fun clearBookAiHistory() {
        stopAiStreaming()
        val bookId = _uiState.value.bookId
        if (bookId.isBlank()) return
        scope.launch(Dispatchers.IO) {
            val existing = aiChatDao.getForBook(bookId)
            val book = services.container.database.bookDao().getById(bookId)
            val syncKey = book?.syncKey?.takeIf { it.isNotBlank() }
                ?: book?.let { com.luminaread.app.core.sync.BookFingerprintMatcher.computeForBook(it) }
            if (!syncKey.isNullOrBlank()) {
                existing.forEach { msg ->
                    val entityKey = com.luminaread.app.core.sync.BookFingerprintMatcher.aiMessageKey(
                        syncKey, msg.topicId, msg.role, msg.createdAt, msg.content
                    )
                    services.syncEngine.recordDeletionTombstone(
                        com.luminaread.app.core.sync.SyncEntityTypes.AI_MESSAGE,
                        entityKey
                    )
                }
            }
            aiChatDao.deleteForBook(bookId)
        }
        _uiState.update {
            it.copy(
                aiCurrentTopicId = 1L,
                aiError = null,
                aiLastRecallCount = 0,
                toastMessage = "已清空本书 AI 对话"
            )
        }
    }
}
