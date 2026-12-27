package com.luminaread.app.ui.glass

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class V3213OpticsAndNavigationContractTest {

    @Test
    fun spatialGlintCache_transitionsContinuouslyWithoutHardColorJumps() {
        val cache = SpatialGlintDrawCache()
        // 验证 360° 采样数组已扩容至 37 个平滑节点（0..36）
        assertEquals(37, cache.primaryStops.size)
        assertEquals(37, cache.causticStops.size)

        // 连续扫过相邻角度（步进 2°），确认任意相邻停靠点的 RGB 与 Alpha 变化完全平滑、无硬阈值阶跃
        cache.ensureUpdated(
            w = 600f,
            h = 320f,
            angleDeg = 42f,
            isDark = false,
            intensity = 1.0f,
            includeAmbientCurvatureSheen = true,
            accentColor = Color(0xFF3B82F6),
            prismDispersion = 0.9f,
            innerCausticStrength = 0.85f,
            accentRimTintStrength = 0.55f
        )
        var maxPrimaryJump = 0f
        var maxCausticJump = 0f
        for (i in 0 until cache.primaryStops.lastIndex) {
            val a = cache.primaryStops[i].second
            val b = cache.primaryStops[i + 1].second
            val jump = maxOf(
                abs(a.red - b.red),
                abs(a.green - b.green),
                abs(a.blue - b.blue),
                abs(a.alpha - b.alpha)
            )
            if (jump > maxPrimaryJump) maxPrimaryJump = jump

            val ca = cache.causticStops[i].second
            val cb = cache.causticStops[i + 1].second
            val cJump = abs(ca.alpha - cb.alpha)
            if (cJump > maxCausticJump) maxCausticJump = cJump
        }
        assertTrue("Primary rim gradient should stay smooth (maxJump=$maxPrimaryJump)", maxPrimaryJump < 0.25f)
        assertTrue("Caustic rim gradient should stay smooth (maxJump=$maxCausticJump)", maxCausticJump < 0.15f)

        // 验证绕圈头尾无缝衔接（idx=0 与 idx=36 颜色一致）
        val first = cache.primaryStops.first().second
        val last = cache.primaryStops.last().second
        assertEquals(first.red, last.red, 0.01f)
        assertEquals(first.green, last.green, 0.01f)
        assertEquals(first.blue, last.blue, 0.01f)
        assertEquals(first.alpha, last.alpha, 0.01f)
    }
}
