package com.luminaread.app.ui.glass

import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class V341OpticsGyroAndTabPerfContractTest {

    @Test
    fun remapGyroToDisplay_handlesAllFourDisplayRotations() {
        assertEquals(1.2f to -0.8f, remapGyroToDisplay(1.2f, -0.8f, Surface.ROTATION_0))
        assertEquals(0.8f to 1.2f, remapGyroToDisplay(1.2f, -0.8f, Surface.ROTATION_90))
        assertEquals(-1.2f to 0.8f, remapGyroToDisplay(1.2f, -0.8f, Surface.ROTATION_180))
        assertEquals(-0.8f to -1.2f, remapGyroToDisplay(1.2f, -0.8f, Surface.ROTATION_270))
    }

    @Test
    fun gyroTiltIntegrator_respondsSmoothlyWithoutHardLockAndRecentersInA1Window() {
        val integrator = GyroTiltIntegrator()
        assertEquals(GOLDEN_STATIC_LIGHT_ANGLE, integrator.targetAngleDeg(), 0.001f)
        assertTrue(integrator.isSettledAtCenter())

        // 极微弱传感器噪声死区应被滤除，桌面静止 0 唤醒
        assertFalse(integrator.onGyroSample(0.01f, -0.02f, 0.016f))
        assertEquals(GOLDEN_STATIC_LIGHT_ANGLE, integrator.targetAngleDeg(), 0.001f)

        // 手腕向左/右轻晃（任何正坐/平躺/侧躺下角速度均相同响应）
        repeat(15) {
            assertTrue(integrator.onGyroSample(0f, -1.8f, 0.016f))
        }
        val tiltedRightBeam = integrator.targetAngleDeg()
        assertTrue("Expected noticeable positive beam shift, got $tiltedRightBeam", tiltedRightBeam > GOLDEN_STATIC_LIGHT_ANGLE + 25f)
        assertTrue("Soft tanh bound must stay within golden range", tiltedRightBeam < GOLDEN_STATIC_LIGHT_ANGLE + 64f)

        // 极端大幅连续转动后仍受 tanh 柔边保护，且反向轻晃立即可回转不卡死
        repeat(120) {
            integrator.onGyroSample(0f, -4.0f, 0.016f)
        }
        val peakAngle = integrator.targetAngleDeg()
        assertTrue("Peak must stay smoothly bounded below +64°", peakAngle < GOLDEN_STATIC_LIGHT_ANGLE + 64f)
        repeat(12) {
            integrator.onGyroSample(0f, 3.0f, 0.016f)
        }
        assertTrue("Reverse twist must immediately move beam back", integrator.targetAngleDeg() < peakAngle - 1.5f)

        // A1 温和自回中：手停稳约 2.6~3.0 秒后回落到 90%+ 居中，继续衰减最终完全归中休眠
        integrator.reset()
        repeat(15) { integrator.onGyroSample(0f, -2.0f, 0.016f) }
        val startOffset = abs(integrator.targetAngleDeg() - GOLDEN_STATIC_LIGHT_ANGLE)
        repeat(175) { integrator.decay(0.016f) } // ~2.8 秒
        val after28SecOffset = abs(integrator.targetAngleDeg() - GOLDEN_STATIC_LIGHT_ANGLE)
        assertTrue(
            "Expected >=85% recenter after ~2.8s (start=$startOffset, after=$after28SecOffset)",
            after28SecOffset < startOffset * 0.16f
        )
        repeat(400) { integrator.decay(0.016f) }
        assertTrue("Must settle cleanly at center for 0-CPU sleep", integrator.isSettledAtCenter())
        assertEquals(GOLDEN_STATIC_LIGHT_ANGLE, integrator.targetAngleDeg(), 0.01f)
    }

    @Test
    fun adaptiveGravityTiltTracker_worksSupineAndSideLyingWithoutDeadlock() {
        // 1. 平躺仰卧（屏幕朝下，az = -9.8）：旧版 abs(az) 会把仰卧误判成放桌面锁死在 45°
        val supineTracker = AdaptiveGravityTiltTracker()
        repeat(10) { supineTracker.onGravitySample(0f, 0f, -9.8f, 0.02f) }
        val supineBaseline = supineTracker.onGravitySample(0f, 0f, -9.8f, 0.02f)
        assertEquals(GOLDEN_STATIC_LIGHT_ANGLE, supineBaseline, 0.5f)
        // 平躺下轻歪手腕 ~22°（ax = 3.6, az = -9.1）必须立刻产生鲜明光束偏移
        val supineTilted = supineTracker.onGravitySample(3.6f, 0f, -9.1f, 0.02f)
        assertTrue(
            "Supine tilt must move light angle noticeably (got $supineTilted)",
            abs(supineTilted - GOLDEN_STATIC_LIGHT_ANGLE) > 18f
        )

        // 2. 左侧躺（重力全落 X 轴 ax = +9.8）：旧版 coerceIn(±80°) 会死死卡在边界动弹不得
        val sideTracker = AdaptiveGravityTiltTracker()
        repeat(10) { sideTracker.onGravitySample(9.8f, 0f, 0f, 0.02f) }
        val sideBaseline = sideTracker.onGravitySample(9.8f, 0f, 0f, 0.02f)
        assertEquals(GOLDEN_STATIC_LIGHT_ANGLE, sideBaseline, 0.5f)
        // 侧躺下轻转手腕（az = 3.4, ax = 9.2）必须产生鲜明光束偏移
        val sideTilted = sideTracker.onGravitySample(9.2f, 0f, 3.4f, 0.02f)
        assertTrue(
            "Side-lying tilt must move light angle noticeably (got $sideTilted)",
            abs(sideTilted - GOLDEN_STATIC_LIGHT_ANGLE) > 18f
        )
        // 保持新姿势静止数秒后自动平滑归中
        var settled = sideTilted
        repeat(450) { settled = sideTracker.onGravitySample(9.2f, 0f, 3.4f, 0.02f) }
        assertTrue("Adaptive zero-point should recenter when held steady (got $settled)", abs(settled - GOLDEN_STATIC_LIGHT_ANGLE) < 3.0f)
    }

    @Test
    fun v341ZeroCardFlashBreathFreezeAnd120HzContractsHold() {
        assertEquals(780f, LuminaMotion.MAIN_TAB_SLIDE_STIFFNESS, 0.01f)
        assertEquals(0.96f, LuminaMotion.MAIN_TAB_SLIDE_DAMPING, 0.001f)
        assertEquals(0.004f, LuminaMotion.MAIN_TAB_VISIBILITY_THRESHOLD, 0.0001f)
        assertEquals(0f, LuminaMotion.MAIN_TAB_SOFT_FADE_DEPTH, 0.0001f)

        val mainSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/MainActivity.kt").readText()
        val physicsSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LiquidGlassPhysics.kt").readText()
        val glassSrc = resolveRepoFile("app/src/main/java/com/luminaread/app/ui/glass/LuminaGlass.kt").readText()

        // 1. 全站卡片与顶栏归位基准坐标接入（onPlaced 严格先父后子零竞态）+ 禁止 alpha 柔淡离屏泛白
        assertTrue("MainActivity must provide LocalTabRootCoordinates", mainSrc.contains("LocalTabRootCoordinates provides"))
        assertTrue("MainActivity must attach root coordinates in onPlaced pre-order", mainSrc.contains(".onPlaced { coords ->"))
        assertTrue("LuminaGlass must read LocalTabRootCoordinates", glassSrc.contains("LocalTabRootCoordinates.current"))
        assertFalse("MainActivity must not apply fadeDepth alpha during tab slide", mainSrc.contains("1f - p * fadeDepth"))

        // 2. 潮汐呼吸原地冻帧无缝续接，彻底消除 gatedBreathProvider 断崖归零跳光
        assertFalse("Cliff-reset gatedBreathProvider must stay removed", mainSrc.contains("gatedBreathProvider"))
        assertTrue("MainActivity must bridge breathPauseBridge to breath provider", mainSrc.contains("pausedProvider = { breathPauseBridge.provider() }"))
        assertTrue("LiquidGlassPhysics breath provider must support pausedProvider", physicsSrc.contains("pausedProvider: () -> Boolean"))

        // 3. A1 真陀螺仪优先 + 3D 自适应重力兜底
        assertTrue("LiquidGlassPhysics must register TYPE_GYROSCOPE first", physicsSrc.contains("Sensor.TYPE_GYROSCOPE"))
        assertTrue("LiquidGlassPhysics must include GyroTiltIntegrator", physicsSrc.contains("class GyroTiltIntegrator"))
        assertTrue("LiquidGlassPhysics must include AdaptiveGravityTiltTracker", physicsSrc.contains("class AdaptiveGravityTiltTracker"))

        // 4. 主页 120Hz 提速（activeTabProvider 解耦 + 单项底栏隔离 + 预暖），同时 100% 保留底栏单击水滴放大折射
        assertTrue("MainAdaptiveGlassShell must accept activeTabProvider", mainSrc.contains("activeTabProvider: () -> LuminaTab"))
        assertTrue("Bottom nav items must be isolated in BottomNavTabItem", mainSrc.contains("private fun BottomNavTabItem("))
        assertTrue("Bottom nav tap droplet lens must remain intact", mainSrc.contains("isDropletLensActive") && mainSrc.contains("tabsBackdrop"))
    }

    private fun resolveRepoFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.isFile) return direct
        val fromModule = File("..", relativePath)
        if (fromModule.isFile) return fromModule
        error("Cannot locate repo file: $relativePath from ${File(".").absolutePath}")
    }
}
