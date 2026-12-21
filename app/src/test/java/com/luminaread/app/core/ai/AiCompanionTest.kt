package com.luminaread.app.core.ai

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
}
