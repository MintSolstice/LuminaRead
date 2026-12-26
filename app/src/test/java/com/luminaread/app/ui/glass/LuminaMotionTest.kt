package com.luminaread.app.ui.glass

import androidx.compose.ui.unit.dp
import com.luminaread.app.data.prefs.CornerRadiusStyle
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.ReaderConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LuminaMotionTest {

    @Test
    fun durationMs_returnsZeroWhenMotionIsOff() {
        val cfg = ReaderConfig(motionStyle = MotionStyle.OFF, motionSpeedScale = 1.0f)
        assertEquals(0, LuminaMotion.durationMs(LuminaMotion.QUICK_MS, cfg))
        assertEquals(0, LuminaMotion.durationMs(LuminaMotion.STANDARD_MS, cfg))
        assertEquals(0, LuminaMotion.durationMs(LuminaMotion.EMPHASIZED_MS, cfg))
    }

    @Test
    fun durationMs_clampsAndScalesSpeedCorrectly() {
        val normal = ReaderConfig(motionStyle = MotionStyle.FLUID, motionSpeedScale = 1.0f)
        val fast = ReaderConfig(motionStyle = MotionStyle.FLUID, motionSpeedScale = 1.4f)
        val slow = ReaderConfig(motionStyle = MotionStyle.FLUID, motionSpeedScale = 0.6f)
        val tooFast = ReaderConfig(motionStyle = MotionStyle.FLUID, motionSpeedScale = 5.0f)
        val tooSlow = ReaderConfig(motionStyle = MotionStyle.FLUID, motionSpeedScale = 0.1f)

        val dNormal = LuminaMotion.durationMs(240, normal)
        val dFast = LuminaMotion.durationMs(240, fast)
        val dSlow = LuminaMotion.durationMs(240, slow)

        assertEquals(240, dNormal)
        assertTrue(dFast < dNormal)
        assertTrue(dSlow > dNormal)
        assertEquals(dFast, LuminaMotion.durationMs(240, tooFast))
        assertEquals(dSlow, LuminaMotion.durationMs(240, tooSlow))
    }

    @Test
    fun glassCornerRadius_preservesConcentricHierarchyAcrossStyles() {
        assertTrue(
            glassCornerRadius(GlassTier.CHROME, CornerRadiusStyle.SOFT) >
                glassCornerRadius(GlassTier.CHROME, CornerRadiusStyle.STANDARD)
        )
        assertTrue(
            glassCornerRadius(GlassTier.CHROME, CornerRadiusStyle.STANDARD) >
                glassCornerRadius(GlassTier.CHROME, CornerRadiusStyle.SHARP)
        )
        assertEquals(999.dp, glassCornerRadius(GlassTier.PILL, CornerRadiusStyle.SOFT))
        assertEquals(10.dp, glassCornerRadius(GlassTier.PILL, CornerRadiusStyle.SHARP))
    }

    @Test
    fun exitEasing_avoidsEarlyCliffVanishComparedToStandardEnterEasing() {
        val enterAtQuarter = LuminaMotion.StandardEasing.transform(0.25f)
        val exitAtQuarter = LuminaMotion.ExitEasing.transform(0.25f)
        val exitFadeAtQuarter = LuminaMotion.ExitFadeEasing.transform(0.25f)

        assertTrue("StandardEasing should stay snappy on enter ($enterAtQuarter)", enterAtQuarter > 0.55f)
        assertTrue("ExitEasing must accelerate gently without instant cliff vanish ($exitAtQuarter)", exitAtQuarter < 0.35f)
        assertTrue("ExitFadeEasing must keep overlay visible during early slide ($exitFadeAtQuarter)", exitFadeAtQuarter < 0.30f)
        assertEquals(1f, LuminaMotion.ExitEasing.transform(1f), 0.0001f)
        assertEquals(1f, LuminaMotion.ExitFadeEasing.transform(1f), 0.0001f)
    }
}
