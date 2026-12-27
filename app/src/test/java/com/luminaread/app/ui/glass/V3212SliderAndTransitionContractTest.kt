package com.luminaread.app.ui.glass

import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.components.computeSliderStepFraction
import com.luminaread.app.ui.components.computeSliderThumbCenterX
import com.luminaread.app.ui.components.snapSliderValueToStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class V3212SliderAndTransitionContractTest {

    @Test
    fun sliderGeometry_keepsThumbCenterAndTrackBoundsAlignedAtExtremes() {
        val widthPx = 400f
        val thumbRadiusPx = 18f

        // 0% / 50% / 100% 端点圆心均严丝合缝位于 [r, width - r]
        assertEquals(thumbRadiusPx, computeSliderThumbCenterX(widthPx, 0f, thumbRadiusPx), 0.001f)
        assertEquals(widthPx * 0.5f, computeSliderThumbCenterX(widthPx, 0.5f, thumbRadiusPx), 0.001f)
        assertEquals(widthPx - thumbRadiusPx, computeSliderThumbCenterX(widthPx, 1f, thumbRadiusPx), 0.001f)

        // 越界输入安全钳制，不会飞出轨道
        assertEquals(thumbRadiusPx, computeSliderThumbCenterX(widthPx, -0.4f, thumbRadiusPx), 0.001f)
        assertEquals(widthPx - thumbRadiusPx, computeSliderThumbCenterX(widthPx, 1.5f, thumbRadiusPx), 0.001f)

        // 窄容器极端情况下半径不超过半宽
        assertEquals(5f, computeSliderThumbCenterX(10f, 0f, 18f), 0.001f)
        assertEquals(5f, computeSliderThumbCenterX(10f, 1f, 18f), 0.001f)
    }

    @Test
    fun sliderStepAndFraction_roundTripAccuratelyWithoutDrift() {
        assertEquals(0f, computeSliderStepFraction(0.4f, 0.4f, 1.6f), 0.001f)
        assertEquals(0.5f, computeSliderStepFraction(1.0f, 0.4f, 1.6f), 0.001f)
        assertEquals(1f, computeSliderStepFraction(1.6f, 0.4f, 1.6f), 0.001f)

        assertEquals(0.65f, snapSliderValueToStep(0.64f, 0.4f, 1.6f, 0.05f), 0.0001f)
        assertEquals(0.4f, snapSliderValueToStep(0.1f, 0.4f, 1.6f, 0.05f), 0.0001f)
        assertEquals(1.6f, snapSliderValueToStep(2.0f, 0.4f, 1.6f, 0.05f), 0.0001f)
        // 非正步长时不抛异常直接钳制返回
        assertEquals(0.73f, snapSliderValueToStep(0.73f, 0.4f, 1.6f, 0f), 0.0001f)
    }

    @Test
    fun transitionConstants_keepTabFadeAndSettingsHeaderSnappyAndCoherent() {
        assertEquals(150, LuminaMotion.TAB_FADE_MS)
        assertEquals(190, LuminaMotion.TAB_INDICATOR_MS)
        assertEquals(8f, LuminaMotion.TAB_RISE_DP.value, 0.001f)
        assertEquals(180, LuminaMotion.SETTINGS_HEADER_MS)
        assertEquals(200, LuminaMotion.SETTINGS_SUBPAGE_MS)
        assertTrue(LuminaMotion.TAB_FADE_MS <= LuminaMotion.TAB_INDICATOR_MS)
        assertTrue(LuminaMotion.SETTINGS_HEADER_MS < LuminaMotion.SETTINGS_SUBPAGE_MS)

        val defaultConfig = ReaderConfig()
        assertEquals(150, LuminaMotion.durationMs(LuminaMotion.TAB_FADE_MS, defaultConfig))
        assertEquals(190, LuminaMotion.durationMs(LuminaMotion.TAB_INDICATOR_MS, defaultConfig))
        assertEquals(180, LuminaMotion.durationMs(LuminaMotion.SETTINGS_HEADER_MS, defaultConfig))

        val disabledConfig = defaultConfig.copy(motionStyle = MotionStyle.OFF)
        assertEquals(0, LuminaMotion.durationMs(LuminaMotion.TAB_FADE_MS, disabledConfig))
        assertEquals(0, LuminaMotion.durationMs(LuminaMotion.TAB_INDICATOR_MS, disabledConfig))
        assertEquals(0, LuminaMotion.durationMs(LuminaMotion.SETTINGS_HEADER_MS, disabledConfig))
        assertEquals(0, LuminaMotion.durationMs(LuminaMotion.SETTINGS_SUBPAGE_MS, disabledConfig))
    }
}
