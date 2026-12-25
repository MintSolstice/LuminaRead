package com.luminaread.app.core.stats

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 阅读专注番茄钟 + 20-20-20 护眼闭环阶段。
 */
enum class FocusPhase {
    IDLE,
    FOCUSING,
    PAUSED,
    EYE_BREAK_PROMPT,
    EYE_RESTING_20S
}

data class ReadingFocusState(
    val phase: FocusPhase = FocusPhase.IDLE,
    val totalSeconds: Int = 0,
    val remainingSeconds: Int = 0,
    val eyeRestRemainingSeconds: Int = ReadingFocusTimer.DEFAULT_EYE_REST_SECONDS,
    val linkAmbientAudio: Boolean = true,
    val completedSessions: Int = 0
) {
    val isActive: Boolean
        get() = phase != FocusPhase.IDLE

    val isFocusRunningOrPaused: Boolean
        get() = phase == FocusPhase.FOCUSING || phase == FocusPhase.PAUSED

    val isEyeBreakVisible: Boolean
        get() = phase == FocusPhase.EYE_BREAK_PROMPT || phase == FocusPhase.EYE_RESTING_20S

    val progress: Float
        get() = if (totalSeconds <= 0) {
            0f
        } else {
            (1f - remainingSeconds.toFloat() / totalSeconds.toFloat()).coerceIn(0f, 1f)
        }
}

/**
 * 纯 Kotlin 可测阅读专注番茄钟状态机（基于单调时钟，防退后台/切屏/息屏时间漂移）：
 * - 默认使用 [SystemClock.elapsedRealtime] 计算目标截止时间戳；
 * - 倒计时到点时自动递增已完成轮次、触发联动声景柔和淡出回调，并进入 20-20-20 护眼休息提示；
 * - 支持暂停/继续、续时（如护眼弹窗再续 15 分钟）、20 秒护眼远眺倒计时与随时结束。
 */
class ReadingFocusTimer(
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val tickIntervalMs: Long = 250L,
    private val onStartLinkedAmbient: () -> Unit = {},
    private val onFadeOutLinkedAmbient: () -> Unit = {}
) {
    private val lock = Any()
    private val _state = MutableStateFlow(ReadingFocusState())
    val state: StateFlow<ReadingFocusState> = _state.asStateFlow()

    private var phaseDeadlineMs: Long = 0L
    private var pausedRemainingMs: Long = 0L
    private var tickerJob: Job? = null

    fun setLinkAmbientAudio(enabled: Boolean) {
        synchronized(lock) {
            val cur = _state.value
            if (cur.linkAmbientAudio != enabled) {
                _state.value = cur.copy(linkAmbientAudio = enabled)
            }
        }
    }

    fun startFocus(minutes: Int, linkAmbient: Boolean = _state.value.linkAmbientAudio) {
        val safeMinutes = minutes.coerceIn(MIN_FOCUS_MINUTES, MAX_FOCUS_MINUTES)
        val totalSec = safeMinutes * 60
        synchronized(lock) {
            val now = clockMs()
            phaseDeadlineMs = now + totalSec * 1000L
            pausedRemainingMs = 0L
            _state.value = _state.value.copy(
                phase = FocusPhase.FOCUSING,
                totalSeconds = totalSec,
                remainingSeconds = totalSec,
                eyeRestRemainingSeconds = DEFAULT_EYE_REST_SECONDS,
                linkAmbientAudio = linkAmbient
            )
            ensureTickerLocked()
        }
        if (linkAmbient) {
            onStartLinkedAmbient()
        }
    }

    fun togglePause() {
        var triggerFadeOut = false
        synchronized(lock) {
            val cur = _state.value
            val now = clockMs()
            when (cur.phase) {
                FocusPhase.FOCUSING -> {
                    val remMs = (phaseDeadlineMs - now).coerceAtLeast(0L)
                    if (remMs <= 0L) {
                        triggerFadeOut = completeFocusSessionLocked()
                    } else {
                        pausedRemainingMs = remMs
                        stopTickerLocked()
                        _state.value = cur.copy(
                            phase = FocusPhase.PAUSED,
                            remainingSeconds = ceilMillisToSeconds(remMs)
                        )
                    }
                }

                FocusPhase.PAUSED -> {
                    val remMs = pausedRemainingMs.coerceAtLeast(1000L)
                    phaseDeadlineMs = now + remMs
                    pausedRemainingMs = 0L
                    _state.value = cur.copy(
                        phase = FocusPhase.FOCUSING,
                        remainingSeconds = ceilMillisToSeconds(remMs)
                    )
                    ensureTickerLocked()
                }

                else -> Unit
            }
        }
        if (triggerFadeOut) {
            onFadeOutLinkedAmbient()
        }
    }

    fun extendFocus(extraMinutes: Int) {
        val safeExtraMinutes = extraMinutes.coerceIn(1, MAX_FOCUS_MINUTES)
        val extraSec = safeExtraMinutes * 60
        var shouldStartAmbient = false
        synchronized(lock) {
            val cur = _state.value
            val now = clockMs()
            when (cur.phase) {
                FocusPhase.IDLE -> {
                    phaseDeadlineMs = now + extraSec * 1000L
                    pausedRemainingMs = 0L
                    _state.value = cur.copy(
                        phase = FocusPhase.FOCUSING,
                        totalSeconds = extraSec,
                        remainingSeconds = extraSec,
                        eyeRestRemainingSeconds = DEFAULT_EYE_REST_SECONDS
                    )
                    ensureTickerLocked()
                    shouldStartAmbient = cur.linkAmbientAudio
                }

                FocusPhase.FOCUSING -> {
                    val currentRemMs = (phaseDeadlineMs - now).coerceAtLeast(0L)
                    val nextRemMs = currentRemMs + extraSec * 1000L
                    phaseDeadlineMs = now + nextRemMs
                    _state.value = cur.copy(
                        totalSeconds = cur.totalSeconds + extraSec,
                        remainingSeconds = ceilMillisToSeconds(nextRemMs)
                    )
                    ensureTickerLocked()
                }

                FocusPhase.PAUSED -> {
                    val nextRemMs = pausedRemainingMs.coerceAtLeast(0L) + extraSec * 1000L
                    pausedRemainingMs = nextRemMs
                    _state.value = cur.copy(
                        totalSeconds = cur.totalSeconds + extraSec,
                        remainingSeconds = ceilMillisToSeconds(nextRemMs)
                    )
                }

                FocusPhase.EYE_BREAK_PROMPT,
                FocusPhase.EYE_RESTING_20S -> {
                    phaseDeadlineMs = now + extraSec * 1000L
                    pausedRemainingMs = 0L
                    _state.value = cur.copy(
                        phase = FocusPhase.FOCUSING,
                        totalSeconds = extraSec,
                        remainingSeconds = extraSec,
                        eyeRestRemainingSeconds = DEFAULT_EYE_REST_SECONDS
                    )
                    ensureTickerLocked()
                    shouldStartAmbient = cur.linkAmbientAudio
                }
            }
        }
        if (shouldStartAmbient) {
            onStartLinkedAmbient()
        }
    }

    fun startEyeRest20s() {
        synchronized(lock) {
            val now = clockMs()
            phaseDeadlineMs = now + DEFAULT_EYE_REST_SECONDS * 1000L
            pausedRemainingMs = 0L
            _state.value = _state.value.copy(
                phase = FocusPhase.EYE_RESTING_20S,
                remainingSeconds = 0,
                eyeRestRemainingSeconds = DEFAULT_EYE_REST_SECONDS
            )
            ensureTickerLocked()
        }
    }

    fun stop() {
        synchronized(lock) {
            stopTickerLocked()
            phaseDeadlineMs = 0L
            pausedRemainingMs = 0L
            val cur = _state.value
            _state.value = cur.copy(
                phase = FocusPhase.IDLE,
                totalSeconds = 0,
                remainingSeconds = 0,
                eyeRestRemainingSeconds = DEFAULT_EYE_REST_SECONDS
            )
        }
    }

    /**
     * 基于注入的单调时钟立即校准剩余倒计时（用于定时滴答、前台恢复 ON_RESUME 与单元测试推进）。
     */
    fun syncNow(nowMs: Long = clockMs()) {
        var triggerFadeOut = false
        synchronized(lock) {
            val cur = _state.value
            when (cur.phase) {
                FocusPhase.FOCUSING -> {
                    val remMs = phaseDeadlineMs - nowMs
                    if (remMs <= 0L) {
                        triggerFadeOut = completeFocusSessionLocked()
                    } else {
                        val remSec = ceilMillisToSeconds(remMs)
                        if (remSec != cur.remainingSeconds) {
                            _state.value = cur.copy(remainingSeconds = remSec)
                        }
                    }
                }

                FocusPhase.EYE_RESTING_20S -> {
                    val remMs = phaseDeadlineMs - nowMs
                    if (remMs <= 0L) {
                        stopTickerLocked()
                        phaseDeadlineMs = 0L
                        pausedRemainingMs = 0L
                        _state.value = cur.copy(
                            phase = FocusPhase.IDLE,
                            totalSeconds = 0,
                            remainingSeconds = 0,
                            eyeRestRemainingSeconds = 0
                        )
                    } else {
                        val remSec = ceilMillisToSeconds(remMs)
                        if (remSec != cur.eyeRestRemainingSeconds) {
                            _state.value = cur.copy(eyeRestRemainingSeconds = remSec)
                        }
                    }
                }

                else -> Unit
            }
        }
        if (triggerFadeOut) {
            onFadeOutLinkedAmbient()
        }
    }

    private fun completeFocusSessionLocked(): Boolean {
        stopTickerLocked()
        phaseDeadlineMs = 0L
        pausedRemainingMs = 0L
        val cur = _state.value
        _state.value = cur.copy(
            phase = FocusPhase.EYE_BREAK_PROMPT,
            remainingSeconds = 0,
            eyeRestRemainingSeconds = DEFAULT_EYE_REST_SECONDS,
            completedSessions = cur.completedSessions + 1
        )
        return cur.linkAmbientAudio
    }

    private fun ensureTickerLocked() {
        if (tickerJob?.isActive == true) return
        if (tickIntervalMs <= 0L) return
        tickerJob = scope.launch {
            while (isActive) {
                delay(tickIntervalMs)
                syncNow()
                val phase = _state.value.phase
                if (phase != FocusPhase.FOCUSING && phase != FocusPhase.EYE_RESTING_20S) {
                    break
                }
            }
        }
    }

    private fun stopTickerLocked() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun ceilMillisToSeconds(ms: Long): Int {
        if (ms <= 0L) return 0
        return ((ms + 999L) / 1000L).toInt()
    }

    companion object {
        const val MIN_FOCUS_MINUTES = 1
        const val MAX_FOCUS_MINUTES = 180
        const val DEFAULT_EYE_REST_SECONDS = 20
        val PRESET_MINUTES = listOf(25, 45, 60)

        fun formatCountdown(seconds: Int): String {
            val safe = seconds.coerceAtLeast(0)
            val mins = safe / 60
            val secs = safe % 60
            return "%02d:%02d".format(mins, secs)
        }
    }
}
