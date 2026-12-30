package com.luminaread.app.ui.glass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.view.Surface
import android.view.WindowManager
import kotlin.math.hypot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * 零 slop 即时手势追踪管线（借鉴 iOS 26 Liquid Glass 手感）：
 * - 首帧按下即触发 `onDragStart`；
 * - 当 `consumeHorizontalDrag = true` 时，一旦判定为明确水平拖动立即消费事件，避免父级列表滚动抢断水滴滑块；
 * - 纯竖向滑动（|dy| > slop 且明显大于 |dx|）则放行给列表滚动，兼顾丝滑滚动与跟手滑块切换。
 */
internal suspend fun PointerInputScope.inspectDragGestures(
    onDragStart: (down: PointerInputChange) -> Unit = {},
    onDragEnd: (change: PointerInputChange) -> Unit = {},
    onDragCancel: () -> Unit = {},
    consumeHorizontalDrag: Boolean = false,
    allowVerticalPassThrough: Boolean = false,
    onDrag: (change: PointerInputChange, dragAmount: Offset) -> Unit
) {
    val touchSlop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
        val startPos = down.position
        var totalDx = 0f
        var totalDy = 0f
        var lockedHorizontal = false
        var yieldedToVertical = false

        onDragStart(down)
        if (!allowVerticalPassThrough && consumeHorizontalDrag) {
            // 底栏等非纵向滚动宿主：首帧即接管手势，零竞争抢断
            down.consume()
            lockedHorizontal = true
        }
        onDrag(down, Offset.Zero)

        var activePointer = down.id
        var lastChange: PointerInputChange = down
        var endedNormally = false

        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.fastFirstOrNull { it.id == activePointer } ?: break
            if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                val otherDown = event.changes.fastFirstOrNull { it.pressed }
                if (otherDown == null) {
                    lastChange = change
                    endedNormally = !yieldedToVertical
                    break
                } else {
                    activePointer = otherDown.id
                    continue
                }
            }
            val delta = change.positionChange()
            totalDx += delta.x
            totalDy += delta.y
            lastChange = change

            if (consumeHorizontalDrag) {
                if (!lockedHorizontal && !yieldedToVertical) {
                    if (allowVerticalPassThrough &&
                        abs(totalDy) > touchSlop * 1.15f &&
                        abs(totalDy) > abs(totalDx) * 1.25f
                    ) {
                        yieldedToVertical = true
                        break
                    }
                    if (abs(totalDx) >= touchSlop * 0.55f && abs(totalDx) >= abs(totalDy) * 0.65f) {
                        lockedHorizontal = true
                    }
                }
                if (lockedHorizontal) {
                    change.consume()
                }
            } else if (change.isConsumed) {
                break
            }

            if (delta != Offset.Zero) {
                onDrag(change, delta)
            }
        }

        if (endedNormally) {
            if (lockedHorizontal) {
                lastChange.consume()
            }
            onDragEnd(lastChange)
        } else {
            onDragCancel()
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
    @Volatile
    private var syncedTargetValue: Float = initialValue
    @Volatile
    var isUserDragging: Boolean = false
        private set

    val value: Float get() = valueAnimation.value
    val progress: Float
        get() {
            val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
            return ((value - valueRange.start) / span).coerceIn(0f, 1f)
        }
    val targetValue: Float get() = syncedTargetValue
    val pressProgress: Float get() = pressProgressAnimation.value
    val scaleX: Float get() = scaleXAnimation.value
    val scaleY: Float get() = scaleYAnimation.value
    val velocity: Float get() = velocityAnimation.value

    fun dragModifier(
        consumeHorizontalDrag: Boolean = true,
        allowVerticalPassThrough: Boolean = false,
        onGestureCancel: (() -> Unit)? = null
    ): Modifier = Modifier.pointerInput(this, consumeHorizontalDrag, allowVerticalPassThrough) {
        inspectDragGestures(
            onDragStart = { down ->
                isUserDragging = true
                onDragStarted(down.position)
                press()
            },
            onDragEnd = {
                isUserDragging = false
                onDragStopped()
                release()
            },
            onDragCancel = {
                isUserDragging = false
                if (onGestureCancel != null) {
                    onGestureCancel()
                } else {
                    onDragStopped()
                }
                release()
            },
            consumeHorizontalDrag = consumeHorizontalDrag,
            allowVerticalPassThrough = allowVerticalPassThrough
        ) { _, dragAmount ->
            onDrag(size, dragAmount)
        }
    }

    val modifier: Modifier = dragModifier(consumeHorizontalDrag = true, allowVerticalPassThrough = false)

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
                val threshold = ((valueRange.endInclusive - valueRange.start) * 0.03f).coerceAtLeast(0.02f)
                // 严格加 240ms 超时兜底，彻底防止竞态时水滴永久卡在按压放大态
                withTimeoutOrNull(240L) {
                    snapshotFlow { abs(valueAnimation.value - syncedTargetValue) }
                        .filter { it < threshold }
                        .first()
                }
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
        syncedTargetValue = target
        animationScope.launch {
            valueAnimation.animateTo(target, valueSpec) { updateVelocity() }
        }
    }

    fun snapToValue(newValue: Float) {
        val target = newValue.coerceIn(valueRange)
        syncedTargetValue = target
        animationScope.launch {
            valueAnimation.snapTo(target)
        }
    }

    fun animateToValue(
        newValue: Float,
        animatePressBloom: Boolean = true,
        customValueSpec: AnimationSpec<Float>? = null
    ) {
        val target = newValue.coerceIn(valueRange)
        syncedTargetValue = target
        val resolvedSpec = customValueSpec ?: valueSpec
        animationScope.launch {
            mutatorMutex.mutate {
                if (animatePressBloom) press()
                launch { valueAnimation.animateTo(target, resolvedSpec) { updateVelocity() } }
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
 * 持久化顶栏状态槽位：
 * 同一 Tab 重组仅刷新槽内局部字段，不替换槽位引用，彻底避免主壳外层无效重组或误触发跨 Tab 切换动效。
 */
@Stable
class TopChromeSlot(
    val ownerToken: Any,
    initialHeaderHorizontalStart: Dp,
    initialHeaderHorizontalEnd: Dp,
    initialEffectiveHeaderTop: Dp,
    initialStatusBarTopInset: Dp,
    initialEnableStatusBarScrim: Boolean,
    val scrollOverlapProvider: () -> Float,
    val onMeasuredHeightPx: (Int) -> Unit,
    initialHeaderContent: @Composable BoxScope.(Backdrop?) -> Unit
) {
    var headerHorizontalStart by mutableStateOf(initialHeaderHorizontalStart)
    var headerHorizontalEnd by mutableStateOf(initialHeaderHorizontalEnd)
    var effectiveHeaderTop by mutableStateOf(initialEffectiveHeaderTop)
    var statusBarTopInset by mutableStateOf(initialStatusBarTopInset)
    var enableStatusBarScrim by mutableStateOf(initialEnableStatusBarScrim)
    var headerContent by mutableStateOf(initialHeaderContent)
}

/**
 * 共享主壳单张 `mainBackdrop` 顶栏宿主：
 * 让各 Tab 悬浮液态玻璃顶栏与底部导航栏**共用主壳同一张 `mainBackdrop`**（彻底消除嵌套双全屏 FBO，满血 8ms 120Hz），
 * 并支持跨 Tab 顶栏液态变形过渡与状态栏护目遮罩无缝衔接。
 */
class MainTopChromeHost {
    internal var activeSlot by mutableStateOf<TopChromeSlot?>(null)
        private set
    internal val slotsByTab = androidx.compose.runtime.mutableStateMapOf<Any, TopChromeSlot>()

    fun publish(slot: TopChromeSlot) {
        if (activeSlot?.ownerToken !== slot.ownerToken) {
            activeSlot = slot
        }
    }

    fun registerTabSlot(tabToken: Any, slot: TopChromeSlot) {
        if (slotsByTab[tabToken] !== slot) {
            slotsByTab[tabToken] = slot
        }
    }

    fun clearTabSlot(tabToken: Any, owner: Any) {
        if (slotsByTab[tabToken]?.ownerToken === owner) {
            slotsByTab.remove(tabToken)
        }
    }

    fun clearIfOwner(owner: Any) {
        if (activeSlot?.ownerToken === owner) {
            activeSlot = null
        }
    }
}

val LocalMainTopChromeHost = staticCompositionLocalOf<MainTopChromeHost?> { null }

/** 当前页所属的主 Tab 令牌（用于 HorizontalPager 多页顶栏并行登记与连续跟手视差） */
val LocalTabToken = staticCompositionLocalOf<Any?> { null }

/** 切 Tab 滑屏偏移/速度注入的轻柔光束平移量（仅 DrawScope 读取，0 重组） */
val LocalGlassSwipeShift = staticCompositionLocalOf<() -> Float> { { 0f } }

/** 独立低功耗水光潮汐呼吸偏移量 `[-0.10..0.10]`（仅驱动浮层 AGSL 因果光幕与锐棱 uniform，隔离于 mainBackdrop 子树之外） */
val LocalGlassBreathShift = staticCompositionLocalOf<() -> Float> { { 0f } }

/** 滑屏/剧烈转场期间冻结 highlight 角度重建（保持上一次高光角连续无跳变，避免 RenderEffect 临时 RT 抖动） */
val LocalGlassHighlightFrozen = staticCompositionLocalOf<() -> Boolean> { { false } }

/**
 * 统一计算全站主界面与顶栏/浮层的有效顶部安全留白（纯函数，支持单元测试）：
 * - [com.luminaread.app.data.prefs.StatusBarMode.ALWAYS_HIDE]（全程隐藏状态栏）时彻底消除约 38dp 的顶部无用留白，
 *   让书架/统计/书源/设置及顶栏整体自然上移；开启 `extendIntoCutout` 时贴顶紧凑排布（`0.dp`），
 *   关闭 `extendIntoCutout` 时仅精准避让物理摄像头挖孔（`cutoutTopDp`），绝不叠加已隐藏的状态栏高度；
 * - [com.luminaread.app.data.prefs.StatusBarMode.HIDE_IN_READER] / [com.luminaread.app.data.prefs.StatusBarMode.ALWAYS_SHOW]
 *   保留 `maxOf(statusBarTopDp, cutoutTopDp)`，确保主界面状态栏展示与进出阅读器零跳动。
 */
/**
 * 运行时渲染像素面积自适配预算（纯函数，支持单元测试）：
 * - 不写死设备型号、天然兼容改分辨率（`wm size` override）、分屏小窗、折叠屏与 2K/2.5K/3K 平板；
 * - 手机顶栏/底栏与小胶囊（`surfaceAreaPx <= 320_000`）100% 保持满血原生参数零缩水；
 * - 2K/2.5K/3K 超宽顶栏（`320_000..650_000`）与大面积悬浮侧卡（`> 650_000`）平滑收紧超大高斯核上限，
 *   并在特大面积 `SHEET` 上跳过最吃像素带宽的 3D `depthEffect` 色散重采样，肉眼通透感一致而 GPU 带宽直降 60%+。
 */
@Immutable
internal data class AdaptiveGlassBudget(
    val blurCapDp: Float,
    val allowDepthEffect: Boolean,
    val cardTiltQuantizeDeg: Float,
    val breathMinStepIntervalNs: Long = 0L
)

internal fun resolveAdaptiveGlassBudget(
    surfaceAreaPx: Float,
    viewportAreaPx: Float,
    tier: GlassTier
): AdaptiveGlassBudget {
    val safeSurface = surfaceAreaPx.coerceAtLeast(0f)
    val safeViewport = viewportAreaPx.coerceAtLeast(0f)
    val cardTiltQuant = if (safeViewport >= 2_800_000f) 0.5f else 0.15f
    // 2.5K/3K 超高像素屏静息 9.6s 极缓水光呼吸采用 30Hz 节拍，彻底清空 BLASTBufferQueue 消除 High input latency，
    // 交互滑动/点击/陀螺仪晃动期间依然 100% 满速 120Hz 响应；常规手机（< 2.8M px）保持 0L 满帧
    val breathIntervalNs = if (safeViewport >= 2_800_000f) 33_000_000L else 0L
    if (safeSurface <= 320_000f) {
        return AdaptiveGlassBudget(
            blurCapDp = 34f,
            // 1.5K/2K/2.5K 高像素屏（>= 3.0M px）上，底栏与窄顶栏与宽顶栏保持统一光学管线：
            // 保留完整弯曲 lens 折射与镜面高光，跳过冗余 3D depthEffect 色散二次重采样，1080p 常规屏维持原样
            allowDepthEffect = (tier == GlassTier.CHROME || tier == GlassTier.SHEET) && safeViewport < 3_000_000f,
            cardTiltQuantizeDeg = cardTiltQuant,
            breathMinStepIntervalNs = breathIntervalNs
        )
    }
    if (safeSurface <= 650_000f) {
        val ratio = ((safeSurface - 320_000f) / 330_000f).coerceIn(0f, 1f)
        val cap = 26f - 6f * ratio // 26dp -> 20dp 平滑过渡
        return AdaptiveGlassBudget(
            blurCapDp = cap,
            allowDepthEffect = (tier == GlassTier.CHROME && safeViewport < 3_000_000f),
            cardTiltQuantizeDeg = cardTiltQuant,
            breathMinStepIntervalNs = breathIntervalNs
        )
    }
    // 超大面积悬浮侧卡 / 全高面板（如平板 400dp × 800dp ≈ 0.9M~1.3M px）
    val sheetCap = if (tier == GlassTier.SHEET) 17f else 18f
    return AdaptiveGlassBudget(
        blurCapDp = sheetCap,
        allowDepthEffect = false,
        cardTiltQuantizeDeg = cardTiltQuant,
        breathMinStepIntervalNs = breathIntervalNs
    )
}

/**
 * 唯一真相源：系统状态栏在当前场景下是否应当隐藏（纯函数，确保 `applySystemBars` 与所有浮层避让 100% 一致）：
 * - `ALWAYS_HIDE`：全站与阅读器开浮层均严格隐藏，绝不再强行唤出状态栏与 HyperOS 三点窗控条压住按钮；
 * - `HIDE_IN_READER`：仅阅读正文沉浸期隐藏，唤出浮层/主菜单时显示且所有面板精准避让；
 * - `ALWAYS_SHOW`：全站常驻显示且精准避让。
 */
internal fun shouldHideSystemStatusBar(
    statusBarMode: com.luminaread.app.data.prefs.StatusBarMode,
    isInReader: Boolean,
    showReaderOverlay: Boolean
): Boolean = when (statusBarMode) {
    com.luminaread.app.data.prefs.StatusBarMode.ALWAYS_HIDE -> true
    com.luminaread.app.data.prefs.StatusBarMode.HIDE_IN_READER -> isInReader && !showReaderOverlay
    com.luminaread.app.data.prefs.StatusBarMode.ALWAYS_SHOW -> false
}

/**
 * 阅读器浮层（美化面板 / 目录 / 听书 / 声景 / 顶部控制栏 / 漫画侧栏）的顶部安全留白（唯一真相源）：
 * - 当 `statusBarMode == ALWAYS_HIDE` 时状态栏绝不唤出：开启刘海延伸返回 `0.dp`，否则仅避让物理挖孔 `cutoutTopDp`；
 * - 当 `statusBarMode == HIDE_IN_READER` 或 `ALWAYS_SHOW` 时浮层期间状态栏可见：严格返回 `maxOf(statusBarTopDp, cutoutTopDp)`，
 *   确保任何平板/手机模式下均 100% 不与状态栏图标或三点窗口条重叠。
 */
internal fun resolveReaderOverlayTopInsetDp(
    statusBarMode: com.luminaread.app.data.prefs.StatusBarMode,
    extendIntoCutout: Boolean,
    statusBarTopDp: Dp,
    cutoutTopDp: Dp
): Dp {
    val safeStatus = statusBarTopDp.coerceAtLeast(0.dp)
    val safeCutout = cutoutTopDp.coerceAtLeast(0.dp)
    val statusBarVisibleDuringOverlay = !shouldHideSystemStatusBar(
        statusBarMode = statusBarMode,
        isInReader = true,
        showReaderOverlay = true
    )
    return if (statusBarVisibleDuringOverlay) {
        maxOf(safeStatus, safeCutout)
    } else if (extendIntoCutout) {
        0.dp
    } else {
        safeCutout
    }
}

internal fun resolveEffectiveMainTopInsetDp(
    statusBarMode: com.luminaread.app.data.prefs.StatusBarMode,
    extendIntoCutout: Boolean,
    statusBarTopDp: Dp,
    cutoutTopDp: Dp
): Dp {
    val safeStatus = statusBarTopDp.coerceAtLeast(0.dp)
    val safeCutout = cutoutTopDp.coerceAtLeast(0.dp)
    return when (statusBarMode) {
        com.luminaread.app.data.prefs.StatusBarMode.ALWAYS_HIDE -> {
            if (extendIntoCutout) 0.dp else safeCutout
        }
        com.luminaread.app.data.prefs.StatusBarMode.HIDE_IN_READER,
        com.luminaread.app.data.prefs.StatusBarMode.ALWAYS_SHOW -> maxOf(safeStatus, safeCutout)
    }
}

/**
 * 悬浮顶栏下方滚动重叠进度提供者（0f = 顶部静息无重叠，1f = 列表内容已滚入顶栏下方），
 * 仅在渲染阶段读取，全程 0 Compose 重组。
 */
val LocalFloatingHeaderScrollOverlap = staticCompositionLocalOf<() -> Float> { { 0f } }

/** 无重力传感器或平放桌面时的 45° 居中平衡天光角（与 computeCausalSweepCenter 基准完全对齐，告别平放左偏） */
internal const val GOLDEN_STATIC_LIGHT_ANGLE = 45f

/**
 * 全站共享的液态玻璃镜面高光入射角提供者（默认 42f 黄金角；开启「手持微倾流动高光」后随设备倾斜平滑游走）。
 * 仅在渲染回调阶段读取，全程 0 Compose 重组。
 */
val LocalGlassLightAngle = staticCompositionLocalOf<() -> Float> { { GOLDEN_STATIC_LIGHT_ANGLE } }

/**
 * 当前 Tab 根容器的静息坐标锚点持有者：
 * 让各 Tab 内的卡片与悬浮顶栏通过 `rootCoords.localPositionOf(cardCoords)` 直接获取归位基准坐标，
 * 彻底剥离水平滑屏 `translationX` 带来的窗口坐标漂移（滑入第 0 帧即命中世界天窗彩光、落停 0 像素跳变）。
 */
@Stable
internal class TabRootCoordinatesHolder {
    var coordinates: LayoutCoordinates? = null
}

internal val LocalTabRootCoordinates = staticCompositionLocalOf<TabRootCoordinatesHolder?> { null }

/**
 * 零重组窗口空间坐标锚点（仅供 DrawScope 物理空间光场读取）：
 * - `drawTick` 仅在 DrawScope 渲染回调中读取，绝不在 Composition / Layout 阶段读取；
 * - 优先相对 [TabRootCoordinatesHolder] 计算归位基准坐标，切 Tab 水平推拉全程坐标恒定、0 跳变、0 脏染 `mainBackdrop`；
 * - 列表纵向滚动移动 >= 6px 时仅触发精确局部 Draw 失效，实现 0 Compose 重组、0 重新布局的 120Hz 滚动视差流光。
 */
internal class SpatialWindowAnchor {
    var originX: Float = -1f
    var originY: Float = -1f
    var centerX: Float = -1f
    var centerY: Float = -1f
    var viewportWidth: Float = 0f
    var viewportHeight: Float = 0f

    private var lastPublishedX: Float = -1000f
    private var lastPublishedY: Float = -1000f
    private val drawTick = mutableIntStateOf(0)

    fun observeDrawTick(): Int = drawTick.intValue

    fun update(
        coordinates: LayoutCoordinates,
        windowWidthPx: Float,
        windowHeightPx: Float,
        notifyScrollParallax: Boolean = true,
        tabRootCoordinates: LayoutCoordinates? = null
    ) {
        if (!coordinates.isAttached) return
        val pos = if (tabRootCoordinates != null && tabRootCoordinates.isAttached) {
            runCatching { tabRootCoordinates.localPositionOf(coordinates, Offset.Zero) }
                .getOrElse { coordinates.positionInWindow() }
        } else {
            val winPos = coordinates.positionInWindow()
            // 极端情况下尚无 Tab 根坐标且位于屏外预热区：拒收屏外脏坐标，避免卡片退化或偏出天光束
            if (windowWidthPx > 1f && (winPos.x >= windowWidthPx * 0.95f || winPos.x + coordinates.size.width <= 1f)) {
                return
            }
            winPos
        }
        val sz = coordinates.size
        val wasValid = isValid
        originX = pos.x
        originY = pos.y
        val nextX = pos.x + sz.width * 0.5f
        val nextY = pos.y + sz.height * 0.5f
        centerX = nextX
        centerY = nextY
        if (windowWidthPx > 1f) viewportWidth = windowWidthPx
        if (windowHeightPx > 1f) viewportHeight = windowHeightPx
        if (!wasValid && isValid) {
            lastPublishedX = nextX
            lastPublishedY = nextY
            drawTick.intValue = drawTick.intValue + 1
        } else if (notifyScrollParallax &&
            (abs(nextX - lastPublishedX) >= 6f || abs(nextY - lastPublishedY) >= 6f)
        ) {
            lastPublishedX = nextX
            lastPublishedY = nextY
            drawTick.intValue = drawTick.intValue + 1
        }
    }

    val isValid: Boolean
        get() = centerX >= 0f && centerY >= 0f && viewportWidth > 1f && viewportHeight > 1f
}

/**
 * 零拦截指尖触控聚光反光状态与渲染（不消费指针事件，绝不阻塞点击与滚动）：
 * 手指按下/划过玻璃卡片或胶囊时，在触点绽放柔和镜面反光并沿玻璃边缘扩散一圈微亮轮廓。
 */
internal class TouchSpecularHighlightState {
    var touchPoint: Offset by mutableStateOf(Offset.Unspecified)
        private set
    val progressAnim = Animatable(0f, 0.005f)

    fun onTouchAt(pos: Offset, scope: CoroutineScope) {
        touchPoint = pos
        scope.launch {
            progressAnim.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 700f))
        }
    }

    fun onMove(pos: Offset) {
        touchPoint = pos
    }

    fun onRelease(scope: CoroutineScope) {
        scope.launch {
            progressAnim.animateTo(0f, spring(dampingRatio = 0.92f, stiffness = 360f))
        }
    }
}

internal fun Modifier.glassTouchSpecular(
    enabled: Boolean,
    state: TouchSpecularHighlightState,
    scope: CoroutineScope
): Modifier {
    if (!enabled) return this
    return this.pointerInput(state, scope) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            state.onTouchAt(down.position, scope)
            while (true) {
                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                val active = event.changes.firstOrNull { it.id == down.id }
                if (active == null || active.changedToUpIgnoreConsumed() || !active.pressed) {
                    state.onRelease(scope)
                    break
                } else if (active.position != state.touchPoint) {
                    state.onMove(active.position)
                }
            }
        }
    }
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlassTouchSpecularHalo(
    state: TouchSpecularHighlightState,
    isDark: Boolean,
    accent: Color,
    accentTintStrength: Float,
    intensity: Float
) {
    val p = state.progressAnim.value
    val pos = state.touchPoint
    if (p <= 0.01f || pos == Offset.Unspecified || size.minDimension <= 4f) return
    val clampedInt = intensity.coerceIn(0.45f, 1.85f)
    val radius = (size.maxDimension * 0.46f).coerceIn(68.dp.toPx(), 164.dp.toPx())
    val tintFactor = accentTintStrength.coerceIn(0.28f, 1f)
    if (isDark) {
        val coreColor = lerp(Color(0xFFF4F9FF), lerp(accent, Color.White, 0.42f), tintFactor * 0.45f)
        val outerRingColor = lerp(accent, Color(0xFF93C5FD), 0.35f)
        val peakAlpha = (0.22f * p * clampedInt).coerceAtMost(0.32f)
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to coreColor.copy(alpha = peakAlpha),
                0.38f to outerRingColor.copy(alpha = peakAlpha * 0.52f),
                0.76f to outerRingColor.copy(alpha = peakAlpha * 0.16f),
                1.00f to Color.Transparent,
                center = pos,
                radius = radius
            ),
            radius = radius,
            center = pos,
            blendMode = BlendMode.Plus
        )
    } else {
        // 浅色玻璃卡片与顶底栏：摒弃白叠白隐身光，采用清透冰白中心 + 柔和主题色折光环，从指肚四周清晰溢出且绝不脏字
        val crystalHalo = lerp(accent, Color(0xFF38BDF8), 0.24f)
        val centerAlpha = (0.34f * p * clampedInt).coerceAtMost(0.44f)
        val ringAlpha = (0.20f * p * clampedInt).coerceAtMost(0.28f)
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to Color.White.copy(alpha = centerAlpha),
                0.26f to lerp(Color.White, crystalHalo, 0.48f).copy(alpha = ringAlpha * 1.15f),
                0.56f to crystalHalo.copy(alpha = ringAlpha),
                0.84f to crystalHalo.copy(alpha = ringAlpha * 0.26f),
                1.00f to Color.Transparent,
                center = pos,
                radius = radius
            ),
            radius = radius,
            center = pos,
            blendMode = BlendMode.SrcOver
        )
    }
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlassTouchEdgeReveal(
    state: TouchSpecularHighlightState,
    cornerRadiusPx: Float,
    isDark: Boolean,
    accent: Color,
    accentTintStrength: Float,
    intensity: Float
) {
    val p = state.progressAnim.value
    val pos = state.touchPoint
    if (p <= 0.01f || pos == Offset.Unspecified || size.minDimension <= 4f) return
    val clampedInt = intensity.coerceIn(0.45f, 1.85f)
    val radius = (size.maxDimension * 0.56f).coerceIn(82.dp.toPx(), 210.dp.toPx())
    val tintFactor = accentTintStrength.coerceIn(0.28f, 1f)
    val rimColor = if (isDark) {
        lerp(Color(0xFFF4F9FF), lerp(accent, Color.White, 0.35f), tintFactor * 0.55f)
    } else {
        lerp(accent, Color(0xFF0EA5E9), 0.22f)
    }
    val rimAlpha = ((if (isDark) 0.52f else 0.62f) * p * clampedInt).coerceAtMost(if (isDark) 0.72f else 0.78f)
    val strokePx = 1.35.dp.toPx()
    val half = strokePx * 0.5f
    drawRoundRect(
        brush = Brush.radialGradient(
            0.00f to rimColor.copy(alpha = rimAlpha),
            0.48f to rimColor.copy(alpha = rimAlpha * 0.42f),
            1.00f to Color.Transparent,
            center = pos,
            radius = radius
        ),
        topLeft = Offset(half, half),
        size = androidx.compose.ui.geometry.Size(
            (size.width - strokePx).coerceAtLeast(1f),
            (size.height - strokePx).coerceAtLeast(1f)
        ),
        cornerRadius = CornerRadius(
            (cornerRadiusPx - half).coerceAtLeast(0f),
            (cornerRadiusPx - half).coerceAtLeast(0f)
        ),
        style = Stroke(width = strokePx),
        blendMode = if (isDark) BlendMode.Plus else BlendMode.SrcOver
    )
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlassTouchSpecularOverlay(
    state: TouchSpecularHighlightState,
    cornerRadiusPx: Float,
    isDark: Boolean,
    accent: Color,
    accentTintStrength: Float,
    intensity: Float
) {
    drawGlassTouchSpecularHalo(
        state = state,
        isDark = isDark,
        accent = accent,
        accentTintStrength = accentTintStrength,
        intensity = intensity
    )
    drawGlassTouchEdgeReveal(
        state = state,
        cornerRadiusPx = cornerRadiusPx,
        isDark = isDark,
        accent = accent,
        accentTintStrength = accentTintStrength,
        intensity = intensity
    )
}

/**
 * 物理空间坐标视差光角（World-Space Lighting，参考 Apple iOS 26 / visionOS 真实空间光源）：
 * - 同一盏随手腕微倾的虚拟天光主灯照在整块屏幕的玻璃阵列上，不同 (x, y) 位置的组件天然拥有错落的局部入射角；
 * - 上下滚动列表时卡片圆角高光随之缓缓游走，平放桌面不倾斜也有活的玻璃空间质感；
 * - 彻底告别「满屏 6 块玻璃复制粘贴完全相同的平行光条」。
 */
internal fun computeSpatialGlassLightAngle(
    globalLightAngleDeg: Float,
    centerX: Float,
    centerY: Float,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    parallaxStrength: Float = 1.0f
): Float {
    if (centerX < 0f || centerY < 0f || viewportWidthPx <= 1f || viewportHeightPx <= 1f || parallaxStrength <= 0.01f) {
        return globalLightAngleDeg
    }
    val nx = ((centerX / viewportWidthPx) - 0.5f).coerceIn(-0.6f, 0.6f)
    val ny = ((centerY / viewportHeightPx) - 0.5f).coerceIn(-0.6f, 0.6f)
    // v3.2.23 整屏居中黄金天光视差：轻微柔和的上下错落（顶栏≈-3.6°，底栏≈+3.6°），整屏斜光贯穿协调不贴左
    val p = parallaxStrength.coerceIn(0f, 1.5f)
    val spatialOffset = ((-nx * 6f) + (ny * 8f)) * p
    return (globalLightAngleDeg + spatialOffset).coerceIn(-65f, 165f)
}

/**
 * 悬浮玻璃（顶栏 / 底栏 / 弹窗）极轻空间扫光错相偏移量 `[-0.06f..0.06f]`，
 * 与 [computeSpatialGlassLightAngle] 解耦收敛，晃动时整屏同频平滑横移而不破坏整体性。
 */
internal fun computeSpatialPhaseShift(
    centerX: Float,
    centerY: Float,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    parallaxStrength: Float = 1.0f
): Float {
    if (centerX < 0f || centerY < 0f || viewportWidthPx <= 1f || viewportHeightPx <= 1f || parallaxStrength <= 0.01f) return 0f
    val nx = ((centerX / viewportWidthPx) - 0.5f).coerceIn(-0.6f, 0.6f)
    val ny = ((centerY / viewportHeightPx) - 0.5f).coerceIn(-0.6f, 0.6f)
    return ((ny * 0.05f - nx * 0.03f) * parallaxStrength.coerceIn(0f, 1.5f)).coerceIn(-0.06f, 0.06f)
}

/**
 * 内容卡片适中多点错落相位（破除纵向垂直一条直线与 2x2 四宫格机械对齐，同时每卡保留温和完整的斜光质感）：
 * - 单列纵向卡片（如设置页列表）：按视口垂直坐标呈自然轻摆 S 形错落（中心落位 ~0.44 ↔ ~0.62）；
 * - 双列宫格卡片（如统计页 2x2 指标卡）：自动启用左右列正交对角错位，四格错落呼应不重样；
 * - 全域光滑连续函数，列表滚动平滑演进无跳变，手持晃动时全屏同方向保持错落相位差丝滑横扫。
 */
internal fun computeCardOpticalStaggerShift(
    centerX: Float,
    centerY: Float,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    parallaxStrength: Float = 1.0f
): Float {
    if (centerX < 0f || centerY < 0f || viewportWidthPx <= 1f || viewportHeightPx <= 1f || parallaxStrength <= 0.01f) return 0f
    val nx = ((centerX / viewportWidthPx) - 0.5f).coerceIn(-0.5f, 0.5f)
    val ny = (centerY / viewportHeightPx).coerceIn(0f, 1.5f)
    val p = parallaxStrength.coerceIn(0f, 1.5f)
    val columnDamp = (1f - abs(nx) * 2.2f).coerceIn(0.25f, 1f)
    val verticalWave = sin(ny * 25.0f) * 0.22f * columnDamp
    val diagonalWave = sin(ny * 22.0f + 1.1f) * nx * 0.92f
    return ((verticalWave + diagonalWave) * p).coerceIn(-0.28f, 0.28f)
}

/**
 * 屏幕级「天窗 2~3 道全局错落光束」（方案 C：不含小滑块内部流光）：
 * - 全屏在统一世界斜坐标 `u = (worldX + (worldY - vpH/2) * 0.44) / vpW` 上布置 2 道主力错落天光 + 1 道边缘极轻伴光；
 * - 静态平放/自然握持时视口内稳定呈现 2~3 道间距优雅（约 0.44 屏宽留白呼吸）的直斜光束，杜绝满屏 8~9 道杂乱或仅 1 道过素；
 * - 手持微倾或滑动列表时整组 2~3 道天光平滑掠过所有玻璃卡片，跨卡连贯又在卡缝处保留极细微厚玻璃折射微漂移。
 */
@androidx.compose.runtime.Immutable
internal data class WorldBeamField(
    val beam1: Float,
    val beam2: Float,
    val beam3: Float,
    val globalShift: Float
)

internal const val WORLD_BEAM_SLOPE = 0.44f

internal fun computeWorldBeamField(
    globalAngleDeg: Float,
    swipeShift: Float = 0f,
    breathShift: Float = 0f,
    localRefractionDrift: Float = 0f
): WorldBeamField {
    val tiltNorm = ((globalAngleDeg - GOLDEN_STATIC_LIGHT_ANGLE) / 145f).coerceIn(-0.42f, 0.42f)
    val globalShift = (tiltNorm + swipeShift * 0.52f + breathShift * 0.45f).coerceIn(-0.54f, 0.54f)
    val drift = localRefractionDrift.coerceIn(-0.024f, 0.024f)
    return WorldBeamField(
        beam1 = 0.33f + globalShift + drift,
        beam2 = 0.77f + globalShift + drift * 0.85f,
        beam3 = -0.11f + globalShift + drift * 1.05f,
        globalShift = globalShift
    )
}

/**
 * 将当前玻璃卡片的屏幕坐标映射到最邻近的世界天光束，供 360° 倒角边缘流光实现物理因果联动：
 * 被 2~3 道天光划过的区域边框自动绽放棱彩锋芒，未落入光束的区域保持静谧清透。
 */
internal fun computeCardWorldBeamCoupling(
    originX: Float,
    centerY: Float,
    cardWidthPx: Float,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
    field: WorldBeamField
): Pair<Float, Float> {
    if (viewportWidthPx <= 1f || viewportHeightPx <= 1f || cardWidthPx <= 1f) {
        return 0.5f to 0.72f
    }
    val cardCenterX = originX + cardWidthPx * 0.5f
    val skewX = (centerY - viewportHeightPx * 0.5f) * WORLD_BEAM_SLOPE
    val cardWorldU = (cardCenterX + skewX) / viewportWidthPx
    val candidates = floatArrayOf(field.beam1, field.beam2, field.beam3)
    val weights = floatArrayOf(1.00f, 0.80f, 0.52f)
    var bestIdx = 0
    var bestScore = -1f
    for (i in 0..2) {
        val d = abs(cardWorldU - candidates[i])
        val score = weights[i] * kotlin.math.exp(-d * d * 26.0).toFloat()
        if (score > bestScore) {
            bestScore = score
            bestIdx = i
        }
    }
    val chosenBeamX = candidates[bestIdx] * viewportWidthPx - skewX
    val localSweepCenter = ((chosenBeamX - originX) / cardWidthPx).coerceIn(-0.45f, 1.45f)
    val proximityBoost = (0.28f + 0.78f * bestScore).coerceIn(0.28f, 1.08f)
    return localSweepCenter to proximityBoost
}

/**
 * 将传感器硬件坐标系的重力分量 (rawX, rawY) 按当前屏幕旋转方向重映射到屏幕视觉坐标系：
 * 彻底修复平板 / 手机横屏（ROTATION_90 / ROTATION_270）握持时倾斜流光方向错乱或反向的 Bug。
 */
internal fun remapGravityToDisplay(
    rawX: Float,
    rawY: Float,
    displayRotation: Int
): Pair<Float, Float> = when (displayRotation) {
    Surface.ROTATION_90 -> (-rawY) to rawX
    Surface.ROTATION_180 -> (-rawX) to (-rawY)
    Surface.ROTATION_270 -> rawY to (-rawX)
    else -> rawX to rawY
}

/**
 * 将硬件陀螺仪角速度 `(rawWx, rawWy)`（rad/s）按当前屏幕旋转方向重映射到屏幕视觉轴：
 * - `screenWx`：绕屏幕横轴前后俯仰角速度；
 * - `screenWy`：绕屏幕纵轴左右摇转角速度；
 * 彻底保证正坐、平躺、侧躺与平板横屏四个方向的手腕微倾方向 100% 一致。
 */
internal fun remapGyroToDisplay(
    rawWx: Float,
    rawWy: Float,
    displayRotation: Int
): Pair<Float, Float> = when (displayRotation) {
    Surface.ROTATION_90 -> (-rawWy) to rawWx
    Surface.ROTATION_180 -> (-rawWx) to (-rawWy)
    Surface.ROTATION_270 -> rawWy to (-rawWx)
    else -> rawWx to rawWy
}

/**
 * 方案 A1 全姿态真陀螺仪积分器（正坐 / 半卧 / 平躺仰卧 / 左·右侧躺 / 平板横屏全通杀）：
 * - 基于角速度积分，与地球重力指向 100% 解耦，任何躺姿都不存在重力极点死区或限幅卡死；
 * - 采用 `tanh` 柔边压缩（`±64°`），连续大幅转动绝不生硬撞墙；
 * - 手腕停稳后按 `τ = 1.20s` 指数阻尼在 ~2.6–3.0 秒内如水面般温和泊回 `45°` 黄金居中角，静止自动休眠 0 耗电。
 */
internal class GyroTiltIntegrator(
    private val baseAngle: Float = GOLDEN_STATIC_LIGHT_ANGLE,
    private val sensitivityDegPerRad: Float = 96f,
    private val pitchMix: Float = 0.36f,
    private val twistMix: Float = 0.22f,
    private val maxSoftOffsetDeg: Float = 64f,
    private val recenterTauSec: Float = 1.20f,
    private val noiseFloorRadPerSec: Float = 0.045f
) {
    private var rawOffsetDeg: Float = 0f

    @Synchronized
    fun reset() {
        rawOffsetDeg = 0f
    }

    /** 注入一帧硬件陀螺仪屏幕角速度（rad/s）与采样间隔 dt（秒），返回是否存在有效微倾变化 */
    @Synchronized
    fun onGyroSample(screenWx: Float, screenWy: Float, dtSec: Float, screenWz: Float = 0f): Boolean {
        val dt = dtSec.coerceIn(0.001f, 0.06f)
        val wx = if (abs(screenWx) < noiseFloorRadPerSec) 0f else screenWx
        val wy = if (abs(screenWy) < noiseFloorRadPerSec) 0f else screenWy
        val wz = if (abs(screenWz) < noiseFloorRadPerSec) 0f else screenWz
        if (wx == 0f && wy == 0f && wz == 0f) return false
        // 右倾（屏幕法线转向右侧）wy > 0 -> 光束按真实镜面反射向负角侧滑，叠加俯仰与平面微转确保正坐/平躺/侧躺全向灵敏
        val driveRadPerSec = -wy + wx * pitchMix + wz * twistMix
        rawOffsetDeg = (rawOffsetDeg + driveRadPerSec * sensitivityDegPerRad * dt)
            .coerceIn(-maxSoftOffsetDeg * 2.1f, maxSoftOffsetDeg * 2.1f)
        return true
    }

    /** 温和自回中阻尼步进（约 2.6–3.0 秒回落至 90%+ 居中）；返回是否仍在回中运动中 */
    @Synchronized
    fun decay(dtSec: Float): Boolean {
        if (abs(rawOffsetDeg) < 0.12f) {
            rawOffsetDeg = 0f
            return false
        }
        val dt = dtSec.coerceIn(0.001f, 0.06f)
        rawOffsetDeg *= exp(-dt / recenterTauSec)
        if (abs(rawOffsetDeg) < 0.12f) {
            rawOffsetDeg = 0f
            return false
        }
        return true
    }

    @Synchronized
    fun targetAngleDeg(): Float {
        val softOffset = (maxSoftOffsetDeg * tanh((rawOffsetDeg / maxSoftOffsetDeg).toDouble())).toFloat()
        return baseAngle + softOffset
    }

    @Synchronized
    fun isSettledAtCenter(): Boolean = abs(rawOffsetDeg) < 0.12f
}

/**
 * 无硬件陀螺仪设备的 3D 重力矢量自适应零点兜底器：
 * - 维护一个慢速自适应基准重力单位向量 `gRef`（τ ≈ 2.4s），换坐姿/平躺/侧躺停 2 秒即自动把当前姿态校准为 0° 新中心；
 * - 通过 3D 叉积 `gRef × gCur` 计算相对当前任意躺姿的局部旋转增量，彻底根治平躺 `az = -9.8` 误判桌面与侧躺 `ax = ±9.8` 顶墙卡死。
 */
internal class AdaptiveGravityTiltTracker(
    private val baseAngle: Float = GOLDEN_STATIC_LIGHT_ANGLE,
    private val refFollowTauSec: Float = 2.4f,
    private val maxSoftOffsetDeg: Float = 64f
) {
    private var initialized = false
    private var refX = 0f
    private var refY = 0.707f
    private var refZ = 0.707f
    private var lastTargetAngle = baseAngle

    @Synchronized
    fun reset() {
        initialized = false
        lastTargetAngle = baseAngle
    }

    @Synchronized
    fun onGravitySample(gx: Float, gy: Float, gz: Float, dtSec: Float): Float {
        val mag = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
        if (mag < 2.0f) return lastTargetAngle
        val nx = gx / mag
        val ny = gy / mag
        val nz = gz / mag
        if (!initialized) {
            refX = nx
            refY = ny
            refZ = nz
            initialized = true
            lastTargetAngle = baseAngle
            return baseAngle
        }
        val dt = dtSec.coerceIn(0.002f, 0.08f)
        // 3D 叉积 gRef × gCur：在球面任意姿态（正坐/平躺/侧躺）下均保持正交灵敏
        val cx = refY * nz - refZ * ny
        val cy = refZ * nx - refX * nz
        val cz = refX * ny - refY * nx
        val crossMag = sqrt((cx * cx + cy * cy + cz * cz).toDouble()).toFloat()

        val rawDelta = if (crossMag < 0.008f) 0f else (cy * 92f + cx * 26f + cz * 54f)
        val softOffset = (maxSoftOffsetDeg * tanh((rawDelta / maxSoftOffsetDeg).toDouble())).toFloat()
        lastTargetAngle = baseAngle + softOffset

        // 慢速自适应追踪当前握持/躺姿基准向量（实现 2.5~3s 温和自回中与全姿态自动校准）
        val alpha = (1f - exp(-dt / refFollowTauSec)).coerceIn(0.001f, 0.25f)
        val mx = refX + (nx - refX) * alpha
        val my = refY + (ny - refY) * alpha
        val mz = refZ + (nz - refZ) * alpha
        val mMag = sqrt((mx * mx + my * my + mz * mz).toDouble()).toFloat().coerceAtLeast(1e-4f)
        refX = mx / mMag
        refY = my / mMag
        refZ = mz / mMag

        return lastTargetAngle
    }
}

/**
 * 纯函数重力分量 → 玻璃高光角映射（保留兼容旧基准测试与无动态态回退）：
 * - 平放桌面（屏幕近水平，平面重力 < 1.6 m/s² 且 |az| > 8.6）：平滑回归 45° 黄金定格角；
 * - 正常手持（竖屏或平板横屏）：以经典 45° 为中心，随手腕轻倾在 [-40°..+130°] 柔顺流转。
 */
internal fun computeTiltLightAngle(
    ax: Float,
    ay: Float,
    az: Float = 7.4f,
    baseAngle: Float = GOLDEN_STATIC_LIGHT_ANGLE
): Float {
    val rollShift = (ax * 12.5f).coerceIn(-80f, 80f)
    // v3.2.23 收敛俯仰角水平偏移（低头/半卧不再把斜向光束整体拽偏到最左，由左右手腕轻倾干净主导）
    val pitchShift = ((ay - 5.6f) * 1.4f).coerceIn(-10f, 10f)
    val dynamicAngle = (baseAngle + rollShift + pitchShift).coerceIn(-40f, 130f)

    // 平放桌面检测：当平面倾斜分量很小且重力主要垂直于屏幕时，平滑融合回归黄金角（平板放桌上也始终处于最佳光位）
    val planarMag = hypot(ax.toDouble(), ay.toDouble()).toFloat()
    val flatBlend = if (abs(az) > 7.8f && planarMag < 2.6f) {
        ((2.6f - planarMag) / 1.4f).coerceIn(0f, 1f)
    } else {
        0f
    }
    return dynamicAngle * (1f - flatBlend) + baseAngle * flatBlend
}

private fun resolveDisplayRotation(context: Context): Int = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val display: android.view.Display? = context.display
        display?.rotation ?: Surface.ROTATION_0
    } else {
        @Suppress("DEPRECATION")
        (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.rotation
            ?: Surface.ROTATION_0
    }
}.getOrDefault(Surface.ROTATION_0)

/**
 * 方案 A1 全姿态低功耗「手持微倾流动高光」传感器驱动器：
 * - 主轨：优先注册硬件陀螺仪 `TYPE_GYROSCOPE`（角速度积分 + `tanh` 柔边 + 2.5–3s 温和自回中），
 *   正坐 / 半卧 / 平躺仰卧 / 左·右侧躺 / 平板横屏全姿态无死角灵动追光，彻底告别躺姿失灵；
 * - 兜底轨：无硬件陀螺仪的平板自动切换 `TYPE_GRAVITY` / `TYPE_ACCELEROMETER` + 3D 重力自适应零点；
 * - 无传感器设备零注册零耗电优雅定格 45°；静止回中后挂起 `wakeChannel` 0 CPU 空转。
 */
@Composable
fun rememberLiquidGlassTiltAngleProvider(
    enabled: Boolean,
    breathingEnabled: Boolean = enabled
): () -> Float {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val angleState = remember { mutableFloatStateOf(GOLDEN_STATIC_LIGHT_ANGLE) }
    val targetAngleState = remember { mutableFloatStateOf(GOLDEN_STATIC_LIGHT_ANGLE) }
    val wakeChannel = remember { Channel<Unit>(Channel.CONFLATED) }
    val gyroIntegrator = remember { GyroTiltIntegrator() }
    val usingGyroRef = remember { booleanArrayOf(false) }

    // 硬件传感器监听（优先真陀螺仪 TYPE_GYROSCOPE，无陀螺仪优雅降级 3D 自适应重力零点）
    DisposableEffect(context, lifecycleOwner, enabled) {
        if (!enabled) {
            usingGyroRef[0] = false
            gyroIntegrator.reset()
            targetAngleState.floatValue = GOLDEN_STATIC_LIGHT_ANGLE
            angleState.floatValue = GOLDEN_STATIC_LIGHT_ANGLE
            return@DisposableEffect onDispose {}
        }
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: run {
                usingGyroRef[0] = false
                targetAngleState.floatValue = GOLDEN_STATIC_LIGHT_ANGLE
                return@DisposableEffect onDispose {}
            }
        val gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val gravitySensor = if (gyroSensor == null) {
            sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
                ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        } else {
            null
        }
        val activeSensor = gyroSensor ?: gravitySensor
            ?: run {
                usingGyroRef[0] = false
                targetAngleState.floatValue = GOLDEN_STATIC_LIGHT_ANGLE
                return@DisposableEffect onDispose {}
            }

        val isGyroMode = gyroSensor != null
        usingGyroRef[0] = isGyroMode
        gyroIntegrator.reset()
        val adaptiveGravityTracker = AdaptiveGravityTiltTracker()
        var lastEventTimestampNs = 0L
        var filteredAx = 0f
        var filteredAy = 6.5f
        var filteredAz = 7.4f
        var gravityInitialized = false
        var lastMoveUptimeMs = 0L
        var registered = false

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val values = event.values
                if (values.size < 2) return
                val ts = event.timestamp
                val dtSec = if (lastEventTimestampNs > 0L && ts > lastEventTimestampNs) {
                    ((ts - lastEventTimestampNs) / 1_000_000_000f).coerceIn(0.002f, 0.06f)
                } else {
                    0.02f
                }
                lastEventTimestampNs = ts
                val rot = resolveDisplayRotation(context)

                if (isGyroMode) {
                    val (screenWx, screenWy) = remapGyroToDisplay(values[0], values[1], rot)
                    val screenWz = if (values.size >= 3) values[2] else 0f
                    if (gyroIntegrator.onGyroSample(screenWx, screenWy, dtSec, screenWz)) {
                        targetAngleState.floatValue = gyroIntegrator.targetAngleDeg()
                        wakeChannel.trySend(Unit)
                    }
                } else {
                    val (screenAx, screenAy) = remapGravityToDisplay(values[0], values[1], rot)
                    val screenAz = if (values.size >= 3) values[2] else 7.4f
                    if (!gravityInitialized) {
                        filteredAx = screenAx
                        filteredAy = screenAy
                        filteredAz = screenAz
                        gravityInitialized = true
                    } else {
                        filteredAx += (screenAx - filteredAx) * 0.30f
                        filteredAy += (screenAy - filteredAy) * 0.30f
                        filteredAz += (screenAz - filteredAz) * 0.30f
                    }
                    val target = adaptiveGravityTracker.onGravitySample(filteredAx, filteredAy, filteredAz, dtSec)
                    val nowMs = SystemClock.uptimeMillis()
                    val isActivelyTilting = (nowMs - lastMoveUptimeMs) < 420L
                    val deadzone = if (isActivelyTilting) 0.12f else 0.28f
                    if (abs(target - targetAngleState.floatValue) >= deadzone) {
                        targetAngleState.floatValue = target
                        lastMoveUptimeMs = nowMs
                        wakeChannel.trySend(Unit)
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        fun startListening() {
            if (!registered) {
                lastEventTimestampNs = 0L
                gyroIntegrator.reset()
                adaptiveGravityTracker.reset()
                registered = sensorManager.registerListener(listener, activeSensor, SensorManager.SENSOR_DELAY_GAME)
            }
        }

        fun stopListening() {
            if (registered) {
                sensorManager.unregisterListener(listener)
                registered = false
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    startListening()
                    wakeChannel.trySend(Unit)
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> stopListening()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            startListening()
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stopListening()
        }
    }

    // 真 120Hz Choreographer VSync 同步弹簧追光 + A1 温和自回中：晃动 0ms 响应丝绸顺滑，回中停稳即挂起 0 CPU 空转
    androidx.compose.runtime.LaunchedEffect(lifecycleOwner, enabled) {
        if (!enabled) {
            angleState.floatValue = GOLDEN_STATIC_LIGHT_ANGLE
            return@LaunchedEffect
        }
        var currentAngle = angleState.floatValue
        var velocity = 0f
        while (true) {
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                delay(240L)
                continue
            }
            val gyroStillMoving = usingGyroRef[0] && !gyroIntegrator.isSettledAtCenter()
            val desiredIdle = if (usingGyroRef[0]) {
                gyroIntegrator.targetAngleDeg().coerceIn(-45f, 135f)
            } else {
                targetAngleState.floatValue.coerceIn(-45f, 135f)
            }
            if (!gyroStillMoving && abs(desiredIdle - currentAngle) <= 0.22f && abs(velocity) <= 0.28f) {
                if (abs(currentAngle - desiredIdle) > 0.001f) {
                    currentAngle = desiredIdle
                    angleState.floatValue = currentAngle
                }
                velocity = 0f
                wakeChannel.receive()
                continue
            }
            var prevFrameNs = 0L
            while (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                val frameNs = withFrameNanos { it }
                if (prevFrameNs == 0L) {
                    prevFrameNs = frameNs
                    continue
                }
                val dt = ((frameNs - prevFrameNs) / 1_000_000_000f).coerceIn(0.004f, 0.045f)
                prevFrameNs = frameNs
                val gyroDecaying = if (usingGyroRef[0]) {
                    val active = gyroIntegrator.decay(dt)
                    targetAngleState.floatValue = gyroIntegrator.targetAngleDeg()
                    active
                } else {
                    false
                }
                val desired = targetAngleState.floatValue.coerceIn(-45f, 135f)
                val accel = (desired - currentAngle) * 68f - velocity * 14.8f
                velocity += accel * dt
                currentAngle += velocity * dt
                if (abs(currentAngle - angleState.floatValue) >= 0.26f) {
                    angleState.floatValue = currentAngle
                }
                if (!gyroDecaying && abs(desired - currentAngle) <= 0.22f && abs(velocity) <= 0.28f) {
                    currentAngle = desired
                    velocity = 0f
                    if (abs(currentAngle - angleState.floatValue) >= 0.08f) {
                        angleState.floatValue = currentAngle
                    }
                    break
                }
            }
        }
    }

    return remember(angleState) { { angleState.floatValue } }
}

/**
 * 独立低功耗 120Hz VSync 同步水光潮汐呼吸驱动器（周期 ~9.6s，振幅 `±0.085f`）：
 * - 彻底摒弃旧版 20fps `delay(48L)` 非对齐轮询，改用 Choreographer `withFrameNanos` 严格帧同步丝滑流动；
 * - 支持 `pausedProvider`（如主 Tab 滑屏期间）：**原地暂停相位推进并保持当前偏移值（绝不归零）**，滑停后从同一相位无缝续接，彻底消灭切页起止瞬间的光束断崖跳变；
 * - 专供悬浮 CHROME 的 AGSL 因果光幕与锐棱 uniform 消费，**绝不 invalidate `kyant0:backdrop` 的 `blur`/`lens` RenderEffect**；
 * - 后台/墨水屏/关动效立即挂起停转 0 耗电。
 */
@Composable
fun rememberLiquidGlassBreathShiftProvider(
    enabled: Boolean,
    pausedProvider: () -> Boolean = { false }
): () -> Float {
    val lifecycleOwner = LocalLifecycleOwner.current
    val hostView = androidx.compose.ui.platform.LocalView.current
    val shiftState = remember { mutableFloatStateOf(0f) }

    androidx.compose.runtime.LaunchedEffect(lifecycleOwner, enabled) {
        if (!enabled) {
            shiftState.floatValue = 0f
            return@LaunchedEffect
        }
        var phaseSec = 0.0
        var prevFrameNs = 0L
        var lastEmitNs = 0L
        while (true) {
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                prevFrameNs = 0L
                lastEmitNs = 0L
                delay(260L)
                continue
            }
            val viewportAreaPx = (hostView.width.toFloat() * hostView.height.toFloat()).coerceAtLeast(0f)
            val minEmitIntervalNs = resolveAdaptiveGlassBudget(
                surfaceAreaPx = 0f,
                viewportAreaPx = viewportAreaPx,
                tier = GlassTier.CHROME
            ).breathMinStepIntervalNs
            if (minEmitIntervalNs > 0L) {
                // 超高像素大屏按自适配节拍延迟后再对齐 VSync，静息期间彻底释放 Choreographer 与 BLASTBufferQueue（0 排队积压）
                delay(minEmitIntervalNs / 1_000_000L)
            }
            val frameNs = withFrameNanos { it }
            if (pausedProvider()) {
                // 切页滑屏期间原地冻结当前呼吸相位与偏移值，避免断崖归零跳光与无效状态写入
                prevFrameNs = 0L
                lastEmitNs = 0L
                continue
            }
            if (prevFrameNs > 0L) {
                val dtSec = ((frameNs - prevFrameNs) / 1_000_000_000.0).coerceIn(0.0, 0.12)
                phaseSec += dtSec
            }
            prevFrameNs = frameNs
            if (minEmitIntervalNs <= 0L || lastEmitNs == 0L || (frameNs - lastEmitNs) >= minEmitIntervalNs) {
                lastEmitNs = frameNs
                shiftState.floatValue = (kotlin.math.sin(phaseSec / 1.528) * 0.085).toFloat()
            }
        }
    }

    return remember(shiftState) { { shiftState.floatValue } }
}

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

    val onMeasuredHeight: (Int) -> Unit = remember {
        { h ->
            if (h > 0 && h != measuredHeaderHeightPx) {
                measuredHeaderHeightPx = h
            }
        }
    }

    val topChromeSlot = remember(ownerToken, scrollOverlapProvider, onMeasuredHeight) {
        TopChromeSlot(
            ownerToken = ownerToken,
            initialHeaderHorizontalStart = headerHorizontalStart,
            initialHeaderHorizontalEnd = headerHorizontalEnd,
            initialEffectiveHeaderTop = effectiveHeaderTop,
            initialStatusBarTopInset = statusBarTopInset,
            initialEnableStatusBarScrim = enableFloatingGlass && !config.eInkFastMode && statusBarTopInset > 0.dp,
            scrollOverlapProvider = scrollOverlapProvider,
            onMeasuredHeightPx = onMeasuredHeight,
            initialHeaderContent = headerContent
        )
    }

    if (useSharedMainHost) {
        val host = sharedHost
        val tabToken = LocalTabToken.current
        val enableScrim = enableFloatingGlass && !config.eInkFastMode && statusBarTopInset > 0.dp
        SideEffect {
            topChromeSlot.headerHorizontalStart = headerHorizontalStart
            topChromeSlot.headerHorizontalEnd = headerHorizontalEnd
            topChromeSlot.effectiveHeaderTop = effectiveHeaderTop
            topChromeSlot.statusBarTopInset = statusBarTopInset
            topChromeSlot.enableStatusBarScrim = enableScrim
            topChromeSlot.headerContent = headerContent
            if (tabToken != null) {
                host.registerTabSlot(tabToken, topChromeSlot)
            }
            if (isActiveTab) {
                host.publish(topChromeSlot)
            }
        }
        DisposableEffect(host, tabToken, isActiveTab) {
            if (!isActiveTab) {
                host.clearIfOwner(ownerToken)
            }
            onDispose {
                if (tabToken != null) {
                    host.clearTabSlot(tabToken, ownerToken)
                }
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
            if (enableFloatingGlass && !config.eInkFastMode && statusBarTopInset > 0.dp) {
                val scrimBg = palette.background
                val scrimHeight = statusBarTopInset + 22.dp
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
                                        0.00f to scrimBg.copy(alpha = 0.98f * overlap),
                                        0.72f to scrimBg.copy(alpha = 0.94f * overlap),
                                        0.88f to scrimBg.copy(alpha = 0.54f * overlap),
                                        1.00f to Color.Transparent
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
                        .onSizeChanged { sz -> onMeasuredHeight(sz.height) }
                ) {
                    headerContent(if (useLocalHeaderBackdrop) localHeaderBackdrop else null)
                }
            }
        }
    }
}
