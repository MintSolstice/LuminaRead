package com.luminaread.app.core.reader

import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.TapZoneAction
import com.luminaread.app.data.prefs.TextLayoutPreset
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.reader.TapZoneGridCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V200PurifierAndUpgradeTest {

    @Test
    fun extractStructuredHtmlPreservesParagraphBreaksAndStripsHiddenAds() {
        val html = """
            <div class="chapter">
              <p>第一段正文内容。</p>
              <p>第二段开始<br/>第二段换行</p>
              <span style="display:none">盗版隐藏水印</span>
              <div class="watermark">请记住本站域名 www.fake.com</div>
              <p>第三段&nbsp;结尾&ldquo;你好&rdquo;</p>
            </div>
        """.trimIndent()

        val extracted = TextPurifierAndFormatter.extractStructuredTextFromHtml(html)
        val lines = extracted.lines().map { it.trim() }.filter { it.isNotEmpty() }

        assertEquals(listOf("第一段正文内容。", "第二段开始", "第二段换行", "第三段 结尾“你好”"), lines)
    }

    @Test
    fun builtInRulesCleanWebNovelAdsWatermarksAndPaginationNoise() {
        val rules = TextPurifierAndFormatter.builtInRules()
        assertTrue(rules.size >= 22)

        val dirty = """
            第12章 破晓时分
            天才一秒记住本站地址：www.biquge-demo.com
            夜色沉沉，林凡推开木门走了进来。
            “你来了？”苏清雪抬起头。
            本章未完，请点击下一页继续阅读
            上一章 返回目录 下一章
            求月票求推荐票！感谢大佬打赏！
        """.trimIndent()

        val result = TextPurifierAndFormatter.purifyAndFormat(
            rawTitle = "第12章 破晓时分（求月票）",
            rawText = dirty,
            bookId = "online_1",
            bookTitle = "测试仙侠",
            rules = rules,
            purifyEnabled = true,
            smartTypesettingEnabled = true,
            preset = TextLayoutPreset.WEB_NOVEL,
            isOnline = true
        )

        assertEquals("第12章 破晓时分", result.title)
        assertFalse(result.text.contains("天才一秒记住"))
        assertFalse(result.text.contains("biquge-demo"))
        assertFalse(result.text.contains("本章未完"))
        assertFalse(result.text.contains("上一章"))
        assertFalse(result.text.contains("求月票"))
        assertTrue(result.text.contains("夜色沉沉，林凡推开木门走了进来。"))
        assertTrue(result.text.contains("“你来了？”苏清雪抬起头。"))
        // 正文开头的重复章节名也应被剥离
        assertFalse(result.text.startsWith("第12章 破晓时分"))
    }

    @Test
    fun webNovelSmartFormatterMergesHardWrappedLinesAndSplitsClumpedDialogues() {
        val messy = """
            风雪呼啸着刮过长街，他紧了紧
            身上的黑袍，快步朝城南走去。
            “站住！”守卫喝道，“把令牌交出来！”“凭什么？”少年冷笑一声。
        """.trimIndent()

        val formatted = TextPurifierAndFormatter.formatByPreset(
            text = messy,
            chapterTitle = "第一章",
            preset = TextLayoutPreset.WEB_NOVEL
        )
        val paras = formatted.lines()

        assertEquals("风雪呼啸着刮过长街，他紧了紧身上的黑袍，快步朝城南走去。", paras[0])
        assertTrue("粘连对话应当自动拆成独立段落: $paras", paras.size >= 3)
        assertTrue(paras[1].startsWith("“站住！”"))
        assertTrue(paras[2].startsWith("“凭什么？”"))
    }

    @Test
    fun poetryScriptPresetKeepsOriginalLinesIntact() {
        val poem = """
            床前明月光
            疑是地上霜
            举头望明月
            低头思故乡
        """.trimIndent()

        val detected = TextPurifierAndFormatter.detectStyle(poem, isOnline = false)
        assertEquals(TextLayoutPreset.POETRY_SCRIPT, detected)

        val formatted = TextPurifierAndFormatter.formatByPreset(poem, "静夜思", detected)
        assertEquals(4, formatted.lines().size)
    }

    @Test
    fun antiTheftDetectionCatchesPlaceholderAndCorruptedText() {
        assertNotNull(
            TextPurifierAndFormatter.detectAntiTheftOrCorrupted("正在手打中，请稍等片刻，内容更新后，请重新刷新页面，即可获取最新更新！")
        )
        assertNull(
            TextPurifierAndFormatter.detectAntiTheftOrCorrupted("这是一段正常的小说正文内容，主角拔出长剑，在月光下划出一道银弧。")
        )
    }

    @Test
    fun legadoReplaceRuleJsonRoundTripPreservesFields() {
        val sampleJson = """
            [
              {
                "name": "测试去广告",
                "group": "测试组",
                "pattern": "测试广告\\d+",
                "replacement": "",
                "isRegex": true,
                "scope": "仙逆",
                "scopeTitle": false,
                "scopeContent": true,
                "isEnabled": true
              }
            ]
        """.trimIndent()

        val parsed = TextPurifierAndFormatter.parseLegadoReplaceRulesJson(sampleJson).getOrThrow()
        assertEquals(1, parsed.size)
        assertEquals("测试去广告", parsed[0].name)
        assertEquals("仙逆", parsed[0].scope)

        val exported = TextPurifierAndFormatter.exportLegadoReplaceRulesJson(parsed)
        val reparsed = TextPurifierAndFormatter.parseLegadoReplaceRulesJson(exported).getOrThrow()
        assertEquals(parsed[0].pattern, reparsed[0].pattern)
        assertEquals(parsed[0].groupName, reparsed[0].groupName)
    }

    @Test
    fun customNineCellTapGridResolvesAllRegionsAccurately() {
        val customGrid = listOf(
            TapZoneAction.TOGGLE_BOOKMARK, TapZoneAction.TOGGLE_DARK, TapZoneAction.NEXT_PAGE,
            TapZoneAction.PREV_PAGE, TapZoneAction.TOGGLE_MENU, TapZoneAction.NEXT_PAGE,
            TapZoneAction.TOGGLE_AUTO_READ, TapZoneAction.TOGGLE_TTS, TapZoneAction.NONE
        )
        val encoded = TapZoneGridCodec.encode(customGrid)
        val cfg = ReaderConfig(useCustomTapGrid = true, customTapGridJson = encoded)

        assertEquals(TapZoneAction.TOGGLE_BOOKMARK, TapZoneGridCodec.resolveAction(0.1f, 0.1f, cfg))
        assertEquals(TapZoneAction.TOGGLE_DARK, TapZoneGridCodec.resolveAction(0.5f, 0.1f, cfg))
        assertEquals(TapZoneAction.TOGGLE_MENU, TapZoneGridCodec.resolveAction(0.5f, 0.5f, cfg))
        assertEquals(TapZoneAction.TOGGLE_AUTO_READ, TapZoneGridCodec.resolveAction(0.1f, 0.9f, cfg))
        assertEquals(TapZoneAction.TOGGLE_TTS, TapZoneGridCodec.resolveAction(0.5f, 0.9f, cfg))
        assertEquals(TapZoneAction.NONE, TapZoneGridCodec.resolveAction(0.9f, 0.9f, cfg))
    }

    @Test
    fun eInkFastModeZerosAllMotionDurations() {
        val eInkCfg = ReaderConfig(eInkFastMode = true)
        assertEquals(0, LuminaMotion.durationMs(LuminaMotion.STANDARD_MS, eInkCfg))
    }

    @Test
    fun decodeResidualHtmlEntities_unescapesJsonUnicodeAndBareU0026WithoutFalsePositives() {
        val sample = "虞清山 u0026 易秋果\\u0026苏一瞳，价格\\u003c100\\u003e，测试code_u0026_keep与&amp;保留"
        val decoded = TextPurifierAndFormatter.decodeResidualHtmlEntities(sample)
        assertEquals("虞清山 & 易秋果&苏一瞳，价格<100>，测试code_u0026_keep与&保留", decoded)
    }
}
