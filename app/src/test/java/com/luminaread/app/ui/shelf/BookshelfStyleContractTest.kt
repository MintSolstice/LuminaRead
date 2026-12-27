package com.luminaread.app.ui.shelf

import androidx.compose.ui.unit.dp
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.sync.SyncEngine
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ShelfBadgeLevel
import com.luminaread.app.data.prefs.ShelfBoardMaterial
import com.luminaread.app.data.prefs.ShelfDensity
import com.luminaread.app.data.prefs.ShelfHeroStyle
import com.luminaread.app.data.prefs.ShelfLayoutStyle
import com.luminaread.app.ui.adaptive.WindowLayoutState
import com.luminaread.app.ui.components.FallbackCoverLayout
import com.luminaread.app.ui.components.computeBookPageThicknessDp
import com.luminaread.app.ui.components.resolveFallbackCoverLayout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookshelfStyleContractTest {

    private fun sampleBook(
        id: String = "b1",
        title: String = "长安的荔枝",
        author: String = "马伯庸",
        originType: String = BookOriginType.LOCAL_EPUB.name,
        chapterCount: Int = 24,
        totalCharCount: Long = 120_000L,
        cachedChapterCount: Int = 0,
        isPinned: Boolean = false,
        isFinished: Boolean = false,
        unreadNewChapters: Int = 0
    ): BookEntity = BookEntity(
        bookId = id,
        title = title,
        author = author,
        rootDir = "/tmp/$id",
        originType = originType,
        chapterCount = chapterCount,
        totalCharCount = totalCharCount,
        cachedChapterCount = cachedChapterCount,
        isPinned = isPinned,
        isFinished = isFinished,
        unreadNewChapters = unreadNewChapters
    )

    @Test
    fun adaptiveColumns_360dpPhoneStaysThreeColumnsAnd12InchTabletIsNotOvercrowded() {
        // 360dp 常见安卓手机在默认均衡档绝不掉回 2 列
        val phone360 = WindowLayoutState.fromDimensions(360.dp, 800.dp)
        assertEquals(3, phone360.shelfColumnsFor(ShelfDensity.COMFORTABLE))
        assertEquals(4, phone360.shelfColumnsFor(ShelfDensity.COMPACT))
        assertEquals(2, phone360.shelfColumnsFor(ShelfDensity.SPACIOUS))
        assertEquals(1, phone360.shelfEditorialListColumns)

        // 超窄悬浮小窗 < 320dp 才优雅回退 2 列
        val tinyWindow = WindowLayoutState.fromDimensions(300.dp, 640.dp)
        assertEquals(2, tinyWindow.shelfColumnsFor(ShelfDensity.COMFORTABLE))

        // MEDIUM 分屏（600dp）：侧边留白收紧至 88/16dp 不挤压主区且留足侧栏余量，编辑列表升级双列
        val mediumSplit = WindowLayoutState.fromDimensions(600.dp, 900.dp)
        assertEquals(88.dp, mediumSplit.shelfContentStartPaddingDp)
        assertEquals(16.dp, mediumSplit.shelfContentEndPaddingDp)
        assertEquals(2, mediumSplit.shelfEditorialListColumns)

        // 12.1 寸横屏平板（1200dp..1280dp）：均衡 6 列、紧凑最高 7 列（不过密）
        val tablet12 = WindowLayoutState.fromDimensions(1240.dp, 800.dp)
        assertEquals(6, tablet12.shelfColumnsFor(ShelfDensity.COMFORTABLE))
        assertEquals(5, tablet12.shelfColumnsFor(ShelfDensity.SPACIOUS))
        assertEquals(7, tablet12.shelfColumnsFor(ShelfDensity.COMPACT))
        assertTrue(tablet12.shelfColumnsFor(ShelfDensity.COMPACT) <= 7)
        assertEquals(2, tablet12.shelfEditorialListColumns)

        // 纵间距严格联动密度（12 / 18 / 24dp）
        assertEquals(12.dp, phone360.shelfVerticalGapDp(ShelfDensity.COMPACT))
        assertEquals(18.dp, phone360.shelfVerticalGapDp(ShelfDensity.COMFORTABLE))
        assertEquals(24.dp, phone360.shelfVerticalGapDp(ShelfDensity.SPACIOUS))
    }

    @Test
    fun badgeResolution_eliminatesNoiseAndNeverSwallowsPinBadge() {
        val localBook = sampleBook(originType = BookOriginType.LOCAL_EPUB.name)
        val onlineBook = sampleBook(originType = BookOriginType.ONLINE.name)
        val pinnedOfflineOnlineBook = sampleBook(
            originType = BookOriginType.ONLINE.name,
            chapterCount = 100,
            cachedChapterCount = 42,
            isPinned = true,
            unreadNewChapters = 12
        )
        val pinnedFullOfflineBook = sampleBook(
            originType = BookOriginType.ONLINE.name,
            chapterCount = 80,
            cachedChapterCount = 80,
            isPinned = true
        )
        val finishedLocalBook = sampleBook(
            originType = BookOriginType.LOCAL_TXT.name,
            isFinished = true,
            isPinned = true
        )
        val cloudBook = sampleBook(
            originType = SyncEngine.ORIGIN_CLOUD_PENDING,
            isPinned = true
        )

        // 任意档位彻底取消 "本地" / "在线" 噪点黑块
        for (level in ShelfBadgeLevel.entries) {
            val localRes = resolveShelfBadge(localBook, level)
            val onlineRes = resolveShelfBadge(onlineBook, level)
            assertNotEquals("本地", localRes.statusBadge)
            assertNotEquals("在线", onlineRes.statusBadge)
            assertNull(localRes.statusBadge)
            assertNull(onlineRes.statusBadge)
        }

        // CLEAN 档：无状态角标与离线微圆点，但独立置顶图钉与追更红点完整保留
        val cleanPinned = resolveShelfBadge(pinnedOfflineOnlineBook, ShelfBadgeLevel.CLEAN)
        assertNull(cleanPinned.statusBadge)
        assertFalse(cleanPinned.showOfflineDot)
        assertFalse(cleanPinned.isFullOffline)
        assertTrue(cleanPinned.showPinBadge)
        assertEquals("+12", cleanPinned.unreadNewLabel)

        // COMPACT 档：离线状态改为右下角微图标（不糊左上角封面书名），并与置顶图钉共存不互斥；普通完结不打扰
        val compactPinned = resolveShelfBadge(pinnedOfflineOnlineBook, ShelfBadgeLevel.COMPACT)
        assertNull(compactPinned.statusBadge)
        assertTrue(compactPinned.showOfflineDot)
        assertFalse(compactPinned.isFullOffline)
        assertTrue("Pinned badge must not be swallowed by offline cache dot", compactPinned.showPinBadge)

        val compactFullOffline = resolveShelfBadge(pinnedFullOfflineBook, ShelfBadgeLevel.COMPACT)
        assertNull(compactFullOffline.statusBadge)
        assertTrue(compactFullOffline.showOfflineDot)
        assertTrue(compactFullOffline.isFullOffline)
        assertTrue(compactFullOffline.showPinBadge)

        val compactCloud = resolveShelfBadge(cloudBook, ShelfBadgeLevel.COMPACT)
        assertEquals("云端", compactCloud.statusBadge)
        assertFalse(compactCloud.showOfflineDot)
        assertTrue(compactCloud.showPinBadge)

        val compactFinished = resolveShelfBadge(finishedLocalBook, ShelfBadgeLevel.COMPACT)
        assertNull(compactFinished.statusBadge)
        assertFalse(compactFinished.showOfflineDot)
        assertTrue(compactFinished.showPinBadge)

        // FULL 档：展示离线文字、完结与网页等扩展状态（不再重复画右下角微圆点），仍不显示 "本地"/"在线"
        val fullPartialOffline = resolveShelfBadge(pinnedOfflineOnlineBook, ShelfBadgeLevel.FULL)
        assertEquals("离线42章", fullPartialOffline.statusBadge)
        assertFalse(fullPartialOffline.showOfflineDot)
        assertTrue(fullPartialOffline.showPinBadge)

        val fullAllOffline = resolveShelfBadge(pinnedFullOfflineBook, ShelfBadgeLevel.FULL)
        assertEquals("全本离线", fullAllOffline.statusBadge)
        assertFalse(fullAllOffline.showOfflineDot)
        assertTrue(fullAllOffline.showPinBadge)

        val fullFinished = resolveShelfBadge(finishedLocalBook, ShelfBadgeLevel.FULL)
        assertEquals("完结", fullFinished.statusBadge)
        assertFalse(fullFinished.showOfflineDot)
        assertTrue(fullFinished.showPinBadge)

        // 整理态隐藏追更红点，防止与多选圆框打架；追更 > 99 截断 "+99"
        val organizingRes = resolveShelfBadge(pinnedOfflineOnlineBook, ShelfBadgeLevel.COMPACT, isOrganizing = true)
        assertNull(organizingRes.unreadNewLabel)
        val overflowUnread = resolveShelfBadge(
            sampleBook(unreadNewChapters = 188),
            ShelfBadgeLevel.CLEAN,
            isOrganizing = false
        )
        assertEquals("+99", overflowUnread.unreadNewLabel)
    }

    @Test
    fun hardcoverPageThicknessAndSpineWidth_stayStrictlyWithinBoundsAndMonotonic() {
        // 纸页厚度严格落在 [2.5f, 4.5f]
        val tNeg = computeBookPageThicknessDp(-10)
        val tZero = computeBookPageThicknessDp(0)
        val tShort = computeBookPageThicknessDp(10)
        val tMedium = computeBookPageThicknessDp(120)
        val tLong = computeBookPageThicknessDp(1000)
        val tHuge = computeBookPageThicknessDp(50_000)

        assertEquals(2.5f, tNeg, 0.001f)
        assertEquals(2.5f, tZero, 0.001f)
        assertTrue(tShort in 2.5f..4.5f)
        assertTrue(tMedium in 2.5f..4.5f)
        assertTrue(tShort < tMedium)
        assertTrue(tMedium < tLong)
        assertEquals(4.5f, tLong, 0.01f)
        assertEquals(4.5f, tHuge, 0.001f)

        // 书脊宽度严格落在 [36f, 62f]
        val wEmpty = computeBookSpineWidthDp(0, 0L)
        val wSmall = computeBookSpineWidthDp(5, 20_000L)
        val wMid = computeBookSpineWidthDp(180, 600_000L)
        val wEpic = computeBookSpineWidthDp(2_000, 12_000_000L)

        assertTrue(wEmpty in 36f..62f)
        assertTrue(wSmall in 36f..62f)
        assertTrue(wMid in 36f..62f)
        assertTrue(wSmall < wMid)
        assertTrue(wMid < wEpic)
        assertEquals(62f, wEpic, 0.01f)

        // 书脊打包：所有书完整保留且每行不超宽
        val books = (1..12).map { i ->
            sampleBook(id = "b$i", title = "典藏卷第${i}册", chapterCount = i * 60, totalCharCount = i * 180_000L)
        }
        val rows = packSpinesIntoRows(books, availableWidthDp = 320f, gapDp = 4f)
        assertEquals(books.size, rows.sumOf { it.size })
        rows.forEach { row ->
            assertTrue(row.isNotEmpty())
            if (row.size > 1) {
                val width = row.sumOf { computeBookSpineWidthDp(it.chapterCount, it.totalCharCount).toDouble() } +
                    (row.size - 1) * 4.0
                assertTrue("Row width $width must fit within 320dp", width <= 320.05)
            }
        }

        // 4 种缺省封面版式确定性分发且全部可达
        val hitLayouts = (1..40).map { idx -> resolveFallbackCoverLayout("书目样本_$idx") }.toSet()
        assertEquals(FallbackCoverLayout.entries.toSet(), hitLayouts)
        assertEquals(resolveFallbackCoverLayout("红楼梦"), resolveFallbackCoverLayout("红楼梦"))
    }

    @Test
    fun shelfStyleConfig_defaultsAndBackwardCompatibleJsonSerialization() {
        val defaults = ReaderConfig()
        assertEquals(ShelfLayoutStyle.CLASSIC_GRID, defaults.shelfLayoutStyle)
        assertEquals(ShelfBoardMaterial.WARM_WOOD, defaults.shelfBoardMaterial)
        assertEquals(ShelfBadgeLevel.COMPACT, defaults.shelfBadgeLevel)
        assertEquals(ShelfHeroStyle.COMPACT_ISLAND, defaults.shelfHeroStyle)
        assertFalse(defaults.ambientShelfCanvas)
        assertEquals(4, ShelfLayoutStyle.entries.size)

        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            coerceInputValues = true
        }

        // 1. 旧版 DataStore JSON（含已精简的 EDITORIAL_LIST）必须无损回退 CLASSIC_GRID
        val legacyJson = """{"themeId":"parchment","shelfDensity":"SPACIOUS","shelfSortMode":"TITLE"}"""
        val decodedLegacy = json.decodeFromString<ReaderConfig>(legacyJson)
        assertEquals("parchment", decodedLegacy.themeId)
        assertEquals(ShelfDensity.SPACIOUS, decodedLegacy.shelfDensity)
        assertEquals(ShelfLayoutStyle.CLASSIC_GRID, decodedLegacy.shelfLayoutStyle)
        assertEquals(ShelfBoardMaterial.WARM_WOOD, decodedLegacy.shelfBoardMaterial)
        assertEquals(ShelfBadgeLevel.COMPACT, decodedLegacy.shelfBadgeLevel)
        assertEquals(ShelfHeroStyle.COMPACT_ISLAND, decodedLegacy.shelfHeroStyle)
        assertFalse(decodedLegacy.ambientShelfCanvas)

        val removedStyleJson = """{"shelfLayoutStyle":"EDITORIAL_LIST"}"""
        val decodedRemovedStyle = json.decodeFromString<ReaderConfig>(removedStyleJson)
        assertEquals(ShelfLayoutStyle.CLASSIC_GRID, decodedRemovedStyle.shelfLayoutStyle)

        // 2. 新版配置完整往返持久化，涵盖全部 4 套核心样式与材质组合
        for (style in ShelfLayoutStyle.entries) {
            val customized = ReaderConfig(
                shelfLayoutStyle = style,
                shelfBoardMaterial = ShelfBoardMaterial.FROSTED_GLASS,
                shelfBadgeLevel = ShelfBadgeLevel.CLEAN,
                shelfHeroStyle = ShelfHeroStyle.STUDY_HERO,
                ambientShelfCanvas = true
            )
            val encoded = json.encodeToString(customized)
            val roundTripped = json.decodeFromString<ReaderConfig>(encoded)
            assertEquals(style, roundTripped.shelfLayoutStyle)
            assertEquals(ShelfBoardMaterial.FROSTED_GLASS, roundTripped.shelfBoardMaterial)
            assertEquals(ShelfBadgeLevel.CLEAN, roundTripped.shelfBadgeLevel)
            assertEquals(ShelfHeroStyle.STUDY_HERO, roundTripped.shelfHeroStyle)
            assertTrue(roundTripped.ambientShelfCanvas)
        }
    }
}
