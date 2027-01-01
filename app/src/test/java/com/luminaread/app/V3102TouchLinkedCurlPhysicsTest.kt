package com.luminaread.app

import com.luminaread.app.core.reader.PageTurnRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class V3102TouchLinkedCurlPhysicsTest {

    private fun resolveRepoFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.firstOrNull { it.isFile }
            ?: error("Repo file not found: $relativePath (cwd=${File(".").absolutePath})")
    }

    @Test
    fun threeZoneTapAndDrag_topMiddleBottomBehaveDistinctlyAndSmoothly() {
        val w = 1080f
        val h = 2400f

        // 1. 上角区点击（y = 0.20H）：必须从右上角掀起（fromTop = true, ay 靠近顶边）
        val topTap = PageTurnRenderer.computeBezierCurlSnapshot(0.45f, w, h, rawTouchY = h * 0.20f)
        assertTrue("Top zone tap must curl from top corner", topTap.fromTop)
        assertTrue("Top zone ay=${topTap.ay} should stay in upper half", topTap.ay < h * 0.35f)

        // 2. 下角区点击（y = 0.80H）：必须从右下角掀起，且与上角区严格镜像对称
        val botTap = PageTurnRenderer.computeBezierCurlSnapshot(0.45f, w, h, rawTouchY = h * 0.80f)
        assertFalse("Bottom zone tap must curl from bottom corner", botTap.fromTop)
        assertEquals(topTap.ax, botTap.ax, 0.01f)
        assertEquals(h - topTap.ay, botTap.ay, 0.01f)

        // 3. 正中平卷区（y = 0.50H）：不再强行只翘右下角，而是贯穿整页宽幅垂直平卷（dx == ix 且纸背饱满）
        val midFlat = PageTurnRenderer.computeBezierCurlSnapshot(0.45f, w, h, rawTouchY = h * 0.50f, dragBlend = 1f, rawTouchX = w * 0.45f, rawTouchDownX = w * 0.90f, rawTouchDownY = h * 0.50f)
        assertEquals("Center horizontal swipe should be vertical full-height roll (dx == ix)", midFlat.dx, midFlat.ix, 1.5f)
        assertTrue("Vertical roll back width (dx - ax) should be wide and substantial", midFlat.dx - midFlat.ax > w * 0.12f)

        // 4. 穿过屏幕正中线（0.49H -> 0.50H -> 0.51H）折脊 X 位置绝对连续、零跳变
        val aboveMid = PageTurnRenderer.computeBezierCurlSnapshot(0.45f, w, h, rawTouchY = h * 0.49f, dragBlend = 1f, rawTouchX = w * 0.45f, rawTouchDownX = w * 0.90f, rawTouchDownY = h * 0.50f)
        val belowMid = PageTurnRenderer.computeBezierCurlSnapshot(0.45f, w, h, rawTouchY = h * 0.51f, dragBlend = 1f, rawTouchX = w * 0.45f, rawTouchDownX = w * 0.90f, rawTouchDownY = h * 0.50f)
        assertTrue("Crossing midline must not jump ridge dx (above=${aboveMid.dx}, below=${belowMid.dx})", abs(aboveMid.dx - belowMid.dx) < 3f)
        assertTrue("Crossing midline must not jump ax (above=${aboveMid.ax}, below=${belowMid.ax})", abs(aboveMid.ax - belowMid.ax) < 1f)
    }

    @Test
    fun activeDrag2D_tracksFingerXAndYDirectlyInTopAndBottomCorners() {
        val w = 1080f
        val h = 2400f

        // 右上角拖到不同 X/Y：自由角 ax/ay 实时跟着手指走
        val topDragNear = PageTurnRenderer.computeBezierCurlSnapshot(
            t = 0.25f, width = w, height = h,
            rawTouchY = h * 0.22f, dragBlend = 1f,
            rawTouchX = w * 0.72f, rawTouchDownX = w * 0.92f, rawTouchDownY = h * 0.18f
        )
        val topDragFar = PageTurnRenderer.computeBezierCurlSnapshot(
            t = 0.55f, width = w, height = h,
            rawTouchY = h * 0.36f, dragBlend = 1f,
            rawTouchX = w * 0.38f, rawTouchDownX = w * 0.92f, rawTouchDownY = h * 0.18f
        )
        assertTrue(topDragNear.fromTop && topDragFar.fromTop)
        assertTrue("Dragging further left must move ax left (${topDragFar.ax} < ${topDragNear.ax})", topDragFar.ax < topDragNear.ax - w * 0.25f)
        assertTrue("Dragging top corner downward must pull ay downward (${topDragFar.ay} > ${topDragNear.ay})", topDragFar.ay > topDragNear.ay + h * 0.08f)

        // 中段起手拖着拖着向上拉进上角区，自动无缝长出斜卷；拖进下角区无缝转向右下斜卷
        val centerPullUp = PageTurnRenderer.computeBezierCurlSnapshot(
            t = 0.45f, width = w, height = h,
            rawTouchY = h * 0.18f, dragBlend = 1f,
            rawTouchX = w * 0.45f, rawTouchDownX = w * 0.90f, rawTouchDownY = h * 0.50f
        )
        assertTrue("Pulling center drag upward should angle from top", centerPullUp.fromTop)
        assertTrue("Pulling center drag upward should lift ay clearly (${centerPullUp.ay})", centerPullUp.ay > h * 0.10f)
    }

    @Test
    fun dualColumnThreeZone_followsTopCenterBottomAcrossSpineWithoutCrossingMidline() {
        val w = 2560f
        val h = 1600f
        val midX = w * 0.5f

        val topDual = PageTurnRenderer.computeDualSpreadCurlSnapshot(
            t = 0.45f, width = w, height = h,
            rawTouchY = h * 0.18f, dragBlend = 1f,
            rawTouchX = w * 0.55f, rawTouchDownX = w * 0.92f, rawTouchDownY = h * 0.18f
        )
        val midDual = PageTurnRenderer.computeDualSpreadCurlSnapshot(
            t = 0.45f, width = w, height = h,
            rawTouchY = h * 0.50f, dragBlend = 1f,
            rawTouchX = w * 0.55f, rawTouchDownX = w * 0.92f, rawTouchDownY = h * 0.50f
        )
        val botDual = PageTurnRenderer.computeDualSpreadCurlSnapshot(
            t = 0.45f, width = w, height = h,
            rawTouchY = h * 0.82f, dragBlend = 1f,
            rawTouchX = w * 0.55f, rawTouchDownX = w * 0.92f, rawTouchDownY = h * 0.82f
        )

        assertTrue("Dual top drag must curl from top", topDual.fromTop)
        assertFalse("Dual bottom drag must curl from bottom", botDual.fromTop)
        assertEquals("Dual center drag must be flat vertical roll across spread", midDual.dx, midDual.ix, 1.5f)
        assertTrue("All 3 zones must keep fold anchor ex right of spine", topDual.ex > midX && midDual.ex > midX && botDual.ex > midX)
        assertTrue("All 3 zones must keep curl base cx at/right of spine", topDual.cx >= midX - 0.5f && midDual.cx >= midX - 0.5f && botDual.cx >= midX - 0.5f)

        val canvasSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/reader/PageTurnCanvas.kt").readText()
        assertTrue("PageTurnCanvas must propagate touchDownX and touchDownY for 3-zone curl", canvasSrc.contains("touchDownX = touchDownX") && canvasSrc.contains("touchDownY = touchDownY"))
    }
}
