package com.luminaread.app.core.reader

import com.luminaread.app.data.prefs.PageTurnEffect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTurnSpineShadowTest {

    @Test
    fun shouldDrawDualColumnSpineShadow_onlyTrueForDualColumnCurl() {
        assertTrue(PageTurnRenderer.shouldDrawDualColumnSpineShadow(isDualColumn = true, effect = PageTurnEffect.CURL))
        assertFalse(PageTurnRenderer.shouldDrawDualColumnSpineShadow(isDualColumn = false, effect = PageTurnEffect.CURL))
    }

    @Test
    fun shouldDrawDualColumnSpineShadow_falseForNonCurlEffects() {
        val nonCurlEffects = listOf(
            PageTurnEffect.COVER,
            PageTurnEffect.SLIDE,
            PageTurnEffect.FADE,
            PageTurnEffect.NONE
        )
        for (effect in nonCurlEffects) {
            assertFalse("dual column $effect must not draw spine shadow", PageTurnRenderer.shouldDrawDualColumnSpineShadow(true, effect))
            assertFalse("single column $effect must not draw spine shadow", PageTurnRenderer.shouldDrawDualColumnSpineShadow(false, effect))
        }
    }
}
