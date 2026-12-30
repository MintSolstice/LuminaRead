package com.luminaread.app.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminaread.app.core.model.DictLookupResult
import com.luminaread.app.core.reader.SelectionAndStylusPolicy
import com.luminaread.app.core.reader.SelectionBoundsBox
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.luminaTierShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.rememberSemanticColors
import kotlin.math.roundToInt

/**
 * 划词与已有高亮直编浮动操作条（v3.5.0 智能避让升级）：
 * - 基于真实选区外接框 [SelectionBoundsBox] 执行「首行正上方优先 -> 末行正下方次选 -> 余量更大安全边兜底」定位，
 *   完整避开选中文字、错位上下水滴手柄、顶部状态栏与底部导航区，扩选整句/整段时弹簧丝滑挪位；
 * - 完整接通 6 色语义高亮 + 荧光/直线/波浪三态即时切换 + 已有高亮实时改色/换样式/一键撤销删除。
 */
@Composable
fun TextSelectionActionBar(
    anchorXPx: Float,
    anchorYPx: Float,
    selectedText: String,
    onCopy: () -> Unit,
    onHighlight: (String) -> Unit,
    onWriteNote: () -> Unit,
    onLookupDict: () -> Unit,
    onCreateQuoteCard: () -> Unit = {},
    onExpandSentence: () -> Unit = {},
    onExpandParagraph: () -> Unit = {},
    onAskAi: (() -> Unit)? = null,
    onStartTtsFromHere: (() -> Unit)? = null,
    onPurifySelected: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    initialHighlightStyle: String = "HIGHLIGHT",
    onHighlightWithStyle: ((colorHex: String, style: String) -> Unit)? = null,
    selectionBoundsBox: SelectionBoundsBox? = null,
    editingHighlightId: Long? = null,
    activeColorHex: String? = null,
    onStyleChanged: ((style: String) -> Unit)? = null,
    onDeleteHighlight: (() -> Unit)? = null
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val density = LocalDensity.current
    var selectedStyle by remember(editingHighlightId, initialHighlightStyle) { mutableStateOf(initialHighlightStyle) }
    val capsuleShape = remember { luminaCapsuleShape() }
    val isEditingExisting = editingHighlightId != null
    val statusTopPx = with(density) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx() }
    val navBottomPx = with(density) { WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().toPx() }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // 不放置全屏点击遮罩，确保底层 PageTurnCanvas 的首尾水滴手柄与跨行划选可自由拖动；
        // 点击选区外空白区域已由底层 PageTurnCanvas / ScrolledReaderContent 负责取消选区。
        val maxWPx = with(density) { maxWidth.toPx() }
        val maxHPx = with(density) { maxHeight.toPx() }
        val actionCount = 4 + (if (onAskAi != null) 1 else 0) + (if (onStartTtsFromHere != null) 1 else 0) + (if (onPurifySelected != null) 1 else 0)
        val targetWidthDp = minOf(maxWidth - 20.dp, if (actionCount >= 6) 444.dp else 396.dp)
        val isCompactBar = targetWidthDp < 416.dp

        // 单帧精确布局：先用真实 placeable 宽高计算落位，第 0 帧即零跳动精准停靠，彻底根治两帧挪位引起的底层文字阴影闪烁；
        // 仅当选区本身变化（如点击扩选整句/整段）时平滑过渡。
        val placementBoundsKey = selectionBoundsBox to (anchorXPx.roundToInt() to anchorYPx.roundToInt())
        var lastBoundsKey by remember { mutableStateOf<Any?>(null) }
        var placedOffset by remember { mutableStateOf<IntOffset?>(null) }
        val offsetAnim = remember { Animatable(IntOffset.Zero, IntOffset.VectorConverter) }
        var animateNextShift by remember { mutableStateOf(false) }

        LaunchedEffect(placedOffset) {
            val target = placedOffset ?: return@LaunchedEffect
            if (!animateNextShift) {
                offsetAnim.snapTo(target)
            } else {
                offsetAnim.animateTo(
                    targetValue = target,
                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 580f)
                )
            }
        }

        GlassSurface(
            tier = GlassTier.SHEET,
            minTintAlpha = if (palette.isDark) 0.84f else 0.88f,
            modifier = Modifier
                .width(targetWidthDp)
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val placement = SelectionAndStylusPolicy.computeActionBarPlacement(
                        bounds = selectionBoundsBox,
                        fallbackAnchorX = anchorXPx,
                        fallbackAnchorY = anchorYPx,
                        barWidthPx = placeable.width.toFloat(),
                        barHeightPx = placeable.height.toFloat(),
                        containerWidthPx = maxWPx,
                        containerHeightPx = maxHPx,
                        topSafeInsetPx = statusTopPx,
                        bottomSafeInsetPx = navBottomPx,
                        density = density.density
                    )
                    val exactOffset = IntOffset(placement.xPx.roundToInt(), placement.yPx.roundToInt())
                    val isBoundsChanged = lastBoundsKey != null && lastBoundsKey != placementBoundsKey
                    if (placedOffset != exactOffset) {
                        animateNextShift = isBoundsChanged
                        lastBoundsKey = placementBoundsKey
                        placedOffset = exactOffset
                    } else if (lastBoundsKey == null) {
                        lastBoundsKey = placementBoundsKey
                    }
                    val drawOffset = if (animateNextShift && offsetAnim.isRunning) offsetAnim.value else exactOffset
                    layout(placeable.width, placeable.height) {
                        placeable.placeRelative(drawOffset.x, drawOffset.y)
                    }
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                // 第一行：选文摘要 + 6 枚语义色点 +（高亮编辑态显示撤销/删除）+ 关闭
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = selectedText.replace('\n', ' ').take(if (isEditingExisting) 10 else 12),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    ReaderThemes.HighlightColors.forEach { (name, hex) ->
                        val isCurrentSwatch = isEditingExisting && activeColorHex != null &&
                            activeColorHex.equals(hex, ignoreCase = true)
                        HighlightSwatchDot(
                            colorHex = hex,
                            style = selectedStyle,
                            isDark = palette.isDark,
                            dividerColor = if (isCurrentSwatch) palette.textPrimary else palette.divider,
                            isSelected = isCurrentSwatch,
                            contentDescription = name,
                            onClick = {
                                if (onHighlightWithStyle != null) {
                                    onHighlightWithStyle(hex, selectedStyle)
                                } else {
                                    onHighlight(hex)
                                }
                            }
                        )
                    }
                    if (isEditingExisting && onDeleteHighlight != null) {
                        val dangerColor = rememberSemanticColors(palette).danger
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "删除高亮",
                            tint = dangerColor,
                            modifier = Modifier
                                .size(19.dp)
                                .luminaPressable(pressedScale = 0.90f, onClick = onDeleteHighlight)
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭",
                        tint = palette.textSecondary,
                        modifier = Modifier
                            .size(18.dp)
                            .luminaPressable(pressedScale = 0.90f, onClick = onDismiss)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                // 第二行：扩选芯片 + 荧光 / 直线 / 波浪 三态样式切换
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text("扩选:", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        ExpandChip("整句", onExpandSentence)
                        ExpandChip("整段", onExpandParagraph)
                    }
                    Row(
                        modifier = Modifier
                            .clip(capsuleShape)
                            .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.42f else 0.56f), capsuleShape)
                            .border(0.5.dp, palette.divider.copy(alpha = 0.72f), capsuleShape)
                            .padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HIGHLIGHT_STYLE_OPTIONS.forEach { (styleCode, label) ->
                            val active = selectedStyle.equals(styleCode, ignoreCase = true)
                            val glaze = if (active) {
                                AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
                            } else null
                            Box(
                                modifier = Modifier
                                    .clip(capsuleShape)
                                    .then(
                                        if (glaze != null) {
                                            Modifier
                                                .background(glaze.fillBrush, capsuleShape)
                                                .border(0.6.dp, glaze.borderBrush, capsuleShape)
                                        } else Modifier
                                    )
                                    .luminaPressable(pressedScale = 0.94f) {
                                        selectedStyle = styleCode
                                        onStyleChanged?.invoke(styleCode)
                                    }
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = glaze?.contentColor ?: palette.textSecondary
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider(color = palette.divider)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ActionPill(Icons.AutoMirrored.Outlined.MenuBook, "查词", palette.accent, isCompactBar, onLookupDict)
                    if (onAskAi != null) {
                        ActionPill(Icons.Outlined.AutoAwesome, "问AI", palette.accent, isCompactBar, onAskAi)
                    }
                    if (onStartTtsFromHere != null) {
                        ActionPill(Icons.Outlined.Headphones, "听书", palette.accent, isCompactBar, onStartTtsFromHere)
                    }
                    ActionPill(Icons.Outlined.Style, "书摘", palette.accent, isCompactBar, onCreateQuoteCard)
                    ActionPill(Icons.Outlined.EditNote, if (isEditingExisting) "批注" else "笔记", palette.textPrimary, isCompactBar, onWriteNote)
                    if (onPurifySelected != null) {
                        ActionPill(Icons.Outlined.AutoFixHigh, "净化", palette.accent, isCompactBar, onPurifySelected)
                    }
                    ActionPill(Icons.Outlined.ContentCopy, "复制", palette.textPrimary, isCompactBar, onCopy)
                }
            }
        }
    }
}

internal val HIGHLIGHT_STYLE_OPTIONS: List<Pair<String, String>> = listOf(
    "HIGHLIGHT" to "荧光",
    "UNDERLINE" to "直线",
    "WAVY" to "波浪"
)

@Composable
private fun HighlightSwatchDot(
    colorHex: String,
    style: String,
    isDark: Boolean,
    dividerColor: Color,
    isSelected: Boolean = false,
    contentDescription: String,
    onClick: () -> Unit
) {
    val swatchFill = remember(colorHex, isDark) {
        ReaderThemes.parseHexColor(colorHex) ?: Color(0xFFF5D76E)
    }
    val strokeColor = remember(colorHex, isDark) {
        ReaderThemes.highlightStrokeFor(colorHex, isDark)
    }
    val isLineStyle = style.equals("UNDERLINE", ignoreCase = true) || style.equals("WAVY", ignoreCase = true)
    Box(
        modifier = Modifier
            .size(22.dp)
            .semantics { this.contentDescription = contentDescription }
            .clip(CircleShape)
            .background(if (isLineStyle) swatchFill.copy(alpha = if (isDark) 0.18f else 0.24f) else swatchFill)
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = if (isSelected) dividerColor else if (isLineStyle) strokeColor.copy(alpha = 0.75f) else dividerColor,
                shape = CircleShape
            )
            .luminaPressable(pressedScale = 0.90f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (isLineStyle) {
            Canvas(modifier = Modifier.size(14.dp)) {
                val y = size.height * 0.62f
                val sw = 1.6.dp.toPx()
                if (style.equals("WAVY", ignoreCase = true)) {
                    val p = Path().apply {
                        moveTo(1f, y)
                        quadraticTo(size.width * 0.28f, y - 2.6.dp.toPx(), size.width * 0.5f, y)
                        quadraticTo(size.width * 0.72f, y + 2.6.dp.toPx(), size.width - 1f, y)
                    }
                    drawPath(p, color = strokeColor, style = Stroke(width = sw, cap = StrokeCap.Round))
                } else {
                    drawLine(
                        color = strokeColor,
                        start = Offset(1.5f, y),
                        end = Offset(size.width - 1.5f, y),
                        strokeWidth = sw,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpandChip(label: String, onClick: () -> Unit) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val shape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
    }
    Box(
        modifier = Modifier
            .clip(shape)
            .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.42f else 0.56f), shape)
            .border(0.6.dp, palette.divider.copy(alpha = 0.78f), shape)
            .luminaPressable(pressedScale = 0.94f, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = palette.textPrimary,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    vertical: Boolean = false,
    onClick: () -> Unit
) {
    val config = LocalLuminaConfig.current
    val pillShape = remember(config.cornerRadiusStyle) {
        luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) - 4.dp).coerceIn(6.dp, 12.dp))
    }
    if (vertical) {
        Column(
            modifier = Modifier
                .clip(pillShape)
                .luminaPressable(pressedScale = 0.94f, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.height(2.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
        }
    } else {
        Row(
            modifier = Modifier
                .clip(pillShape)
                .luminaPressable(pressedScale = 0.94f, onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1)
        }
    }
}

/**
 * 离线中英双词典气泡卡片：
 * 自动避让分屏上下左右边界，完整展示音标/拼音、考纲/柯林斯星级、中英释义、出处与例句。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DictPopupCard(
    word: String,
    anchorXPx: Float,
    anchorYPx: Float,
    isLoading: Boolean,
    result: DictLookupResult?,
    errorMessage: String?,
    onSaveAsNote: () -> Unit,
    onCopy: (String) -> Unit,
    onAskAiFallback: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    val density = LocalDensity.current
    val statusTopPx = with(density) { WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding().toPx() }
    val navBottomPx = with(density) { WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding().toPx() }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // 全屏透明无涟漪点击层：点击卡片外空白区域关闭操作条
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
        val maxWPx = with(density) { maxWidth.toPx() }
        val maxHPx = with(density) { maxHeight.toPx() }
        val cardWidthDp = minOf(maxWidth - 24.dp, 360.dp)
        val marginPx = with(density) { 12.dp.toPx() }
        val safeTopPx = statusTopPx + marginPx
        val safeBottomLimitPx = (maxHPx - navBottomPx - marginPx).coerceAtLeast(safeTopPx + 120f)
        val belowGapPx = with(density) { 22.dp.toPx() }
        val aboveGapPx = with(density) { 16.dp.toPx() }

        // 单帧真实测量定位 + 高不透明度纯霜稳底，杜绝词典卡首帧上下跳位与文字阴影闪烁
        GlassSurface(
            tier = GlassTier.SHEET,
            minTintAlpha = if (palette.isDark) 0.86f else 0.90f,
            modifier = Modifier
                .width(cardWidthDp)
                .heightIn(min = 120.dp, max = 340.dp)
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val cardWPx = placeable.width.toFloat()
                    val cardHPx = placeable.height.toFloat()
                    val targetX = (anchorXPx - cardWPx / 2f)
                        .coerceIn(marginPx, (maxWPx - cardWPx - marginPx).coerceAtLeast(marginPx))
                    val placeBelow = anchorYPx + cardHPx + belowGapPx <= safeBottomLimitPx
                    val targetY = if (placeBelow) {
                        (anchorYPx + belowGapPx)
                            .coerceIn(safeTopPx, (safeBottomLimitPx - cardHPx).coerceAtLeast(safeTopPx))
                    } else {
                        (anchorYPx - cardHPx - aboveGapPx)
                            .coerceIn(safeTopPx, (safeBottomLimitPx - cardHPx).coerceAtLeast(safeTopPx))
                    }
                    layout(placeable.width, placeable.height) {
                        placeable.placeRelative(targetX.roundToInt(), targetY.roundToInt())
                    }
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = result?.word ?: word,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "关闭词典",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                when {
                    isLoading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 30.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.accent
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "正在检索离线词典...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }

                    result != null -> {
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState())
                        ) {
                            // 音标 / 拼音（区分汉语拼音与英语美英音标，杜绝中文词显示「美 /xué/」）
                            val isChineseEntry = result.tag in setOf("汉字", "成语", "拼音查字", "汉语词汇") ||
                                com.luminaread.app.data.dict.DictQueryRouter.containsCjk(result.word)
                            val phoneticLine = if (isChineseEntry) {
                                result.phoneticUs?.trim().orEmpty()
                            } else {
                                buildList {
                                    if (!result.phoneticUs.isNullOrBlank()) add("美 /${result.phoneticUs}/")
                                    if (!result.phoneticUk.isNullOrBlank() && result.phoneticUk != result.phoneticUs) {
                                        add("英 /${result.phoneticUk}/")
                                    }
                                }.joinToString("   ")
                            }
                            if (phoneticLine.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = phoneticLine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.accent
                                )
                            }

                            // 词性、柯林斯星级、牛津、考纲标签（FlowRow 自动换行，按 · 切分且过滤重复徽章）
                            if (result.collins > 0 || result.oxford || !result.tag.isNullOrBlank() || !result.pos.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (!result.pos.isNullOrBlank()) {
                                        DictBadge(result.pos, palette.accent, accented = true)
                                    }
                                    if (result.oxford) {
                                        DictBadge("牛津核心", palette.accent, accented = true)
                                    }
                                    if (result.collins > 0) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            repeat(result.collins.coerceAtMost(5)) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Star,
                                                    contentDescription = null,
                                                    tint = semanticColors.warning,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    }
                                    if (!result.tag.isNullOrBlank()) {
                                        result.tag
                                            .split("·", " ")
                                            .map { it.trim() }
                                            .filter {
                                                it.isNotBlank() &&
                                                    it != "·" &&
                                                    !(result.oxford && it == "牛津核心") &&
                                                    !(result.collins > 0 && it.startsWith("柯林斯"))
                                            }
                                            .distinct()
                                            .take(5)
                                            .forEach { tag ->
                                                DictBadge(tag.uppercase(), palette.textSecondary, accented = false)
                                            }
                                    }
                                }
                            }

                            if (!result.lemma.isNullOrBlank() && !result.isExactMatch) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "词形还原自：${result.lemma}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary
                                )
                            }

                            if (result.translation.isNotBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = result.translation.trim(),
                                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                                    color = palette.textPrimary
                                )
                            }

                            if (result.definition.isNotBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = result.definition.trim(),
                                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                                    color = palette.textSecondary
                                )
                            }

                            if (!result.exchange.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "词形变化：${formatExchange(result.exchange)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = palette.divider)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = {
                                val text = buildString {
                                    append(result.word)
                                    if (result.translation.isNotBlank()) append("：").append(result.translation)
                                    if (result.definition.isNotBlank()) append("\n").append(result.definition)
                                }
                                onCopy(text)
                            }) {
                                Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("复制")
                            }
                            TextButton(onClick = onSaveAsNote) {
                                Icon(Icons.Outlined.BookmarkAdd, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("存入笔记")
                            }
                        }
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = errorMessage ?: "离线词典未收录「${word.take(18)}」",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textSecondary
                            )
                            if (onAskAiFallback != null) {
                                TextButton(
                                    onClick = onAskAiFallback,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Outlined.AutoAwesome, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text("交给 AI 伴读解析", color = palette.accent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DictBadge(text: String, color: Color, accented: Boolean = false) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val shape = remember(config.cornerRadiusStyle) {
        luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) * 0.42f).coerceIn(4.dp, 7.dp))
    }
    if (accented) {
        val glaze = remember(color, palette.isDark, config.glassMode, config.eInkFastMode) {
            AccentGlazeTokens.saturated(color, palette.isDark, config)
        }
        Box(
            modifier = Modifier
                .clip(shape)
                .background(glaze.fillBrush)
                .background(glaze.specularBrush)
                .border(0.75.dp, glaze.borderBrush, shape)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = glaze.contentColor
            )
        }
    } else {
        Box(
            modifier = Modifier
                .clip(shape)
                .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.45f else 0.62f))
                .border(0.5.dp, palette.divider.copy(alpha = 0.65f), shape)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(text = text, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

private fun formatExchange(raw: String): String {
    val labelMap = mapOf(
        "p" to "过去式",
        "d" to "过去分词",
        "i" to "现在分词",
        "3" to "三单",
        "r" to "比较级",
        "t" to "最高级",
        "s" to "复数",
        "0" to "原型",
        "1" to "变化"
    )
    return raw.split("/")
        .mapNotNull { part ->
            val kv = part.split(":")
            if (kv.size == 2) {
                val label = labelMap[kv[0]] ?: return@mapNotNull null
                "$label ${kv[1]}"
            } else null
        }
        .joinToString(" · ")
        .ifBlank { raw }
}
