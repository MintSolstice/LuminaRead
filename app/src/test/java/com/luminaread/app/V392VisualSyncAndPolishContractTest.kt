package com.luminaread.app

import com.luminaread.app.core.sync.SyncConflict
import com.luminaread.app.core.sync.SyncEngine
import com.luminaread.app.core.sync.SyncManifest
import com.luminaread.app.core.sync.SyncedBookRecord
import com.luminaread.app.ui.components.computeSliderFractionFromTouchX
import com.luminaread.app.ui.components.computeSliderThumbCenterX
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V392VisualSyncAndPolishContractTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun resolveRepoFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.firstOrNull { it.isFile }
            ?: error("Unable to locate $relativePath from ${File(".").absolutePath}")
    }

    @Test
    fun syncModels_backwardsCompatibleAndPreserveDeviceMetadata() {
        val legacyManifest = """{"schemaVersion":1,"appVersion":"3.9.0","updatedAt":1000,"deviceName":"MiPad"}"""
        val decodedManifest = json.decodeFromString<SyncManifest>(legacyManifest)
        assertEquals("MiPad", decodedManifest.deviceName)
        assertEquals("", decodedManifest.deviceId)
        assertEquals(0L, decodedManifest.booksUpdatedAt)

        val v392Record = SyncedBookRecord(
            syncKey = "online:test1",
            title = "剑来",
            currentChapterIndex = 88,
            lastDeviceId = "dev-pad-01",
            lastDeviceName = "Xiaomi Pad 6"
        )
        val roundTrip = json.decodeFromString<SyncedBookRecord>(json.encodeToString(v392Record))
        assertEquals("dev-pad-01", roundTrip.lastDeviceId)
        assertEquals("Xiaomi Pad 6", roundTrip.lastDeviceName)
    }

    @Test
    fun crossDeviceAdoptPolicy_handlesNewerAndClockSkewGracefully() {
        // 1. 远端更新时间戳严格大于本地 -> 必然接纳
        assertTrue(
            SyncEngine.shouldAdoptRemoteProgress(
                localUpdatedAt = 1_000_000L,
                remoteUpdatedAt = 1_005_000L,
                localChapterIndex = 10,
                remoteChapterIndex = 12,
                localCharOffset = 0,
                remoteCharOffset = 0,
                isOtherDevice = true,
                userAlreadyNavigatedInSession = false
            )
        )

        // 2. 另一设备时钟略慢 45 秒，但章节进度明显更靠前且本机未翻页 -> 接纳
        assertTrue(
            SyncEngine.shouldAdoptRemoteProgress(
                localUpdatedAt = 1_045_000L,
                remoteUpdatedAt = 1_000_000L,
                localChapterIndex = 10,
                remoteChapterIndex = 15,
                localCharOffset = 0,
                remoteCharOffset = 0,
                isOtherDevice = true,
                userAlreadyNavigatedInSession = false
            )
        )

        // 3. 本机已在本轮翻页且时间戳更新 -> 绝不被旧记录反向覆盖
        assertFalse(
            SyncEngine.shouldAdoptRemoteProgress(
                localUpdatedAt = 1_045_000L,
                remoteUpdatedAt = 1_000_000L,
                localChapterIndex = 10,
                remoteChapterIndex = 15,
                localCharOffset = 0,
                remoteCharOffset = 0,
                isOtherDevice = true,
                userAlreadyNavigatedInSession = true
            )
        )

        // 4. 同设备旧记录不接纳
        assertFalse(
            SyncEngine.shouldAdoptRemoteProgress(
                localUpdatedAt = 1_045_000L,
                remoteUpdatedAt = 1_000_000L,
                localChapterIndex = 10,
                remoteChapterIndex = 15,
                localCharOffset = 0,
                remoteCharOffset = 0,
                isOtherDevice = false,
                userAlreadyNavigatedInSession = false
            )
        )
    }

    @Test
    fun sliderTouchMapping_alignsExactlyWithThumbCenterBounds() {
        val widthPx = 400f
        val rPx = 16f
        assertEquals(0f, computeSliderFractionFromTouchX(rPx, widthPx, rPx), 0.0001f)
        assertEquals(0.5f, computeSliderFractionFromTouchX(widthPx * 0.5f, widthPx, rPx), 0.0001f)
        assertEquals(1f, computeSliderFractionFromTouchX(widthPx - rPx, widthPx, rPx), 0.0001f)

        // 往返校验：用圆心位置反推 fraction 误差为 0
        for (f in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val cx = computeSliderThumbCenterX(widthPx, f, rPx)
            assertEquals(f, computeSliderFractionFromTouchX(cx, widthPx, rPx), 0.005f)
        }
    }

    @Test
    fun sourceContracts_enforceOpticsSyncOfflineCurlSelectionAndTabletParity() {
        val glassSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt").readText()
        assertTrue("LuminaGlass must keep zero-RT shadow = { null }", glassSrc.contains("shadow = { null }"))
        assertTrue("LuminaGlass must keep zero-RT innerShadow = { null }", glassSrc.contains("innerShadow = { null }"))
        assertTrue("LuminaGlass must provide CachedGlassOuterShadow", glassSrc.contains("object CachedGlassOuterShadow"))
        assertTrue("LuminaGlass AGSL glint must include 360° SDF inner depth layer", glassSrc.contains("层 5：360° 实时 SDF 玻璃内壁立体厚光深层"))
        assertTrue("LuminaGlass must support preferDepthEffect on compact chrome", glassSrc.contains("preferDepthEffect: Boolean = false"))
        assertTrue("LuminaGlass must draw touch edge reveal after drawContent on cards", glassSrc.contains("drawGlassTouchEdgeReveal("))

        val mainSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/MainActivity.kt").readText()
        assertTrue("MainActivity bottom nav must opt into preferDepthEffect", mainSrc.contains("preferDepthEffect = true"))
        assertTrue("MainActivity tablet rail must opt into useSoftOuterShadow", mainSrc.contains("useSoftOuterShadow = true"))
        assertTrue("MainActivity entering book must invoke syncProgressFast", mainSrc.contains("syncProgressFast(activeBookId = openingBookId"))

        val webDavSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/sync/WebDavStorageDriver.kt").readText()
        assertTrue("WebDavStorageDriver must cache ensured dirs process-wide", webDavSrc.contains("globalEnsuredDirs"))
        assertTrue("WebDavStorageDriver must retry transient 429/5xx", webDavSrc.contains("executeWithRetry("))

        val readerVmSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/viewmodel/ReaderViewModel.kt").readText()
        assertTrue("ReaderViewModel must open cached online books offline-first", readerVmSrc.contains("Offline-First 离线优先秒开"))
        assertFalse("ReaderViewModel must not toast network unavailable when cached", readerVmSrc.contains("网络不可用，已切换为离线缓存章节"))
        assertTrue("ReaderViewModel must support restoreFromSyncUndo", readerVmSrc.contains("fun restoreFromSyncUndo("))

        val readerScreenSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/reader/ReaderScreen.kt").readText()
        assertTrue("ReaderScreen must render ReaderSyncAutoJumpUndoBanner inside readerWidthDp", readerScreenSrc.contains("ReaderSyncAutoJumpUndoBanner("))

        val comicSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/comic/ComicReaderScreen.kt").readText()
        assertTrue("ComicReaderScreen must render ReaderSyncAutoJumpUndoBanner for tablet parity", comicSrc.contains("ReaderSyncAutoJumpUndoBanner("))

        val curlSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/reader/PageTurnRenderer.kt").readText()
        assertFalse("Single-column curl must remove misaligned straight white line", curlSrc.contains("canvas.drawLine(backTopX, 0f, backBotX, height, creasePaint)"))

        val dictSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/reader/DictPopupCard.kt").readText()
        assertTrue("TextSelectionActionBar must use single-pass layout placement", dictSrc.contains("单帧精确布局"))

        val sliderSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/components/SafeSettingsControls.kt").readText()
        assertFalse("Slider thumb must remove off-center highlight dot", sliderSrc.contains("cx - rPx * 0.20f"))

        val conflict = SyncConflict(
            bookId = "b1",
            syncKey = "online:k1",
            remoteChapterIndex = 5,
            remoteCharOffset = 100,
            remoteOverallProgress = 0.5f,
            remoteUpdatedAt = 1000L,
            remoteDeviceName = "Xiaomi Pad",
            previousChapterIndex = 2
        )
        assertEquals("Xiaomi Pad", conflict.remoteDeviceName)
        assertEquals(2, conflict.previousChapterIndex)
    }
}
