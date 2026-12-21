package com.luminaread.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminaread.app.ui.theme.LocalReaderPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

data class LuminaToastMessage(
    val id: Long,
    val text: String,
    val durationMs: Long = 1800L,
    val isBoundaryHint: Boolean = false
)

/**
 * 确定性自动消失的轻提示状态机：
 * - 新消息立即顶替旧消息，绝不排队堆积；
 * - 使用纯协程 `delay(durationMs)` 定时消失，彻底免疫无障碍服务导致的 Material3 Snackbar 永不消失 Bug；
 * - 首末页边界提示内置防刷屏冷却（默认 2.5s）。
 */
class LuminaToastState(
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private val seq = AtomicLong(0L)
    private val _current = MutableStateFlow<LuminaToastMessage?>(null)
    val current: StateFlow<LuminaToastMessage?> = _current.asStateFlow()

    @Volatile
    private var lastBoundaryText: String = ""

    @Volatile
    private var lastBoundaryTimeMs: Long = 0L

    fun show(
        message: String,
        durationMs: Long = DEFAULT_DURATION_MS,
        isBoundaryHint: Boolean = isBoundaryMessage(message)
    ): Boolean {
        val clean = message.trim()
        if (clean.isEmpty()) return false
        val now = clockMs()
        if (isBoundaryHint) {
            if (clean == lastBoundaryText && now - lastBoundaryTimeMs < BOUNDARY_COOLDOWN_MS) {
                return false
            }
            lastBoundaryText = clean
            lastBoundaryTimeMs = now
        }
        val effectiveDuration = if (isBoundaryHint) BOUNDARY_DURATION_MS else durationMs.coerceIn(900L, 4000L)
        _current.value = LuminaToastMessage(
            id = seq.incrementAndGet(),
            text = clean,
            durationMs = effectiveDuration,
            isBoundaryHint = isBoundaryHint
        )
        return true
    }

    fun dismiss() {
        _current.value = null
    }

    fun resetCooldownForTest() {
        lastBoundaryText = ""
        lastBoundaryTimeMs = 0L
    }

    companion object {
        const val DEFAULT_DURATION_MS = 1800L
        const val BOUNDARY_DURATION_MS = 1400L
        const val BOUNDARY_COOLDOWN_MS = 2500L

        fun isBoundaryMessage(message: String): Boolean =
            message == "已经是第一页了" || message == "已经是最后一页了"
    }
}

/**
 * 跟随当前主题纸色的悬浮轻提示胶囊（独立 Surface，绝不嵌套入 Backdrop DAG）。
 * 点击胶囊可立即消失；阅读态居中浮于顶部安全区下方，绝不遮挡底部工具栏。
 */
@Composable
fun LuminaToastOverlay(
    toastState: LuminaToastState,
    modifier: Modifier = Modifier
) {
    val msg by toastState.current.collectAsState()
    val palette = LocalReaderPalette.current

    LaunchedEffect(msg?.id) {
        val active = msg ?: return@LaunchedEffect
        delay(active.durationMs)
        if (toastState.current.value?.id == active.id) {
            toastState.dismiss()
        }
    }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(
            visible = msg != null,
            enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.94f),
            exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.95f)
        ) {
            val active = msg ?: return@AnimatedVisibility
            val bgColor = if (palette.isDark) {
                palette.surfaceVariant.copy(alpha = 0.94f)
            } else {
                palette.surface.copy(alpha = 0.94f)
            }
            val borderColor = if (palette.isDark) {
                palette.textPrimary.copy(alpha = 0.14f)
            } else {
                palette.textPrimary.copy(alpha = 0.08f)
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = bgColor,
                shadowElevation = 6.dp,
                border = BorderStroke(0.5.dp, borderColor),
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { toastState.dismiss() }
                    )
            ) {
                Text(
                    text = active.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                )
            }
        }
    }
}
