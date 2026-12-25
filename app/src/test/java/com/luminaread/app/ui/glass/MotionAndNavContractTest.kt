package com.luminaread.app.ui.glass

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.ReaderConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionAndNavContractTest {

    private val fluidConfig = ReaderConfig(
        motionStyle = MotionStyle.FLUID,
        eInkFastMode = false,
        motionSpeedScale = 1.0f
    )
    private val standardConfig = ReaderConfig(
        motionStyle = MotionStyle.STANDARD,
        eInkFastMode = false,
        motionSpeedScale = 1.0f
    )
    private val offConfig = ReaderConfig(
        motionStyle = MotionStyle.OFF,
        eInkFastMode = false,
        motionSpeedScale = 1.0f
    )
    private val eInkFluidConfig = ReaderConfig(
        motionStyle = MotionStyle.FLUID,
        eInkFastMode = true,
        motionSpeedScale = 1.0f
    )
    private val eInkStandardConfig = ReaderConfig(
        motionStyle = MotionStyle.STANDARD,
        eInkFastMode = true,
        motionSpeedScale = 1.0f
    )

    @Test
    fun isMotionDisabled_respectsOffAndEInkFastMode() {
        assertTrue(LuminaMotion.isMotionDisabled(offConfig))
        assertTrue(LuminaMotion.isMotionDisabled(eInkFluidConfig))
        assertTrue(LuminaMotion.isMotionDisabled(eInkStandardConfig))
        assertFalse(LuminaMotion.isMotionDisabled(fluidConfig))
        assertFalse(LuminaMotion.isMotionDisabled(standardConfig))
    }

    @Test
    fun durationMs_handlesZeroNegativeAndDisabledBoundaries() {
        assertEquals(0, LuminaMotion.durationMs(0, fluidConfig))
        assertEquals(0, LuminaMotion.durationMs(-120, fluidConfig))
        assertEquals(0, LuminaMotion.durationMs(LuminaMotion.STANDARD_MS, offConfig))
        assertEquals(0, LuminaMotion.durationMs(LuminaMotion.STANDARD_MS, eInkFluidConfig))
        assertEquals(0, LuminaMotion.durationMs(LuminaMotion.QUICK_MS, eInkStandardConfig))

        val normal = LuminaMotion.durationMs(240, fluidConfig)
        val clampedLow = LuminaMotion.durationMs(240, fluidConfig.copy(motionSpeedScale = 0.1f))
        val minScale = LuminaMotion.durationMs(240, fluidConfig.copy(motionSpeedScale = 0.6f))
        val clampedHigh = LuminaMotion.durationMs(240, fluidConfig.copy(motionSpeedScale = 5.0f))
        val maxScale = LuminaMotion.durationMs(240, fluidConfig.copy(motionSpeedScale = 1.4f))

        assertEquals(240, normal)
        assertEquals(minScale, clampedLow)
        assertEquals(maxScale, clampedHigh)
        assertTrue(maxScale < normal)
        assertTrue(minScale > normal)
    }

    @Test
    fun specs_returnSnapWhenDisabledOrNonPositiveDuration_andNeverUseSpringForAlphaOrColor() {
        listOf(offConfig, eInkFluidConfig, eInkStandardConfig).forEach { disabled ->
            assertTrue(LuminaMotion.colorSpec(config = disabled) is SnapSpec)
            assertTrue(LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, disabled) is SnapSpec)
            assertTrue(LuminaMotion.tweenSpec(LuminaMotion.STANDARD_MS, disabled) is SnapSpec)
            assertTrue(LuminaMotion.transformSpring(disabled) is SnapSpec)
            assertTrue(LuminaMotion.spatialSpring<Float>(disabled) is SnapSpec)
            assertTrue(LuminaMotion.detentSpring<Float>(disabled) is SnapSpec)
            assertTrue(LuminaMotion.intOffsetSpring(disabled) is SnapSpec)
            assertTrue(LuminaMotion.intSizeSpring(disabled) is SnapSpec)
        }

        // baseMs <= 0 边界必须落到 snap() 而非 tween(0)
        assertTrue(LuminaMotion.colorSpec(0, fluidConfig) is SnapSpec)
        assertTrue(LuminaMotion.colorSpec(-10, fluidConfig) is SnapSpec)
        assertTrue(LuminaMotion.alphaSpec(0, fluidConfig) is SnapSpec)
        assertTrue(LuminaMotion.tweenSpec(0, fluidConfig) is SnapSpec)

        // 开启态下 Alpha / Color 严禁 spring，只能用 TweenSpec；空间位移/缩放用 SpringSpec
        listOf(fluidConfig, standardConfig).forEach { active ->
            val alpha = LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, active)
            val color = LuminaMotion.colorSpec(LuminaMotion.QUICK_MS, active)
            assertTrue(alpha is TweenSpec)
            assertFalse(alpha is SpringSpec)
            assertTrue(color is TweenSpec)
            assertFalse(color is SpringSpec)
            assertTrue(LuminaMotion.transformSpring(active) is SpringSpec)
            assertTrue(LuminaMotion.spatialSpring<Float>(active) is SpringSpec)
            assertTrue(LuminaMotion.detentSpring<Float>(active) is SpringSpec)
        }
    }

    @Test
    fun transitions_returnNoneWhenMotionDisabled() {
        listOf(offConfig, eInkFluidConfig, eInkStandardConfig).forEach { disabled ->
            assertEquals(EnterTransition.None, LuminaMotion.chromeBarEnter(fromTop = true, config = disabled))
            assertEquals(EnterTransition.None, LuminaMotion.chromeBarEnter(fromTop = false, config = disabled))
            assertEquals(ExitTransition.None, LuminaMotion.chromeBarExit(toTop = true, config = disabled))
            assertEquals(ExitTransition.None, LuminaMotion.chromeBarExit(toTop = false, config = disabled))

            assertEquals(EnterTransition.None, LuminaMotion.pillEnter(disabled))
            assertEquals(ExitTransition.None, LuminaMotion.pillExit(disabled))

            assertEquals(EnterTransition.None, LuminaMotion.scrimEnter(disabled))
            assertEquals(ExitTransition.None, LuminaMotion.scrimExit(disabled))

            assertEquals(EnterTransition.None, LuminaMotion.sheetSlideEnter(fromEnd = false, config = disabled))
            assertEquals(EnterTransition.None, LuminaMotion.sheetSlideEnter(fromEnd = true, config = disabled))
            assertEquals(ExitTransition.None, LuminaMotion.sheetSlideExit(toEnd = false, config = disabled))
            assertEquals(ExitTransition.None, LuminaMotion.sheetSlideExit(toEnd = true, config = disabled))
        }
    }

    @Test
    fun transitions_returnActiveTransitionsWhenMotionEnabled() {
        listOf(fluidConfig, standardConfig).forEach { active ->
            assertNotEquals(EnterTransition.None, LuminaMotion.chromeBarEnter(fromTop = true, config = active))
            assertNotEquals(EnterTransition.None, LuminaMotion.chromeBarEnter(fromTop = false, config = active))
            assertNotEquals(ExitTransition.None, LuminaMotion.chromeBarExit(toTop = true, config = active))
            assertNotEquals(ExitTransition.None, LuminaMotion.chromeBarExit(toTop = false, config = active))

            assertNotEquals(EnterTransition.None, LuminaMotion.pillEnter(active))
            assertNotEquals(ExitTransition.None, LuminaMotion.pillExit(active))

            assertNotEquals(EnterTransition.None, LuminaMotion.scrimEnter(active))
            assertNotEquals(ExitTransition.None, LuminaMotion.scrimExit(active))

            assertNotEquals(EnterTransition.None, LuminaMotion.sheetSlideEnter(fromEnd = false, config = active))
            assertNotEquals(EnterTransition.None, LuminaMotion.sheetSlideEnter(fromEnd = true, config = active))
            assertNotEquals(ExitTransition.None, LuminaMotion.sheetSlideExit(toEnd = false, config = active))
            assertNotEquals(ExitTransition.None, LuminaMotion.sheetSlideExit(toEnd = true, config = active))
        }
    }
}
