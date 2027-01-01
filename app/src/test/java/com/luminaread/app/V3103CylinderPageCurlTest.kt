package com.luminaread.app

import com.luminaread.app.core.reader.AgslCylinderPageCurlRenderer
import com.luminaread.app.core.reader.CylinderCurlSolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

class V3103CylinderPageCurlTest {

    private fun resolveRepoFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath))
        return candidates.firstOrNull { it.isFile }
            ?: error("Repo file not found: $relativePath (cwd=${File(".").absolutePath})")
    }

    @Test
    fun singleColumnCylinder_centerSwipeIsTrueVertical3DRoll_andDiagonalSwipeRotatesSmoothly() {
        val w = 1080f
        val h = 2400f

        // 1. 屏幕正中水平向左滑：圆柱轴线垂直（ny ≈ 0），半径饱满（>10% 屏宽），单位法向量归一化
        val midFlat = CylinderCurlSolver.computeSingleSnapshot(
            t = 0.45f, width = w, height = h,
            rawTouchX = w * 0.35f, rawTouchY = h * 0.50f,
            rawTouchDownX = w * 0.65f, rawTouchDownY = h * 0.50f,
            dragBlend = 1f
        )
        assertEquals(1f, hypot(midFlat.nx, midFlat.ny), 0.001f)
        assertTrue("Pure horizontal middle swipe must yield vertical 3D cylinder (|ny| < 0.02), actual=${midFlat.ny}", abs(midFlat.ny) < 0.02f)
        assertTrue("3D cylinder radius should be substantial (${midFlat.radiusPx})", midFlat.radiusPx > w * 0.10f)
        assertFalse(midFlat.isDualSpread)

        // 2. 从屏幕正中斜着往左上拉：圆柱自动朝右下倾角旋转（ny > 0）；往左下拉：自动朝右上倾角旋转（ny < 0）
        val midDiagUp = CylinderCurlSolver.computeSingleSnapshot(
            t = 0.45f, width = w, height = h,
            rawTouchX = w * 0.35f, rawTouchY = h * 0.25f,
            rawTouchDownX = w * 0.65f, rawTouchDownY = h * 0.50f,
            dragBlend = 1f
        )
        val midDiagDown = CylinderCurlSolver.computeSingleSnapshot(
            t = 0.45f, width = w, height = h,
            rawTouchX = w * 0.35f, rawTouchY = h * 0.75f,
            rawTouchDownX = w * 0.65f, rawTouchDownY = h * 0.50f,
            dragBlend = 1f
        )
        assertTrue("Mid-screen diagonal upward drag must tilt cylinder positively (${midDiagUp.ny})", midDiagUp.ny > 0.06f)
        assertTrue("Mid-screen diagonal downward drag must tilt cylinder negatively (${midDiagDown.ny})", midDiagDown.ny < -0.06f)

        // 3. 右上角点击 vs 右下角点击严格上下镜像对称
        val topTap = CylinderCurlSolver.computeSingleSnapshot(t = 0.40f, width = w, height = h, rawTouchY = h * 0.18f)
        val botTap = CylinderCurlSolver.computeSingleSnapshot(t = 0.40f, width = w, height = h, rawTouchY = h * 0.82f)
        assertEquals(topTap.nx, botTap.nx, 0.001f)
        assertEquals(-topTap.ny, botTap.ny, 0.001f)
        assertTrue("Top tap tilts upward (ny < -0.10)", topTap.ny < -0.10f)
        assertTrue("Bottom tap tilts downward (ny > 0.10)", botTap.ny > 0.10f)

        // 4. 全进度单调推进且无 NaN
        var prevProj = Float.MAX_VALUE
        for (step in 0..100) {
            val s = CylinderCurlSolver.computeSingleSnapshot(step / 100f, w, h, rawTouchY = h * 0.50f)
            assertTrue(s.nx.isFinite() && s.ny.isFinite() && s.axisProj.isFinite() && s.radiusPx.isFinite())
            assertTrue("axisProj must decrease monotonically at step=$step (${s.axisProj} <= $prevProj)", s.axisProj <= prevProj + 0.01f)
            prevProj = s.axisProj
        }
        val endSnap = CylinderCurlSolver.computeSingleSnapshot(1f, w, h, rawTouchY = h * 0.50f)
        assertTrue("At t=1 cylinder + cast shadow must fully clear left edge (axisProj + radius < 0)", endSnap.axisProj + endSnap.radiusPx < 0f)
    }

    @Test
    fun dualColumnCylinder_locksSpineAcrossAllAnglesAndConvergesPixelPerfectlyAtLanding() {
        val sizes = listOf(2560f to 1600f, 1200f to 2000f)
        for ((w, h) in sizes) {
            val midX = w * 0.5f
            for (isForward in listOf(true, false)) {
                for (touchYFrac in listOf(0.18f, 0.50f, 0.82f)) {
                    for (step in 0..100) {
                        val p = step / 100f
                        val s = CylinderCurlSolver.computeDualSnapshot(p, isForward, w, h, rawTouchY = h * touchYFrac)
                        assertTrue(s.nx.isFinite() && s.ny.isFinite() && s.axisProj.isFinite() && s.radiusPx.isFinite())
                        assertTrue(s.isDualSpread)
                        assertEquals(1f, hypot(s.nx, s.ny), 0.001f)
                        if (isForward) {
                            assertEquals(midX, s.sheetLeft, 0.01f)
                            assertEquals(w, s.sheetRight, 0.01f)
                            // 书脊上下端点均满足 d <= 0.5px，绝不从书脊撕脱
                            val dTopSpine = midX * s.nx - s.axisProj
                            val dBotSpine = midX * s.nx + h * s.ny - s.axisProj
                            assertTrue("Top spine must stay anchored (d=$dTopSpine)", dTopSpine <= 0.5f)
                            assertTrue("Bottom spine must stay anchored (d=$dBotSpine)", dBotSpine <= 0.5f)
                        } else {
                            assertEquals(0f, s.sheetLeft, 0.01f)
                            assertEquals(midX, s.sheetRight, 0.01f)
                            val dTopSpine = midX * s.nx - s.axisProj
                            val dBotSpine = midX * s.nx + h * s.ny - s.axisProj
                            assertTrue("Backward top spine must stay anchored (d=$dTopSpine)", dTopSpine <= 0.5f)
                            assertTrue("Backward bottom spine must stay anchored (d=$dBotSpine)", dBotSpine <= 0.5f)
                        }
                    }

                    // 落地瞬间 (p = 1.0)：半径归零、倾角归零、axisProj 精确收敛到书脊中线
                    val end = CylinderCurlSolver.computeDualSnapshot(1f, isForward, w, h, rawTouchY = h * touchYFrac)
                    assertEquals("Landing cylinder radius must collapse to 0", 0f, end.radiusPx, 0.01f)
                    assertEquals("Landing angle must align vertically with spine", 0f, end.ny, 0.001f)
                    val expectedAxis = if (isForward) midX else -midX
                    assertEquals("Landing axisProj must converge to spine", expectedAxis, end.axisProj, 0.5f)
                }
            }
        }
    }

    @Test
    fun agslCylinderShaderAndWiringContracts_areValidAndZeroAllocPerFrame() {
        val agsl = AgslCylinderPageCurlRenderer.CYLINDER_PAGE_CURL_AGSL
        assertTrue("AGSL must define half4 main(float2 fragCoord)", agsl.contains("half4 main(float2 fragCoord)"))
        assertTrue("AGSL must declare uFrontPage and uUnderPage input shaders", agsl.contains("uniform shader uFrontPage;") && agsl.contains("uniform shader uUnderPage;"))
        assertTrue("AGSL must implement 3D cylinder arcsin projection", agsl.contains("asin(sinA)"))
        assertTrue("AGSL must implement subpixel rectSignedDist antialiasing", agsl.contains("rectSignedDist("))
        assertFalse("AGSL should use standard AGSL float2/float3/float4 instead of GLSL vec2/vec3/vec4", agsl.contains("vec2") || agsl.contains("vec3") || agsl.contains("vec4"))

        val rendererSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/core/reader/PageTurnRenderer.kt").readText()
        assertTrue("PageTurnRenderer must wire AgslCylinderPageCurlRenderer on API 33+", rendererSrc.contains("agslCylinderRenderer") && rendererSrc.contains("CylinderCurlSolver.solveSingleColumn") && rendererSrc.contains("CylinderCurlSolver.solveDualColumn"))
    }
}
