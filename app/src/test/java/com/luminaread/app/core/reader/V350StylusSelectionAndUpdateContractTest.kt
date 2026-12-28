package com.luminaread.app.core.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class V350StylusSelectionAndUpdateContractTest {

    @Test
    fun `action bar places above selection by default with clearance for top handle`() {
        val density = 3f
        val bounds = SelectionBoundsBox(
            left = 120f,
            top = 900f,
            right = 840f,
            bottom = 1020f,
            firstLineCenterX = 480f,
            lastLineCenterX = 480f
        )
        val placement = SelectionAndStylusPolicy.computeActionBarPlacement(
            bounds = bounds,
            fallbackAnchorX = 480f,
            fallbackAnchorY = 960f,
            barWidthPx = 900f,
            barHeightPx = 420f,
            containerWidthPx = 1200f,
            containerHeightPx = 2400f,
            topSafeInsetPx = 90f,
            bottomSafeInsetPx = 72f,
            density = density
        )
        assertTrue("首行上方空间充裕时必须优先贴在选区上方", placement.isPlacedAbove)
        // 浮条底边必须完全在选区首行之上并留出至少 30dp 水滴间隙
        assertTrue(placement.yPx + 420f <= bounds.top - 29f * density)
    }

    @Test
    fun `action bar flips below selection when near top edge without overlapping text`() {
        val density = 3f
        val bounds = SelectionBoundsBox(
            left = 100f,
            top = 220f,
            right = 900f,
            bottom = 360f,
            firstLineCenterX = 500f,
            lastLineCenterX = 500f
        )
        val placement = SelectionAndStylusPolicy.computeActionBarPlacement(
            bounds = bounds,
            fallbackAnchorX = 500f,
            fallbackAnchorY = 260f,
            barWidthPx = 900f,
            barHeightPx = 420f,
            containerWidthPx = 1200f,
            containerHeightPx = 2400f,
            topSafeInsetPx = 90f,
            bottomSafeInsetPx = 72f,
            density = density
        )
        assertFalse("选区紧贴顶部时浮条必须自动翻到末行正下方", placement.isPlacedAbove)
        assertTrue("下方浮条顶边必须严格在选区末行下方且避开下水滴", placement.yPx >= bounds.bottom + 29f * density)
    }

    @Test
    fun `action bar aligns to active column in dual-column spread`() {
        val density = 2f
        val bounds = SelectionBoundsBox(
            left = 100f,
            top = 600f,
            right = 1900f,
            bottom = 900f,
            firstLineCenterX = 420f,
            lastLineCenterX = 1600f,
            spansMultipleColumns = true
        )
        val placement = SelectionAndStylusPolicy.computeActionBarPlacement(
            bounds = bounds,
            fallbackAnchorX = 1600f,
            fallbackAnchorY = 900f,
            barWidthPx = 760f,
            barHeightPx = 280f,
            containerWidthPx = 2200f,
            containerHeightPx = 1400f,
            topSafeInsetPx = 48f,
            bottomSafeInsetPx = 48f,
            density = density
        )
        assertTrue(placement.isPlacedAbove)
        // 上方停靠时应对齐左栏首行中心（420 - 380 = 40px）
        assertEquals(40f, placement.xPx, 2f)
    }

    @Test
    fun `stylus intent and palm rejection rules enforce dual-channel reading`() {
        assertEquals(
            StylusPointerIntent.DIRECT_HIGHLIGHT,
            SelectionAndStylusPolicy.resolveStylusIntent(
                isStylus = true,
                isEraser = false,
                isStylusButtonPressed = false,
                stylusDirectHighlightEnabled = true
            )
        )
        assertEquals(
            StylusPointerIntent.ERASE_HIGHLIGHT,
            SelectionAndStylusPolicy.resolveStylusIntent(
                isStylus = true,
                isEraser = false,
                isStylusButtonPressed = true,
                stylusDirectHighlightEnabled = true
            )
        )
        assertEquals(
            StylusPointerIntent.ERASE_HIGHLIGHT,
            SelectionAndStylusPolicy.resolveStylusIntent(
                isStylus = false,
                isEraser = true,
                isStylusButtonPressed = false,
                stylusDirectHighlightEnabled = false
            )
        )
        assertEquals(
            StylusPointerIntent.NORMAL_TOUCH,
            SelectionAndStylusPolicy.resolveStylusIntent(
                isStylus = true,
                isEraser = false,
                isStylusButtonPressed = false,
                stylusDirectHighlightEnabled = false
            )
        )

        // 手掌防误触：笔尖悬停/接触/420ms 冷却期内屏蔽手掌 Touch，超窗后恢复正常
        assertTrue(
            SelectionAndStylusPolicy.shouldRejectTouchForPalm(
                isTouchPointer = true,
                stylusDirectHighlightEnabled = true,
                isStylusHovering = true,
                isStylusActivelyDown = false,
                lastStylusEventUptimeMs = 1000L,
                nowUptimeMs = 1100L
            )
        )
        assertTrue(
            SelectionAndStylusPolicy.shouldRejectTouchForPalm(
                isTouchPointer = true,
                stylusDirectHighlightEnabled = true,
                isStylusHovering = false,
                isStylusActivelyDown = false,
                lastStylusEventUptimeMs = 1000L,
                nowUptimeMs = 1350L
            )
        )
        assertFalse(
            SelectionAndStylusPolicy.shouldRejectTouchForPalm(
                isTouchPointer = true,
                stylusDirectHighlightEnabled = true,
                isStylusHovering = false,
                isStylusActivelyDown = false,
                lastStylusEventUptimeMs = 1000L,
                nowUptimeMs = 1500L
            )
        )
        assertFalse(
            SelectionAndStylusPolicy.shouldRejectTouchForPalm(
                isTouchPointer = false,
                stylusDirectHighlightEnabled = true,
                isStylusHovering = true,
                isStylusActivelyDown = true,
                lastStylusEventUptimeMs = 1000L,
                nowUptimeMs = 1050L
            )
        )
    }

    @Test
    fun `findHighlightAtOffset prefers tightest overlapping annotation`() {
        val list = listOf(10 to 50, 18 to 26, 60 to 80)
        val hit = SelectionAndStylusPolicy.findHighlightAtOffset(
            highlights = list,
            charOffset = 22,
            startOf = { it.first },
            endOf = { it.second }
        )
        assertNotNull(hit)
        assertEquals(18 to 26, hit)
    }

    @Test
    fun `source contracts enforce v350 update persistence, stylus keys, and highlight style persistence`() {
        val root = locateProjectRoot()
        val updateMgr = File(root, "app/src/main/java/com/luminaread/app/core/update/AppUpdateManager.kt").readText()
        val updateSvc = File(root, "app/src/main/java/com/luminaread/app/core/update/AppUpdateDownloadService.kt").readText()
        val mainActivity = File(root, "app/src/main/java/com/luminaread/app/MainActivity.kt").readText()
        val readerScreen = File(root, "app/src/main/java/com/luminaread/app/ui/reader/ReaderScreen.kt").readText()
        val pageCanvas = File(root, "app/src/main/java/com/luminaread/app/core/reader/PageTurnCanvas.kt").readText()

        assertTrue("安装包目录应使用持久化 filesDir/updates 防系统清缓存", updateMgr.contains("File(appContext.filesDir, \"updates\")"))
        assertTrue("应具备 HTTP Range 断点续传请求头", updateMgr.contains("\"Range\", \"bytes=\$existingBytes-\""))
        assertTrue("进度刷新应通过 NotificationManager 静默更新而非循环 startForegroundService", updateSvc.contains("nm.notify("))
        assertTrue("启动自动检查应受 updateAutoCheckOnLaunch 控制且不走 12h 阻塞冷却", mainActivity.contains("respectCooldown = false"))
        assertTrue("应适配触控笔侧键与方向键翻页", mainActivity.contains("KEYCODE_PAGE_DOWN") && mainActivity.contains("KEYCODE_STYLUS_BUTTON_PRIMARY"))
        assertTrue("ReaderScreen 必须接通 onHighlightWithStyle 修复直线/波浪落库", readerScreen.contains("onHighlightWithStyle ="))
        assertTrue("PageTurnCanvas 必须包含手指放大镜与触控笔悬停逻辑", pageCanvas.contains("loupeFocusPos") && pageCanvas.contains("stylusHoverPos"))
    }

    private fun locateProjectRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(4) {
            if (File(dir, "app/src/main/java").isDirectory) return dir
            dir = dir.parentFile ?: return dir
        }
        return dir
    }
}
