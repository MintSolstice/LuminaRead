package com.luminaread.app.core.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsEngineTest {

    @Test
    fun `SentenceSplitter preserves exact char offsets and skips blank symbol lines`() {
        val text = "第一句在这里。\n---\n  “第二句！”还有第三句吗？\n\nDr. Smith went home. Next line!"
        val sentences = SentenceSplitter.split(text)

        assertTrue(sentences.size >= 4)
        for (s in sentences) {
            assertEquals(s.text, text.substring(s.startOffset, s.endOffset))
        }
        assertTrue(sentences.none { it.text.contains("---") })
        assertEquals("第一句在这里。", sentences[0].text)
        assertEquals("“第二句！”", sentences[1].text)
        assertEquals("还有第三句吗？", sentences[2].text)
        assertEquals("Dr. Smith went home.", sentences[3].text)
        assertEquals("Next line!", sentences[4].text)
    }

    @Test
    fun `SentenceSplitter splits overlong text cleanly under maxLen while preserving offsets`() {
        val longClause = "春风拂面而来，" + "山间的溪水潺潺流淌着，" .repeat(12) + "令人心旷神怡。"
        val sentences = SentenceSplitter.split(longClause, maxLen = 60)

        assertTrue(sentences.size >= 3)
        for (s in sentences) {
            assertTrue("Expected <= 60 chars, got ${s.text.length}", s.text.length <= 60)
            assertEquals(s.text, longClause.substring(s.startOffset, s.endOffset))
        }
    }

    @Test
    fun `EdgeNeuralTtsClient escapes XML, formats prosody, and matches v2 Sec-MS-GEC golden vector`() {
        val escaped = EdgeNeuralTtsClient.escapeXml("a < b & c > d \"e\" 'f'")
        assertEquals("a &lt; b &amp; c &gt; d &quot;e&quot; &apos;f&apos;", escaped)

        val ssml = EdgeNeuralTtsClient.buildSsml(
            text = "A & B",
            voice = "zh-CN-YunxiNeural",
            rate = 1.25f,
            pitch = 0.9f
        )
        assertTrue(ssml.contains("name='zh-CN-YunxiNeural'"))
        assertTrue(ssml.contains("rate='+25%'"))
        assertTrue(ssml.contains("pitch='-5Hz'"))
        assertTrue(ssml.contains("A &amp; B"))

        // Golden vector computed directly from edge_tts 7.4.2 DRM.generate_sec_ms_gec_v2(1700000000)
        assertEquals(
            "2CD23A2CA0B2595A-F3C846C370E05F9CC83ACC5F995C5F5D87A4D0F14CE8936A0F902E64099E38A2",
            EdgeNeuralTtsClient.generateSecMsGecV2(1_700_000_000L)
        )
    }

    @Test
    fun `CustomHttpTtsClient renders JSON, URL, and header templates safely`() {
        val profile = CustomTtsProfile.openAiTemplate(
            apiKey = "sk-test-123",
            model = "tts-1-hd",
            voice = "nova"
        )
        val body = CustomHttpTtsClient.renderTemplate(
            template = profile.bodyTemplate,
            text = "他说：\"你好\"\n世界",
            profile = profile,
            rate = 1.15f,
            pitch = 1.0f
        )
        assertTrue(body.contains("\"model\":\"tts-1-hd\""))
        assertTrue(body.contains("\"voice\":\"nova\""))
        assertTrue(body.contains("\"speed\":1.15"))
        assertTrue(body.contains("\\\"你好\\\"\\n世界"))

        val url = CustomHttpTtsClient.renderTemplate(
            template = "https://example.com/tts?text={{urlEncodedText}}&key={{apiKey}}",
            text = "你好 世界",
            profile = profile
        )
        assertTrue(url.contains("key=sk-test-123"))
        assertTrue(url.contains("%E4%BD%A0%E5%A5%BD"))
    }

    @Test
    fun `CustomTtsProfile parses Legado HttpTTS JSON format`() {
        val legadoJson = """
            [
              {
                "id": 1001,
                "name": "示例微软转发",
                "url": "https://tts.example.com/api,{\"method\":\"POST\",\"body\":\"text={{speakText}}&speed={{speakSpeed}}\"}"
              },
              {
                "name": "简单GET接口",
                "url": "https://tts.example.org/say?t={{java.encodeURI(speakText)}}"
              }
            ]
        """.trimIndent()

        val profiles = CustomTtsProfile.parseLegadoHttpTtsJson(legadoJson)
        assertEquals(2, profiles.size)
        assertEquals("POST", profiles[0].method)
        assertEquals("https://tts.example.com/api", profiles[0].endpointUrl)
        assertEquals("text={{text}}&speed={{speed}}", profiles[0].bodyTemplate)
        assertEquals("GET", profiles[1].method)
        assertEquals("https://tts.example.org/say?t={{urlEncodedText}}", profiles[1].endpointUrl)
    }

    @Test
    fun `EdgeVoicePresets contains 13 curated voices with HsiaoYu multilingual and 3 role presets`() {
        assertEquals(13, EdgeVoicePresets.size)
        assertEquals("zh-CN-YunxiNeural", EdgeVoicePresets.first().shortName)
        assertTrue(EdgeVoicePresets.any { it.shortName == "zh-CN-YunyangNeural" })
        assertTrue(EdgeVoicePresets.any { it.shortName == "zh-TW-HsiaoChenNeural" })
        assertTrue(EdgeVoicePresets.any { it.shortName == "zh-TW-HsiaoYuNeural" })
        assertTrue(EdgeVoicePresets.any { it.shortName == "en-US-AvaMultilingualNeural" })
        assertTrue(EdgeVoicePresets.any { it.shortName == "en-US-AndrewMultilingualNeural" })
        assertEquals(3, EdgeRolePresets.size)
        assertEquals(3, ExternalTtsPresetTemplates.size)
        assertTrue(ExternalTtsPresetTemplates.all { it.endpointUrl.startsWith("https://") && it.defaultModel.isNotBlank() })
    }

    @Test
    fun `EdgeNeuralTtsClient parses SentenceBoundary metadata ticks to milliseconds`() {
        val frame = "X-RequestId:abc\r\nContent-Type:application/json; charset=utf-8\r\nPath:audio.metadata\r\n\r\n" +
            """{"Metadata":[{"Type":"SentenceBoundary","Data":{"Offset":1000000,"Duration":15125000,"text":{"Text":"夜色渐深。"}}},{"Type":"SentenceBoundary","Data":{"Offset":16125000,"Duration":24000000,"text":{"Text":"故事就此展开。"}}}]}"""
        val timings = EdgeNeuralTtsClient.parseSentenceBoundaries(frame)
        assertEquals(2, timings.size)
        assertEquals(100L, timings[0].offsetMs)
        assertEquals(1512L, timings[0].durationMs)
        assertEquals("夜色渐深。", timings[0].text)
        assertEquals(1612L, timings[1].offsetMs)
        assertEquals(2400L, timings[1].durationMs)
        assertEquals("故事就此展开。", timings[1].text)
        assertTrue(EdgeNeuralTtsClient.parseSentenceBoundaries("Path:turn.end\r\n\r\n").isEmpty())
    }

    @Test
    fun `TtsPlaybackManager batches same-role chunks, maps boundaries, and tunes role prosody`() {
        val sents = listOf(
            SpeechSentence(0, "第一句旁白。", 0, 6, SpeechRole.NARRATION),
            SpeechSentence(1, "第二句旁白。", 6, 12, SpeechRole.NARRATION),
            SpeechSentence(2, "第三句旁白。", 12, 18, SpeechRole.NARRATION),
            SpeechSentence(3, "第四句旁白。", 18, 24, SpeechRole.NARRATION),
            SpeechSentence(4, "第五句旁白。", 24, 30, SpeechRole.NARRATION),
            SpeechSentence(5, "“我来了！”", 30, 36, SpeechRole.DIALOGUE_MALE)
        )
        val cfg = com.luminaread.app.data.prefs.ReaderConfig(
            ttsEdgeContextBatching = true,
            ttsMultiRoleEnabled = true,
            ttsSpeechRate = 1.0f,
            ttsPitch = 1.0f,
            ttsDialogueRateDelta = 0.06f,
            ttsDialoguePitchDelta = 0.04f
        )

        // Caps at 4 same-role sentences
        val chunk0 = TtsPlaybackManager.buildEdgeChunkAt(sents, 0, cfg)
        assertEquals(4, chunk0.sentences.size)
        assertEquals("第一句旁白。第二句旁白。第三句旁白。第四句旁白。", chunk0.mergedText)

        // Stops before role switch
        val chunk4 = TtsPlaybackManager.buildEdgeChunkAt(sents, 4, cfg)
        assertEquals(1, chunk4.sentences.size)
        assertEquals(SpeechRole.NARRATION, chunk4.role)

        // Single sentence when context batching disabled
        val singleChunk = TtsPlaybackManager.buildEdgeChunkAt(sents, 0, cfg.copy(ttsEdgeContextBatching = false))
        assertEquals(1, singleChunk.sentences.size)

        // Fast-start first chunk overrides batching to 1 sentence
        val fastStartChunk = TtsPlaybackManager.buildEdgeChunkAt(sents, 0, cfg, maxSentences = 1)
        assertEquals(1, fastStartChunk.sentences.size)
        assertEquals("第一句旁白。", fastStartChunk.mergedText)

        // Exact boundary lookup
        val boundaries = listOf(
            EdgeSentenceTiming(0L, 1000L, "第一句旁白。"),
            EdgeSentenceTiming(1000L, 1200L, "第二句旁白。"),
            EdgeSentenceTiming(2200L, 1000L, "第三句旁白。"),
            EdgeSentenceTiming(3200L, 1000L, "第四句旁白。")
        )
        assertEquals(0, TtsPlaybackManager.resolveActiveSentenceOffsetInChunk(chunk0, boundaries, 500L, 4200L))
        assertEquals(1, TtsPlaybackManager.resolveActiveSentenceOffsetInChunk(chunk0, boundaries, 1500L, 4200L))
        assertEquals(3, TtsPlaybackManager.resolveActiveSentenceOffsetInChunk(chunk0, boundaries, 3900L, 4200L))

        // Proportional fallback when boundaries empty
        assertEquals(0, TtsPlaybackManager.resolveActiveSentenceOffsetInChunk(chunk0, emptyList(), 200L, 4000L))
        assertEquals(2, TtsPlaybackManager.resolveActiveSentenceOffsetInChunk(chunk0, emptyList(), 2500L, 4000L))

        // Role prosody tuning
        assertEquals(1.0f, TtsPlaybackManager.resolveEdgeRateForRole(cfg, SpeechRole.NARRATION), 0.001f)
        assertEquals(1.06f, TtsPlaybackManager.resolveEdgeRateForRole(cfg, SpeechRole.DIALOGUE_MALE), 0.001f)
        assertEquals(0.96f, TtsPlaybackManager.resolveEdgePitchForRole(cfg, SpeechRole.DIALOGUE_MALE), 0.001f)
        assertEquals(1.04f, TtsPlaybackManager.resolveEdgePitchForRole(cfg, SpeechRole.DIALOGUE_FEMALE), 0.001f)
        assertEquals(1.0f, TtsPlaybackManager.resolveEdgePitchForRole(cfg.copy(ttsMultiRoleEnabled = false), SpeechRole.DIALOGUE_FEMALE), 0.001f)
    }

    @Test
    fun `resolveStartSentenceIndex prefers explicit index with clamping and falls back to charOffset`() {
        val text = "第一句内容。第二句内容。第三句内容。"
        val sentences = SentenceSplitter.split(text)
        assertEquals(3, sentences.size)

        // Explicit startSentenceIndex overrides startCharOffset
        assertEquals(2, TtsPlaybackManager.resolveStartSentenceIndex(sentences, startCharOffset = 0, startSentenceIndex = 2))
        assertEquals(0, TtsPlaybackManager.resolveStartSentenceIndex(sentences, startCharOffset = 10, startSentenceIndex = -5))
        assertEquals(2, TtsPlaybackManager.resolveStartSentenceIndex(sentences, startCharOffset = 0, startSentenceIndex = 99))

        // Null startSentenceIndex resolves by startCharOffset
        assertEquals(1, TtsPlaybackManager.resolveStartSentenceIndex(sentences, startCharOffset = sentences[1].startOffset, startSentenceIndex = null))
        assertEquals(0, TtsPlaybackManager.resolveStartSentenceIndex(sentences, startCharOffset = 999, startSentenceIndex = null))
        assertEquals(0, TtsPlaybackManager.resolveStartSentenceIndex(emptyList(), startCharOffset = 5, startSentenceIndex = 3))
    }

    @Test
    fun `SentenceSplitter splitWithRoles classifies narration male female and preserves offsets`() {
        val text = buildString {
            append("红缨看了看四周，她轻叹一口气。\n")
            append("他笑道：“走吧。”\n")
            append("“小心！”少女惊呼道。\n")
            append("红缨道：“别怕。”\n")
            append("“你来了？”\n")
            append("“嗯，刚到。”")
        }
        val sentences = SentenceSplitter.splitWithRoles(text)
        assertTrue(sentences.size >= 8)
        for (s in sentences) {
            assertEquals(s.text, text.substring(s.startOffset, s.endOffset))
        }

        val roleOf = { needle: String -> sentences.first { it.text.contains(needle) }.role }
        assertEquals(SpeechRole.NARRATION, roleOf("红缨看了看四周"))
        assertEquals(SpeechRole.NARRATION, roleOf("他笑道"))
        assertEquals(SpeechRole.DIALOGUE_MALE, roleOf("走吧"))
        assertEquals(SpeechRole.DIALOGUE_FEMALE, roleOf("小心"))
        assertEquals(SpeechRole.NARRATION, roleOf("少女惊呼道"))
        assertEquals(SpeechRole.DIALOGUE_FEMALE, roleOf("别怕"))

        val q1 = roleOf("你来了")
        val q2 = roleOf("嗯，刚到")
        assertTrue("Pure dialogue lines should alternate roles", q1 != q2)

        val multiCfg = com.luminaread.app.data.prefs.ReaderConfig(
            ttsMultiRoleEnabled = true,
            ttsEdgeVoice = "zh-CN-YunxiNeural",
            ttsNarrationVoice = "zh-CN-XiaoyiNeural",
            ttsMaleVoice = "zh-CN-YunjianNeural",
            ttsFemaleVoice = "zh-CN-XiaoxiaoNeural"
        )
        assertEquals("zh-CN-XiaoyiNeural", TtsPlaybackManager.resolveEdgeVoiceForRole(multiCfg, SpeechRole.NARRATION))
        assertEquals("zh-CN-YunjianNeural", TtsPlaybackManager.resolveEdgeVoiceForRole(multiCfg, SpeechRole.DIALOGUE_MALE))
        assertEquals("zh-CN-XiaoxiaoNeural", TtsPlaybackManager.resolveEdgeVoiceForRole(multiCfg, SpeechRole.DIALOGUE_FEMALE))

        val singleCfg = multiCfg.copy(ttsMultiRoleEnabled = false)
        assertEquals("zh-CN-YunxiNeural", TtsPlaybackManager.resolveEdgeVoiceForRole(singleCfg, SpeechRole.DIALOGUE_FEMALE))
    }
}
