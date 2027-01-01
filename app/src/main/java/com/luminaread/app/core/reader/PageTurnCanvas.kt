package com.luminaread.app.core.reader

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.luminaread.app.core.model.PageModel
import com.luminaread.app.core.model.TextSelectionRange
import com.luminaread.app.data.prefs.PageTurnEffect
import com.luminaread.app.data.prefs.TapZoneScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt

private val CurlTapEasing: Easing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
private val CrispTapEasing: Easing = CubicBezierEasing(0.18f, 0.96f, 0.28f, 1.0f)
private val FadeTapEasing: Easing = CubicBezierEasing(0.25f, 0.92f, 0.35f, 1.0f)

/**
 * 速度连续的单调三次 Hermite 曲线（用于拖拽松手无缝惯性接管）：
 * - h(0) = 0, h(1) = 1, h'(0) = m0, h'(1) = 0；
 * - 当 m0 ∈ [0, 3] 时在 [0, 1] 上严格单调递增、绝对零过冲，彻底消灭 FastOutSlowIn 的松手急刹顿挫。
 */
internal fun evalVelocityMatchedHermite(t: Float, initialSlope: Float): Float {
    val u = t.coerceIn(0f, 1f)
    val m0 = initialSlope.coerceIn(0f, 2.98f)
    val u2 = u * u
    val u3 = u2 * u
    return ((m0 - 2f) * u3 + (3f - 2f * m0) * u2 + m0 * u).coerceIn(0f, 1f)
}

/**
 * 根据松手位置与真实划动速度计算无顿挫的惯性收尾时长（ms）与 Hermite 初始斜率。
 */
internal fun resolveReleasePhysics(
    from: Float,
    to: Float,
    velocityPxPerSec: Float,
    widthPx: Float,
    isForward: Boolean,
    effect: PageTurnEffect
): Pair<Int, Float> {
    val safeW = widthPx.coerceAtLeast(1f)
    val delta = to - from
    val dist = abs(delta).coerceAtLeast(0.001f)
    val progressVel = if (isForward) -velocityPxPerSec / safeW else velocityPxPerSec / safeW
    val towardSpeed = if (delta >= 0f) progressVel else -progressVel

    val maxSec = when (effect) {
        PageTurnEffect.CURL -> 0.340f
        PageTurnEffect.FADE -> 0.220f
        else -> 0.265f
    }
    val minSec = when (effect) {
        PageTurnEffect.CURL -> 0.125f
        PageTurnEffect.FADE -> 0.095f
        else -> 0.105f
    }

    val gentleSec = (dist * maxSec * 0.90f + 0.085f).coerceIn(minSec, maxSec)
    return if (towardSpeed > 0.35f) {
        // 速度越快收尾越利落，且初切线 m0 ≥ towardSpeed * dur / dist 永不急刹、< 2.90 永不过冲
        val boostedSec = (gentleSec / (1f + towardSpeed * 0.28f)).coerceIn(minSec, gentleSec)
        val matchedSlope = towardSpeed * boostedSec / dist
        val dynamicSlope = (1.68f + towardSpeed * 0.24f).coerceAtMost(2.86f)
        val m0 = maxOf(matchedSlope, dynamicSlope).coerceIn(1.65f, 2.90f)
        (boostedSec * 1000f).roundToInt() to m0
    } else {
        (gentleSec * 1000f).roundToInt() to 1.60f
    }
}

/**
 * 纯函数翻页提交判定（便于单元测试）：
 * - [hasTarget] 为 false 时始终拒绝翻页；
 * - [velocityPxPerSec] 向右为正、向左为负；换算为同向速度 `signedVelocity`；
 * - 明显反向拉回（`signedVelocity < -280f`）时取消；
 * - 同向甩动 `signedVelocity > 360f` 或拖拽幅度 `progress >= 0.12f` 时提交翻页。
 */
internal fun shouldCommitPageTurn(
    progress: Float,
    velocityPxPerSec: Float,
    widthPx: Float,
    isForward: Boolean,
    hasTarget: Boolean
): Boolean {
    if (!hasTarget) return false
    val signedVelocity = if (isForward) -velocityPxPerSec else velocityPxPerSec
    if (signedVelocity < -280f) return false
    if (signedVelocity > 360f) return true
    val safeProgress = progress.coerceIn(0f, 1f)
    return safeProgress >= 0.12f
}

private data class PageBmpKey(
    val bookId: String,
    val chapterIndex: Int,
    val pageIndex: Int,
    val startCharOffset: Int,
    val styleHash: Int
)

private fun PageModel.toBmpKey(bookId: String, styleHash: Int): PageBmpKey =
    PageBmpKey(bookId, chapterIndex, pageIndex, startCharOffset, styleHash)

private enum class DragAxis {
    NONE,
    HORIZONTAL,
    VERTICAL_GUIDE,
    PINCH,
    SELECT_DRAG,
    HANDLE_START,
    HANDLE_END,
    STYLUS_HIGHLIGHT,
    STYLUS_ERASE
}

/**
 * 120Hz 零颤抖原生翻页画布（v0.5.0 性能优化）：
 * - 原地复用 Bitmap + `bmpRenderVersion` 强制同帧刷新，解决改主题/纸纹不重绘；
 * - 单协程 `Dispatchers.Default` 串行先渲染 `currBmp` 立即可见上屏，再后台预渲染 `prevBmp`/`nextBmp`；
 * - 完整补齐 `styleHash` / `neighborStyleHash`（主题/强调色/次要色/自定义背景/页眉页脚开关全量感知）；
 * - 双栏实体书 180° 中缝轴线 3D 翻页、横竖屏尺寸强校验、TTS 句高亮与双指捏合调字号。
 */
@Composable
fun PageTurnCanvas(
    currentPage: PageModel,
    prevPage: PageModel?,
    nextPage: PageModel?,
    spec: LayoutSpec,
    renderer: PageCanvasRenderer,
    effect: PageTurnEffect,
    tapZoneScheme: TapZoneScheme = TapZoneScheme.STANDARD_THREE_COL,
    bookTitle: String = "",
    batteryPercent: Int? = null,
    overallProgress: Float = -1f,
    totalPagesInChapter: Int = 1,
    highlights: List<PageHighlightOverlay> = emptyList(),
    selection: TextSelectionRange? = null,
    focusGuideEnabled: Boolean = false,
    isAutoReading: Boolean = false,
    autoReadProgressProvider: (() -> Float)? = null,
    ttsHighlightRange: IntRange? = null,
    onPinchFontScale: ((scaleFactor: Float) -> Unit)? = null,
    bookId: String = "",
    onNextPage: () -> Unit,
    onPrevPage: () -> Unit,
    onCenterTap: () -> Unit,
    onTapZoneAction: ((com.luminaread.app.data.prefs.TapZoneAction) -> Unit)? = null,
    onAutoReadSpeedDelta: ((Int) -> Unit)? = null,
    onLongPressWord: (x: Float, y: Float, page: PageModel) -> Unit = { _, _, _ -> },
    layoutEngine: PageLayoutEngine? = null,
    onSelectionRangeChanged: ((startOffset: Int, endOffset: Int, anchorX: Float, anchorY: Float) -> Unit)? = null,
    onSelectionHandleAdjusted: ((startOffset: Int, endOffset: Int, anchorX: Float, anchorY: Float) -> Unit)? = null,
    onSelectionDraggingChanged: ((Boolean) -> Unit)? = null,
    onClearSelection: (() -> Unit)? = null,
    onStylusCommitHighlight: ((startOffset: Int, endOffset: Int, anchorX: Float, anchorY: Float) -> Unit)? = null,
    onStylusEraseAtOffset: ((chapterIndex: Int, charOffset: Int) -> Boolean)? = null,
    onTapExistingHighlightAtOffset: ((chapterIndex: Int, charOffset: Int, x: Float, y: Float) -> Boolean)? = null,
    onTapImage: ((imagePath: String) -> Unit)? = null,
    onTapFootnotes: ((List<com.luminaread.app.core.model.FootnotePreview>) -> Unit)? = null,
    stylusPreviewColorInt: Int? = null,
    stylusPreviewStyle: String = "HIGHLIGHT",
    ttsTapToJumpEnabled: Boolean = false,
    onTapCharOffsetForTts: ((Int) -> Unit)? = null,
    onInteraction: () -> Unit = {},
    onCurrentPageBitmapChanged: ((Bitmap?, Int) -> Unit)? = null,
    externalTurnRequest: Pair<Long, Boolean>? = null,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val turnRenderer = remember { PageTurnRenderer() }
    val selOverlayPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    val selHandlePaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    val selHandleShadowPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
            color = android.graphics.Color.argb(48, 0, 0, 0)
        }
    }
    val loupeClipPath = remember { android.graphics.Path() }
    val loupeSrcRect = remember { android.graphics.Rect() }
    val loupeDstRect = remember { android.graphics.RectF() }
    val loupeBorderPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
        }
    }
    val loupeShadowPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
    }
    val hoverRingPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
        }
    }
    val stylusWavyPath = remember { android.graphics.Path() }

    // 同步状态机，保证 120Hz 拖拽零协程争抢
    var visualProgress by remember { mutableFloatStateOf(0f) }
    var isForward by remember { mutableStateOf(true) }
    var touchX by remember { mutableFloatStateOf(-1f) }
    var touchY by remember { mutableFloatStateOf(-1f) }
    // 本次翻页落指初始坐标（决定右上/中段平卷/右下三区联动性格与指尖 1:1 贴合锚点）
    var touchDownX by remember { mutableFloatStateOf(-1f) }
    var touchDownY by remember { mutableFloatStateOf(-1f) }
    // 2D 跟手权重（拖拽中 = 1f，点击翻页 = 0f，松手惯性滑出期间沿 Hermite 曲线从 1f 平滑衰减到 0f，零跳变）
    var curlDragBlend by remember { mutableFloatStateOf(0f) }
    var guideCenterY by remember { mutableFloatStateOf(0.46f) }
    // 手指拖选放大镜焦点 & 当前拖拽边界（0=起点左缘，1=终点右缘，-1=长按自由划选）& 触控笔悬停准星（仅 DrawScope 读取，0 重组）
    var loupeFocusPos by remember { mutableStateOf<Offset?>(null) }
    var loupeActiveEnd by remember { mutableIntStateOf(-1) }
    val loupeMappedRect = remember { android.graphics.RectF() }
    var stylusHoverPos by remember { mutableStateOf<Offset?>(null) }
    var isStylusLiveHighlight by remember { mutableStateOf(false) }
    val stylusStateHolder = remember {
        object {
            @Volatile var isHovering: Boolean = false
            @Volatile var isDown: Boolean = false
            @Volatile var lastUptimeMs: Long = 0L
        }
    }
    // 拆分画布失效版本号（仅 DrawScope 内读）与 currBmp 通知版本号（纯原生计数器，不进组合期 key）
    var canvasInvalidateVersion by remember { mutableIntStateOf(0) }
    val currBmpVersion = remember { intArrayOf(0) }
    // 前台恢复唤醒计数器：ON_STOP 释放前后页后，ON_START 立即递增触发重建，彻底根治切后台回前台首翻丢动画
    var resumeRenderEpoch by remember { mutableIntStateOf(0) }
    var skipNextPreloadDelay by remember { mutableStateOf(false) }

    var animJob by remember { mutableStateOf<Job?>(null) }
    var urgentRenderJob by remember { mutableStateOf<Job?>(null) }
    var pendingCommitDirection by remember { mutableStateOf<Boolean?>(null) }
    var canvasHeightPx by remember { mutableFloatStateOf(1600f) }

    var currBmp by remember { mutableStateOf<Bitmap?>(null) }
    var transitionPrevBmp by remember { mutableStateOf<Bitmap?>(null) }
    val crossfadeAlpha = remember { Animatable(1f) }
    val crossfadePaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    var prevBmp by remember { mutableStateOf<Bitmap?>(null) }
    var nextBmp by remember { mutableStateOf<Bitmap?>(null) }
    var spareBmp by remember { mutableStateOf<Bitmap?>(null) }
    var currKey by remember { mutableStateOf<PageBmpKey?>(null) }
    var prevKey by remember { mutableStateOf<PageBmpKey?>(null) }
    var nextKey by remember { mutableStateOf<PageBmpKey?>(null) }

    val latestCurrent by rememberUpdatedState(currentPage)
    val latestPrev by rememberUpdatedState(prevPage)
    val latestNext by rememberUpdatedState(nextPage)
    val latestSpec by rememberUpdatedState(spec)
    val latestEffect by rememberUpdatedState(effect)
    val latestScheme by rememberUpdatedState(tapZoneScheme)
    val latestFocusGuide by rememberUpdatedState(focusGuideEnabled)
    val latestSelection by rememberUpdatedState(selection)
    val latestLayoutEngine by rememberUpdatedState(layoutEngine)
    val latestOnBitmapChanged by rememberUpdatedState(onCurrentPageBitmapChanged)

    fun notifyCurrBmpUpdated(bitmap: Bitmap?) {
        val nextVer = ++currBmpVersion[0]
        latestOnBitmapChanged?.invoke(bitmap, nextVer)
    }

    val latestOnSelectionRangeChanged by rememberUpdatedState(onSelectionRangeChanged)
    val latestOnSelectionHandleAdjusted by rememberUpdatedState(onSelectionHandleAdjusted)
    val latestOnSelectionDraggingChanged by rememberUpdatedState(onSelectionDraggingChanged)
    val latestOnClearSelection by rememberUpdatedState(onClearSelection)
    val latestOnStylusCommitHighlight by rememberUpdatedState(onStylusCommitHighlight)
    val latestOnStylusEraseAtOffset by rememberUpdatedState(onStylusEraseAtOffset)
    val latestOnTapExistingHighlight by rememberUpdatedState(onTapExistingHighlightAtOffset)
    val latestOnTapImage by rememberUpdatedState(onTapImage)
    val latestOnTapFootnotes by rememberUpdatedState(onTapFootnotes)
    val latestStylusPreviewColorInt by rememberUpdatedState(stylusPreviewColorInt)
    val latestStylusPreviewStyle by rememberUpdatedState(stylusPreviewStyle)
    val latestTtsTapToJump by rememberUpdatedState(ttsTapToJumpEnabled)
    val latestOnTapCharOffsetForTts by rememberUpdatedState(onTapCharOffsetForTts)
    val latestOnPinchFontScale by rememberUpdatedState(onPinchFontScale)
    val latestOnNext by rememberUpdatedState(onNextPage)
    val latestOnPrev by rememberUpdatedState(onPrevPage)
    val latestOnCenter by rememberUpdatedState(onCenterTap)
    val latestOnTapZoneAction by rememberUpdatedState(onTapZoneAction)
    val latestOnAutoReadSpeedDelta by rememberUpdatedState(onAutoReadSpeedDelta)
    val latestAutoReadActive by rememberUpdatedState(isAutoReading || autoReadProgressProvider != null)
    val latestOnLongPress by rememberUpdatedState(onLongPressWord)
    val latestOnInteraction by rememberUpdatedState(onInteraction)

    val selectionGeometry = remember(currentPage, selection, spec, layoutEngine) {
        if (selection != null && layoutEngine != null && selection.chapterIndex == currentPage.chapterIndex) {
            layoutEngine.computeSelectionGeometry(currentPage, selection, spec)
        } else {
            null
        }
    }
    val latestSelectionGeometry by rememberUpdatedState(selectionGeometry)

    val neighborStyleHash = remember(
        spec.cacheKeySignature(),
        spec.backgroundColor,
        spec.textColor,
        spec.secondaryColor,
        spec.accentColor,
        spec.config.paperTexture,
        spec.config.paperTextureIntensity,
        spec.config.customBackgroundUri,
        spec.config.softenImagesInDarkMode,
        spec.config.showClock,
        spec.config.showBattery,
        if (spec.config.showBattery) (batteryPercent ?: -1) else -1,
        spec.config.showProgress,
        spec.config.showRemainingChapterPages,
        spec.config.showOverallBookProgress,
        spec.config.showChapterTitle,
        if (spec.config.showOverallBookProgress) (overallProgress * 1000f).toInt() else -1,
        highlights,
        totalPagesInChapter,
        bookTitle
    ) {
        var h = spec.cacheKeySignature().hashCode()
        h = 31 * h + spec.backgroundColor
        h = 31 * h + spec.textColor
        h = 31 * h + spec.secondaryColor
        h = 31 * h + spec.accentColor
        h = 31 * h + spec.config.paperTexture.hashCode()
        h = 31 * h + spec.config.paperTextureIntensity.toBits()
        h = 31 * h + (spec.config.customBackgroundUri?.hashCode() ?: 0)
        h = 31 * h + spec.config.softenImagesInDarkMode.hashCode()
        h = 31 * h + spec.config.showClock.hashCode()
        h = 31 * h + spec.config.showBattery.hashCode()
        if (spec.config.showBattery) {
            h = 31 * h + (batteryPercent ?: -1)
        }
        h = 31 * h + spec.config.showProgress.hashCode()
        h = 31 * h + spec.config.showRemainingChapterPages.hashCode()
        h = 31 * h + spec.config.showOverallBookProgress.hashCode()
        h = 31 * h + spec.config.showChapterTitle.hashCode()
        if (spec.config.showOverallBookProgress) {
            h = 31 * h + (overallProgress * 1000f).toInt()
        }
        h = 31 * h + highlights.hashCode()
        h = 31 * h + totalPagesInChapter
        h = 31 * h + bookTitle.hashCode()
        h
    }

    // 选区走独立轻量叠层绘制（零 16MB 位图重绘）；电量已纳入 neighborStyleHash 防止翻页晋升位图沿用旧电量
    val styleHash = remember(neighborStyleHash, ttsHighlightRange) {
        var h = neighborStyleHash
        h = 31 * h + (ttsHighlightRange?.hashCode() ?: 0)
        h
    }

    fun recycleOrPool(old: Bitmap?, expectedW: Int, expectedH: Int) {
        if (old == null || old.isRecycled) return
        if (old === currBmp || old === prevBmp || old === nextBmp || old === transitionPrevBmp || old === spareBmp) return
        if (old.width == expectedW && old.height == expectedH && (spareBmp == null || spareBmp?.isRecycled == true)) {
            spareBmp = old
        } else {
            old.recycle()
        }
    }

    val latestBookTitle by rememberUpdatedState(bookTitle)
    val latestBatteryPercent by rememberUpdatedState(batteryPercent)
    val latestOverallProgress by rememberUpdatedState(overallProgress)
    val latestTotalPagesInChapter by rememberUpdatedState(totalPagesInChapter)
    val latestHighlights by rememberUpdatedState(highlights)
    val latestBookId by rememberUpdatedState(bookId)
    val latestNeighborStyleHash by rememberUpdatedState(neighborStyleHash)

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    // 切后台时主动释放非当前页整屏位图（保留 currBmp 保障回前台 0ms 秒显，立省 ~40MB 常驻内存）
                    urgentRenderJob?.cancel()
                    urgentRenderJob = null
                    val toFree = linkedSetOf<Bitmap>()
                    prevBmp?.takeIf { it !== currBmp }?.let(toFree::add)
                    nextBmp?.takeIf { it !== currBmp }?.let(toFree::add)
                    spareBmp?.takeIf { it !== currBmp }?.let(toFree::add)
                    prevBmp = null
                    nextBmp = null
                    spareBmp = null
                    prevKey = null
                    nextKey = null
                    toFree.forEach { if (!it.isRecycled) it.recycle() }
                }
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                    // 切回前台立刻检测是否需要重建前后页位图（0ms 跳过预加载延迟），防止首次翻页目标页为空丢失动画
                    val missingNext = latestNext != null && (nextBmp == null || nextBmp?.isRecycled == true)
                    val missingPrev = latestPrev != null && (prevBmp == null || prevBmp?.isRecycled == true)
                    if (missingNext || missingPrev) {
                        skipNextPreloadDelay = true
                        resumeRenderEpoch++
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    /**
     * 按需急补目标页位图（用于切后台刚回前台、极速连翻或刚改样式后立刻翻页时，杜绝 targetBitmap == null 导致空跑动画瞬切）。
     */
    suspend fun ensureNeighborBitmapReady(forward: Boolean): Bitmap? {
        val curSpec = latestSpec
        if (curSpec.widthPx <= 0 || curSpec.heightPx <= 0) return null
        val targetPage = (if (forward) latestNext else latestPrev) ?: return null
        val curBookId = latestBookId
        val curNeighborHash = latestNeighborStyleHash
        val wantedKey = targetPage.toBmpKey(curBookId, curNeighborHash)
        val existing = if (forward) nextBmp else prevBmp
        val existingKey = if (forward) nextKey else prevKey
        if (existing != null && !existing.isRecycled &&
            existing.width == curSpec.widthPx && existing.height == curSpec.heightPx &&
            existingKey == wantedKey
        ) {
            return existing
        }
        val reusable = spareBmp?.takeIf {
            !it.isRecycled && it.width == curSpec.widthPx && it.height == curSpec.heightPx &&
                it !== currBmp && it !== prevBmp && it !== nextBmp
        }
        if (reusable != null) spareBmp = null
        val rendered = withContext(Dispatchers.Default) {
            renderer.renderPageInto(
                target = reusable,
                page = targetPage,
                spec = curSpec,
                bookTitle = latestBookTitle,
                batteryPercent = latestBatteryPercent,
                overallProgress = latestOverallProgress,
                totalPagesInChapter = latestTotalPagesInChapter,
                highlights = latestHighlights,
                selection = null
            )
        }
        // 核对目标页未被并发切走
        val stillMatching = (if (forward) latestNext else latestPrev)?.toBmpKey(latestBookId, latestNeighborStyleHash) == wantedKey
        if (!stillMatching) {
            recycleOrPool(rendered, curSpec.widthPx, curSpec.heightPx)
            return if (forward) nextBmp else prevBmp
        }
        if (forward) {
            val prevSlot = nextBmp
            nextBmp = rendered
            nextKey = wantedKey
            if (prevSlot !== rendered) recycleOrPool(prevSlot, curSpec.widthPx, curSpec.heightPx)
        } else {
            val prevSlot = prevBmp
            prevBmp = rendered
            prevKey = wantedKey
            if (prevSlot !== rendered) recycleOrPool(prevSlot, curSpec.widthPx, curSpec.heightPx)
        }
        canvasInvalidateVersion++
        return rendered
    }

    // 单协程串行后台渲染：优先 currBmp 立即上屏刷新，再按高频方向优先异步预渲染 nextBmp → prevBmp（零并发竞争）
    LaunchedEffect(
        bookId,
        currentPage.chapterIndex,
        currentPage.pageIndex,
        currentPage.startCharOffset,
        prevPage?.chapterIndex,
        prevPage?.pageIndex,
        prevPage?.startCharOffset,
        nextPage?.chapterIndex,
        nextPage?.pageIndex,
        nextPage?.startCharOffset,
        styleHash,
        neighborStyleHash,
        resumeRenderEpoch
    ) {
        if (spec.widthPx <= 0 || spec.heightPx <= 0) return@LaunchedEffect

        // 切书隔离：一旦 bookId 变更立即清空上一本书的 Bitmap 与 Key
        if (currKey?.bookId != bookId || prevKey?.bookId != bookId || nextKey?.bookId != bookId) {
            if (currKey?.bookId != bookId) {
                currBmp = null
                currKey = null
                transitionPrevBmp = null
                notifyCurrBmpUpdated(null)
            }
            if (prevKey?.bookId != bookId) {
                prevBmp = null
                prevKey = null
            }
            if (nextKey?.bookId != bookId) {
                nextBmp = null
                nextKey = null
            }
            canvasInvalidateVersion++
        }

        // 1. 当前页优先
        val wantedCurrKey = currentPage.toBmpKey(bookId, styleHash)
        val wantedCurrNeighborKey = currentPage.toBmpKey(bookId, neighborStyleHash)
        val existingCurr = currBmp
        val needsCurr = existingCurr == null || existingCurr.isRecycled ||
            existingCurr.width != spec.widthPx || existingCurr.height != spec.heightPx ||
            (currKey != wantedCurrKey && !(ttsHighlightRange == null && currKey == wantedCurrNeighborKey))

        if (needsCurr) {
            val reusable = spareBmp?.takeIf { !it.isRecycled && it.width == spec.widthPx && it.height == spec.heightPx && it !== currBmp && it !== prevBmp && it !== nextBmp }
            if (reusable != null) spareBmp = null
            // 双缓冲：后台渲染新 Bitmap（优先复用 detached spare，压低 GC 抖动）
            val renderedCurr = withContext(Dispatchers.Default) {
                renderer.renderPageInto(
                    target = reusable,
                    page = currentPage,
                    spec = spec,
                    bookTitle = bookTitle,
                    batteryPercent = batteryPercent,
                    overallProgress = overallProgress,
                    totalPagesInChapter = totalPagesInChapter,
                    highlights = highlights,
                    selection = null,
                    ttsHighlightRange = ttsHighlightRange
                )
            }
            ensureActive()
            val prevSnapshot = existingCurr?.takeIf {
                !it.isRecycled && (it.width != renderedCurr.width || it.height != renderedCurr.height)
            }
            if (prevSnapshot != null) {
                transitionPrevBmp = prevSnapshot
                currBmp = renderedCurr
                currKey = wantedCurrKey
                canvasInvalidateVersion++
                notifyCurrBmpUpdated(renderedCurr)
                scope.launch {
                    crossfadeAlpha.snapTo(0f)
                    crossfadeAlpha.animateTo(1f, tween(durationMillis = 150, easing = FastOutSlowInEasing))
                    val doneSnap = transitionPrevBmp
                    transitionPrevBmp = null
                    recycleOrPool(doneSnap, spec.widthPx, spec.heightPx)
                }
            } else {
                currBmp = renderedCurr
                currKey = wantedCurrKey
                if (existingCurr !== renderedCurr) {
                    recycleOrPool(existingCurr, spec.widthPx, spec.heightPx)
                }
                canvasInvalidateVersion++
                notifyCurrBmpUpdated(renderedCurr)
            }
        }

        // 2. 预渲染相邻页：当前页上屏让出 1 帧后立即异步准备下一页（消除旧版硬等 110ms 导致连翻丢动画）
        val shouldSkipDelay = skipNextPreloadDelay
        skipNextPreloadDelay = false
        if (!shouldSkipDelay && (prevPage != null || nextPage != null)) {
            withFrameNanos {}
            ensureActive()
        }

        // 下一页优先异步预渲染（阅读最常往后翻）
        val nPage = nextPage
        if (nPage != null) {
            val wantedNextKey = nPage.toBmpKey(bookId, neighborStyleHash)
            val existingNext = nextBmp
            val needsNext = existingNext == null || existingNext.isRecycled ||
                existingNext.width != spec.widthPx || existingNext.height != spec.heightPx ||
                nextKey != wantedNextKey
            if (needsNext) {
                val reusable = spareBmp?.takeIf { !it.isRecycled && it.width == spec.widthPx && it.height == spec.heightPx && it !== currBmp && it !== prevBmp && it !== nextBmp }
                if (reusable != null) spareBmp = null
                val renderedNext = withContext(Dispatchers.Default) {
                    renderer.renderPageInto(
                        target = reusable,
                        page = nPage,
                        spec = spec,
                        bookTitle = bookTitle,
                        batteryPercent = batteryPercent,
                        overallProgress = overallProgress,
                        totalPagesInChapter = totalPagesInChapter,
                        highlights = highlights,
                        selection = null
                    )
                }
                ensureActive()
                nextBmp = renderedNext
                nextKey = wantedNextKey
                if (existingNext !== renderedNext) {
                    recycleOrPool(existingNext, spec.widthPx, spec.heightPx)
                }
                canvasInvalidateVersion++
            }
        } else {
            val staleNext = nextBmp
            nextBmp = null
            nextKey = null
            recycleOrPool(staleNext, spec.widthPx, spec.heightPx)
        }

        // 3. 上一页异步预渲染
        val pPage = prevPage
        if (pPage != null) {
            val wantedPrevKey = pPage.toBmpKey(bookId, neighborStyleHash)
            val existingPrev = prevBmp
            val needsPrev = existingPrev == null || existingPrev.isRecycled ||
                existingPrev.width != spec.widthPx || existingPrev.height != spec.heightPx ||
                prevKey != wantedPrevKey
            if (needsPrev) {
                val reusable = spareBmp?.takeIf { !it.isRecycled && it.width == spec.widthPx && it.height == spec.heightPx && it !== currBmp && it !== prevBmp && it !== nextBmp }
                if (reusable != null) spareBmp = null
                val renderedPrev = withContext(Dispatchers.Default) {
                    renderer.renderPageInto(
                        target = reusable,
                        page = pPage,
                        spec = spec,
                        bookTitle = bookTitle,
                        batteryPercent = batteryPercent,
                        overallProgress = overallProgress,
                        totalPagesInChapter = totalPagesInChapter,
                        highlights = highlights,
                        selection = null
                    )
                }
                ensureActive()
                prevBmp = renderedPrev
                prevKey = wantedPrevKey
                if (existingPrev !== renderedPrev) {
                    recycleOrPool(existingPrev, spec.widthPx, spec.heightPx)
                }
                canvasInvalidateVersion++
            }
        } else {
            val stalePrev = prevBmp
            prevBmp = null
            prevKey = null
            recycleOrPool(stalePrev, spec.widthPx, spec.heightPx)
        }

        // 4. 空闲 1.2s 后裁剪冗余备用位图（日常只保 curr/prev/next 最小 3 页），释放 ~13~26MB Native+GL 显存
        if (spareBmp != null) {
            delay(1200L)
            ensureActive()
            val idleSpare = spareBmp
            if (idleSpare != null && idleSpare !== currBmp && idleSpare !== prevBmp && idleSpare !== nextBmp) {
                spareBmp = null
                if (!idleSpare.isRecycled) idleSpare.recycle()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            animJob?.cancel()
            urgentRenderJob?.cancel()
            val pool = linkedSetOf<Bitmap>()
            currBmp?.let(pool::add)
            prevBmp?.let(pool::add)
            nextBmp?.let(pool::add)
            spareBmp?.let(pool::add)
            transitionPrevBmp?.let(pool::add)
            currBmp = null
            prevBmp = null
            nextBmp = null
            spareBmp = null
            transitionPrevBmp = null
            currKey = null
            prevKey = null
            nextKey = null
            notifyCurrBmpUpdated(null)
            pool.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    /**
     * 0 闪烁瞬时 Bitmap 晋升 + 归零进度 + 递增版本号 + 提交页码回调。
     */
    fun promoteAndCommit(forward: Boolean) {
        val target = if (forward) nextBmp else prevBmp
        val targetKey = if (forward) nextKey else prevKey
        val oldCurr = currBmp
        val oldCurrKey = currKey

        if (target != null && !target.isRecycled) {
            currBmp = target
            currKey = targetKey
            if (forward) {
                val displaced = prevBmp
                if (displaced != null && displaced !== target && displaced !== oldCurr && displaced !== transitionPrevBmp) {
                    recycleOrPool(displaced, target.width, target.height)
                }
                prevBmp = oldCurr
                prevKey = oldCurrKey
                nextBmp = null
                nextKey = null
            } else {
                val displaced = nextBmp
                if (displaced != null && displaced !== target && displaced !== oldCurr && displaced !== transitionPrevBmp) {
                    recycleOrPool(displaced, target.width, target.height)
                }
                nextBmp = oldCurr
                nextKey = oldCurrKey
                prevBmp = null
                prevKey = null
            }
        }
        visualProgress = 0f
        curlDragBlend = 0f
        pendingCommitDirection = null
        canvasInvalidateVersion++
        notifyCurrBmpUpdated(currBmp)
        if (forward) latestOnNext() else latestOnPrev()
    }

    fun settleActiveAnimationImmediately() {
        val job = animJob
        if (job != null && job.isActive) {
            job.cancel()
            animJob = null
            val commitDir = pendingCommitDirection
            if (commitDir != null) {
                promoteAndCommit(commitDir)
            } else {
                visualProgress = 0f
            }
        }
    }

    fun animateTo(
        from: Float,
        to: Float,
        durationMs: Int,
        commitOnEnd: Boolean,
        forward: Boolean,
        hermiteSlope: Float? = null,
        tapEasing: Easing = CurlTapEasing,
        initialDragBlend: Float = 0f
    ) {
        animJob?.cancel()
        pendingCommitDirection = if (commitOnEnd) forward else null
        isForward = forward

        if (durationMs <= 0 || abs(to - from) < 0.002f) {
            if (commitOnEnd) {
                promoteAndCommit(forward)
            } else {
                visualProgress = to
                curlDragBlend = 0f
                pendingCommitDirection = null
            }
            return
        }

        val startDragBlend = initialDragBlend.coerceIn(0f, 1f)
        animJob = scope.launch {
            val startNanos = withFrameNanos { it }
            val durationNanos = durationMs.toLong() * 1_000_000L
            var done = false
            while (!done) {
                val frameNanos = withFrameNanos { it }
                val rawT = ((frameNanos - startNanos).toFloat() / durationNanos.toFloat()).coerceIn(0f, 1f)
                val eased = if (hermiteSlope != null) {
                    evalVelocityMatchedHermite(rawT, hermiteSlope)
                } else {
                    tapEasing.transform(rawT)
                }
                visualProgress = from + (to - from) * eased
                if (startDragBlend > 0f) {
                    curlDragBlend = startDragBlend * (1f - eased)
                }
                if (rawT >= 1f) done = true
            }
            animJob = null
            curlDragBlend = 0f
            if (commitOnEnd) {
                promoteAndCommit(forward)
            } else {
                visualProgress = to
                pendingCommitDirection = null
            }
        }
    }

    fun triggerTurn(forward: Boolean, startY: Float) {
        // 快节奏连翻时，若上一页动画仍在播，不直接强杀硬切，仅在目标页已就绪时结算并立即起跳新动画
        val activeJob = animJob
        if (activeJob != null && activeJob.isActive && pendingCommitDirection != null) {
            val prevDir = pendingCommitDirection
            val prevTargetReady = prevDir != null && (if (prevDir) nextBmp else prevBmp)?.let { !it.isRecycled } == true
            if (prevTargetReady) {
                activeJob.cancel()
                animJob = null
                promoteAndCommit(prevDir)
            } else {
                // 上一页的目标位图还在后台急补渲染：跳过本次连击强杀，保留正在准备的完整动画
                return
            }
        } else {
            settleActiveAnimationImmediately()
        }
        val hasTarget = if (forward) latestNext != null else latestPrev != null
        if (!hasTarget) {
            if (forward) latestOnNext() else latestOnPrev()
            return
        }
        latestOnInteraction()
        if (latestEffect == PageTurnEffect.NONE || latestSpec.config.eInkFastMode) {
            promoteAndCommit(forward)
            return
        }
        touchX = -1f
        touchY = startY
        touchDownX = -1f
        touchDownY = startY
        curlDragBlend = 0f
        isForward = forward
        val (tapDurationMs, tapEasing) = when (latestEffect) {
            PageTurnEffect.CURL -> 380 to CurlTapEasing
            PageTurnEffect.FADE -> 195 to FadeTapEasing
            else -> 240 to CrispTapEasing
        }
        val curSpec = latestSpec
        val readyTarget = (if (forward) nextBmp else prevBmp)?.takeIf {
            !it.isRecycled && it.width == curSpec.widthPx && it.height == curSpec.heightPx
        }
        if (readyTarget != null) {
            animateTo(
                from = 0f,
                to = 1f,
                durationMs = tapDurationMs,
                commitOnEnd = true,
                forward = forward,
                hermiteSlope = null,
                tapEasing = tapEasing
            )
        } else {
            // 极速连翻 / 切后台刚返回时目标页位图尚未就绪：后台先急补渲染目标页再无缝起跳动画，绝不空跑瞬切
            animJob?.cancel()
            pendingCommitDirection = forward
            animJob = scope.launch {
                val prepared = ensureNeighborBitmapReady(forward)
                if (prepared == null || prepared.isRecycled) {
                    animJob = null
                    promoteAndCommit(forward)
                    return@launch
                }
                val startNanos = withFrameNanos { it }
                val durationNanos = tapDurationMs.toLong() * 1_000_000L
                var done = false
                while (!done) {
                    val frameNanos = withFrameNanos { it }
                    val rawT = ((frameNanos - startNanos).toFloat() / durationNanos.toFloat()).coerceIn(0f, 1f)
                    visualProgress = tapEasing.transform(rawT)
                    if (rawT >= 1f) done = true
                }
                animJob = null
                promoteAndCommit(forward)
            }
        }
    }

    LaunchedEffect(externalTurnRequest?.first) {
        val req = externalTurnRequest ?: return@LaunchedEffect
        // 音量键/外部翻页默认从右下自然书角起弧，呈现微信读书般舒展低弧曲线
        triggerTurn(forward = req.second, startY = canvasHeightPx * 0.80f)
    }

    val isDarkBg = remember(spec.backgroundColor) { PageCanvasRenderer.isDarkColor(spec.backgroundColor) }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            // 独立轻量触控笔悬停（Hover）与手掌防误触时间戳监听：0 组合重组，仅在 DrawScope 绘制柔和准星
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val hoverEvent = awaitPointerEvent()
                        val ch = hoverEvent.changes.firstOrNull() ?: continue
                        val isPen = ch.type == PointerType.Stylus || ch.type == PointerType.Eraser
                        if (!isPen) continue
                        when (hoverEvent.type) {
                            PointerEventType.Enter, PointerEventType.Move -> {
                                stylusStateHolder.lastUptimeMs = ch.uptimeMillis
                                if (!ch.pressed) {
                                    stylusStateHolder.isHovering = true
                                    val pos = ch.position
                                    val inContent = pos.y in latestSpec.contentTopPx..(latestSpec.contentTopPx + latestSpec.contentHeightPx)
                                    stylusHoverPos = if (latestSpec.config.stylusHoverPreviewEnabled && inContent) pos else null
                                } else {
                                    stylusHoverPos = null
                                }
                            }
                            PointerEventType.Exit -> {
                                stylusStateHolder.isHovering = false
                                stylusStateHolder.lastUptimeMs = ch.uptimeMillis
                                stylusHoverPos = null
                            }
                            else -> Unit
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                val touchSlop = viewConfiguration.touchSlop
                val longPressMs = viewConfiguration.longPressTimeoutMillis

                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val isStylusDown = down.type == PointerType.Stylus
                        val isEraserDown = down.type == PointerType.Eraser
                        val isTouchDown = down.type == PointerType.Touch

                        // 手掌防误触（Palm Rejection）：笔尖悬停/接触/刚离屏 420ms 内静默屏蔽手掌误触
                        if (SelectionAndStylusPolicy.shouldRejectTouchForPalm(
                                isTouchPointer = isTouchDown,
                                stylusDirectHighlightEnabled = latestSpec.config.stylusDirectHighlightEnabled,
                                isStylusHovering = stylusStateHolder.isHovering,
                                isStylusActivelyDown = stylusStateHolder.isDown,
                                lastStylusEventUptimeMs = stylusStateHolder.lastUptimeMs,
                                nowUptimeMs = down.uptimeMillis
                            )
                        ) {
                            down.consume()
                            // 等待该误触手掌抬起再恢复，防止残留 Move 漏入翻页
                            var palmDone = false
                            while (!palmDone) {
                                val ev = awaitPointerEvent()
                                val pc = ev.changes.firstOrNull { it.id == down.id }
                                if (pc == null || !pc.pressed) {
                                    palmDone = true
                                } else {
                                    pc.consume()
                                }
                            }
                            continue
                        }

                        if (isStylusDown || isEraserDown) {
                            stylusStateHolder.isDown = true
                            stylusStateHolder.isHovering = false
                            stylusStateHolder.lastUptimeMs = down.uptimeMillis
                            stylusHoverPos = null
                        }

                        // 不在刚按下手指时强杀正在播放的翻页动画，交由 triggerTurn / 明确拖拽时平滑衔接
                        latestOnInteraction()

                        val pointerId = down.id
                        val downPos = down.position
                        val widthPx = size.width.toFloat().coerceAtLeast(1f)
                        val heightPx = size.height.toFloat().coerceAtLeast(1f)
                        val velocityTracker = VelocityTracker()
                        velocityTracker.addPosition(down.uptimeMillis, downPos)

                        val initialButtons = currentEvent.buttons
                        val stylusButtonHeld = initialButtons.isSecondaryPressed || initialButtons.isTertiaryPressed
                        val stylusIntent = SelectionAndStylusPolicy.resolveStylusIntent(
                            isStylus = isStylusDown,
                            isEraser = isEraserDown,
                            isStylusButtonPressed = stylusButtonHeld,
                            stylusDirectHighlightEnabled = latestSpec.config.stylusDirectHighlightEnabled
                        )

                        var axis = DragAxis.NONE
                        var longPressTriggered = false
                        var selectAnchorOffset = -1
                        var lastSelectionHitOffset = -1
                        var lastSelectionPos = downPos
                        var handleGrabDeltaY = 0f
                        var accumDx = 0f
                        var accumDy = 0f
                        var dragOriginDx = 0f
                        var localForward = true
                        val startedInBottomEdge = downPos.y >= heightPx - 28f * latestSpec.density
                        // v3.3.0 全面屏/曲面屏左右 18dp 侧滑返回防误触保护带
                        val sideEdgeGuardPx = 18f * latestSpec.density
                        val startedInLeftSystemEdge = downPos.x <= sideEdgeGuardPx
                        val startedInRightSystemEdge = downPos.x >= widthPx - sideEdgeGuardPx
                        var ignoredSystemSwipe = false
                        touchY = downPos.y

                        // 优先检测是否按住了选区「左起上圆点 + 右止下圆点」错位水滴手柄（扩大热区至 42dp）
                        val handleRadiusPx = 42f * latestSpec.density
                        val dotOffsetPx = 10f * latestSpec.density
                        val activeSel = latestSelection
                        val activeGeom = latestSelectionGeometry
                        if (activeSel != null && activeGeom != null && stylusIntent != StylusPointerIntent.ERASE_HIGHLIGHT) {
                            val shTop = activeGeom.startTopHandle ?: activeGeom.startHandle
                            val eh = activeGeom.endHandle
                            val distStart = shTop?.let { hypot(downPos.x - it.x, downPos.y - (it.y - dotOffsetPx)) } ?: Float.MAX_VALUE
                            val distEnd = eh?.let { hypot(downPos.x - it.x, downPos.y - (it.y + dotOffsetPx)) } ?: Float.MAX_VALUE
                            when {
                                distStart <= handleRadiusPx && distStart <= distEnd -> {
                                    axis = DragAxis.HANDLE_START
                                    selectAnchorOffset = activeSel.endOffset
                                    lastSelectionHitOffset = activeSel.startOffset
                                    val firstRect = activeGeom.rects.firstOrNull()
                                    val lineCenterY = firstRect?.centerY() ?: (downPos.y + 16f * latestSpec.density)
                                    handleGrabDeltaY = (lineCenterY - downPos.y).coerceIn(-36f * latestSpec.density, 36f * latestSpec.density)
                                    latestOnSelectionDraggingChanged?.invoke(true)
                                    if (isTouchDown) {
                                        loupeActiveEnd = 0
                                        loupeFocusPos = Offset(firstRect?.left ?: downPos.x, lineCenterY)
                                    }
                                }
                                distEnd <= handleRadiusPx -> {
                                    axis = DragAxis.HANDLE_END
                                    selectAnchorOffset = activeSel.startOffset
                                    lastSelectionHitOffset = activeSel.endOffset
                                    val lastRect = activeGeom.rects.lastOrNull()
                                    val lineCenterY = lastRect?.centerY() ?: (downPos.y - 16f * latestSpec.density)
                                    handleGrabDeltaY = (lineCenterY - downPos.y).coerceIn(-36f * latestSpec.density, 36f * latestSpec.density)
                                    latestOnSelectionDraggingChanged?.invoke(true)
                                    if (isTouchDown) {
                                        loupeActiveEnd = 1
                                        loupeFocusPos = Offset(lastRect?.right ?: downPos.x, lineCenterY)
                                    }
                                }
                            }
                        }

                        // 触控笔橡皮擦 / 按住侧键：落笔即尝试擦除命中高亮并进入连续擦除模式
                        if (axis == DragAxis.NONE && stylusIntent == StylusPointerIntent.ERASE_HIGHLIGHT) {
                            axis = DragAxis.STYLUS_ERASE
                            val eng = latestLayoutEngine
                            val hitOff = eng?.hitTestCharOffset(latestCurrent, downPos.x, downPos.y, latestSpec)
                            if (hitOff != null && latestOnStylusEraseAtOffset?.invoke(latestCurrent.chapterIndex, hitOff) == true) {
                                if (latestSpec.config.hapticsEnabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        }

                        // 触控笔直划准备：记录落笔起始字符，不走长按等待
                        val stylusStartOffset = if (axis == DragAxis.NONE && stylusIntent == StylusPointerIntent.DIRECT_HIGHLIGHT) {
                            val inContent = downPos.y in latestSpec.contentTopPx..(latestSpec.contentTopPx + latestSpec.contentHeightPx)
                            if (inContent) {
                                latestLayoutEngine?.hitTestCharOffset(latestCurrent, downPos.x, downPos.y, latestSpec) ?: -1
                            } else -1
                        } else -1

                        val longPressJob = if (axis == DragAxis.NONE && activeSel == null && isTouchDown) {
                            scope.launch {
                                delay(longPressMs)
                                if (axis == DragAxis.NONE) {
                                    longPressTriggered = true
                                    axis = DragAxis.SELECT_DRAG
                                    latestOnSelectionDraggingChanged?.invoke(true)
                                    loupeActiveEnd = 1
                                    loupeFocusPos = downPos
                                    if (latestSpec.config.hapticsEnabled) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                    val eng = latestLayoutEngine
                                    if (eng != null) {
                                        val hit = eng.hitTestWord(latestCurrent, downPos.x, downPos.y, latestSpec)
                                        if (hit != null) {
                                            selectAnchorOffset = hit.startOffset
                                            lastSelectionHitOffset = hit.endOffset
                                        } else {
                                            selectAnchorOffset = eng.hitTestCharOffset(latestCurrent, downPos.x, downPos.y, latestSpec) ?: -1
                                        }
                                    }
                                    latestOnLongPress(downPos.x, downPos.y, latestCurrent)
                                }
                            }
                        } else null

                        var pointerUp = false
                        var prevPinchSpan = 0f
                        while (!pointerUp) {
                            val event = awaitPointerEvent()
                            val pressedChanges = event.changes.filter { it.pressed }

                            if (isStylusDown || isEraserDown) {
                                val penCh = event.changes.firstOrNull { it.id == pointerId }
                                if (penCh != null) stylusStateHolder.lastUptimeMs = penCh.uptimeMillis
                            }

                            // 触控笔橡皮擦连续划擦高亮
                            if (axis == DragAxis.STYLUS_ERASE) {
                                val ch = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!ch.pressed) {
                                    pointerUp = true
                                    ch.consume()
                                    break
                                }
                                ch.consume()
                                val hitOff = latestLayoutEngine?.hitTestCharOffset(latestCurrent, ch.position.x, ch.position.y, latestSpec)
                                if (hitOff != null && latestOnStylusEraseAtOffset?.invoke(latestCurrent.chapterIndex, hitOff) == true) {
                                    if (latestSpec.config.hapticsEnabled) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                                continue
                            }

                            // 触控笔 0 延迟直划高亮预览
                            if (axis == DragAxis.STYLUS_HIGHLIGHT) {
                                val ch = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!ch.pressed) {
                                    pointerUp = true
                                    ch.consume()
                                    break
                                }
                                ch.consume()
                                val eng = latestLayoutEngine
                                val cb = latestOnSelectionRangeChanged
                                if (eng != null && cb != null && selectAnchorOffset >= 0) {
                                    val hitOff = eng.hitTestCharOffset(latestCurrent, ch.position.x, ch.position.y, latestSpec)
                                    if (hitOff != null && hitOff != selectAnchorOffset) {
                                        if (hitOff != lastSelectionHitOffset) {
                                            lastSelectionHitOffset = hitOff
                                            lastSelectionPos = ch.position
                                            cb(selectAnchorOffset, hitOff, ch.position.x, ch.position.y)
                                        }
                                    }
                                }
                                continue
                            }

                            // 拖动首尾错位水滴手柄 / 手指长按后直接跨行划选（含真实抓点补偿、无缝反向翻转、放大镜高亮与跨字微震）
                            if (axis == DragAxis.HANDLE_START || axis == DragAxis.HANDLE_END || axis == DragAxis.SELECT_DRAG) {
                                val ch = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!ch.pressed) {
                                    pointerUp = true
                                    ch.consume()
                                    break
                                }
                                ch.consume()
                                val eng = latestLayoutEngine
                                val cb = latestOnSelectionRangeChanged
                                if (eng != null && cb != null && selectAnchorOffset >= 0) {
                                    val adjY = when (axis) {
                                        DragAxis.HANDLE_START, DragAxis.HANDLE_END -> ch.position.y + handleGrabDeltaY
                                        else -> ch.position.y
                                    }
                                    val hitOff = eng.hitTestCharOffset(latestCurrent, ch.position.x, adjY, latestSpec)
                                    if (hitOff != null && hitOff != selectAnchorOffset) {
                                        // 检测起终点反向跨越：自动切换活跃边界与手柄角色，避免补偿反向跳行
                                        val nowDraggingStart = hitOff < selectAnchorOffset
                                        if (axis == DragAxis.HANDLE_START && !nowDraggingStart) {
                                            axis = DragAxis.HANDLE_END
                                        } else if (axis == DragAxis.HANDLE_END && nowDraggingStart) {
                                            axis = DragAxis.HANDLE_START
                                        }
                                        if (isTouchDown) {
                                            loupeActiveEnd = if (nowDraggingStart) 0 else 1
                                        }
                                        if (hitOff != lastSelectionHitOffset) {
                                            lastSelectionHitOffset = hitOff
                                            lastSelectionPos = Offset(ch.position.x, adjY)
                                            if (latestSpec.config.hapticsEnabled) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            if ((axis == DragAxis.HANDLE_START || axis == DragAxis.HANDLE_END) && latestOnSelectionHandleAdjusted != null) {
                                                latestOnSelectionHandleAdjusted?.invoke(selectAnchorOffset, hitOff, ch.position.x, adjY)
                                            } else {
                                                cb(selectAnchorOffset, hitOff, ch.position.x, adjY)
                                            }
                                        }
                                    }
                                    if (isTouchDown) {
                                        loupeFocusPos = Offset(ch.position.x, adjY)
                                    }
                                }
                                continue
                            }

                            // 双指及以上捏合实时调字号（仅手指生效，与单指翻页彻底互斥不冲突）
                            if (isTouchDown && pressedChanges.size >= 2) {
                                longPressJob?.cancel()
                                if (axis != DragAxis.PINCH) {
                                    axis = DragAxis.PINCH
                                    visualProgress = 0f
                                    prevPinchSpan = 0f
                                }
                                val p0 = pressedChanges[0].position
                                val p1 = pressedChanges[1].position
                                val span = hypot(p1.x - p0.x, p1.y - p0.y)
                                if (prevPinchSpan > 10f && span > 10f) {
                                    val ratio = (span / prevPinchSpan).coerceIn(0.85f, 1.18f)
                                    if (abs(ratio - 1f) > 0.008f) {
                                        latestOnPinchFontScale?.invoke(ratio)
                                    }
                                }
                                prevPinchSpan = span
                                pressedChanges.forEach { it.consume() }
                                continue
                            }

                            if (axis == DragAxis.PINCH) {
                                if (pressedChanges.isEmpty()) {
                                    pointerUp = true
                                    event.changes.forEach { it.consume() }
                                    break
                                }
                                pressedChanges.forEach { it.consume() }
                                continue
                            }

                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                pointerUp = true
                                change.consume()
                                break
                            }

                            val delta = change.positionChange()
                            accumDx += delta.x
                            accumDy += delta.y
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            touchX = change.position.x
                            touchY = change.position.y

                            if (longPressTriggered) {
                                change.consume()
                                continue
                            }

                            if (axis == DragAxis.NONE) {
                                val absX = abs(accumDx)
                                val absY = abs(accumDy)

                                // 触控笔直划检测：极小位移即可 0 延迟切入划线，不走翻页也不等长按！
                                if (stylusIntent == StylusPointerIntent.DIRECT_HIGHLIGHT && stylusStartOffset >= 0) {
                                    val penSlop = touchSlop * 0.45f
                                    if (hypot(absX, absY) >= penSlop) {
                                        axis = DragAxis.STYLUS_HIGHLIGHT
                                        isStylusLiveHighlight = true
                                        selectAnchorOffset = stylusStartOffset
                                        latestOnSelectionDraggingChanged?.invoke(true)
                                        val eng = latestLayoutEngine
                                        val hitOff = eng?.hitTestCharOffset(latestCurrent, change.position.x, change.position.y, latestSpec)
                                        if (hitOff != null && hitOff != stylusStartOffset) {
                                            lastSelectionHitOffset = hitOff
                                            lastSelectionPos = change.position
                                            latestOnSelectionRangeChanged?.invoke(stylusStartOffset, hitOff, change.position.x, change.position.y)
                                        }
                                        change.consume()
                                        continue
                                    }
                                    continue
                                }

                                // 手指刚微动即取消长按划词，彻底杜绝想轻滑翻页却误触发划词
                                if (absX > touchSlop * 0.65f || absY > touchSlop * 0.65f) {
                                    longPressJob?.cancel()
                                }
                                if (startedInBottomEdge && accumDy < -touchSlop && absY > absX) {
                                    // 放行底部系统上滑回桌面手势，不消费事件、不触发翻页或点击
                                    longPressJob?.cancel()
                                    ignoredSystemSwipe = true
                                    continue
                                }
                                if ((startedInLeftSystemEdge && accumDx > touchSlop * 0.7f && absX > absY) ||
                                    (startedInRightSystemEdge && accumDx < -touchSlop * 0.7f && absX > absY)
                                ) {
                                    // 放行全面屏/曲面屏左右边缘系统侧滑返回手势，防止误翻页
                                    longPressJob?.cancel()
                                    ignoredSystemSwipe = true
                                    continue
                                }
                                if (ignoredSystemSwipe) {
                                    continue
                                }
                                if (absX > touchSlop && absX > absY * 0.72f) {
                                    longPressJob?.cancel()
                                    if (activeSel != null) {
                                        // 已有选区时阻止误翻页
                                        change.consume()
                                        continue
                                    }
                                    axis = DragAxis.HORIZONTAL
                                    settleActiveAnimationImmediately()
                                    dragOriginDx = accumDx
                                    touchDownX = change.position.x
                                    touchDownY = downPos.y
                                    curlDragBlend = 1f
                                    localForward = accumDx < 0f
                                    isForward = localForward
                                    // 若起手拖拽瞬间目标页位图尚未就绪（如切后台极速回划），立即后台急补渲染
                                    val curTargetBmp = if (localForward) nextBmp else prevBmp
                                    if (curTargetBmp == null || curTargetBmp.isRecycled) {
                                        val dir = localForward
                                        urgentRenderJob?.cancel()
                                        urgentRenderJob = scope.launch { ensureNeighborBitmapReady(dir) }
                                    }
                                    change.consume()
                                } else if ((latestFocusGuide || (latestAutoReadActive && downPos.x >= widthPx * 0.80f)) && absY > touchSlop && absY > absX * 1.2f) {
                                    longPressJob?.cancel()
                                    axis = DragAxis.VERTICAL_GUIDE
                                    change.consume()
                                }
                            } else if (axis == DragAxis.HORIZONTAL) {
                                change.consume()
                                // 扣除越过 touchSlop 的起手偏移，让纸页从 0 像素起丝滑跟手不突跳
                                val effectiveDx = accumDx - dragOriginDx
                                localForward = if (abs(effectiveDx) > 2f) effectiveDx < 0f else accumDx < 0f
                                isForward = localForward
                                val hasTarget = if (localForward) latestNext != null else latestPrev != null
                                val rawProgress = (abs(effectiveDx) / widthPx).coerceIn(0f, 1f)
                                visualProgress = if (hasTarget) {
                                    rawProgress
                                } else {
                                    // 首末页丝滑橡皮筋非线性阻尼
                                    (0.078f * (1f - exp(-rawProgress * 3.4f))).coerceIn(0f, 0.08f)
                                }
                            } else if (axis == DragAxis.VERTICAL_GUIDE) {
                                change.consume()
                                if (latestAutoReadActive && downPos.x >= widthPx * 0.80f && latestOnAutoReadSpeedDelta != null) {
                                    val dy = change.position.y - change.previousPosition.y
                                    val delta = (-dy * 0.8f).toInt()
                                    if (delta != 0) latestOnAutoReadSpeedDelta?.invoke(delta)
                                } else {
                                    guideCenterY = (change.position.y / heightPx).coerceIn(0.15f, 0.85f)
                                }
                            }
                        }

                        longPressJob?.cancel()
                        loupeFocusPos = null
                        loupeActiveEnd = -1
                        if (isStylusDown || isEraserDown) {
                            stylusStateHolder.isDown = false
                            stylusStateHolder.lastUptimeMs = android.os.SystemClock.uptimeMillis()
                        }

                        if (axis == DragAxis.STYLUS_ERASE) {
                            continue
                        }

                        if (axis == DragAxis.STYLUS_HIGHLIGHT) {
                            isStylusLiveHighlight = false
                            latestOnSelectionDraggingChanged?.invoke(false)
                            if (selectAnchorOffset >= 0 && lastSelectionHitOffset >= 0 && lastSelectionHitOffset != selectAnchorOffset) {
                                latestOnStylusCommitHighlight?.invoke(
                                    selectAnchorOffset,
                                    lastSelectionHitOffset,
                                    lastSelectionPos.x,
                                    lastSelectionPos.y
                                )
                            } else {
                                latestOnClearSelection?.invoke()
                            }
                            continue
                        }

                        if (longPressTriggered || axis == DragAxis.HANDLE_START || axis == DragAxis.HANDLE_END || axis == DragAxis.SELECT_DRAG) {
                            latestOnSelectionDraggingChanged?.invoke(false)
                            continue
                        }

                        when (axis) {
                            DragAxis.NONE -> {
                                if (ignoredSystemSwipe) {
                                    // System bottom swipe already handled; do not tap/turn page.
                                } else if (activeSel != null) {
                                    latestOnClearSelection?.invoke()
                                } else if (latestTtsTapToJump && latestOnTapCharOffsetForTts != null) {
                                    val eng = latestLayoutEngine
                                    val wordHit = eng?.hitTestWord(latestCurrent, downPos.x, downPos.y, latestSpec)?.startOffset
                                    val fallbackHit = if (
                                        wordHit == null &&
                                        downPos.y in latestSpec.contentTopPx..(latestSpec.contentTopPx + latestSpec.contentHeightPx)
                                    ) {
                                        eng?.hitTestCharOffset(latestCurrent, downPos.x, downPos.y, latestSpec)
                                    } else null
                                    val targetOffset = wordHit ?: fallbackHit
                                    if (targetOffset != null) {
                                        latestOnTapCharOffsetForTts?.invoke(targetOffset)
                                    } else {
                                        latestOnCenter()
                                    }
                                } else {
                                    // 1) 优先检测是否轻点了正文中的插图（弹出全屏双指缩放高清灯箱）
                                    val hitImagePath = if (latestOnTapImage != null) {
                                        val colW = latestSpec.columnWidthPx
                                        val colGap = latestSpec.columnGapPx
                                        var matchedImg: String? = null
                                        for (col in latestCurrent.columns) {
                                            val colLeft = latestSpec.marginHorizontalPx + col.columnIndex * (colW + colGap)
                                            if (downPos.x in colLeft..(colLeft + colW)) {
                                                for (el in col.elements) {
                                                    if (el is com.luminaread.app.core.model.PageElement.ImageElement) {
                                                        val imgTop = latestSpec.contentTopPx + el.topPx
                                                        val imgBottom = imgTop + el.heightPx
                                                        if (downPos.y in imgTop..imgBottom && el.path.isNotBlank()) {
                                                            matchedImg = el.path
                                                            break
                                                        }
                                                    }
                                                }
                                            }
                                            if (matchedImg != null) break
                                        }
                                        matchedImg
                                    } else null
                                    if (hitImagePath != null) {
                                        latestOnTapImage?.invoke(hitImagePath)
                                    } else if (latestOnTapFootnotes != null &&
                                        latestCurrent.footnotePreviews.isNotEmpty() &&
                                        downPos.y >= latestSpec.heightPx - latestSpec.marginBottomPx - latestSpec.footerReservePx - 44f * latestSpec.density &&
                                        downPos.y <= latestSpec.heightPx - latestSpec.marginBottomPx
                                    ) {
                                        // 2) 检测是否轻点了底部注脚区（弹出完整可滚动注脚卡，告别单行截断）
                                        latestOnTapFootnotes?.invoke(latestCurrent.footnotePreviews)
                                    } else {
                                        // 3) 检测是否轻点了正文中的已有高亮（手指/笔尖均可直接弹出改色·切样式·写笔记·删高亮浮条）
                                        val inContent = downPos.y in latestSpec.contentTopPx..(latestSpec.contentTopPx + latestSpec.contentHeightPx)
                                        val tapCharOff = if (inContent && latestOnTapExistingHighlight != null) {
                                            latestLayoutEngine?.hitTestCharOffset(latestCurrent, downPos.x, downPos.y, latestSpec)
                                        } else null
                                        val consumedByHighlight = tapCharOff != null &&
                                            latestOnTapExistingHighlight?.invoke(latestCurrent.chapterIndex, tapCharOff, downPos.x, downPos.y) == true
                                        if (!consumedByHighlight) {
                                            val relX = (downPos.x / widthPx).coerceIn(0f, 1f)
                                            val relY = (downPos.y / heightPx).coerceIn(0f, 1f)
                                            val action = com.luminaread.app.ui.reader.TapZoneGridCodec.resolveAction(relX, relY, latestSpec.config)
                                            when (action) {
                                                com.luminaread.app.data.prefs.TapZoneAction.PREV_PAGE -> triggerTurn(forward = false, startY = downPos.y)
                                                com.luminaread.app.data.prefs.TapZoneAction.NEXT_PAGE -> triggerTurn(forward = true, startY = downPos.y)
                                                com.luminaread.app.data.prefs.TapZoneAction.TOGGLE_MENU -> latestOnCenter()
                                                com.luminaread.app.data.prefs.TapZoneAction.NONE -> Unit
                                                else -> latestOnTapZoneAction?.invoke(action) ?: latestOnCenter()
                                            }
                                        }
                                    }
                                }
                            }

                            DragAxis.VERTICAL_GUIDE, DragAxis.PINCH, DragAxis.SELECT_DRAG, DragAxis.HANDLE_START, DragAxis.HANDLE_END, DragAxis.STYLUS_HIGHLIGHT, DragAxis.STYLUS_ERASE -> Unit

                            DragAxis.HORIZONTAL -> {
                                val velocityX = velocityTracker.calculateVelocity().x
                                val hasTarget = if (localForward) latestNext != null else latestPrev != null
                                val curProgress = visualProgress
                                val commit = shouldCommitPageTurn(
                                    progress = curProgress,
                                    velocityPxPerSec = velocityX,
                                    widthPx = widthPx,
                                    isForward = localForward,
                                    hasTarget = hasTarget
                                )

                                if (latestEffect == PageTurnEffect.NONE || latestSpec.config.eInkFastMode) {
                                    if (commit) promoteAndCommit(localForward) else visualProgress = 0f
                                } else if (commit) {
                                    val curSpec = latestSpec
                                    val readyTarget = (if (localForward) nextBmp else prevBmp)?.takeIf {
                                        !it.isRecycled && it.width == curSpec.widthPx && it.height == curSpec.heightPx
                                    }
                                    val (dur, slope) = resolveReleasePhysics(
                                        from = curProgress,
                                        to = 1f,
                                        velocityPxPerSec = velocityX,
                                        widthPx = widthPx,
                                        isForward = localForward,
                                        effect = latestEffect
                                    )
                                    if (readyTarget != null) {
                                        animateTo(
                                            from = curProgress,
                                            to = 1f,
                                            durationMs = dur,
                                            commitOnEnd = true,
                                            forward = localForward,
                                            hermiteSlope = slope,
                                            initialDragBlend = curlDragBlend
                                        )
                                    } else {
                                        // 拖拽松手时目标页尚未渲染完毕：急补就绪后再平滑接续剩余过渡动画，彻底杜绝无特效硬切
                                        animJob?.cancel()
                                        pendingCommitDirection = localForward
                                        isForward = localForward
                                        val releaseDragBlend = curlDragBlend
                                        animJob = scope.launch {
                                            val prepared = ensureNeighborBitmapReady(localForward)
                                            if (prepared == null || prepared.isRecycled) {
                                                animJob = null
                                                curlDragBlend = 0f
                                                promoteAndCommit(localForward)
                                                return@launch
                                            }
                                            val startNanos = withFrameNanos { it }
                                            val durationNanos = dur.toLong() * 1_000_000L
                                            var done = false
                                            while (!done) {
                                                val frameNanos = withFrameNanos { it }
                                                val rawT = ((frameNanos - startNanos).toFloat() / durationNanos.toFloat()).coerceIn(0f, 1f)
                                                val eased = evalVelocityMatchedHermite(rawT, slope)
                                                visualProgress = curProgress + (1f - curProgress) * eased
                                                curlDragBlend = releaseDragBlend * (1f - eased)
                                                if (rawT >= 1f) done = true
                                            }
                                            animJob = null
                                            curlDragBlend = 0f
                                            promoteAndCommit(localForward)
                                        }
                                    }
                                } else {
                                    val (dur, slope) = resolveReleasePhysics(
                                        from = curProgress,
                                        to = 0f,
                                        velocityPxPerSec = velocityX,
                                        widthPx = widthPx,
                                        isForward = localForward,
                                        effect = latestEffect
                                    )
                                    animateTo(
                                        from = curProgress,
                                        to = 0f,
                                        durationMs = dur,
                                        commitOnEnd = false,
                                        forward = localForward,
                                        hermiteSlope = slope,
                                        initialDragBlend = curlDragBlend
                                    )
                                }
                            }
                        }
                    }
                }
            }
    ) {
        // 仅在 DrawScope 内读取 canvasInvalidateVersion，保证原地复用 Bitmap 更新后同帧重绘且零组合期重组
        @Suppress("UNUSED_VARIABLE")
        val frameVer = canvasInvalidateVersion

        drawIntoCanvas { composeCanvas ->
            val nativeCanvas = composeCanvas.nativeCanvas
            val canvasW = size.width.toInt()
            val canvasH = size.height.toInt()
            if (size.height > 1f) canvasHeightPx = size.height
            val cBmp = currBmp

            // 尺寸变更过渡期间 1:1 原比例保留旧页（不刷全白、不拉伸文本），彻底消除分屏开合闪白
            if (cBmp == null || cBmp.isRecycled) {
                nativeCanvas.drawColor(spec.backgroundColor)
                return@drawIntoCanvas
            }
            if (cBmp.width != canvasW || cBmp.height != canvasH) {
                nativeCanvas.drawColor(spec.backgroundColor)
                nativeCanvas.drawBitmap(cBmp, 0f, 0f, null)
                return@drawIntoCanvas
            }

            val fadePrev = transitionPrevBmp
            val fadeAlpha = crossfadeAlpha.value
            if (fadePrev != null && !fadePrev.isRecycled && fadeAlpha < 0.99f && visualProgress < 0.005f) {
                nativeCanvas.drawColor(spec.backgroundColor)
                nativeCanvas.drawBitmap(fadePrev, 0f, 0f, null)
                crossfadePaint.alpha = (fadeAlpha * 255f).toInt().coerceIn(0, 255)
                nativeCanvas.drawBitmap(cBmp, 0f, 0f, crossfadePaint)
                return@drawIntoCanvas
            }

            val rawTargetBmp = if (isForward) nextBmp else prevBmp
            val safeTargetBmp = rawTargetBmp?.takeIf { !it.isRecycled && it.width == canvasW && it.height == canvasH }
            turnRenderer.drawTransition(
                canvas = nativeCanvas,
                width = size.width,
                height = size.height,
                currentBitmap = cBmp,
                targetBitmap = safeTargetBmp,
                effect = effect,
                progress = visualProgress,
                isForward = isForward,
                touchY = touchY,
                paperColor = spec.backgroundColor,
                paperTexture = spec.config.paperTexture,
                isDualColumn = currentPage.isDualColumn,
                density = spec.density,
                touchX = touchX,
                dragBlend = curlDragBlend,
                touchDownX = touchDownX,
                touchDownY = touchDownY
            )

            if (focusGuideEnabled) {
                turnRenderer.drawFocusGuide(
                    canvas = nativeCanvas,
                    width = size.width,
                    height = size.height,
                    centerYFraction = guideCenterY,
                    isDark = isDarkBg
                )
            }

            val activeAutoProgress = autoReadProgressProvider?.invoke()
            if (activeAutoProgress != null) {
                turnRenderer.drawAutoReadProgress(
                    canvas = nativeCanvas,
                    width = size.width,
                    height = size.height,
                    progress = activeAutoProgress,
                    accentColor = spec.accentColor,
                    density = spec.density
                )
            }

            // 120Hz 独立轻量选区叠层 + 左起上圆点/右止下圆点错位水滴手柄 + 触控笔实时所见即所得划线预览
            val geom = selectionGeometry
            if (geom != null && visualProgress < 0.005f && geom.rects.isNotEmpty()) {
                val rPx = 4.2f * spec.density
                if (isStylusLiveHighlight && latestStylusPreviewColorInt != null) {
                    val penColor = latestStylusPreviewColorInt!!
                    val style = latestStylusPreviewStyle
                    when {
                        style.equals("WAVY", ignoreCase = true) -> {
                            selOverlayPaint.style = android.graphics.Paint.Style.STROKE
                            selOverlayPaint.strokeCap = android.graphics.Paint.Cap.ROUND
                            selOverlayPaint.strokeJoin = android.graphics.Paint.Join.ROUND
                            selOverlayPaint.strokeWidth = (1.7f * spec.density).coerceAtLeast(1.5f)
                            selOverlayPaint.color = penColor
                            for (rect in geom.rects) {
                                val baseY = rect.bottom + 1.5f * spec.density
                                val segs = EditorialOverlayGeometry.buildWavyQuadSegments(rect.left, rect.right, baseY, spec.density)
                                if (segs.isNotEmpty()) {
                                    stylusWavyPath.reset()
                                    stylusWavyPath.moveTo(rect.left, baseY)
                                    for (seg in segs) stylusWavyPath.quadTo(seg.ctrlX, seg.ctrlY, seg.endX, seg.endY)
                                    nativeCanvas.drawPath(stylusWavyPath, selOverlayPaint)
                                }
                            }
                            selOverlayPaint.style = android.graphics.Paint.Style.FILL
                        }
                        style.equals("UNDERLINE", ignoreCase = true) -> {
                            selOverlayPaint.style = android.graphics.Paint.Style.STROKE
                            selOverlayPaint.strokeCap = android.graphics.Paint.Cap.ROUND
                            selOverlayPaint.strokeWidth = (1.9f * spec.density).coerceAtLeast(1.6f)
                            selOverlayPaint.color = penColor
                            for (rect in geom.rects) {
                                val lineY = rect.bottom + 1.4f * spec.density
                                nativeCanvas.drawLine(rect.left, lineY, rect.right, lineY, selOverlayPaint)
                            }
                            selOverlayPaint.style = android.graphics.Paint.Style.FILL
                        }
                        else -> {
                            selOverlayPaint.style = android.graphics.Paint.Style.FILL
                            selOverlayPaint.color = penColor
                            for (rect in geom.rects) {
                                nativeCanvas.drawRoundRect(rect, rPx, rPx, selOverlayPaint)
                            }
                        }
                    }
                } else {
                    selOverlayPaint.style = android.graphics.Paint.Style.FILL
                    val alpha = if (isDarkBg) 96 else 72
                    selOverlayPaint.color = (spec.accentColor and 0x00FFFFFF) or (alpha shl 24)
                    for (rect in geom.rects) {
                        nativeCanvas.drawRoundRect(rect, rPx, rPx, selOverlayPaint)
                    }
                }

                // 触控笔正在直划过程中不显示水滴手柄保持纯净笔触；松手或手指选字时绘制「左起上圆点 + 右止下圆点」错位竖标
                if (!isStylusLiveHighlight) {
                    val stemW = 2.4f * spec.density
                    val dotR = 8.6f * spec.density
                    val innerR = 3.2f * spec.density
                    val shadowOffset = 1.4f * spec.density
                    val firstRect = geom.rects.first()
                    val lastRect = geom.rects.last()
                    // 左起上圆点：圆头在首行左上方，竖标贯穿首行字身
                    val startX = geom.startTopHandle?.x ?: firstRect.left
                    val startCy = firstRect.top - dotR * 0.85f
                    nativeCanvas.drawCircle(startX, startCy + shadowOffset, dotR + 0.8f * spec.density, selHandleShadowPaint)
                    selHandlePaint.color = spec.accentColor
                    nativeCanvas.drawRoundRect(
                        startX - stemW / 2f,
                        startCy,
                        startX + stemW / 2f,
                        firstRect.bottom + 1.2f * spec.density,
                        stemW * 0.5f,
                        stemW * 0.5f,
                        selHandlePaint
                    )
                    nativeCanvas.drawCircle(startX, startCy, dotR, selHandlePaint)
                    selHandlePaint.color = android.graphics.Color.WHITE
                    nativeCanvas.drawCircle(startX, startCy, innerR, selHandlePaint)

                    // 右止下圆点：圆头在末行右下方，与左上圆点上下错开绝不打架
                    val endX = geom.endHandle?.x ?: lastRect.right
                    val endCy = lastRect.bottom + dotR * 0.85f
                    nativeCanvas.drawCircle(endX, endCy + shadowOffset, dotR + 0.8f * spec.density, selHandleShadowPaint)
                    selHandlePaint.color = spec.accentColor
                    nativeCanvas.drawRoundRect(
                        endX - stemW / 2f,
                        lastRect.top - 1.2f * spec.density,
                        endX + stemW / 2f,
                        endCy,
                        stemW * 0.5f,
                        stemW * 0.5f,
                        selHandlePaint
                    )
                    nativeCanvas.drawCircle(endX, endCy, dotR, selHandlePaint)
                    selHandlePaint.color = android.graphics.Color.WHITE
                    nativeCanvas.drawCircle(endX, endCy, innerR, selHandlePaint)
                }
            }

            // 触控笔悬停极克制柔光准星（仅笔尖悬停在正文区上方时出现，零打扰）
            val hoverPos = stylusHoverPos
            if (hoverPos != null && visualProgress < 0.005f && spec.config.stylusHoverPreviewEnabled) {
                val outerR = 7.5f * spec.density
                val coreR = 2.4f * spec.density
                hoverRingPaint.color = (spec.accentColor and 0x00FFFFFF) or ((if (isDarkBg) 138 else 112) shl 24)
                hoverRingPaint.strokeWidth = 1.4f * spec.density
                nativeCanvas.drawCircle(hoverPos.x, hoverPos.y, outerR, hoverRingPaint)
                selHandlePaint.color = (spec.accentColor and 0x00FFFFFF) or ((if (isDarkBg) 215 else 190) shl 24)
                nativeCanvas.drawCircle(hoverPos.x, hoverPos.y, coreR, selHandlePaint)
            }

            // 手指拖选 / 拖动水滴时的 1.6x 液态玻璃局部放大镜（同步叠绘实时选区高亮 + 精确边界竖标，一眼看清选中位置）
            val focus = loupeFocusPos
            if (focus != null && visualProgress < 0.005f && !cBmp.isRecycled) {
                val zoom = 1.6f
                val loupeW = 156f * spec.density
                val loupeH = 58f * spec.density
                val loupeR = loupeH * 0.5f
                val margin = 10f * spec.density

                // 放大镜采样中心优先吸附当前拖拽的真实选区端点（左起边界或右止边界），防文字与准星错半格
                val activeEdgePoint: Pair<Float, Float>? = geom?.rects?.takeIf { it.isNotEmpty() }?.let { rects ->
                    when (loupeActiveEnd) {
                        0 -> rects.first().let { it.left to it.centerY() }
                        1 -> rects.last().let { it.right to it.centerY() }
                        else -> null
                    }
                }
                val sampleFocusX = activeEdgePoint?.first ?: focus.x
                val sampleFocusY = activeEdgePoint?.second ?: focus.y

                val lx = (sampleFocusX - loupeW * 0.5f).coerceIn(margin, (size.width - loupeW - margin).coerceAtLeast(margin))
                val aboveY = focus.y - loupeH - 52f * spec.density
                val ly = if (aboveY >= margin) {
                    aboveY
                } else {
                    (focus.y + 44f * spec.density).coerceAtMost((size.height - loupeH - margin).coerceAtLeast(margin))
                }
                loupeDstRect.set(lx, ly, lx + loupeW, ly + loupeH)

                val sampleHalfW = (loupeW / (2f * zoom)).roundToInt().coerceAtLeast(8)
                val sampleHalfH = (loupeH / (2f * zoom)).roundToInt().coerceAtLeast(8)
                val cx = sampleFocusX.roundToInt().coerceIn(sampleHalfW, (cBmp.width - sampleHalfW).coerceAtLeast(sampleHalfW))
                val cy = sampleFocusY.roundToInt().coerceIn(sampleHalfH, (cBmp.height - sampleHalfH).coerceAtLeast(sampleHalfH))
                loupeSrcRect.set(
                    (cx - sampleHalfW).coerceAtLeast(0),
                    (cy - sampleHalfH).coerceAtLeast(0),
                    (cx + sampleHalfW).coerceAtMost(cBmp.width),
                    (cy + sampleHalfH).coerceAtMost(cBmp.height)
                )

                val srcW = loupeSrcRect.width().toFloat().coerceAtLeast(1f)
                val srcH = loupeSrcRect.height().toFloat().coerceAtLeast(1f)
                val mapScaleX = loupeDstRect.width() / srcW
                val mapScaleY = loupeDstRect.height() / srcH

                // 外柔影层
                loupeShadowPaint.color = android.graphics.Color.argb(if (isDarkBg) 96 else 44, 0, 0, 0)
                nativeCanvas.drawRoundRect(
                    loupeDstRect.left - 1f * spec.density,
                    loupeDstRect.top + 3.5f * spec.density,
                    loupeDstRect.right + 1f * spec.density,
                    loupeDstRect.bottom + 5.5f * spec.density,
                    loupeR,
                    loupeR,
                    loupeShadowPaint
                )

                // 裁剪并 1.6x 渲染局部书页 + 等比映射的实时选区高亮 + 精确边界定位竖标
                nativeCanvas.save()
                loupeClipPath.reset()
                loupeClipPath.addRoundRect(loupeDstRect, loupeR, loupeR, android.graphics.Path.Direction.CW)
                nativeCanvas.clipPath(loupeClipPath)
                nativeCanvas.drawColor(spec.backgroundColor)
                nativeCanvas.drawBitmap(cBmp, loupeSrcRect, loupeDstRect, null)

                // 同步叠绘 1.6x 选区高亮块，让用户在放大镜内一眼看清选中范围
                if (geom != null && geom.rects.isNotEmpty()) {
                    selOverlayPaint.style = android.graphics.Paint.Style.FILL
                    val loupeSelAlpha = if (isDarkBg) 118 else 92
                    selOverlayPaint.color = (spec.accentColor and 0x00FFFFFF) or (loupeSelAlpha shl 24)
                    val mappedR = 4.2f * spec.density * zoom
                    for (rect in geom.rects) {
                        if (rect.right < loupeSrcRect.left || rect.left > loupeSrcRect.right ||
                            rect.bottom < loupeSrcRect.top || rect.top > loupeSrcRect.bottom
                        ) {
                            continue
                        }
                        loupeMappedRect.set(
                            loupeDstRect.left + (rect.left - loupeSrcRect.left) * mapScaleX,
                            loupeDstRect.top + (rect.top - loupeSrcRect.top) * mapScaleY,
                            loupeDstRect.left + (rect.right - loupeSrcRect.left) * mapScaleX,
                            loupeDstRect.top + (rect.bottom - loupeSrcRect.top) * mapScaleY
                        )
                        nativeCanvas.drawRoundRect(loupeMappedRect, mappedR, mappedR, selOverlayPaint)
                    }
                }

                // 精确仿射映射边界竖标（即使手指贴近屏幕最左/最右边缘也零偏移，直指真实字符分界）
                val reticleX = (loupeDstRect.left + (sampleFocusX - loupeSrcRect.left) * mapScaleX)
                    .coerceIn(loupeDstRect.left + 6f * spec.density, loupeDstRect.right - 6f * spec.density)
                val activeRect = geom?.rects?.takeIf { it.isNotEmpty() }?.let { rects ->
                    when (loupeActiveEnd) {
                        0 -> rects.first()
                        1 -> rects.last()
                        else -> null
                    }
                }
                val stemTop = activeRect?.let {
                    (loupeDstRect.top + (it.top - loupeSrcRect.top) * mapScaleY).coerceIn(loupeDstRect.top + 6f * spec.density, loupeDstRect.bottom - 14f * spec.density)
                } ?: (loupeDstRect.top + 8f * spec.density)
                val stemBottom = activeRect?.let {
                    (loupeDstRect.top + (it.bottom - loupeSrcRect.top) * mapScaleY).coerceIn(stemTop + 8f * spec.density, loupeDstRect.bottom - 6f * spec.density)
                } ?: (loupeDstRect.bottom - 8f * spec.density)
                val stemHalfW = 1.15f * spec.density
                selHandlePaint.color = (spec.accentColor and 0x00FFFFFF) or (235 shl 24)
                nativeCanvas.drawRoundRect(
                    reticleX - stemHalfW,
                    stemTop,
                    reticleX + stemHalfW,
                    stemBottom,
                    stemHalfW,
                    stemHalfW,
                    selHandlePaint
                )
                // 在当前活跃边界端（左起顶部 / 右止底部）加一枚精致定位小圆帽，清晰标示选区起止方向
                val capR = 3.2f * spec.density
                val capY = if (loupeActiveEnd == 0) stemTop else stemBottom
                nativeCanvas.drawCircle(reticleX, capY, capR, selHandlePaint)
                nativeCanvas.restore()

                // 液态玻璃亮边描框
                loupeBorderPaint.strokeWidth = 1.6f * spec.density
                loupeBorderPaint.color = if (isDarkBg) {
                    android.graphics.Color.argb(150, 255, 255, 255)
                } else {
                    android.graphics.Color.argb(215, 255, 255, 255)
                }
                nativeCanvas.drawRoundRect(loupeDstRect, loupeR, loupeR, loupeBorderPaint)
                loupeBorderPaint.strokeWidth = 0.8f * spec.density
                loupeBorderPaint.color = (spec.accentColor and 0x00FFFFFF) or (115 shl 24)
                nativeCanvas.drawRoundRect(loupeDstRect, loupeR, loupeR, loupeBorderPaint)
            }
        }
    }
}
