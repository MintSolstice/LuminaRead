package com.luminaread.app.core.reader

import com.luminaread.app.data.prefs.PageTurnEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V210PageTurnPhysicsTest {

    @Test
    fun velocityMatchedHermite_isStrictlyMonotonicAndOvershootFree() {
        val slopes = listOf(0f, 0.5f, 1.25f, 1.72f, 2.2f, 2.92f, 3.5f)
        for (slope in slopes) {
            assertEquals(0f, evalVelocityMatchedHermite(0f, slope), 1e-5f)
            assertEquals(1f, evalVelocityMatchedHermite(1f, slope), 1e-5f)
            var prev = -0.001f
            for (step in 0..100) {
                val t = step / 100f
                val v = evalVelocityMatchedHermite(t, slope)
                assertTrue("Value out of [0,1] for slope=$slope t=$t v=$v", v in 0f..1f)
                assertTrue("Non-monotonic at slope=$slope t=$t prev=$prev v=$v", v >= prev - 1e-6f)
                prev = v
            }
        }
    }

    @Test
    fun resolveReleasePhysics_fastFlingIsShorterWithHigherSlopeThanGentleRelease() {
        val (fastDur, fastSlope) = resolveReleasePhysics(
            from = 0.25f,
            to = 1f,
            velocityPxPerSec = -4800f,
            widthPx = 1200f,
            isForward = true,
            effect = PageTurnEffect.CURL
        )
        val (slowDur, slowSlope) = resolveReleasePhysics(
            from = 0.25f,
            to = 1f,
            velocityPxPerSec = -120f,
            widthPx = 1200f,
            isForward = true,
            effect = PageTurnEffect.CURL
        )
        assertTrue("Fast fling should finish faster: fast=$fastDur slow=$slowDur", fastDur < slowDur)
        assertTrue("Fast fling slope should exceed gentle slope: fast=$fastSlope slow=$slowSlope", fastSlope > slowSlope)
        assertTrue("Fast duration within bounds: $fastDur", fastDur in 125..340)
        assertTrue("Slope must stay below overshoot threshold: $fastSlope", fastSlope <= 2.95f)
    }

    @Test
    fun resolveReleasePhysics_backwardAndCancelDirectionsMatchSign() {
        val (prevCommitDur, prevSlope) = resolveReleasePhysics(
            from = 0.2f,
            to = 1f,
            velocityPxPerSec = 4200f,
            widthPx = 1080f,
            isForward = false,
            effect = PageTurnEffect.COVER
        )
        assertTrue(prevCommitDur in 105..250)
        assertTrue(prevSlope in 1.25f..2.95f)

        val (cancelDur, cancelSlope) = resolveReleasePhysics(
            from = 0.18f,
            to = 0f,
            velocityPxPerSec = 3200f, // 反向拉回取消前翻
            widthPx = 1080f,
            isForward = true,
            effect = PageTurnEffect.SLIDE
        )
        assertTrue(cancelDur in 105..250)
        assertTrue(cancelSlope in 1.25f..2.95f)
    }

    @Test
    fun dualColumnSpineShadow_onlyEnabledForDualCurl() {
        assertTrue(PageTurnRenderer.shouldDrawDualColumnSpineShadow(true, PageTurnEffect.CURL))
        assertFalse(PageTurnRenderer.shouldDrawDualColumnSpineShadow(false, PageTurnEffect.CURL))
        assertFalse(PageTurnRenderer.shouldDrawDualColumnSpineShadow(true, PageTurnEffect.COVER))
        assertFalse(PageTurnRenderer.shouldDrawDualColumnSpineShadow(true, PageTurnEffect.SLIDE))
        assertFalse(PageTurnRenderer.shouldDrawDualColumnSpineShadow(true, PageTurnEffect.FADE))
        assertFalse(PageTurnRenderer.shouldDrawDualColumnSpineShadow(true, PageTurnEffect.NONE))
    }
}
