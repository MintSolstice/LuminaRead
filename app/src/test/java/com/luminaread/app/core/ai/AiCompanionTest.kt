package com.luminaread.app.core.ai

import com.luminaread.app.core.model.InBookSearchHit
import com.luminaread.app.data.db.BookAiMemoryEntity
import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.HighlightEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiCompanionTest {

    @Test
    fun `normalizeChatCompletionsUrl handles trailing slashes and full endpoints`() {
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://api.deepseek.com/v1")
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("  https://api.deepseek.com/v1/  ")
        )
        assertEquals(
            "https://example.com/v1/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://example.com/v1/chat/completions")
        )
        assertEquals(
            "https://ark.cn-beijing.volces.com/api/v3/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://ark.cn-beijing.volces.com/api/v3")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            OpenAiCompatibleClient.normalizeChatCompletionsUrl("https://generativelanguage.googleapis.com/v1beta/openai")
        )
        assertEquals("", OpenAiCompatibleClient.normalizeChatCompletionsUrl("   "))
    }

    @Test
    fun `normalizeModelsUrl strips chat completions suffix cleanly`() {
        assertEquals(
            "https://api.siliconflow.cn/v1/models",
            OpenAiCompatibleClient.normalizeModelsUrl("https://api.siliconflow.cn/v1")
        )
        assertEquals(
            "https://api.siliconflow.cn/v1/models",
            OpenAiCompatibleClient.normalizeModelsUrl("https://api.siliconflow.cn/v1/chat/completions")
        )
        assertEquals(
            "http://127.0.0.1:11434/v1/models",
            OpenAiCompatibleClient.normalizeModelsUrl("http://127.0.0.1:11434/v1/models/")
        )
    }

    @Test
    fun `AiProfileCodec round-trips profiles and tolerates unknown fields`() {
        val sample = listOf(
            AiProviderProfile(
                id = "p1",
                name = "DeepSeek 主力",
                presetId = "deepseek",
                baseUrl = "https://api.deepseek.com/v1",
                apiKey = "sk-test-placeholder",
                model = "deepseek-chat",
                temperature = 0.6f
            ),
            AiProviderProfile(
                id = "p2",
                name = "Ollama 本地",
                presetId = "custom",
                baseUrl = "http://127.0.0.1:11434/v1",
                apiKey = "",
                model = "qwen2.5:7b"
            )
        )
        val encoded = AiProfileCodec.encodeProfiles(sample)
        val decoded = AiProfileCodec.decodeProfiles(encoded)
        assertEquals(2, decoded.size)
        assertEquals("p1", decoded[0].id)
        assertEquals("qwen2.5:7b", decoded[1].model)

        assertEquals("p2", AiProfileCodec.resolveActiveProfile(decoded, "p2")?.id)
        assertEquals("p1", AiProfileCodec.resolveActiveProfile(decoded, "missing")?.id)
        assertNull(AiProfileCodec.resolveActiveProfile(emptyList(), "p1"))

        val legacyJson = """[{"id":"old","name":"Old","baseUrl":"https://x.test/v1","extraField":123}]"""
        val parsedLegacy = AiProfileCodec.decodeProfiles(legacyJson)
        assertEquals(1, parsedLegacy.size)
        assertEquals("old", parsedLegacy.first().id)

        assertTrue(AiProfileCodec.isLocalEndpoint("http://127.0.0.1:11434/v1"))
        assertTrue(AiProfileCodec.isLocalEndpoint("http://localhost:8080/v1"))
        assertFalse(AiProfileCodec.isLocalEndpoint("https://api.deepseek.com/v1"))
    }

    @Test
    fun `SSE delta parser extracts content and reasoning_content`() {
        val normal = OpenAiCompatibleClient.parseSseDelta(
            """{"choices":[{"delta":{"content":"你好书友"}}]}"""
        )
        assertNotNull(normal)
        assertEquals("你好书友", normal!!.contentDelta)
        assertEquals("", normal.reasoningDelta)

        val reasoning = OpenAiCompatibleClient.parseSseDelta(
            """{"choices":[{"delta":{"reasoning_content":"先分析人物关系"}}]}"""
        )
        assertNotNull(reasoning)
        assertEquals("先分析人物关系", reasoning!!.reasoningDelta)

        val models = OpenAiCompatibleClient.parseModelsResponse(
            """{"data":[{"id":"z-model"},{"id":"a-model"},{"id":"a-model"}]}"""
        )
        assertEquals(listOf("a-model", "z-model"), models)
    }

    @Test
    fun `AiContextBuilder bounds selection, chapter, and 3-chapter scopes safely`() {
        val longChapter = "甲".repeat(5000) + "关键段落" + "乙".repeat(5000)
        val sel = AiContextBuilder.buildSelectionSnippet(longChapter, 5000, 5004, windowChars = 400)
        assertTrue(sel.contains("关键段落"))
        assertTrue(sel.length <= AiContextBuilder.MAX_SELECTION_CONTEXT_CHARS)

        val chContext = AiContextBuilder.buildScopedReadingContext(
            scope = AiContextScope.CURRENT_CHAPTER,
            currentPageText = "",
            currentChapterText = longChapter,
            readEndOffset = longChapter.length
        )
        assertTrue(chContext.length <= AiContextScope.CURRENT_CHAPTER.maxChars)
        assertTrue(chContext.contains("…"))

        val threeCh = AiContextBuilder.buildScopedReadingContext(
            scope = AiContextScope.RECENT_3_CHAPTERS,
            currentPageText = "",
            currentChapterText = "今".repeat(4000),
            readEndOffset = 4000,
            previousChapters = listOf("第一章" to "旧".repeat(2500), "第二章" to "往".repeat(2500))
        )
        assertTrue(threeCh.length <= AiContextScope.RECENT_3_CHAPTERS.maxChars)
    }

    @Test
    fun `AiContextBuilder extracts recall keywords and trims history turns`() {
        val keywords = AiContextBuilder.extractRecallKeywords("请问「陈平安」和「齐静春」之前在哪一章见面？")
        assertTrue(keywords.contains("陈平安"))
        assertTrue(keywords.contains("齐静春"))
        assertTrue(keywords.size <= AiContextBuilder.MAX_RECALL_SNIPPETS)

        val history = (1..20).map { i ->
            AiRequestMessage(role = if (i % 2 == 1) "user" else "assistant", content = "m$i")
        }
        val built = AiContextBuilder.buildChatMessages(
            bookTitle = "剑来",
            author = "烽火戏诸侯",
            chapterTitle = "第一章 惊蛰",
            persona = AiPersona.WARM_FRIEND,
            customSystemPrompt = "",
            scopedContext = "正文片段",
            quoteText = "莫愁前路无知己",
            historyMessages = history,
            maxHistoryTurns = 6,
            userQuestion = "解析一下",
            recallSnippets = listOf(
                RecallSnippet(0, "第一章", "陈平安走在泥瓶巷中。")
            )
        )
        // system + 12 history messages (6 turns) + 1 user message = 14
        assertEquals(14, built.messages.size)
        assertEquals("system", built.messages.first().role)
        assertTrue(built.messages.first().content.contains("温柔"))
        assertTrue(built.messages.first().content.contains("本地检索到的前文回忆片段"))
        assertEquals(1, built.recallCount)
        assertTrue(built.messages.last().content.contains("莫愁前路无知己"))
    }

    @Test
    fun `presets reflect 2026-12 models and payload respects thinking and Gemini params`() {
        assertEquals("deepseek-flash", AiProviderPresets.findById("deepseek").defaultModel)
        assertEquals("deepseek-ai/DeepSeek-V4.1-Flash", AiProviderPresets.findById("siliconflow").defaultModel)
        assertEquals("qwen-plus", AiProviderPresets.findById("dashscope").defaultModel)
        assertEquals("doubao-seed-evolving", AiProviderPresets.findById("ark").defaultModel)
        assertEquals("gemini-3.8-flash", AiProviderPresets.findById("gemini").defaultModel)

        val msgs = listOf(AiRequestMessage("user", "hi"))

        val standardPayload = OpenAiCompatibleClient.buildChatPayloadJson(
            AiProviderProfile(id = "1", name = "ds", baseUrl = "https://api.deepseek.com/v1", model = "deepseek-flash", temperature = 0.7f, thinkingMode = "AUTO"),
            msgs,
            stream = true
        )
        assertTrue(standardPayload.contains("\"temperature\":0.7"))
        assertFalse(standardPayload.contains("\"thinking\""))

        val disabledPayload = OpenAiCompatibleClient.buildChatPayloadJson(
            AiProviderProfile(id = "2", name = "ds", baseUrl = "https://api.deepseek.com/v1", model = "deepseek-flash", temperature = 0.7f, thinkingMode = "DISABLED"),
            msgs,
            stream = true
        )
        assertTrue(disabledPayload.contains("\"thinking\":{\"type\":\"disabled\"}"))
        assertTrue(disabledPayload.contains("\"temperature\":0.7"))

        val enabledPayload = OpenAiCompatibleClient.buildChatPayloadJson(
            AiProviderProfile(id = "3", name = "ds", baseUrl = "https://api.deepseek.com/v1", model = "deepseek-flash", temperature = 0.7f, thinkingMode = "ENABLED"),
            msgs,
            stream = true
        )
        assertTrue(enabledPayload.contains("\"thinking\":{\"type\":\"enabled\"}"))
        assertFalse(enabledPayload.contains("\"temperature\""))

        val geminiPayload = OpenAiCompatibleClient.buildChatPayloadJson(
            AiProviderProfile(id = "4", name = "gm", baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai", model = "gemini-3.8-flash", temperature = 0.7f, thinkingMode = "AUTO"),
            msgs,
            stream = false
        )
        assertFalse(geminiPayload.contains("\"temperature\""))

        val gemini4Payload = OpenAiCompatibleClient.buildChatPayloadJson(
            AiProviderProfile(id = "5", name = "gm4", baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai", model = "gemini-4-argon", temperature = 0.7f, thinkingMode = "AUTO"),
            msgs,
            stream = false
        )
        assertFalse(gemini4Payload.contains("\"temperature\""))
    }

    @Test
    fun `OpenAI payload serializes tools, tool_calls, and tool responses and parses SSE deltas`() {
        val profile = AiProviderProfile(
            id = "p1",
            name = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            model = "deepseek-flash"
        )
        val messages = listOf(
            AiRequestMessage("user", "林清山之前干了啥？"),
            AiRequestMessage(
                role = "assistant",
                content = "",
                toolCalls = listOf(
                    AiToolCall("call_1", AiBookToolbox.TOOL_SEARCH_TEXT, """{"queries":["林清山"]}""")
                )
            ),
            AiRequestMessage(
                role = "tool",
                content = "第5章命中1处",
                toolCallId = "call_1",
                toolName = AiBookToolbox.TOOL_SEARCH_TEXT
            )
        )
        val payload = OpenAiCompatibleClient.buildChatPayloadJson(
            profile = profile,
            messages = messages,
            stream = true,
            tools = AiBookToolbox.buildOpenAiToolsJson()
        )
        assertTrue(payload.contains("\"tools\""))
        assertTrue(payload.contains("\"tool_choice\":\"auto\""))
        assertTrue(payload.contains("\"tool_calls\""))
        assertTrue(payload.contains("\"tool_call_id\":\"call_1\""))

        val acc = AiToolCallAccumulator()
        val d1 = OpenAiCompatibleClient.parseSseDelta(
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_abc","function":{"name":"read_chapter","arguments":"{\"chapter_"}}]}}]}"""
        )
        val d2 = OpenAiCompatibleClient.parseSseDelta(
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"number\":12}"}}]}}]}"""
        )
        assertNotNull(d1)
        assertNotNull(d2)
        acc.append(d1!!.toolCallDeltas)
        acc.append(d2!!.toolCallDeltas)
        assertTrue(acc.hasToolCalls())
        val calls = acc.buildCalls()
        assertEquals(1, calls.size)
        assertEquals("call_abc", calls.first().id)
        assertEquals("read_chapter", calls.first().name)
        assertEquals("""{"chapter_number":12}""", calls.first().argumentsJson)

        assertTrue(OpenAiCompatibleClient.isUnsupportedToolsError("HTTP 400: This model does not support tools"))
        assertFalse(OpenAiCompatibleClient.isUnsupportedToolsError("HTTP 429: rate limit exceeded"))
    }

    @Test
    fun `AiBookToolbox enforces hard anti-spoiler boundaries and offline cache policy`() = runBlocking {
        val chapters = listOf(
            0 to ("第一章 启程" to "主角虞寻在小镇苏醒，第一次听说灵清山副本的传闻。"),
            1 to ("第二章 试炼" to ""), // 未缓存章节
            2 to ("第三章 交易" to "前半段已读：虞寻用银币换到治疗药。后半段未读剧透：最终BOSS竟是幕后黑手！"),
            3 to ("第四章 反转" to "重大剧透：灵清山主其实是卧底。")
        )
        val memoryStore = mutableListOf<BookAiMemoryEntity>()

        fun makeSource(allowSpoiler: Boolean) = object : AiBookDataSource {
            override val bookId = "b1"
            override val bookTitle = "测试长篇"
            override val author = "测试作者"
            override val totalChapters = chapters.size
            override val currentChapterIndex = 2
            override val currentReadOffset = 20 // 仅读到第三章前20字，不含“后半段未读剧透”
            override val isOnlineBook = true
            override val allowSpoiler = allowSpoiler
            override suspend fun getChapterTitles() = chapters.map { it.first to it.second.first }
            override suspend fun getCachedChapterIndices() = setOf(0, 2, 3)
            override suspend fun readChapterPlainText(chapterIndex: Int) =
                chapters.firstOrNull { it.first == chapterIndex }?.second?.second?.takeIf { it.isNotBlank() }

            override suspend fun searchCachedChapters(
                query: String,
                fromChapter: Int,
                toChapter: Int,
                maxHits: Int
            ): List<InBookSearchHit> = buildList {
                for ((idx, pair) in chapters) {
                    if (idx !in fromChapter..toChapter) continue
                    val text = pair.second
                    val pos = text.indexOf(query)
                    if (pos >= 0) {
                        add(InBookSearchHit(idx, pair.first, pos, query.length, text))
                    }
                }
            }

            override suspend fun getUserHighlights() = listOf(
                HighlightEntity(1, "b1", 0, "第一章 启程", 0, 5, "主角虞寻", "初始主角"),
                HighlightEntity(2, "b1", 3, "第四章 反转", 0, 5, "卧底", "未读章节笔记")
            )

            override suspend fun getUserBookmarks() = emptyList<BookmarkEntity>()
            override suspend fun getMemories() = memoryStore.toList()
            override suspend fun upsertMemory(
                kind: String,
                title: String,
                fromChapter: Int,
                toChapter: Int,
                content: String
            ) {
                memoryStore.removeAll { it.kind == kind && it.title == title }
                memoryStore.add(BookAiMemoryEntity(memoryStore.size + 1L, bookId, kind, title, fromChapter, toChapter, content))
            }
        }

        // 1. 严格防剧透模式
        val strictBox = AiBookToolbox(makeSource(allowSpoiler = false))
        val tocRes = strictBox.execute(AiToolCall("1", AiBookToolbox.TOOL_GET_TOC, "{}"))
        assertTrue(tocRes.outputText.contains("第一章"))
        assertTrue(tocRes.outputText.contains("第三章"))
        assertFalse(tocRes.outputText.contains("第四章"))

        val blockedCh4 = strictBox.execute(AiToolCall("2", AiBookToolbox.TOOL_READ_CHAPTER, """{"chapter_number":4}"""))
        assertTrue(blockedCh4.outputText.contains("防剧透拦截"))
        assertFalse(blockedCh4.outputText.contains("卧底"))

        val ch3Read = strictBox.execute(AiToolCall("3", AiBookToolbox.TOOL_READ_CHAPTER, """{"chapter_number":3}"""))
        assertTrue(ch3Read.outputText.contains("前半段已读"))
        assertFalse(ch3Read.outputText.contains("最终BOSS"))

        val uncachedCh2 = strictBox.execute(AiToolCall("4", AiBookToolbox.TOOL_READ_CHAPTER, """{"chapter_number":2}"""))
        assertTrue(uncachedCh2.outputText.contains("尚未离线缓存"))

        val searchStrict = strictBox.execute(
            AiToolCall("5", AiBookToolbox.TOOL_SEARCH_TEXT, """{"queries":["灵清山","最终BOSS"]}""")
        )
        assertTrue(searchStrict.outputText.contains("第1章"))
        assertFalse(searchStrict.outputText.contains("幕后黑手"))
        assertFalse(searchStrict.outputText.contains("第3章"))
        assertTrue(searchStrict.outputText.contains("尚未离线缓存"))

        val notesStrict = strictBox.execute(AiToolCall("6", AiBookToolbox.TOOL_READ_NOTES, "{}"))
        assertTrue(notesStrict.outputText.contains("初始主角"))
        assertFalse(notesStrict.outputText.contains("未读章节笔记"))

        val saveMem = strictBox.execute(
            AiToolCall(
                "7",
                AiBookToolbox.TOOL_SAVE_MEMORY,
                """{"kind":"NOTE","title":"角色：虞寻","content":"主角，在第1章小镇苏醒。","from_chapter":1,"to_chapter":3}"""
            )
        )
        assertFalse(saveMem.trace.isError)
        val readMem = strictBox.execute(AiToolCall("8", AiBookToolbox.TOOL_READ_MEMORY, "{}"))
        assertTrue(readMem.outputText.contains("角色：虞寻"))

        // 2. 解锁全书模式后可以读第4章
        val unlockedBox = AiBookToolbox(makeSource(allowSpoiler = true))
        val ch4Ok = unlockedBox.execute(AiToolCall("9", AiBookToolbox.TOOL_READ_CHAPTER, """{"chapter_number":4}"""))
        assertTrue(ch4Ok.outputText.contains("卧底"))
    }

    @Test
    fun `fallback tool_call protocol, batch summary parser, and trace codec work reliably`() {
        val rawFallback = """
            我先去查查目录和原文。
            <tool_call>{"name":"get_book_toc","arguments":{"from_chapter":1,"to_chapter":30}}</tool_call>
            <tool_call>{"name":"search_book_text","arguments":{"queries":["齐静春"]}}</tool_call>
        """.trimIndent()
        val parsed = AiBookToolbox.parsePromptFallbackToolCalls(rawFallback)
        assertEquals(2, parsed.size)
        assertEquals("get_book_toc", parsed[0].name)
        assertEquals("search_book_text", parsed[1].name)
        assertEquals("我先去查查目录和原文。", AiBookToolbox.stripFallbackToolCallTags(rawFallback))

        val draft = AiBookToolbox.parseBatchSummaryResponse(
            raw = "<segment_summary>第1-15章主线推进。</segment_summary>\n<book_archive>【核心人物】主角升级</book_archive>",
            fromChapter1 = 1,
            toChapter1 = 15,
            existingArchive = ""
        )
        assertEquals("第 1–15 章梗概", draft.segmentTitle)
        assertEquals("第1-15章主线推进。", draft.segmentSummary)
        assertEquals("【核心人物】主角升级", draft.updatedArchive)

        val traces = listOf(
            AiToolTraceItem("get_book_toc", "翻目录 第1-30章", "共30章", false, 8L),
            AiToolTraceItem("read_chapter", "精读第12章（1800字）", "第十二章", false, 15L)
        )
        val encoded = AiToolTraceCodec.encode(traces)
        val decoded = AiToolTraceCodec.decode(encoded)
        assertEquals(traces, decoded)
    }
}
