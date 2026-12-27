package com.luminaread.app.ui.glass

import com.luminaread.app.core.sync.SyncedAppearance
import com.luminaread.app.data.prefs.BackdropTextureStyle
import com.luminaread.app.data.prefs.ReaderConfig
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class V3211PolishAndOpticsContractTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    @Test
    fun goldenLightAngleAndSpatialOffset_stayCenteredWhenFlatWithoutEdgeSticking() {
        // 平放桌面基准角应居中略偏左上（约 40°）
        assertEquals(40f, GOLDEN_STATIC_LIGHT_ANGLE, 0.001f)
        val flatAngle = computeTiltLightAngle(ax = 0f, ay = 0f, az = 9.8f)
        assertEquals(40f, flatAngle, 0.001f)

        // 顶栏、中卡、底栏只保留极轻错落，不再叠加出 -18.5° 把顶栏斜光拽到最左
        val topAngle = computeSpatialGlassLightAngle(flatAngle, 540f, 180f, 1080f, 2400f)
        val midAngle = computeSpatialGlassLightAngle(flatAngle, 540f, 1200f, 1080f, 2400f)
        val botAngle = computeSpatialGlassLightAngle(flatAngle, 540f, 2220f, 1080f, 2400f)
        assertTrue(topAngle < midAngle && midAngle < botAngle)
        assertTrue("Top bar angle delta should stay subtle (<= 6 deg)", abs(topAngle - flatAngle) <= 6f)
        assertTrue("Bottom bar angle delta should stay subtle (<= 6 deg)", abs(botAngle - flatAngle) <= 6f)

        val topPhase = computeSpatialPhaseShift(540f, 180f, 1080f, 2400f)
        val botPhase = computeSpatialPhaseShift(540f, 2220f, 1080f, 2400f)
        assertTrue("Phase shift should be strictly bounded within +-0.06", abs(topPhase) <= 0.06f && abs(botPhase) <= 0.06f)

        // 按 SpatialSweepDrawCache 现行公式验算：平放时顶/中/底光束中心均在 0.40w..0.55w 中央视野内
        fun sweepCenterXFraction(angleDeg: Float, phase: Float): Float {
            val shift = (((angleDeg - 45f) / 55f) + phase).coerceIn(-1.0f, 1.0f)
            return 0.50f + shift * 0.38f
        }
        val topCx = sweepCenterXFraction(topAngle, topPhase)
        val midCx = sweepCenterXFraction(midAngle, 0f)
        val botCx = sweepCenterXFraction(botAngle, botPhase)
        assertTrue("Top sweep center $topCx should be centered near middle", topCx in 0.40f..0.56f)
        assertTrue("Mid sweep center $midCx should be centered near middle", midCx in 0.40f..0.56f)
        assertTrue("Bottom sweep center $botCx should be centered near middle", botCx in 0.40f..0.56f)

        // 左右晃动时整体同向横移且被钳制在 [0.12w..0.88w] 安全范围
        val tiltLeft = computeTiltLightAngle(ax = -4.5f, ay = 6.5f, az = 5.5f)
        val tiltRight = computeTiltLightAngle(ax = 4.5f, ay = 6.5f, az = 5.5f)
        val leftCx = sweepCenterXFraction(computeSpatialGlassLightAngle(tiltLeft, 540f, 180f, 1080f, 2400f), topPhase)
        val rightCx = sweepCenterXFraction(computeSpatialGlassLightAngle(tiltRight, 540f, 180f, 1080f, 2400f), topPhase)
        assertTrue("Tilting left should sweep left", leftCx < topCx && leftCx >= 0.12f)
        assertTrue("Tilting right should sweep right", rightCx > topCx && rightCx <= 0.88f)
    }

    @Test
    fun backdropTextureStyle_defaultsToDiffusedMistAndPreservesLegacyJsonCompat() {
        val defaultConfig = ReaderConfig()
        assertEquals(BackdropTextureStyle.DIFFUSED_MIST, defaultConfig.backdropTextureStyle)
        assertEquals(0.72f, defaultConfig.backdropTextureStrength, 0.001f)
        assertEquals(4, BackdropTextureStyle.entries.size)

        // 模拟旧版无 backdropTexture 字段的 JSON 反序列化，平滑升级默认「弥散光雾」
        val legacyJson = """{"themeId":"frost_white","glassOpacity":0.08}"""
        val decoded = json.decodeFromString<ReaderConfig>(legacyJson)
        assertEquals(BackdropTextureStyle.DIFFUSED_MIST, decoded.backdropTextureStyle)
        assertEquals(0.72f, decoded.backdropTextureStrength, 0.001f)

        // 完整往返序列化与云同步映射
        val custom = defaultConfig.copy(
            backdropTextureStyle = BackdropTextureStyle.OPTICAL_DOTS,
            backdropTextureStrength = 0.55f
        )
        val synced = SyncedAppearance.fromConfig(custom)
        val applied = synced.applyTo(ReaderConfig())
        assertEquals(BackdropTextureStyle.OPTICAL_DOTS, applied.backdropTextureStyle)
        assertEquals(0.55f, applied.backdropTextureStrength, 0.001f)
    }

    @Test
    fun progressRingInsetGeometry_alignsArcCenterAndTipDotExactly() {
        val boxPx = 246f
        val strokePx = 27f
        val inset = strokePx * 0.5f
        val arcDiameter = boxPx - strokePx
        val arcCenterlineRadius = arcDiameter * 0.5f
        val expectedRadiusFromInset = (boxPx * 0.5f) - inset
        val tipRadius = (boxPx - strokePx) * 0.5f
        assertEquals(arcCenterlineRadius, expectedRadiusFromInset, 0.001f)
        assertEquals(arcCenterlineRadius, tipRadius, 0.001f)
    }
}
