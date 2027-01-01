package com.luminaread.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import com.luminaread.app.ui.glass.luminaShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asComposeColorFilter
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.luminaread.app.core.model.BlockAlign
import com.luminaread.app.core.model.ChapterBlock
import com.luminaread.app.core.model.ChapterContent
import com.luminaread.app.core.model.SpanType
import com.luminaread.app.core.model.TextSelectionRange
import com.luminaread.app.core.reader.PageLayoutEngine
import com.luminaread.app.core.reader.PaperTextureHelper
import com.luminaread.app.core.reader.SelectionAndStylusPolicy
import com.luminaread.app.core.reader.SelectionBoundsBox
import com.luminaread.app.core.reader.StylusPointerIntent
import com.luminaread.app.data.db.HighlightEntity
import com.luminaread.app.data.prefs.CustomFontEntry
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.theme.FontCatalog
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberAsyncFontFamily
import com.luminaread.app.ui.theme.ReaderThemes
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private data class ScrollBlockItem(
    val key: String,
    val chapterIndex: Int,
    val charOffset: Int,
    val block: ChapterBlock,
    val chapterTitle: String? = null
)

/**
 * 120Hz 滚动阅读内容区：
 * - 通过 `snapshotFlow` 监听滚动进度，避免组合期读取 `firstVisibleItemIndex` / `isScrollInProgress` 触发整树重组；
 * - 外层 `remember(highlights) { highlights.groupBy { it.chapterIndex } }` 消除每段 O(N) 过滤；
 * - `LazyColumn.items` 补齐 `contentType = { it.block::class }` 提升子项复用率。
 */
@Composable
internal fun ScrolledReaderContent(
    chapters: List<ChapterContent>,
    currentChapterIndex: Int,
    currentCharOffset: Int,
    scrollJumpNonce: Long = 0L,
    scrollPageRequest: Pair<Long, Boolean>? = null,
    config: ReaderConfig,
    customFonts: List<CustomFontEntry>,
    highlights: List<HighlightEntity>,
    selection: TextSelectionRange? = null,
    ttsHighlightRange: IntRange? = null,
    ttsTapToJumpEnabled: Boolean = false,
    isAutoReading: Boolean = false,
    autoReadPaused: Boolean = false,
    onTapCharOffsetForTts: ((Int) -> Unit)? = null,
    marginHorizontalDp: Float,
    onResolveImage: (String) -> File?,
    onImageClick: ((File) -> Unit)? = null,
    onCenterTap: () -> Unit,
    onLongPressText: (TextSelectionRange, Float, Float, SelectionBoundsBox?) -> Unit,
    onStylusCommitText: ((TextSelectionRange, Float, Float, SelectionBoundsBox?) -> Unit)? = null,
    onTapExistingHighlight: ((HighlightEntity, Float, Float, SelectionBoundsBox?) -> Unit)? = null,
    onStylusEraseHighlightAtOffset: ((Int, Int) -> Boolean)? = null,
    onSelectionDraggingChanged: ((Boolean) -> Unit)? = null,
    onReachEnd: () -> Unit,
    onScrollChapterChanged: (chapterIndex: Int, charOffset: Int) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val viewportOriginHolder = remember { object { var origin: Offset = Offset.Zero } }
    val fontOption = remember(config.fontId, customFonts) {
        FontCatalog.findFont(context, config.fontId, customFonts)
    }
    val fontFamily = rememberAsyncFontFamily(fontOption)
    val imgColorFilter: ColorFilter? = remember(palette.isDark, config.softenImagesInDarkMode) {
        PaperTextureHelper.imageColorFilter(palette.isDark, config.softenImagesInDarkMode)?.asComposeColorFilter()
    }
    val highlightsByChapter = remember(highlights) {
        highlights.groupBy { it.chapterIndex }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 4
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onReachEnd()
    }

    // 平坦化章节块并严格与 PageLayoutEngine 同步计算章内字符偏移，避免重复标题与翻页/滚动互切高亮错位
    val items = remember(chapters) {
        chapters.flatMap { ch ->
            val out = mutableListOf<ScrollBlockItem>()
            var offset = 0
            val alreadyHasLeadingHeading = ch.blocks.firstOrNull() is ChapterBlock.Heading
            if (!alreadyHasLeadingHeading && ch.title.isNotBlank()) {
                out.add(
                    ScrollBlockItem(
                        key = "hdr_${ch.chapterIndex}",
                        chapterIndex = ch.chapterIndex,
                        charOffset = 0,
                        block = ChapterBlock.Heading(level = 1, text = ch.title),
                        chapterTitle = ch.title
                    )
                )
            }
            ch.blocks.forEachIndexed { idx, block ->
                val advance = when (block) {
                    is ChapterBlock.Paragraph -> block.text.length + 1
                    is ChapterBlock.Heading -> block.text.length + 1
                    is ChapterBlock.BlockQuote -> block.text.length + 1
                    is ChapterBlock.ListItem -> block.marker.length + 1 + block.text.length + 1
                    is ChapterBlock.CodeBlock -> block.code.length + 1
                    is ChapterBlock.Divider -> 1
                    else -> 0
                }
                out.add(ScrollBlockItem("b_${ch.chapterIndex}_$idx", ch.chapterIndex, offset, block))
                offset += advance
            }
            out
        }
    }

    var lastHandledJumpNonce by remember { mutableStateOf(-1L) }
    var isFingerTouching by remember { mutableStateOf(false) }
    LaunchedEffect(scrollJumpNonce, items, currentChapterIndex, currentCharOffset) {
        if (items.isNotEmpty() && lastHandledJumpNonce != scrollJumpNonce) {
            val targetIdx = items.indexOfFirst {
                it.chapterIndex == currentChapterIndex && it.charOffset >= currentCharOffset
            }.takeIf { it >= 0 }
                ?: items.indexOfLast {
                    it.chapterIndex == currentChapterIndex && it.charOffset <= currentCharOffset
                }.takeIf { it >= 0 }
                ?: items.indexOfFirst { it.chapterIndex == currentChapterIndex }
                .takeIf { it >= 0 }
                ?: 0
            listState.scrollToItem(targetIdx)
            lastHandledJumpNonce = scrollJumpNonce
        }
    }

    // 滚动模式接入音量键 / 侧键翻屏（按可视区 85% 平滑滚动）
    LaunchedEffect(scrollPageRequest?.first) {
        val req = scrollPageRequest ?: return@LaunchedEffect
        val viewportH = listState.layoutInfo.viewportSize.height.toFloat().coerceAtLeast(320f)
        val delta = viewportH * 0.85f * if (req.second) 1f else -1f
        runCatching { listState.animateScrollBy(delta) }
    }

    val latestItems by rememberUpdatedState(items)
    val latestJumpReady by rememberUpdatedState(lastHandledJumpNonce >= 0L)
    val latestOnScrollChapterChanged by rememberUpdatedState(onScrollChapterChanged)
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { firstVisibleIdx ->
                if (!latestJumpReady) return@collect
                val current = latestItems.getOrNull(firstVisibleIdx) ?: return@collect
                latestOnScrollChapterChanged(current.chapterIndex, current.charOffset)
            }
    }

    // 滚动模式 120Hz 连续像素平滑自动滚屏（手指按压/弹窗/切后台自动挂起，松手无缝续滚）
    val densityPx = LocalDensity.current.density
    val latestAutoReadPaused by rememberUpdatedState(autoReadPaused)
    LaunchedEffect(isAutoReading, config.autoReadSpeedWpm, config.fontSizeSp) {
        if (!isAutoReading) return@LaunchedEffect
        var lastNanos = withFrameNanos { it }
        while (isAutoReading) {
            val now = withFrameNanos { it }
            val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNanos = now
            if (latestAutoReadPaused || isFingerTouching || listState.isScrollInProgress) {
                continue
            }
            // 按阅读速度（150..1200 字/分）换算平滑滚屏像素速率
            val pxPerSec = (config.autoReadSpeedWpm.coerceIn(150, 1200) / 360f) * 34f * densityPx
            val delta = pxPerSec * dtSec
            if (delta > 0.01f) {
                runCatching {
                    listState.dispatchRawDelta(delta)
                }
            }
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(
            start = marginHorizontalDp.dp,
            end = marginHorizontalDp.dp,
            top = config.marginTopDp.dp,
            bottom = config.marginBottomDp.dp + 48.dp
        ),
        verticalArrangement = Arrangement.spacedBy((config.fontSizeSp * config.paragraphSpacingEm).dp),
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                if (coords.isAttached) viewportOriginHolder.origin = coords.positionInWindow()
            }
            .background(palette.background)
            .drawBehind {
                PaperTextureHelper.drawPaperTexture(
                    canvas = drawContext.canvas.nativeCanvas,
                    width = size.width.roundToInt(),
                    height = size.height.roundToInt(),
                    textureType = config.paperTexture,
                    strength = config.paperTextureIntensity,
                    isDark = palette.isDark
                )
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        isFingerTouching = ev.changes.any { it.pressed }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onCenterTap() })
            }
    ) {
        items(
            items = items,
            key = { it.key },
            contentType = { it.block::class }
        ) { item ->
            val block = item.block
            when (block) {
                is ChapterBlock.Heading -> {
                    Text(
                        text = block.text,
                        fontFamily = fontFamily,
                        fontSize = (config.fontSizeSp * (if (block.level <= 1) 1.38f else 1.2f)).sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        lineHeight = (config.fontSizeSp * 1.6f).sp,
                        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp)
                    )
                }

                is ChapterBlock.Paragraph -> {
                    val indentEm = block.indentEm ?: config.firstLineIndentEm
                    val indentCount = if (indentEm > 0.1f && !block.isFirstInSection) {
                        indentEm.roundToInt().coerceIn(1, 4)
                    } else 0
                    val indent = if (indentCount > 0) "\u3000".repeat(indentCount) else ""
                    val fullText = indent + block.text
                    val chapterHls = highlightsByChapter[item.chapterIndex].orEmpty()
                    val annotated = remember(
                        fullText,
                        block.spans,
                        chapterHls,
                        item.charOffset,
                        selection,
                        ttsHighlightRange,
                        palette.isDark,
                        palette.accent
                    ) {
                        buildAnnotatedString {
                            append(fullText)
                            val base = indent.length
                            block.spans.forEach { sp ->
                                val s = (base + sp.start).coerceIn(0, length)
                                val e = (base + sp.end).coerceIn(s, length)
                                if (s < e) {
                                    when (sp.type) {
                                        SpanType.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s, e)
                                        SpanType.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s, e)
                                        SpanType.UNDERLINE -> addStyle(SpanStyle(textDecoration = TextDecoration.Underline), s, e)
                                        SpanType.STRIKETHROUGH -> addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), s, e)
                                        else -> Unit
                                    }
                                }
                            }
                            chapterHls.forEach { hl ->
                                val hs = (hl.startOffset - item.charOffset + base).coerceIn(0, length)
                                val he = (hl.endOffset - item.charOffset + base).coerceIn(hs, length)
                                if (hs < he) {
                                    if (hl.style.equals("UNDERLINE", ignoreCase = true) || hl.style.equals("WAVY", ignoreCase = true)) {
                                        val stroke = ReaderThemes.highlightStrokeFor(hl.colorHex, palette.isDark)
                                        addStyle(
                                            SpanStyle(
                                                textDecoration = TextDecoration.Underline,
                                                background = stroke.copy(alpha = if (palette.isDark) 0.14f else 0.10f)
                                            ),
                                            hs,
                                            he
                                        )
                                    } else {
                                        val c = ReaderThemes.highlightFillFor(hl.colorHex, palette.isDark)
                                        addStyle(SpanStyle(background = c), hs, he)
                                    }
                                }
                            }
                            if (selection != null && selection.chapterIndex == item.chapterIndex) {
                                val ss = (selection.startOffset - item.charOffset + base).coerceIn(0, length)
                                val se = (selection.endOffset - item.charOffset + base).coerceIn(ss, length)
                                if (ss < se) {
                                    addStyle(SpanStyle(background = palette.accent.copy(alpha = 0.34f)), ss, se)
                                }
                            }
                            if (ttsHighlightRange != null && !ttsHighlightRange.isEmpty() && item.chapterIndex == currentChapterIndex) {
                                val ts = (ttsHighlightRange.first - item.charOffset + base).coerceIn(0, length)
                                val te = (ttsHighlightRange.last + 1 - item.charOffset + base).coerceIn(ts, length)
                                if (ts < te) {
                                    addStyle(
                                        SpanStyle(
                                            background = palette.accent.copy(alpha = 0.18f),
                                            textDecoration = TextDecoration.Underline
                                        ),
                                        ts,
                                        te
                                    )
                                }
                            }
                        }
                    }
                    var textLayoutResult by remember(item.key) { mutableStateOf<TextLayoutResult?>(null) }
                    val itemOriginHolder = remember(item.key) { object { var origin: Offset = Offset.Zero } }
                    val latestChapterHls by rememberUpdatedState(chapterHls)
                    val latestConfig by rememberUpdatedState(config)
                    val latestSelection by rememberUpdatedState(selection)
                    fun buildBoundsForLocalRange(tl: TextLayoutResult, localStart: Int, localEnd: Int): SelectionBoundsBox? {
                        val s = (localStart + indent.length).coerceIn(0, fullText.length)
                        val e = (localEnd + indent.length).coerceIn(s, fullText.length)
                        if (e <= s) return null
                        val relOffset = itemOriginHolder.origin - viewportOriginHolder.origin
                        val startLine = tl.getLineForOffset(s)
                        val endLine = tl.getLineForOffset((e - 1).coerceAtLeast(s))
                        val rects = mutableListOf<android.graphics.RectF>()
                        for (ln in startLine..endLine) {
                            val ls = if (ln == startLine) s else tl.getLineStart(ln)
                            val lineVisibleEnd = tl.getLineEnd(ln, visibleEnd = true)
                            val le = if (ln == endLine) e else lineVisibleEnd
                            val bStart = tl.getHorizontalPosition(ls, usePrimaryDirection = true)
                            val bEnd = if (ln == endLine && le < lineVisibleEnd) {
                                tl.getHorizontalPosition(le, usePrimaryDirection = true)
                            } else {
                                tl.getLineRight(ln)
                            }
                            val left = relOffset.x + min(bStart, bEnd)
                            val right = relOffset.x + max(bStart, bEnd).coerceAtLeast(min(bStart, bEnd) + 4f)
                            val top = relOffset.y + tl.getLineTop(ln)
                            val bottom = relOffset.y + tl.getLineBottom(ln)
                            rects.add(android.graphics.RectF(left, top, right, bottom))
                        }
                        return SelectionAndStylusPolicy.aggregateSelectionBounds(rects)
                    }

                    Text(
                        text = annotated,
                        fontFamily = fontFamily,
                        fontSize = config.fontSizeSp.sp,
                        lineHeight = (config.fontSizeSp * config.lineHeightMultiplier).sp,
                        letterSpacing = config.letterSpacingEm.sp,
                        color = palette.textPrimary,
                        textAlign = if (config.justifyText && block.align == BlockAlign.JUSTIFY) TextAlign.Justify else TextAlign.Start,
                        onTextLayout = { textLayoutResult = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coords ->
                                if (coords.isAttached) itemOriginHolder.origin = coords.positionInWindow()
                            }
                            .pointerInput(item.key, block.text, ttsTapToJumpEnabled) {
                                val touchSlop = viewConfiguration.touchSlop
                                val longPressMs = viewConfiguration.longPressTimeoutMillis
                                awaitPointerEventScope {
                                    while (true) {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val tl = textLayoutResult
                                        if (tl == null || block.text.isEmpty()) continue
                                        val isStylus = down.type == PointerType.Stylus
                                        val isEraser = down.type == PointerType.Eraser
                                        val buttons = currentEvent.buttons
                                        val penBtnHeld = buttons.isSecondaryPressed || buttons.isTertiaryPressed
                                        val stylusIntent = SelectionAndStylusPolicy.resolveStylusIntent(
                                            isStylus = isStylus,
                                            isEraser = isEraser,
                                            isStylusButtonPressed = penBtnHeld,
                                            stylusDirectHighlightEnabled = latestConfig.stylusDirectHighlightEnabled
                                        )

                                        val downIdx = (tl.getOffsetForPosition(down.position) - indent.length)
                                            .coerceIn(0, block.text.lastIndex)
                                        var draggingSelect = false
                                        var stylusSelecting = false
                                        var stylusErasing = stylusIntent == StylusPointerIntent.ERASE_HIGHLIGHT
                                        var moved = false
                                        var anchorLocal = downIdx
                                        var lastLocal = downIdx
                                        var lastPos = down.position

                                        if (stylusErasing) {
                                            down.consume()
                                            if (onStylusEraseHighlightAtOffset?.invoke(item.chapterIndex, item.charOffset + downIdx) == true &&
                                                latestConfig.hapticsEnabled
                                            ) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }

                                        val lpJob = if (!isStylus && !isEraser) {
                                            scope.launch {
                                                delay(longPressMs)
                                                if (!moved) {
                                                    draggingSelect = true
                                                    onSelectionDraggingChanged?.invoke(true)
                                                    if (latestConfig.hapticsEnabled) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    }
                                                    val (ws, we) = PageLayoutEngine.expandWordBoundaryPure(block.text, downIdx)
                                                    anchorLocal = ws
                                                    lastLocal = we
                                                    val picked = block.text.substring(ws, we).trim()
                                                    if (picked.isNotEmpty()) {
                                                        val rel = itemOriginHolder.origin - viewportOriginHolder.origin
                                                        val bounds = buildBoundsForLocalRange(tl, ws, we)
                                                        onLongPressText(
                                                            TextSelectionRange(
                                                                chapterIndex = item.chapterIndex,
                                                                startOffset = item.charOffset + ws,
                                                                endOffset = item.charOffset + we,
                                                                selectedText = picked
                                                            ),
                                                            rel.x + down.position.x,
                                                            rel.y + down.position.y,
                                                            bounds
                                                        )
                                                    }
                                                }
                                            }
                                        } else null

                                        var done = false
                                        var upChange: androidx.compose.ui.input.pointer.PointerInputChange? = null
                                        while (!done) {
                                            val ev = awaitPointerEvent()
                                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!ch.pressed) {
                                                done = true
                                                upChange = ch
                                                if (draggingSelect || stylusSelecting || stylusErasing) ch.consume()
                                                break
                                            }
                                            val dist = hypot(ch.position.x - down.position.x, ch.position.y - down.position.y)
                                            if (stylusErasing) {
                                                ch.consume()
                                                val idx = (tl.getOffsetForPosition(ch.position) - indent.length)
                                                    .coerceIn(0, block.text.lastIndex)
                                                if (onStylusEraseHighlightAtOffset?.invoke(item.chapterIndex, item.charOffset + idx) == true &&
                                                    latestConfig.hapticsEnabled
                                                ) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                                continue
                                            }
                                            if (stylusIntent == StylusPointerIntent.DIRECT_HIGHLIGHT && !stylusSelecting && dist >= touchSlop * 0.45f) {
                                                stylusSelecting = true
                                                onSelectionDraggingChanged?.invoke(true)
                                            }
                                            if (stylusSelecting || draggingSelect) {
                                                ch.consume()
                                                val curIdx = (tl.getOffsetForPosition(ch.position) - indent.length)
                                                    .coerceIn(0, block.text.length)
                                                if (curIdx != lastLocal && curIdx != anchorLocal) {
                                                    lastLocal = curIdx
                                                    lastPos = ch.position
                                                    val s = min(anchorLocal, curIdx).coerceIn(0, block.text.length)
                                                    val e = max(anchorLocal, curIdx).coerceIn(s, block.text.length)
                                                    val picked = block.text.substring(s, e).trim()
                                                    if (picked.isNotEmpty()) {
                                                        if (draggingSelect && latestConfig.hapticsEnabled) {
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                        val rel = itemOriginHolder.origin - viewportOriginHolder.origin
                                                        val bounds = buildBoundsForLocalRange(tl, s, e)
                                                        onLongPressText(
                                                            TextSelectionRange(
                                                                chapterIndex = item.chapterIndex,
                                                                startOffset = item.charOffset + s,
                                                                endOffset = item.charOffset + e,
                                                                selectedText = picked
                                                            ),
                                                            rel.x + ch.position.x,
                                                            rel.y + ch.position.y,
                                                            bounds
                                                        )
                                                    }
                                                }
                                            } else if (dist > touchSlop * 0.65f) {
                                                moved = true
                                                lpJob?.cancel()
                                            }
                                        }
                                        lpJob?.cancel()

                                        if (stylusErasing) continue
                                        if (stylusSelecting) {
                                            onSelectionDraggingChanged?.invoke(false)
                                            val s = min(anchorLocal, lastLocal).coerceIn(0, block.text.length)
                                            val e = max(anchorLocal, lastLocal).coerceIn(s, block.text.length)
                                            val picked = block.text.substring(s, e).trim()
                                            if (picked.isNotEmpty() && onStylusCommitText != null) {
                                                val rel = itemOriginHolder.origin - viewportOriginHolder.origin
                                                val bounds = buildBoundsForLocalRange(tl, s, e)
                                                onStylusCommitText.invoke(
                                                    TextSelectionRange(
                                                        chapterIndex = item.chapterIndex,
                                                        startOffset = item.charOffset + s,
                                                        endOffset = item.charOffset + e,
                                                        selectedText = picked
                                                    ),
                                                    rel.x + lastPos.x,
                                                    rel.y + lastPos.y,
                                                    bounds
                                                )
                                            }
                                            continue
                                        }
                                        if (draggingSelect) {
                                            onSelectionDraggingChanged?.invoke(false)
                                            continue
                                        }
                                        if (!moved) {
                                            // 消费抬起事件，彻底杜绝冒泡至外层 LazyColumn 再次触发 onCenterTap() 造成菜单闪烁秒关
                                            upChange?.consume()
                                            if (ttsTapToJumpEnabled && onTapCharOffsetForTts != null) {
                                                onTapCharOffsetForTts(item.charOffset + downIdx)
                                            } else if (latestSelection == null && onTapExistingHighlight != null) {
                                                val hitHl = SelectionAndStylusPolicy.findHighlightAtOffset(
                                                    highlights = latestChapterHls,
                                                    charOffset = item.charOffset + downIdx,
                                                    startOf = { it.startOffset },
                                                    endOf = { it.endOffset }
                                                )
                                                if (hitHl != null) {
                                                    val rel = itemOriginHolder.origin - viewportOriginHolder.origin
                                                    val hs = (hitHl.startOffset - item.charOffset).coerceIn(0, block.text.length)
                                                    val he = (hitHl.endOffset - item.charOffset).coerceIn(hs, block.text.length)
                                                    val bounds = buildBoundsForLocalRange(tl, hs, he)
                                                    onTapExistingHighlight(hitHl, rel.x + down.position.x, rel.y + down.position.y, bounds)
                                                } else {
                                                    onCenterTap()
                                                }
                                            } else {
                                                onCenterTap()
                                            }
                                        }
                                    }
                                }
                            }
                    )
                }

                is ChapterBlock.BlockQuote -> {
                    Surface(
                        color = palette.surfaceVariant.copy(alpha = 0.55f),
                        shape = luminaShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = block.text,
                            fontFamily = fontFamily,
                            fontSize = (config.fontSizeSp * 0.94f).sp,
                            lineHeight = (config.fontSizeSp * config.lineHeightMultiplier).sp,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                is ChapterBlock.ImageBlock -> {
                    val imgFile = remember(block.resolvedPath, block.src) {
                        block.resolvedPath?.let { File(it) }?.takeIf { it.exists() }
                            ?: onResolveImage(block.src)
                    }
                    if (imgFile != null) {
                        val imgReq = remember(context, imgFile) {
                            coil3.request.ImageRequest.Builder(context)
                                .data(imgFile)
                                .size(1440, 2160)
                                .build()
                        }
                        AsyncImage(
                            model = imgReq,
                            contentDescription = block.alt,
                            contentScale = ContentScale.Fit,
                            colorFilter = imgColorFilter,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                                .clip(luminaShape(8.dp))
                                .then(
                                    if (onImageClick != null) {
                                        Modifier.pointerInput(imgFile) {
                                            detectTapGestures(onTap = { onImageClick(imgFile) })
                                        }
                                    } else Modifier
                                )
                        )
                    }
                }

                is ChapterBlock.Divider -> {
                    HorizontalDivider(
                        color = palette.divider,
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 32.dp)
                    )
                }

                is ChapterBlock.ListItem -> {
                    Text(
                        text = "${block.marker} ${block.text}",
                        fontFamily = fontFamily,
                        fontSize = config.fontSizeSp.sp,
                        lineHeight = (config.fontSizeSp * config.lineHeightMultiplier).sp,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(start = (block.depth * 14).dp)
                    )
                }

                is ChapterBlock.CodeBlock -> {
                    Surface(
                        color = palette.surfaceVariant,
                        shape = luminaShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = block.code,
                            fontSize = (config.fontSizeSp * 0.85f).sp,
                            color = palette.textPrimary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                is ChapterBlock.FootnoteBlock -> {
                    Text(
                        text = "[${block.label}] ${block.text}",
                        fontSize = (config.fontSizeSp * 0.82f).sp,
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}
