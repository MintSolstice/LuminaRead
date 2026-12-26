package com.luminaread.app.ui.glass

import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.DailyReadingStat
import com.luminaread.app.core.model.ReadingStatsSummary
import com.luminaread.app.resolveIsComicBookSync
import com.luminaread.app.viewmodel.buildPaddedDailyReadingStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class V3210MotionAndPerformanceContractTest {

    @Test
    fun quantizeLightAngleBucket_uses2DegreeStepsAndHandlesEdgeValues() {
        assertEquals(42, quantizeLightAngleBucket(42.0f))
        assertEquals(42, quantizeLightAngleBucket(42.8f))
        assertEquals(44, quantizeLightAngleBucket(43.2f))
        assertEquals(0, quantizeLightAngleBucket(0.4f))
        assertEquals(-4, quantizeLightAngleBucket(-4.6f))
        // 非法步长自动兜底为 1°
        assertEquals(43, quantizeLightAngleBucket(42.7f, stepDeg = 0))
    }

    @Test
    fun resolveIsComicBookSync_hitsKnownOriginWithoutDbLookup() {
        assertEquals(true, resolveIsComicBookSync("comic_12345", null))
        assertEquals(true, resolveIsComicBookSync("local_abc", BookOriginType.LOCAL_COMIC.name))
        assertEquals(true, resolveIsComicBookSync("online_xyz", BookOriginType.ONLINE_COMIC.name))
        assertEquals(false, resolveIsComicBookSync("local_novel_1", BookOriginType.LOCAL_EPUB.name))
        assertEquals(false, resolveIsComicBookSync("local_novel_2", BookOriginType.LOCAL_TXT.name))
        assertEquals(false, resolveIsComicBookSync("online_novel_3", BookOriginType.ONLINE.name))
        assertEquals(false, resolveIsComicBookSync("web_article_4", BookOriginType.WEB_ARTICLE.name))
        assertNull(resolveIsComicBookSync("unknown_99", null))
        assertNull(resolveIsComicBookSync("unknown_99", ""))
    }

    @Test
    fun buildPaddedDailyReadingStats_fillsContinuousRangeAndPreservesRecordedDays() {
        val today = LocalDate.of(2026, 12, 27)
        val yesterday = today.minusDays(1)
        val tenDaysAgo = today.minusDays(10)

        val summary = ReadingStatsSummary(
            weeklyDailyMinutes = listOf(
                DailyReadingStat(
                    dateEpochDay = yesterday.toEpochDay(),
                    dateLabel = "12/26",
                    durationMinutes = 45,
                    charsRead = 12000
                )
            ),
            bookHeatmap = listOf(
                DailyReadingStat(
                    dateEpochDay = tenDaysAgo.toEpochDay(),
                    dateLabel = "12/17",
                    durationMinutes = 30,
                    charsRead = 8000
                )
            )
        )

        val days30 = buildPaddedDailyReadingStats(summary, today, 30)
        assertEquals(30, days30.size)
        assertEquals(today.minusDays(29).toEpochDay(), days30.first().dateEpochDay)
        assertEquals(today.toEpochDay(), days30.last().dateEpochDay)
        assertEquals(45, days30[28].durationMinutes)
        assertEquals(30, days30[19].durationMinutes)
        assertEquals(0, days30.last().durationMinutes)

        val days112 = buildPaddedDailyReadingStats(summary, today, 112)
        assertEquals(112, days112.size)
        assertEquals(today.minusDays(111).toEpochDay(), days112.first().dateEpochDay)
        assertEquals(0, buildPaddedDailyReadingStats(summary, today, 0).size)
    }

    @Test
    fun mainTopChromeHost_preservesNewOwnerWhenOldOwnerClears() {
        val host = MainTopChromeHost()
        val ownerA = Any()
        val ownerB = Any()
        val slotA = TopChromeSlot(
            ownerToken = ownerA,
            initialHeaderHorizontalStart = androidx.compose.ui.unit.Dp(14f),
            initialHeaderHorizontalEnd = androidx.compose.ui.unit.Dp(14f),
            initialEffectiveHeaderTop = androidx.compose.ui.unit.Dp(24f),
            initialStatusBarTopInset = androidx.compose.ui.unit.Dp(18f),
            initialEnableStatusBarScrim = true,
            scrollOverlapProvider = { 0f },
            onMeasuredHeightPx = {},
            initialHeaderContent = {}
        )
        val slotB = TopChromeSlot(
            ownerToken = ownerB,
            initialHeaderHorizontalStart = androidx.compose.ui.unit.Dp(14f),
            initialHeaderHorizontalEnd = androidx.compose.ui.unit.Dp(14f),
            initialEffectiveHeaderTop = androidx.compose.ui.unit.Dp(24f),
            initialStatusBarTopInset = androidx.compose.ui.unit.Dp(18f),
            initialEnableStatusBarScrim = true,
            scrollOverlapProvider = { 0.5f },
            onMeasuredHeightPx = {},
            initialHeaderContent = {}
        )

        host.publish(slotA)
        assertSame(slotA, host.activeSlot)
        // 新 Tab 接管后，旧 Tab 清理不得误伤新 Tab
        host.publish(slotB)
        host.clearIfOwner(ownerA)
        assertSame(slotB, host.activeSlot)
        assertTrue(host.activeSlot?.ownerToken === ownerB)

        // 当前持有者主动清理才会清空
        host.clearIfOwner(ownerB)
        assertNull(host.activeSlot)
        assertFalse(host.activeSlot != null)
    }
}
