package com.luminaread.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaTierShape
import com.luminaread.app.ui.glass.resolveOverlayGlassAlpha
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
 * 跟随当前主题纸色的悬浮轻提示胶囊（独立 Surface，绝不嵌套入 Backdrop DAG）：
 * - 缓存末帧消息防止退场动画瞬间变空闪灭；
 * - 由调用方显式指定 `slideFromBottom` 匹配上下滑入/滑出方向（零 `onGloballyPositioned` 探测开销）；
 * - 严格遵守 MotionStyle.OFF / eInkFastMode（自动 `snap()`），浅色使用极淡冷灰微边 + 顶缘微光。
 */
@Composable
fun LuminaToastOverlay(
    toastState: LuminaToastState,
    modifier: Modifier = Modifier,
    slideFromBottom: Boolean? = null
) {
    val msg by toastState.current.collectAsStateWithLifecycle()
    var cachedMsg by remember { mutableStateOf<LuminaToastMessage?>(null) }
    if (msg != null) {
        cachedMsg = msg
    }
    val fromBottom = slideFromBottom ?: false

    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val isInstant = config.eInkFastMode || config.motionStyle == MotionStyle.OFF
    val isGlassStyle = !config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER
    val enterMs = LuminaMotion.durationMs(180, config)
    val exitMs = LuminaMotion.durationMs(160, config)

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
            enter = slideInVertically(
                animationSpec = if (isInstant) snap() else LuminaMotion.intOffsetSpring(config),
                initialOffsetY = { if (fromBottom) it / 2 else -it / 2 }
            ) + scaleIn(
                animationSpec = if (isInstant) snap() else LuminaMotion.spatialSpring(config, dampingFluid = 0.74f, stiffnessBase = 440f),
                initialScale = if (isInstant) 1f else 0.90f
            ) + fadeIn(
                animationSpec = if (enterMs <= 0) snap() else tween(enterMs, easing = LuminaMotion.StandardEasing)
            ),
            exit = slideOutVertically(
                animationSpec = if (exitMs <= 0) snap() else tween(exitMs, easing = LuminaMotion.StandardEasing),
                targetOffsetY = { if (fromBottom) it / 3 else -it / 3 }
            ) + scaleOut(
                animationSpec = if (exitMs <= 0) snap() else tween(exitMs, easing = LuminaMotion.StandardEasing),
                targetScale = if (isInstant) 1f else 0.92f
            ) + fadeOut(
                animationSpec = if (exitMs <= 0) snap() else tween(exitMs, easing = LuminaMotion.StandardEasing)
            )
        ) {
            val active = msg ?: cachedMsg ?: return@AnimatedVisibility
            val toastShape = remember(config.cornerRadiusStyle) {
                luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
            }
            val bgAlpha = resolveOverlayGlassAlpha(config, palette.isDark)
            val bgColor = when {
                !isGlassStyle && !config.eInkFastMode -> if (palette.isDark) {
                    androidx.compose.ui.graphics.lerp(palette.surface, Color.White, 0.055f)
                } else {
                    androidx.compose.ui.graphics.lerp(palette.surface, Color.White, 0.56f)
                }
                config.glassMode == GlassMode.FROSTED_LITE -> if (palette.isDark) {
                    androidx.compose.ui.graphics.lerp(palette.surface, Color(0xFF1D2430), 0.35f).copy(alpha = bgAlpha)
                } else {
                    androidx.compose.ui.graphics.lerp(palette.surface, Color.White, 0.58f).copy(alpha = bgAlpha)
                }
                palette.isDark -> palette.surfaceVariant.copy(alpha = bgAlpha)
                else -> palette.surface.copy(alpha = bgAlpha)
            }
            val borderBrush = remember(palette.isDark, palette.divider, isGlassStyle, config.eInkFastMode) {
                if (!isGlassStyle) {
                    SolidColor(
                        if (config.eInkFastMode) palette.divider
                        else if (palette.isDark) Color.White.copy(alpha = 0.11f)
                        else Color(0xFF2B2620).copy(alpha = 0.095f)
                    )
                } else if (palette.isDark) {
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.28f),
                        1f to Color.White.copy(alpha = 0.09f)
                    )
                } else {
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.88f),
                        0.5f to Color(0xFF0F172A).copy(alpha = 0.025f),
                        1f to Color(0xFF0F172A).copy(alpha = 0.045f)
                    )
                }
            }
            val topSheenBrush = remember(palette.isDark, isGlassStyle) {
                if (!isGlassStyle) {
                    null
                } else {
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (palette.isDark) 0.10f else 0.18f),
                        0.45f to Color.Transparent
                    )
                }
            }
            val dotColor = if (active.isBoundaryHint) palette.textSecondary.copy(alpha = 0.7f) else palette.accent
            Surface(
                shape = toastShape,
                color = bgColor,
                shadowElevation = if (config.eInkFastMode) 0.dp else 8.dp,
                border = BorderStroke(0.75.dp, borderBrush),
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { toastState.dismiss() }
                    )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .then(if (topSheenBrush != null) Modifier.background(topSheenBrush) else Modifier)
                        .padding(horizontal = 15.dp, vertical = 9.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = active.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
