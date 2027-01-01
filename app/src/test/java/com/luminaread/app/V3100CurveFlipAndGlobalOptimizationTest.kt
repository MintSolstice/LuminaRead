package com.luminaread.app

import com.luminaread.app.core.reader.PageTurnRenderer
import com.luminaread.app.core.sync.SyncEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V3100CurveFlipAndGlobalOptimizationTest {

    private fun resolveRepoFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.firstOrNull { it.isFile }
            ?: error("Repo file not found: $relativePath (cwd=${File(".").absolutePath})")
    }

    @Test
    fun bezierCurlSolver_onsetIsSmoothWithoutJump_andTopBottomMirrorSymmetryHolds() {
        val w = 1080f
        val h = 2400f

        // 1. 起手极小进度（1%）纸角必须紧贴右下角平滑出发，绝不发生 ex 突跳
        val onset = PageTurnRenderer.computeBezierCurlSnapshot(0.01f, w, h, rawTouchY = h * 0.78f)
        assertTrue("Onset ex=${onset.ex} should remain near right edge (w=$w)", onset.ex > w * 0.94f)
        assertTrue("Onset hy=${onset.hy} should remain near bottom edge (h=$h)", onset.hy > h * 0.94f)
        assertFalse(onset.fromTop)

        // 2. 中段进度（50%）呈现明显优雅弯弧且全部点位有限无 NaN
        val mid = PageTurnRenderer.computeBezierCurlSnapshot(0.50f, w, h, rawTouchY = h * 0.78f)
        val coords = listOf(mid.ax, mid.ay, mid.ex, mid.ey, mid.hx, mid.hy, mid.cx, mid.cy, mid.jx, mid.jy, mid.bx, mid.by, mid.kx, mid.ky, mid.dx, mid.dy, mid.ix, mid.iy)
        assertTrue("All mid curl points must be finite", coords.all { it.isFinite() })
        assertTrue("Mid ex=${mid.ex} should sweep well across page", mid.ex in 0f..(w * 0.65f))
        assertTrue("Mid bell=${mid.bell} should peak near 1.0", mid.bell > 0.98f)

        // 3. 尾段（99%）折痕基准线应完全越过左边界，保证页面平滑完全翻离
        val tail = PageTurnRenderer.computeBezierCurlSnapshot(0.99f, w, h, rawTouchY = h * 0.78f)
        assertTrue("Tail cx=${tail.cx} should pass left edge", tail.cx < 0f)

        // 4. 顶部掀角与底部掀角严格上下对称
        val bottom = PageTurnRenderer.computeBezierCurlSnapshot(0.42f, w, h, rawTouchY = h * 0.80f)
        val top = PageTurnRenderer.computeBezierCurlSnapshot(0.42f, w, h, rawTouchY = h * 0.20f)
        assertFalse(bottom.fromTop)
        assertTrue(top.fromTop)
        assertEquals(bottom.ax, top.ax, 0.01f)
        assertEquals(h - bottom.ay, top.ay, 0.01f)
        assertEquals(bottom.ex, top.ex, 0.01f)
        assertEquals(h - bottom.hy, top.hy, 0.01f)
    }

    @Test
    fun syncShortCircuitAndActiveReadingConflictGuard_workAsContracted() {
        // 静默同步 + 时间戳一致 + 本地未脏 -> 跳过下载
        assertTrue(SyncEngine.shouldSkipModuleDownload(silent = true, remoteStamp = 1000L, lastSyncedStamp = 1000L, localDirty = false))
        // 手动同步永不短路
        assertFalse(SyncEngine.shouldSkipModuleDownload(silent = false, remoteStamp = 1000L, lastSyncedStamp = 1000L, localDirty = false))
        // 本地已脏不短路
        assertFalse(SyncEngine.shouldSkipModuleDownload(silent = true, remoteStamp = 1000L, lastSyncedStamp = 1000L, localDirty = true))
        // 远端时间戳变更不短路
        assertFalse(SyncEngine.shouldSkipModuleDownload(silent = true, remoteStamp = 2000L, lastSyncedStamp = 1000L, localDirty = false))
        // 无有效时间戳不短路
        assertFalse(SyncEngine.shouldSkipModuleDownload(silent = true, remoteStamp = 0L, lastSyncedStamp = 0L, localDirty = false))

        // 阅读中途已翻页且存在显著进度差 -> 弹温和确认条而非强行跳页
        assertTrue(SyncEngine.shouldPromptConflictInsteadOfAutoJump(isCurrentlyReadingThis = true, userAlreadyNavigatedInSession = true, hasMeaningfulProgressDiff = true))
        // 刚进书未翻页 -> 允许自动无感跳转
        assertFalse(SyncEngine.shouldPromptConflictInsteadOfAutoJump(isCurrentlyReadingThis = true, userAlreadyNavigatedInSession = false, hasMeaningfulProgressDiff = true))
        // 非当前阅读书籍（书架同步）-> 静默吸收
        assertFalse(SyncEngine.shouldPromptConflictInsteadOfAutoJump(isCurrentlyReadingThis = false, userAlreadyNavigatedInSession = true, hasMeaningfulProgressDiff = true))
    }

    @Test
    fun sourceContracts_v3100AllModulesAnd120HzGuardrailsAreWired() {
        // 1. 单栏 + 平板双栏统一 2D 贝塞尔曲线掀角翻页
        val turnSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/reader/PageTurnRenderer.kt").readText()
        assertTrue("PageTurnRenderer must implement drawBezierSheetCurl", turnSrc.contains("private fun drawBezierSheetCurl("))
        assertTrue("Dual column flip must use continuous cross-spine Bezier curve", turnSrc.contains("solveDualSpreadCurlPoints("))

        // 2. 设置页去重、归位、宽屏双列与中屏 680dp 限宽
        val settingsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/settings/SettingsScreen.kt").readText()
        assertTrue("SettingsScreen must support wide dual-column layout", settingsSrc.contains("SettingsAdaptivePairRow("))
        assertTrue("SettingsScreen must constrain narrow/medium width to 680.dp", settingsSrc.contains("680.dp"))
        val appearanceSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/settings/AppearanceAndGlassSettings.kt").readText()
        assertFalse("Duplicate accent backdrop slider in Theme card must be removed", appearanceSrc.contains("强调色背景氛围"))
        val readingSetSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/settings/ReadingAndComicSettings.kt").readText()
        assertTrue("9-grid tap zone button must live inside ReadingInteractionSectionContent", readingSetSrc.contains("9 宫格触控热区"))

        // 3. 阅读器细节（TTS 拔耳机暂停、滚动 Divider 偏移、AI 防强拽、长注脚滚动、CJK 零 JNI 合批）
        val ttsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/tts/TtsPlaybackService.kt").readText()
        assertTrue("TtsPlaybackService must register ACTION_AUDIO_BECOMING_NOISY", ttsSrc.contains("ACTION_AUDIO_BECOMING_NOISY"))
        val scrollSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/reader/ScrolledReaderContent.kt").readText()
        assertTrue("ScrolledReaderContent must count Divider offset as 1", scrollSrc.contains("is ChapterBlock.Divider -> 1"))
        val aiSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/reader/AiCompanionPanel.kt").readText()
        assertTrue("AiCompanionPanel must guard streaming auto-scroll with isNearBottom", aiSrc.contains("isNearBottom"))
        val readerSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/reader/ReaderScreen.kt").readText()
        assertTrue("Footnotes dialog must support verticalScroll", readerSrc.contains(".verticalScroll(rememberScrollState())"))
        val typesetterSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/reader/ChineseTypesetter.kt").readText()
        assertTrue("ChineseTypesetter must reuse ThreadLocal paints", typesetterSrc.contains("tlWorkPaint"))

        // 4. 搜书/换源/追更/冷启动/统计/漫画/书架
        val rankSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/source/MainstreamRankComponents.kt").readText()
        assertTrue("Mainstream search must show partial results immediately", rankSrc.contains("isSearching && results.isEmpty()"))
        val switchSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/source/SourceSwitchDialog.kt").readText()
        assertTrue("SourceSwitchDialog must accept initialCandidates and bookId", switchSrc.contains("initialCandidates: List<OnlineBookItem>"))
        val mainSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/MainActivity.kt").readText()
        assertFalse("Cold start prewarm must not eagerly mount LuminaTab.SOURCE", mainSrc.contains("LuminaTab.SOURCE to 260L"))
        val statsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/stats/ReadingStatsScreen.kt").readText()
        assertFalse("Stats screen must remove hidden background observeSince flow", statsSrc.contains("sessionDao.observeSince("))
        val comicSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/comic/ComicReaderScreen.kt").readText()
        assertTrue("Webtoon viewer must prefetch upcoming pages", comicSrc.contains("loader.enqueue("))
        val shelfSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/shelf/BookshelfScreen.kt").readText()
        assertTrue("Shelf drag must auto-scroll near edges", shelfSrc.contains("gridState.scrollBy("))
        val shelfItemsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/shelf/BookshelfItemComponents.kt").readText()
        assertFalse("Unused ShelfListItem dead code must be removed", shelfItemsSrc.contains("fun ShelfListItem("))
    }
}
