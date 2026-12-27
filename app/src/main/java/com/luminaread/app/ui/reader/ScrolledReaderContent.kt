package com.luminaread.app.ui.reader

import androidx.compose.foundation.background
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asComposeColorFilter
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import com.luminaread.app.data.db.HighlightEntity
import com.luminaread.app.data.prefs.CustomFontEntry
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.theme.FontCatalog
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberAsyncFontFamily
import com.luminaread.app.ui.theme.ReaderThemes
import kotlinx.coroutines.flow.distinctUntilChanged
import java.io.File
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
    config: ReaderConfig,
    customFonts: List<CustomFontEntry>,
    highlights: List<HighlightEntity>,
    selection: TextSelectionRange? = null,
    ttsHighlightRange: IntRange? = null,
    ttsTapToJumpEnabled: Boolean = false,
    isAutoReading: Boolean = false,
    onTapCharOffsetForTts: ((Int) -> Unit)? = null,
    marginHorizontalDp: Float,
    onResolveImage: (String) -> File?,
    onCenterTap: () -> Unit,
    onLongPressText: (TextSelectionRange, Float, Float) -> Unit,
    onReachEnd: () -> Unit,
    onScrollChapterChanged: (chapterIndex: Int, charOffset: Int) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val listState = rememberLazyListState()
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

    // 平坦化章节块并记录章内偏移
    val items = remember(chapters) {
        chapters.flatMap { ch ->
            val out = mutableListOf<ScrollBlockItem>()
            var offset = 0
            out.add(
                ScrollBlockItem(
                    key = "hdr_${ch.chapterIndex}",
                    chapterIndex = ch.chapterIndex,
                    charOffset = 0,
                    block = ChapterBlock.Heading(level = 1, text = ch.title),
                    chapterTitle = ch.title
                )
            )
            ch.blocks.forEachIndexed { idx, block ->
                val len = when (block) {
                    is ChapterBlock.Paragraph -> block.text.length
                    is ChapterBlock.Heading -> block.text.length
                    is ChapterBlock.BlockQuote -> block.text.length
                    is ChapterBlock.ListItem -> block.text.length
                    is ChapterBlock.CodeBlock -> block.code.length
                    else -> 0
                }
                out.add(ScrollBlockItem("b_${ch.chapterIndex}_$idx", ch.chapterIndex, offset, block))
                offset += len + 1
            }
            out
        }
    }

    var didInitialAnchor by remember { mutableStateOf(false) }
    LaunchedEffect(items.isNotEmpty()) {
        if (!didInitialAnchor && items.isNotEmpty()) {
            val targetIdx = items.indexOfFirst {
                it.chapterIndex == currentChapterIndex && it.charOffset >= currentCharOffset
            }.takeIf { it >= 0 }
                ?: items.indexOfFirst { it.chapterIndex == currentChapterIndex }
                .takeIf { it >= 0 }
                ?: 0
            listState.scrollToItem(targetIdx)
            didInitialAnchor = true
        }
    }

    val latestItems by rememberUpdatedState(items)
    val latestDidInitialAnchor by rememberUpdatedState(didInitialAnchor)
    val latestOnScrollChapterChanged by rememberUpdatedState(onScrollChapterChanged)
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { (firstVisibleIdx, isScrolling) ->
                if (!latestDidInitialAnchor || !isScrolling) return@collect
                val current = latestItems.getOrNull(firstVisibleIdx) ?: return@collect
                latestOnScrollChapterChanged(current.chapterIndex, current.charOffset)
            }
    }

    // 滚动模式 120Hz 连续像素平滑自动滚屏
    val densityPx = LocalDensity.current.density
    LaunchedEffect(isAutoReading, config.autoReadSpeedWpm, config.fontSizeSp) {
        if (!isAutoReading) return@LaunchedEffect
        var lastNanos = withFrameNanos { it }
        while (isAutoReading) {
            val now = withFrameNanos { it }
            val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNanos = now
            // 按阅读速度（150..1200 字/分）换算平滑滚屏像素速率
            val pxPerSec = (config.autoReadSpeedWpm.coerceIn(150, 1200) / 360f) * 34f * densityPx
            val delta = pxPerSec * dtSec
            if (delta > 0.01f && !listState.isScrollInProgress) {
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
                    val indent = if ((block.indentEm ?: config.firstLineIndentEm) > 0f && !block.isFirstInSection) "\u3000\u3000" else ""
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
                                    val c = ReaderThemes.highlightFillFor(hl.colorHex, palette.isDark)
                                    addStyle(SpanStyle(background = c), hs, he)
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
                            .pointerInput(item.key, block.text, ttsTapToJumpEnabled) {
                                detectTapGestures(
                                    onTap = { tapOffset ->
                                        val tl = textLayoutResult
                                        if (ttsTapToJumpEnabled && onTapCharOffsetForTts != null && tl != null && block.text.isNotEmpty()) {
                                            val rawIdx = (tl.getOffsetForPosition(tapOffset) - indent.length)
                                                .coerceIn(0, block.text.lastIndex)
                                            onTapCharOffsetForTts(item.charOffset + rawIdx)
                                        } else {
                                            onCenterTap()
                                        }
                                    },
                                    onLongPress = { offset ->
                                        val tl = textLayoutResult
                                        if (tl != null && block.text.isNotEmpty()) {
                                            val rawIdx = (tl.getOffsetForPosition(offset) - indent.length)
                                                .coerceIn(0, block.text.lastIndex)
                                            val (ws, we) = PageLayoutEngine.expandWordBoundaryPure(block.text, rawIdx)
                                            val picked = block.text.substring(ws, we).trim()
                                            if (picked.isNotEmpty()) {
                                                onLongPressText(
                                                    TextSelectionRange(
                                                        chapterIndex = item.chapterIndex,
                                                        startOffset = item.charOffset + ws,
                                                        endOffset = item.charOffset + we,
                                                        selectedText = picked
                                                    ),
                                                    offset.x,
                                                    offset.y + 220f
                                                )
                                            }
                                        }
                                    }
                                )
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
