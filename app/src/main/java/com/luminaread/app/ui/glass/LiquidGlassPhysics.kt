package com.luminaread.app.ui.glass

import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastFirstOrNull
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.ui.adaptive.LocalAdaptiveContentInsets
import com.luminaread.app.ui.theme.LocalReaderPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 零 slop 即时手势追踪管线（借鉴 iOS 26 Liquid Glass 手感）：
 * 首帧按下即触发 `onDragStart`，持续上报位移直至抬起或被父级抢占。
 */
internal suspend fun PointerInputScope.inspectDragGestures(
    onDragStart: (down: PointerInputChange) -> Unit = {},
    onDragEnd: (change: PointerInputChange) -> Unit = {},
    onDragCancel: () -> Unit = {},
    onDrag: (change: PointerInputChange, dragAmount: Offset) -> Unit
) {
    awaitEachGesture {
        val initialDown = awaitFirstDown(false, PointerEventPass.Initial)
        val down = awaitFirstDown(false)
        val drag = initialDown

        onDragStart(down)
        onDrag(drag, Offset.Zero)
        val upEvent = trackDrag(
            pointerId = drag.id,
            onDrag = { onDrag(it, it.positionChange()) }
        )
        if (upEvent == null) onDragCancel() else onDragEnd(upEvent)
    }
}

private suspend inline fun AwaitPointerEventScope.trackDrag(
    pointerId: PointerId,
    onDrag: (PointerInputChange) -> Unit
): PointerInputChange? {
    val isPointerUp = currentEvent.changes.fastFirstOrNull { it.id == pointerId }?.pressed != true
    if (isPointerUp) return null
    var pointer = pointerId
    while (true) {
        val change = awaitDragOrUp(pointer) ?: return null
        if (change.isConsumed) return null
        if (change.changedToUpIgnoreConsumed()) return change
        onDrag(change)
        pointer = change.id
    }
}

private suspend inline fun AwaitPointerEventScope.awaitDragOrUp(
    pointerId: PointerId
): PointerInputChange? {
    var pointer = pointerId
    while (true) {
        val event = awaitPointerEvent()
        val dragEvent = event.changes.fastFirstOrNull { it.id == pointer } ?: return null
        if (dragEvent.changedToUpIgnoreConsumed()) {
            val otherDown = event.changes.fastFirstOrNull { it.pressed }
            if (otherDown == null) return dragEvent
            else pointer = otherDown.id
        } else if (dragEvent.previousPosition != dragEvent.position) {
            return dragEvent
        }
    }
}

/**
 * 液态玻璃按压追踪高光器（全程在 draw 阶段读取动画状态，0 重组）。
 */
internal class InteractiveHighlight(
    private val animationScope: CoroutineScope,
    val position: (size: Size, offset: Offset) -> Offset = { _, offset -> offset }
) {
    private val pressProgressSpec = spring<Float>(0.55f, 320f, 0.001f)
    private val positionSpec = spring(0.55f, 320f, Offset.VisibilityThreshold)

    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val positionAnimation =
        Animatable(Offset.Zero, Offset.VectorConverter, Offset.VisibilityThreshold)

    private var startPosition = Offset.Zero
    val pressProgress: Float get() = pressProgressAnimation.value
    val offset: Offset get() = positionAnimation.value - startPosition

    /**
     * 安全局部径向微光（已彻底废弃会导致浅色底栏刷出纯白大块的全幅未裁剪 BlendMode.Plus 矩形）：
     * 仅在调用方先 clip 至胶囊形状后按需启用，且严格限定在触点周围 64dp 柔光圈内。
     */
    fun radialSpotlightModifier(isDark: Boolean): Modifier = Modifier.drawWithContent {
        drawContent()
        val progress = pressProgressAnimation.value
        if (progress > 0.005f) {
            val center = position(size, positionAnimation.value)
            val radius = 64.dp.toPx().coerceAtLeast(1f)
            val peakAlpha = (if (isDark) 0.10f else 0.05f) * progress
            drawCircle(
                brush = Brush.radialGradient(
                    0f to Color.White.copy(alpha = peakAlpha),
                    1f to Color.Transparent,
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center,
                blendMode = if (isDark) BlendMode.Plus else BlendMode.SrcOver
            )
        }
    }

    val gestureModifier: Modifier = Modifier.pointerInput(animationScope) {
        inspectDragGestures(
            onDragStart = { down ->
                startPosition = down.position
                animationScope.launch {
                    launch { pressProgressAnimation.animateTo(1f, pressProgressSpec) }
                    launch { positionAnimation.snapTo(startPosition) }
                }
            },
            onDragEnd = {
                animationScope.launch {
                    launch { pressProgressAnimation.animateTo(0f, pressProgressSpec) }
                    launch { positionAnimation.animateTo(startPosition, positionSpec) }
                }
            },
            onDragCancel = {
                animationScope.launch {
                    launch { pressProgressAnimation.animateTo(0f, pressProgressSpec) }
                    launch { positionAnimation.animateTo(startPosition, positionSpec) }
                }
            }
        ) { change, _ ->
            animationScope.launch { positionAnimation.snapTo(change.position) }
        }
    }
}

/**
 * iOS 26 液态玻璃水滴阻尼弹簧控制器：
 * - 统一管理 `value`、`velocity`（水银拉伸挤压形变）、`pressProgress`（按压透镜与内阴影唤醒）、`scaleX`/`scaleY`；
 * - 全部状态值在 `layerBlock` / `drawBackdrop` 渲染阶段读取，拖拽与滑动全程 0 Compose 重组。
 */
internal class DampedDragAnimation(
    private val animationScope: CoroutineScope,
    val initialValue: Float,
    val valueRange: ClosedRange<Float>,
    val visibilityThreshold: Float,
    val initialScale: Float,
    val pressedScale: Float,
    val onDragStarted: DampedDragAnimation.(position: Offset) -> Unit = {},
    val onDragStopped: DampedDragAnimation.() -> Unit = {},
    val onDrag: DampedDragAnimation.(size: IntSize, dragAmount: Offset) -> Unit = { _, _ -> }
) {
    private val valueSpec = spring<Float>(1f, 920f, visibilityThreshold)
    private val velocitySpec = spring<Float>(0.55f, 320f, visibilityThreshold * 10f)
    private val pressProgressSpec = spring<Float>(1f, 900f, 0.001f)
    private val scaleXSpec = spring<Float>(0.65f, 280f, 0.001f)
    private val scaleYSpec = spring<Float>(0.72f, 280f, 0.001f)

    private val valueAnimation = Animatable(initialValue, visibilityThreshold)
    private val velocityAnimation = Animatable(0f, 5f)
    private val pressProgressAnimation = Animatable(0f, 0.001f)
    private val scaleXAnimation = Animatable(initialScale, 0.001f)
    private val scaleYAnimation = Animatable(initialScale, 0.001f)

    private val mutatorMutex = MutatorMutex()
    private val velocityTracker = VelocityTracker()

    val value: Float get() = valueAnimation.value
    val progress: Float
        get() {
            val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
            return ((value - valueRange.start) / span).coerceIn(0f, 1f)
        }
    val targetValue: Float get() = valueAnimation.targetValue
    val pressProgress: Float get() = pressProgressAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = velocityAnimation.value

    val modifier: Modifier = Modifier.pointerInput(Unit) {
        inspectDragGestures(
            onDragStart = { down ->
                onDragStarted(down.position)
                press()
            },
            onDragEnd = {
                onDragStopped()
                release()
            },
            onDragCancel = {
                onDragStopped()
                release()
            }
        ) { _, dragAmount ->
            onDrag(size, dragAmount)
        }
    }

    fun press() {
        velocityTracker.resetTracking()
        animationScope.launch {
            launch { pressProgressAnimation.animateTo(1f, pressProgressSpec) }
            launch { scaleXAnimation.animateTo(pressedScale, scaleXSpec) }
            launch { scaleYAnimation.animateTo(pressedScale, scaleYSpec) }
        }
    }

    fun release() {
        animationScope.launch {
            delay(16L)
            if (value != targetValue) {
                val threshold = (valueRange.endInclusive - valueRange.start) * 0.025f
                snapshotFlow { valueAnimation.value }
                    .filter { abs(it - valueAnimation.targetValue) < threshold }
                    .first()
            }
            launch { pressProgressAnimation.animateTo(0f, pressProgressSpec) }
            launch { scaleXAnimation.animateTo(initialScale, scaleXSpec) }
            launch { scaleYAnimation.animateTo(initialScale, scaleYSpec) }
            if (velocity != 0f) {
                launch { velocityAnimation.animateTo(0f, velocitySpec) }
            }
        }
    }

    fun updateValue(newValue: Float) {
        val target = newValue.coerceIn(valueRange)
        animationScope.launch {
            valueAnimation.animateTo(target, valueSpec) { updateVelocity() }
        }
    }

    fun snapToValue(newValue: Float) {
        val target = newValue.coerceIn(valueRange)
        animationScope.launch {
            valueAnimation.snapTo(target)
        }
    }

    fun animateToValue(newValue: Float, animatePressBloom: Boolean = true) {
        animationScope.launch {
            mutatorMutex.mutate {
                if (animatePressBloom) press()
                val target = newValue.coerceIn(valueRange)
                launch { valueAnimation.animateTo(target, valueSpec) { updateVelocity() } }
                if (velocity != 0f) {
                    launch { velocityAnimation.animateTo(0f, velocitySpec) }
                }
                if (animatePressBloom) release()
            }
        }
    }

    private fun updateVelocity() {
        val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
        velocityTracker.addPosition(SystemClock.uptimeMillis(), Offset(value, 0f))
        val targetVelocity = velocityTracker.calculateVelocity().x / span
        animationScope.launch { velocityAnimation.animateTo(targetVelocity, velocitySpec) }
    }
}

/**
 * 共享主壳单张 `mainBackdrop` 顶栏宿主：
 * 让各 Tab 悬浮液态玻璃顶栏与底部导航栏**共用主壳同一张 `mainBackdrop`**（彻底消除嵌套双全屏 FBO，满血 8ms 120Hz）。
 */
class MainTopChromeHost {
    internal var ownerToken: Any? = null
        private set
    internal var content by mutableStateOf<(@Composable BoxScope.(Backdrop?) -> Unit)?>(null)
        private set

    fun publish(owner: Any, renderer: @Composable BoxScope.(Backdrop?) -> Unit) {
        ownerToken = owner
        content = renderer
    }

    fun clearIfOwner(owner: Any) {
        if (ownerToken === owner) {
            ownerToken = null
            content = null
        }
    }
}

val LocalMainTopChromeHost = staticCompositionLocalOf<MainTopChromeHost?> { null }

/**
 * 悬浮顶栏下方滚动重叠进度提供者（0f = 顶部静息无重叠，1f = 列表内容已滚入顶栏下方），
 * 仅在渲染阶段读取，全程 0 Compose 重组。
 */
val LocalFloatingHeaderScrollOverlap = staticCompositionLocalOf<() -> Float> { { 0f } }

/**
 * 通用零重组滚动重叠追踪器：
 * 通过 [NestedScrollConnection] 自动捕获任意子 `LazyColumn` / `LazyVerticalGrid` / `verticalScroll` 的滚动位移，
 * 并在拉回顶部边界时自动归零，确保顶栏静息 100% 忠实于用户材质预设、滚动经过文字时平滑护航可读性。
 */
@Stable
class HeaderScrollOverlapState(
    private val rampDistancePx: Float = 96f
) {
    private var accumulatedDownPx by mutableFloatStateOf(0f)

    val fraction: Float
        get() = (accumulatedDownPx / rampDistancePx.coerceAtLeast(1f)).coerceIn(0f, 1f)

    fun reset() {
        accumulatedDownPx = 0f
    }

    fun updateFromScroll(firstVisibleIndex: Int, firstVisibleOffsetPx: Int) {
        accumulatedDownPx = if (firstVisibleIndex > 0) {
            rampDistancePx
        } else {
            firstVisibleOffsetPx.toFloat().coerceIn(0f, rampDistancePx * 1.4f)
        }
    }

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource
        ): Offset {
            val dy = consumed.y
            if (dy != 0f) {
                // 上滑看下方内容时 consumed.y < 0 -> 累加下滚量；下滑回顶部时 consumed.y > 0 -> 递减归零
                accumulatedDownPx = (accumulatedDownPx - dy).coerceIn(0f, rampDistancePx * 2.5f)
            } else if (available.y > 2f && accumulatedDownPx > 0f) {
                // 已触达顶部边界且仍在下拉：立刻归零避免残留雾度
                accumulatedDownPx = 0f
            }
            return Offset.Zero
        }
    }
}

@Composable
fun rememberHeaderScrollOverlapState(
    resetKey: Any? = Unit,
    rampDistanceDp: Dp = 24.dp
): HeaderScrollOverlapState {
    val rampPx = with(LocalDensity.current) { rampDistanceDp.toPx() }
    val state = remember(rampPx) { HeaderScrollOverlapState(rampDistancePx = rampPx) }
    androidx.compose.runtime.LaunchedEffect(resetKey) {
        state.reset()
    }
    return state
}

/**
 * 屏幕级全出血 Edge-to-Edge 悬浮真·液态玻璃顶栏脚手架（单 `mainBackdrop` 零嵌套 FBO、非活跃 Tab 0 GPU）：
 * - 当位于 `MainAdaptiveGlassShell` 内时，直接将悬浮顶栏挂载到主壳共享 `(b)` 兄弟层消费同一张 `mainBackdrop`，
 *   杜绝双全屏离屏录制，120Hz 中位帧耗稳锁 8ms；
 * - 真正全出血延伸至 `y = 0` 透明状态栏背后：顶栏自动下移 `statusBarTopInset + headerTopPadding`，
 *   列表 `topContentPadding` 同步补齐 `statusBarTopInset`，彻底消除状态栏与 App 间的割裂横带；
 * - 内置 `NestedScrollConnection` 零重组滚动重叠感知，通过 `LocalFloatingHeaderScrollOverlap` 供给顶栏按预设自适应。
 */
@Composable
fun FloatingGlassHeaderScaffold(
    modifier: Modifier = Modifier,
    defaultHeaderHeight: Dp = 88.dp,
    headerHorizontalStart: Dp = 14.dp,
    headerHorizontalEnd: Dp = 14.dp,
    headerTopPadding: Dp = 8.dp,
    extraTopClearance: Dp = 6.dp,
    enableFloatingGlass: Boolean = true,
    scrollResetKey: Any? = Unit,
    scrollOverlapState: HeaderScrollOverlapState = rememberHeaderScrollOverlapState(resetKey = scrollResetKey),
    headerContent: @Composable BoxScope.(backdrop: Backdrop?) -> Unit,
    bodyContent: @Composable BoxScope.(topContentPadding: Dp) -> Unit
) {
    val config = LocalLuminaConfig.current
    val palette = LocalReaderPalette.current
    val isActiveTab = LocalIsActiveTab.current
    val sharedHost = LocalMainTopChromeHost.current
    val adaptiveInsets = LocalAdaptiveContentInsets.current
    val density = LocalDensity.current

    val statusBarTopInset = adaptiveInsets.topInset
    val effectiveHeaderTop = statusBarTopInset + headerTopPadding

    val useSharedMainHost = sharedHost != null && enableFloatingGlass
    val ownerToken = remember { Any() }
    val localHeaderBackdrop = rememberLayerBackdrop()
    val useLocalHeaderBackdrop = !useSharedMainHost &&
        enableFloatingGlass &&
        !config.eInkFastMode &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        isActiveTab &&
        config.glassMode == GlassMode.LIQUID_BLUR

    var measuredHeaderHeightPx by remember { mutableIntStateOf(0) }
    val headerHeightDp = if (measuredHeaderHeightPx > 0) {
        with(density) { measuredHeaderHeightPx.toDp() }
    } else {
        defaultHeaderHeight
    }
    val totalTopContentPadding = effectiveHeaderTop + headerHeightDp + extraTopClearance

    val scrollOverlapProvider: () -> Float = remember(scrollOverlapState) {
        { scrollOverlapState.fraction }
    }

    val topHeaderOverlay: @Composable BoxScope.(Backdrop?) -> Unit = { resolvedBackdrop ->
        // 全出血无缝状态栏滚动护目渐隐：静息态 alpha = 0 彻底 0 痕融为一体；内容上滑至顶栏背后时平滑升起柔羽护航时钟/电量图标 0 重叠
        if (enableFloatingGlass && !config.eInkFastMode && statusBarTopInset > 0.dp) {
            val scrimBg = palette.background
            val scrimHeight = statusBarTopInset + 18.dp
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(scrimHeight)
                    .drawBehind {
                        val overlap = scrollOverlapState.fraction
                        if (overlap > 0.005f) {
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to scrimBg.copy(alpha = 0.96f * overlap),
                                    0.58f to scrimBg.copy(alpha = 0.86f * overlap),
                                    0.82f to scrimBg.copy(alpha = 0.40f * overlap),
                                    1f to Color.Transparent
                                )
                            )
                        }
                    }
            )
        }
        CompositionLocalProvider(LocalFloatingHeaderScrollOverlap provides scrollOverlapProvider) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(start = headerHorizontalStart, end = headerHorizontalEnd, top = effectiveHeaderTop)
                    .onSizeChanged { sz ->
                        if (sz.height > 0 && sz.height != measuredHeaderHeightPx) {
                            measuredHeaderHeightPx = sz.height
                        }
                    }
            ) {
                headerContent(resolvedBackdrop)
            }
        }
    }

    if (useSharedMainHost) {
        val host = sharedHost
        if (isActiveTab) {
            SideEffect {
                host.publish(ownerToken, topHeaderOverlay)
            }
        }
        DisposableEffect(host, isActiveTab) {
            if (!isActiveTab) {
                host.clearIfOwner(ownerToken)
            }
            onDispose {
                host.clearIfOwner(ownerToken)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // 下层内容区（接入 sharedHost 时直接复用主壳单张 mainBackdrop，并通过 nestedScroll 零重组追踪滚动重叠）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollOverlapState.nestedScrollConnection)
                .then(if (useLocalHeaderBackdrop) Modifier.layerBackdrop(localHeaderBackdrop) else Modifier)
        ) {
            bodyContent(totalTopContentPadding)
        }

        // 仅非共享宿主场景在本地绘制顶栏
        if (!useSharedMainHost) {
            topHeaderOverlay(if (useLocalHeaderBackdrop) localHeaderBackdrop else null)
        }
    }
}
