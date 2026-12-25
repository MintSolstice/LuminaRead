package com.luminaread.app.core.stats

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingFocusTimerTest {

    @Test
    fun countdownPauseResumeAndMonotonicClockNoDrift() = runTest {
        var nowMs = 10_000L
        var ambientStarted = 0
        var ambientFaded = 0

        val timer = ReadingFocusTimer(
            clockMs = { nowMs },
            scope = backgroundScope,
            tickIntervalMs = 0L,
            onStartLinkedAmbient = { ambientStarted++ },
            onFadeOutLinkedAmbient = { ambientFaded++ }
        )

        // 开启 25 分钟专注并联动声景
        timer.startFocus(minutes = 25, linkAmbient = true)
        assertEquals(1, ambientStarted)
        assertEquals(FocusPhase.FOCUSING, timer.state.value.phase)
        assertEquals(1500, timer.state.value.totalSeconds)
        assertEquals(1500, timer.state.value.remainingSeconds)
        assertEquals("25:00", ReadingFocusTimer.formatCountdown(timer.state.value.remainingSeconds))

        // 模拟退后台/切屏经过 605 秒（单调时钟跳跃不漏算）
        nowMs += 605_000L
        timer.syncNow()
        assertEquals(895, timer.state.value.remainingSeconds)
        assertEquals("14:55", ReadingFocusTimer.formatCountdown(timer.state.value.remainingSeconds))

        // 暂停 5 分钟，单调时钟继续推进但剩余时间冻结不消耗
        timer.togglePause()
        assertEquals(FocusPhase.PAUSED, timer.state.value.phase)
        assertEquals(895, timer.state.value.remainingSeconds)

        nowMs += 300_000L
        timer.syncNow()
        assertEquals(FocusPhase.PAUSED, timer.state.value.phase)
        assertEquals(895, timer.state.value.remainingSeconds)

        // 恢复继续并再过 95 秒
        timer.togglePause()
        assertEquals(FocusPhase.FOCUSING, timer.state.value.phase)
        nowMs += 95_000L
        timer.syncNow()
        assertEquals(800, timer.state.value.remainingSeconds)
        assertEquals(0, ambientFaded)
    }

    @Test
    fun focusCompletionTriggersAmbientFadeOutAndEyeBreak20sLoop() = runTest {
        var nowMs = 1_000L
        var ambientStarted = 0
        var ambientFaded = 0

        val timer = ReadingFocusTimer(
            clockMs = { nowMs },
            scope = backgroundScope,
            tickIntervalMs = 0L,
            onStartLinkedAmbient = { ambientStarted++ },
            onFadeOutLinkedAmbient = { ambientFaded++ }
        )

        timer.startFocus(minutes = 1, linkAmbient = true)
        assertEquals(1, ambientStarted)

        // 到点触发柔和淡出声景 + 护眼弹窗
        nowMs += 60_000L
        timer.syncNow()

        val promptState = timer.state.value
        assertEquals(FocusPhase.EYE_BREAK_PROMPT, promptState.phase)
        assertEquals(0, promptState.remainingSeconds)
        assertEquals(20, promptState.eyeRestRemainingSeconds)
        assertEquals(1, promptState.completedSessions)
        assertEquals(1, ambientFaded)
        assertTrue(promptState.isEyeBreakVisible)

        // 开始 20 秒护眼远眺倒计时
        timer.startEyeRest20s()
        assertEquals(FocusPhase.EYE_RESTING_20S, timer.state.value.phase)
        assertEquals(20, timer.state.value.eyeRestRemainingSeconds)

        nowMs += 7_000L
        timer.syncNow()
        assertEquals(13, timer.state.value.eyeRestRemainingSeconds)

        // 20 秒护眼倒计时结束，自动回到 IDLE 并保留已完成轮次
        nowMs += 13_000L
        timer.syncNow()
        val doneState = timer.state.value
        assertEquals(FocusPhase.IDLE, doneState.phase)
        assertEquals(0, doneState.eyeRestRemainingSeconds)
        assertEquals(1, doneState.completedSessions)
        assertFalse(doneState.isEyeBreakVisible)
    }

    @Test
    fun extendFocus15MinutesFromEyeBreakPromptAndDuringFocusing() = runTest {
        var nowMs = 5_000L
        var ambientStarted = 0
        var ambientFaded = 0

        val timer = ReadingFocusTimer(
            clockMs = { nowMs },
            scope = backgroundScope,
            tickIntervalMs = 0L,
            onStartLinkedAmbient = { ambientStarted++ },
            onFadeOutLinkedAmbient = { ambientFaded++ }
        )

        // 不联动声景模式
        timer.startFocus(minutes = 2, linkAmbient = false)
        assertEquals(0, ambientStarted)

        // 专注中途续时 15 分钟
        nowMs += 30_000L
        timer.syncNow()
        assertEquals(90, timer.state.value.remainingSeconds)

        timer.extendFocus(extraMinutes = 15)
        assertEquals(FocusPhase.FOCUSING, timer.state.value.phase)
        assertEquals(1020, timer.state.value.totalSeconds)
        assertEquals(990, timer.state.value.remainingSeconds)

        // 到点进入护眼提示（未联动声景不应触发淡出回调）
        nowMs += 990_000L
        timer.syncNow()
        assertEquals(FocusPhase.EYE_BREAK_PROMPT, timer.state.value.phase)
        assertEquals(0, ambientFaded)
        assertEquals(1, timer.state.value.completedSessions)

        // 开启联动后在护眼弹窗点击「再续 15 分钟」
        timer.setLinkAmbientAudio(true)
        timer.extendFocus(extraMinutes = 15)
        assertEquals(FocusPhase.FOCUSING, timer.state.value.phase)
        assertEquals(900, timer.state.value.totalSeconds)
        assertEquals(900, timer.state.value.remainingSeconds)
        assertEquals(1, ambientStarted)

        // 手动结束专注回到 IDLE
        timer.stop()
        assertEquals(FocusPhase.IDLE, timer.state.value.phase)
        assertEquals(0, timer.state.value.remainingSeconds)
        assertEquals(1, timer.state.value.completedSessions)
    }

    @Test
    fun backgroundOverrunCompletesDirectlyWithoutNegativeSeconds() = runTest {
        var nowMs = 100_000L
        var ambientFaded = 0

        val timer = ReadingFocusTimer(
            clockMs = { nowMs },
            scope = backgroundScope,
            tickIntervalMs = 0L,
            onFadeOutLinkedAmbient = { ambientFaded++ }
        )

        timer.startFocus(minutes = 25, linkAmbient = true)
        // 退后台超长停留 2 小时
        nowMs += 7_200_000L
        timer.syncNow()

        assertEquals(FocusPhase.EYE_BREAK_PROMPT, timer.state.value.phase)
        assertEquals(0, timer.state.value.remainingSeconds)
        assertEquals(1, timer.state.value.completedSessions)
        assertEquals(1, ambientFaded)
    }
}
