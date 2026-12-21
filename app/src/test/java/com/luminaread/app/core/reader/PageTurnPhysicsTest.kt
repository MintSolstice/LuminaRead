package com.luminaread.app.core.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTurnPhysicsTest {

    @Test
    fun quickShortFlingCommitsForwardAndBackward() {
        // 向前翻（向左滑 velocity 为负）轻滑 5% 但高速甩动 500 px/s -> 提交
        assertTrue(
            shouldCommitPageTurn(
                progress = 0.05f,
                velocityPxPerSec = -500f,
                widthPx = 1280f,
                isForward = true,
                hasTarget = true
            )
        )
        // 向后翻（向右滑 velocity 为正）轻滑 4% 但高速甩动 420 px/s -> 提交
        assertTrue(
            shouldCommitPageTurn(
                progress = 0.04f,
                velocityPxPerSec = 420f,
                widthPx = 1280f,
                isForward = false,
                hasTarget = true
            )
        )
    }

    @Test
    fun slowDragBeyondThresholdCommits() {
        assertTrue(
            shouldCommitPageTurn(
                progress = 0.14f,
                velocityPxPerSec = 0f,
                widthPx = 1280f,
                isForward = true,
                hasTarget = true
            )
        )
        assertTrue(
            shouldCommitPageTurn(
                progress = 0.12f,
                velocityPxPerSec = -10f,
                widthPx = 1280f,
                isForward = true,
                hasTarget = true
            )
        )
    }

    @Test
    fun reverseFlingCancelsEvenBeyondThreshold() {
        // 想翻下一页（isForward=true）但松手向右拉回 velocity = +350 px/s -> 取消
        assertFalse(
            shouldCommitPageTurn(
                progress = 0.20f,
                velocityPxPerSec = 350f,
                widthPx = 1280f,
                isForward = true,
                hasTarget = true
            )
        )
        // 想翻上一页（isForward=false）但松手向左拉回 velocity = -400 px/s -> 取消
        assertFalse(
            shouldCommitPageTurn(
                progress = 0.25f,
                velocityPxPerSec = -400f,
                widthPx = 1280f,
                isForward = false,
                hasTarget = true
            )
        )
    }

    @Test
    fun noTargetAlwaysRejectsTurn() {
        assertFalse(
            shouldCommitPageTurn(
                progress = 0.85f,
                velocityPxPerSec = -1800f,
                widthPx = 1280f,
                isForward = true,
                hasTarget = false
            )
        )
        assertFalse(
            shouldCommitPageTurn(
                progress = 0.50f,
                velocityPxPerSec = 1200f,
                widthPx = 1280f,
                isForward = false,
                hasTarget = false
            )
        )
    }

    @Test
    fun microJitterDoesNotAccidentallyTurn() {
        assertFalse(
            shouldCommitPageTurn(
                progress = 0.03f,
                velocityPxPerSec = -100f,
                widthPx = 1280f,
                isForward = true,
                hasTarget = true
            )
        )
        assertFalse(
            shouldCommitPageTurn(
                progress = 0.08f,
                velocityPxPerSec = 180f,
                widthPx = 1280f,
                isForward = false,
                hasTarget = true
            )
        )
    }
}
