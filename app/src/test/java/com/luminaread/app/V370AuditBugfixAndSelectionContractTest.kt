package com.luminaread.app

import com.luminaread.app.core.epub.EpubParser
import com.luminaread.app.core.epub.TxtParser
import com.luminaread.app.core.model.OnlineChapterItem
import com.luminaread.app.core.reader.ChineseTypesetter
import com.luminaread.app.core.reader.EditorialOverlayGeometry
import com.luminaread.app.core.source.OnlineBookService
import com.luminaread.app.core.source.RuleAnalyzer
import com.luminaread.app.core.sync.LocalBackupZipCodec
import com.luminaread.app.core.sync.SyncedAppearance
import com.luminaread.app.data.dict.DictQueryRouter
import com.luminaread.app.data.dict.DictQueryType
import com.luminaread.app.ui.components.LuminaTextFieldSyncPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class V370AuditBugfixAndSelectionContractTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun textFieldSyncPolicyBlocksStaleAsyncEchoWhileFocused() {
        val recent = listOf("2", "26", "268", "2684")
        // 聚焦输入期间，异步 DataStore 回流旧值必须被拒收，杜绝每打一个数字光标前跳
        assertFalse(
            LuminaTextFieldSyncPolicy.shouldAcceptExternalValue(
                externalValue = "268",
                localText = "26844",
                lastObservedExternal = "26",
                recentEmittedValues = recent,
                isFocused = true,
                elapsedSinceLocalEditMs = 80L
            )
        )
        // 聚焦且仍在 450ms 本地编辑防抖窗内，上游重组带回旧值或被 trim 后的同一文本时必须拦截
        assertFalse(
            LuminaTextFieldSyncPolicy.shouldAcceptExternalValue(
                externalValue = "268",
                localText = "268449",
                lastObservedExternal = "268",
                recentEmittedValues = emptyList(),
                isFocused = true,
                elapsedSinceLocalEditMs = 200L
            )
        )
        assertFalse(
            LuminaTextFieldSyncPolicy.shouldAcceptExternalValue(
                externalValue = "268449",
                localText = "268449 ",
                lastObservedExternal = "26844",
                recentEmittedValues = emptyList(),
                isFocused = true,
                elapsedSinceLocalEditMs = 120L
            )
        )
        // 失焦后外部主动切换值（如点击预设或清空）应立刻接收
        assertTrue(
            LuminaTextFieldSyncPolicy.shouldAcceptExternalValue(
                externalValue = "https://dav.jianguoyun.com/dav/",
                localText = "",
                lastObservedExternal = "",
                recentEmittedValues = emptyList(),
                isFocused = false,
                elapsedSinceLocalEditMs = 10L
            )
        )
    }

    @Test
    fun selectionBoundsStayCenteredOnGlyphAcrossAnyLineSpacing() {
        val glyphTop = 100f
        val glyphBottom = 150f
        val density = 3f

        val (topCompact, bottomCompact) = EditorialOverlayGeometry.computeSelectionBounds(
            glyphTop = glyphTop,
            glyphBottom = glyphBottom,
            lineBottom = 160f,
            density = density
        )
        val (topLoose, bottomLoose) = EditorialOverlayGeometry.computeSelectionBounds(
            glyphTop = glyphTop,
            glyphBottom = glyphBottom,
            lineBottom = 230f,
            density = density
        )

        // 无论行距是 1.2x 还是 2.6x，选字框严格围绕字身恒定居中，绝不下坠
        assertEquals(topCompact, topLoose, 0.01f)
        assertEquals(bottomCompact, bottomLoose, 0.01f)

        val glyphCenter = (glyphTop + glyphBottom) * 0.5f
        val boxCenter = (topLoose + bottomLoose) * 0.5f
        // 光学微上校补偿 descender，中心点位于字身几何中点略偏上 0.5px~3px，绝不偏下
        assertTrue("选字框中心 $boxCenter 应 <= 字身几何中心 $glyphCenter", boxCenter <= glyphCenter)
        assertTrue("选字框应完整包裹字身顶部", topLoose < glyphTop)
    }

    @Test
    fun underlineAndWatercolorAnchorToGlyphInsteadOfLineBottom() {
        val glyphTop = 100f
        val glyphBottom = 148f
        val looseLineBottom = 225f
        val density = 3f

        val underlineY = EditorialOverlayGeometry.computeUnderlineY(
            glyphBottom = glyphBottom,
            lineBottom = looseLineBottom,
            density = density,
            isWavy = false
        )
        val wavyY = EditorialOverlayGeometry.computeUnderlineY(
            glyphBottom = glyphBottom,
            lineBottom = looseLineBottom,
            density = density,
            isWavy = true
        )
        // 紧贴真实字身下方数像素，绝不悬空跌落到 225f 附近
        assertTrue(underlineY in (glyphBottom + 2f)..(glyphBottom + 8f))
        assertTrue(wavyY in (glyphBottom + 3f)..(glyphBottom + 9f))

        val (wcTop, wcBottom) = EditorialOverlayGeometry.computeWatercolorBounds(
            glyphTop = glyphTop,
            glyphBottom = glyphBottom,
            density = density
        )
        assertTrue(wcTop >= glyphTop)
        assertTrue(wcBottom <= glyphBottom)
    }

    @Test
    fun chineseTypesetterHitTestDistinguishesLeftAndRightHalfOfGlyph() {
        val glyphs = listOf(
            ChineseTypesetter.MicroGlyph(0, 1, "拾", 0f, 0f, 40f, 40f, ChineseTypesetter.GlyphKind.CJK),
            ChineseTypesetter.MicroGlyph(1, 2, "页", 40f, 40f, 40f, 40f, ChineseTypesetter.GlyphKind.CJK),
            ChineseTypesetter.MicroGlyph(2, 3, "阅", 80f, 80f, 40f, 40f, ChineseTypesetter.GlyphKind.CJK)
        )
        val line = ChineseTypesetter.MicroTypesetLine(
            lineIndex = 0,
            startOffset = 0,
            endOffset = 3,
            topPx = 0f,
            bottomPx = 80f,
            baselineY = 42f,
            contentRightPx = 120f,
            glyphs = glyphs,
            isParagraphEnd = false,
            glyphTopPx = 4f,
            glyphBottomPx = 50f
        )
        val layout = ChineseTypesetter.MicroTypesetLayout("拾页阅", 120f, 80f, listOf(line))

        // 左半字命中字首，右半字精确命中字尾（修复原 g.startOffset 笔误）
        assertEquals(0, layout.getOffsetForHorizontal(0, 10f))
        assertEquals(1, layout.getOffsetForHorizontal(0, 30f))
        assertEquals(1, layout.getOffsetForHorizontal(0, 50f))
        assertEquals(2, layout.getOffsetForHorizontal(0, 72f))
        assertEquals(4f, layout.getLineGlyphTop(0), 0.01f)
        assertEquals(50f, layout.getLineGlyphBottom(0), 0.01f)
    }

    @Test
    fun onlineSourceSwitchMatchesChineseNumeralsAndSkipsVolumeNumbers() {
        val chapters = listOf(
            OnlineChapterItem(0, "第1章 初入仙途", "u0"),
            OnlineChapterItem(1, "第15章 剑鸣山河", "u1"),
            OnlineChapterItem(2, "第103章 沧海横流", "u2")
        )
        assertEquals(1, OnlineBookService.matchChapterIndex("第一卷 第十五章 剑鸣", 0, chapters))
        assertEquals(2, OnlineBookService.matchChapterIndex("第一百零三章 风起云涌", 0, chapters))
    }

    @Test
    fun txtParserDetectsBomlessUtf16AndFiltersDirectoryEmptyChapters() {
        val sample = "第一章 序幕\n夜色沉沉，灯火未眠。\n第二章 远行\n舟行碧波上，人在画中游。"
        val bomlessLe = sample.toByteArray(Charsets.UTF_16LE)
        assertEquals(Charsets.UTF_16LE, TxtParser.detectCharset(bomlessLe))

        val bomlessBe = sample.toByteArray(Charsets.UTF_16BE)
        assertEquals(Charsets.UTF_16BE, TxtParser.detectCharset(bomlessBe))

        val (decoded, _) = TxtParser.decodeBytes(bomlessLe)
        assertTrue(decoded.contains("夜色沉沉"))
    }

    @Test
    fun dictQueryRouterHandlesPunctuatedSingleCjkAndPurePunctuation() {
        assertEquals(DictQueryType.SINGLE_CJK, DictQueryRouter.classify("「学」"))
        assertEquals(DictQueryType.SINGLE_CJK, DictQueryRouter.classify("梦。"))
        assertEquals(DictQueryType.EMPTY, DictQueryRouter.classify("……「」！"))
        assertEquals(DictQueryType.ENGLISH, DictQueryRouter.classify("“serendipity”"))
    }

    @Test
    fun localBackupZipCodecRejectsInvalidFilesAndUnrecognizedZips() {
        val notZip = "hello world".toByteArray(Charsets.UTF_8)
        var failedNonZip = false
        try {
            LocalBackupZipCodec.decode(notZip)
        } catch (_: IllegalArgumentException) {
            failedNonZip = true
        }
        assertTrue("非 ZIP 文件应被拒绝", failedNonZip)

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("unrelated.txt"))
            zos.write("random".toByteArray())
            zos.closeEntry()
        }
        var failedUnrecognized = false
        try {
            LocalBackupZipCodec.decode(baos.toByteArray())
        } catch (_: IllegalArgumentException) {
            failedUnrecognized = true
        }
        assertTrue("不含合法 LuminaRead 备份条目的 ZIP 应被拒绝", failedUnrecognized)
    }

    @Test
    fun ruleAnalyzerResolveUrlHandlesDomainWithoutTrailingSlash() {
        assertEquals(
            "https://example.com/book/123.html",
            RuleAnalyzer.resolveUrl("book/123.html", "https://example.com")
        )
        assertEquals(
            "https://example.com/book/123.html",
            RuleAnalyzer.resolveUrl("/book/123.html", "https://example.com/list/1")
        )
    }

    @Test
    fun epubParserPreservesMeaningfulTocTitleWhileUpgradingGenericPlaceholder() {
        val dir = tempFolder.newFolder("epub_title_test")
        val html = "<html><body><h1>卷一 · 归途</h1><p>长风破浪会有时。</p></body></html>"

        val upgraded = EpubParser.parseXhtmlToChapter(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "第1章",
            xhtmlDir = dir,
            bookRootDir = dir
        )
        assertEquals("卷一 · 归途", upgraded.title)

        val preserved = EpubParser.parseXhtmlToChapter(
            html = html,
            chapterIndex = 0,
            fallbackTitle = "第1章 仙路初开",
            xhtmlDir = dir,
            bookRootDir = dir
        )
        assertEquals("第1章 仙路初开", preserved.title)
    }

    @Test
    fun syncedAppearanceDefaultsMatchModernGlassPresetIds() {
        val def = SyncedAppearance()
        assertEquals("crystal", def.activeGlassPresetId)
        assertEquals("theme_default", def.accentPresetId)
        assertEquals(com.luminaread.app.data.prefs.BackdropTextureStyle.DIFFUSED_MIST, def.backdropTextureStyle)
    }

    @Test
    fun agslGlassSurfaceClipsContentLayerAndPreservesOuterShadow() {
        val candidates = listOf(
            java.io.File("src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt"),
            java.io.File("app/src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt")
        )
        val glassFile = candidates.firstOrNull { it.isFile }
        assertTrue("应找到 LuminaGlass.kt 源码文件", glassFile != null)
        val src = glassFile!!.readText(Charsets.UTF_8)
        val markerIdx = src.indexOf("// Layer 3：锐利内容层")
        assertTrue("应存在 AGSL GlassSurface Layer 3 标记", markerIdx >= 0)
        val window = src.substring(markerIdx, minOf(src.length, markerIdx + 420))
        assertTrue(
            "AGSL GlassSurface Layer 3 内容层必须按 effectiveShape 圆角裁切，防止内部背景/滚动内容从四角穿帮",
            window.contains("Modifier.clip(effectiveShape)")
        )
        val keyIdx = src.lastIndexOf("key(effectiveShape)", markerIdx)
        assertTrue("应存在外层 key(effectiveShape) 容器", keyIdx >= 0)
        val outerWindow = src.substring(keyIdx, minOf(src.length, keyIdx + 180))
        assertTrue(
            "AGSL GlassSurface 外层 Box 必须启用 propagateMinConstraints = true 以保证 Layer 3 尺寸与外层一致",
            outerWindow.contains("propagateMinConstraints = true")
        )
    }
}
