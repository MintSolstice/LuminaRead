package com.luminaread.app

import com.luminaread.app.core.source.GlobalDownloadManager
import com.luminaread.app.ui.comic.computeWebtoonZoomVerticalPaddingDp
import com.luminaread.app.ui.reader.AiFloatingOrbPhysics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * LuminaRead v3.9.0 全面审核修复与多端云同步 3.0 契约防回归测试。
 */
class V390FullAuditAndSyncContractTest {

    private fun resolveRepoFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath)
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Repo file not found: $relativePath (cwd=${File(".").absolutePath})")
    }

    @Test
    fun sync30_touchLastReadAndAddReadSecondsNeverOverwriteUpdatedAt() {
        val daosSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/data/db/Daos.kt").readText()
        val touchMatch = Regex("""@Query\("([^"]+)"\)\s+suspend fun touchLastRead""").find(daosSrc)
        val addSecMatch = Regex("""@Query\("([^"]+)"\)\s+suspend fun addReadSeconds""").find(daosSrc)
        assertTrue("touchLastRead SQL must exist", touchMatch != null)
        assertTrue("addReadSeconds SQL must exist", addSecMatch != null)
        assertFalse(
            "touchLastRead must NEVER mutate updatedAt (causes phone to overwrite tablet progress)",
            touchMatch!!.groupValues[1].contains("updatedAt", ignoreCase = true)
        )
        assertFalse(
            "addReadSeconds must NEVER mutate updatedAt",
            addSecMatch!!.groupValues[1].contains("updatedAt", ignoreCase = true)
        )

        val syncSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/sync/SyncEngine.kt").readText()
        assertTrue("SyncEngine must support immediate exit push", syncSrc.contains("fun pushImmediateOnExit"))
        assertTrue("SyncEngine must auto-apply remote progress when untouched", syncSrc.contains("val autoAppliedSync"))
        assertTrue("SyncEngine must support .cbz cloud download", syncSrc.contains("importComicArchive"))

        val mainSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/MainActivity.kt").readText()
        assertTrue("MainActivity must pull cloud sync on ON_RESUME", mainSrc.contains("Lifecycle.Event.ON_RESUME"))
    }

    @Test
    fun dbMigration8To9_preservesReadingSessionsOnBookDeletion() {
        val entitiesSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/data/db/Entities.kt").readText()
        val sessionBlock = entitiesSrc.substringAfter("tableName = \"reading_sessions\"").substringBefore("data class ReadingSessionEntity")
        assertFalse("reading_sessions must not have CASCADE foreign key to books", sessionBlock.contains("ForeignKey.CASCADE"))

        val dbSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/data/db/LuminaDatabase.kt").readText()
        assertTrue("Database must be bumped to version 9", dbSrc.contains("version = 9"))
        assertTrue("Database must define MIGRATION_8_9", dbSrc.contains("val MIGRATION_8_9"))
    }

    @Test
    fun aiFloatingOrbPhysics_monotonicDragSafeMarginsAndCloseZone() {
        val minX = 24f
        val maxX = 1080f - 120f - 24f
        val minY = 200f
        val maxY = 2200f

        val step1 = AiFloatingOrbPhysics.computeDragPosition(
            startX = maxX, startY = 1200f,
            rootDx = -120f, rootDy = -80f,
            minX = minX, maxX = maxX, minY = minY, maxY = maxY,
            maxWidthPx = 1080f, maxHeightPx = 2400f, closeZoneHeightPx = 500f
        )
        val step2 = AiFloatingOrbPhysics.computeDragPosition(
            startX = maxX, startY = 1200f,
            rootDx = -240f, rootDy = -160f,
            minX = minX, maxX = maxX, minY = minY, maxY = maxY,
            maxWidthPx = 1080f, maxHeightPx = 2400f, closeZoneHeightPx = 500f
        )
        assertTrue("Drag left must monotonically decrease X without jitter", step2.x < step1.x && step1.x < maxX)
        assertTrue("Drag up must monotonically decrease Y without jitter", step2.y < step1.y && step1.y < 1200f)
        assertFalse(step2.inCloseZone)

        val dropClose = AiFloatingOrbPhysics.computeDragPosition(
            startX = 500f, startY = 1200f,
            rootDx = 0f, rootDy = 950f,
            minX = minX, maxX = maxX, minY = minY, maxY = maxY,
            maxWidthPx = 1080f, maxHeightPx = 2400f, closeZoneHeightPx = 500f
        )
        assertTrue("Bottom center drag must activate close zone", dropClose.inCloseZone)

        assertTrue(AiFloatingOrbPhysics.resolveDockSide(100f, 120f, 1080f))
        assertFalse(AiFloatingOrbPhysics.resolveDockSide(800f, 120f, 1080f))
        assertEquals(minX, AiFloatingOrbPhysics.dockTargetX(true, minX, maxX), 0.01f)
        assertEquals(maxX, AiFloatingOrbPhysics.dockTargetX(false, minX, maxX), 0.01f)
        assertEquals(40f, AiFloatingOrbPhysics.ORB_SIZE_DP, 0.01f)
        assertTrue("Edge margin must avoid full-screen gesture back zone", AiFloatingOrbPhysics.EDGE_MARGIN_DP >= 6f)
    }

    @Test
    fun apkSlimming_bundledTypicalFontAndCloudFontsContract() {
        val fontsDir = resolveRepoFile("app/src/main/assets/fonts")
        val bundledFontFiles = fontsDir.listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".ttf") || it.name.endsWith(".otf")) }
            ?.map { it.name }
            .orEmpty()
        assertEquals("Only typical core font lxgw_wenkai.ttf should remain bundled in APK", listOf("lxgw_wenkai.ttf"), bundledFontFiles)

        val openccDir = resolveRepoFile("app/src/main/assets/opencc")
        val redundantTsv = openccDir.listFiles()?.filter { it.name.endsWith(".tsv.gz") }.orEmpty()
        assertTrue("Redundant opencc .tsv.gz must be removed", redundantTsv.isEmpty())

        val manifestText = File(fontsDir, "fonts_manifest.json").readText()
        assertTrue(manifestText.contains("\"bundled\": true"))
        assertTrue(manifestText.contains("\"bundled\": false"))
        assertTrue(manifestText.contains("\"sha256\":"))
    }

    @Test
    fun webtoonZoomPadding_keepsTopAndBottomEdgesReachable() {
        assertEquals(0f, computeWebtoonZoomVerticalPaddingDp(800f, 1.0f), 0.01f)
        val padAt2x = computeWebtoonZoomVerticalPaddingDp(800f, 2.0f)
        // 中心缩放 2.0x 时，需要 800 * (2-1)/(2*2) = 200dp 纵向补偿留白，确保首图顶边精准落于 y=0
        assertEquals(200f, padAt2x, 0.01f)
        val padAt3x = computeWebtoonZoomVerticalPaddingDp(900f, 3.0f)
        assertEquals(300f, padAt3x, 0.01f)
    }

    @Test
    fun comicCacheInspection_dedupesLegacyAndVerifiesCompleteness() {
        val tempDir = Files.createTempDirectory("comic_cache_test").toFile()
        try {
            val payload = ByteArray(256) { 0x42 }
            File(tempDir, "0000.img").writeBytes(payload)
            File(tempDir, "0001.img").writeBytes(payload)
            // 混入旧格式 p_0.jpg 不应重复计数翻两遍
            File(tempDir, "p_0.jpg").writeBytes(payload)

            val partial = GlobalDownloadManager.inspectComicChapterCache(tempDir)
            assertEquals("Canonical files must be preferred without doubling legacy p_0.jpg", 2, partial.filesByIndex.size)
            assertFalse("Without _complete.json, cache must not be treated as complete", partial.isComplete)

            GlobalDownloadManager.writeComicCacheManifest(tempDir, expectedPages = 2, savedPages = 2)
            val full = GlobalDownloadManager.inspectComicChapterCache(tempDir)
            assertTrue("With matching _complete.json, cache must be complete", full.isComplete)

            GlobalDownloadManager.cleanupLegacyComicPageFiles(tempDir)
            assertFalse("Legacy p_0.jpg should be cleaned up", File(tempDir, "p_0.jpg").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun storageCleanupAndCoreExperienceContractsHold() {
        val settingsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/settings/SettingsScreen.kt").readText()
        val clearCacheBlock = settingsSrc.substringAfter("onClearCache = {").substringBefore("onClearOfflineComics = {")
        assertFalse(
            "One-tap clear cache must NEVER delete filesDir/books/*/comic_cache",
            clearCacheBlock.contains("""File(dir, "comic_cache").deleteRecursively()""")
        )

        val sourceMgrSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/source/OnlineSourceManager.kt").readText()
        assertTrue("Batch source test must prioritize checkKeyWord", sourceMgrSrc.contains("checkKeyWord"))

        val ambientSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/audio/AmbientSoundEngine.kt").readText()
        assertTrue("AmbientSoundEngine must avoid stealing audio focus during in-process TTS", ambientSrc.contains("suppressAudioFocusForInProcessTts"))

        val appServicesSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/viewmodel/AppServices.kt").readText()
        assertTrue("AppServices must own app-level cross-chapter TTS continuation", appServicesSrc.contains("fun startTtsWithAppContinuation"))

        // v3.9.1 契约：翻页相邻位图缓存必须把电量纳入 neighborStyleHash，防止翻页晋升位图沿用旧电量
        val pageTurnSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/reader/PageTurnCanvas.kt").readText()
        val neighborHashBlock = pageTurnSrc.substringAfter("val neighborStyleHash = remember(")
            .substringBefore("val styleHash = remember(")
        assertTrue(
            "neighborStyleHash must include batteryPercent so promoted page bitmaps always refresh on battery drop",
            neighborHashBlock.contains("batteryPercent")
        )

        val readerScreenSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/reader/ReaderScreen.kt").readText()
        assertTrue("rememberBatteryPercent must refresh on ON_RESUME", readerScreenSrc.contains("BATTERY_PROPERTY_CAPACITY") && readerScreenSrc.contains("Lifecycle.Event.ON_RESUME"))

        val updateSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/update/AppUpdateManager.kt").readText()
        assertFalse("AppUpdateManager must not use awaitAll() that lets one hung route discard fast winners", updateSrc.contains(".awaitAll()"))
        assertTrue("AppUpdateManager must use streaming first-winner race", updateSrc.contains("fun <T> raceCheckRoutesStreaming"))
    }
}
