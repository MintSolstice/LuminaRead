package com.luminaread.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminaread.app.core.model.DictLookupResult
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import kotlin.math.roundToInt

/**
 * 划词后的浮动操作条（复制 / 4色荧光高亮 / 写批注 / 查词），自动避让分屏四边。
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
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        // 不放置全屏点击遮罩，确保底层 PageTurnCanvas 的首尾水滴手柄与跨行划选可自由拖动；
        // 点击选区外空白区域已由底层 PageTurnCanvas / ScrolledReaderContent 负责取消选区。
        val maxWPx = with(density) { maxWidth.toPx() }
        val maxHPx = with(density) { maxHeight.toPx() }
        val actionCount = 4 + (if (onAskAi != null) 1 else 0) + (if (onStartTtsFromHere != null) 1 else 0)
        val targetWidthDp = minOf(maxWidth - 20.dp, if (actionCount >= 6) 432.dp else 388.dp)
        val isCompactBar = targetWidthDp < 416.dp
        val barWPx = with(density) { targetWidthDp.toPx() }
        val barHPx = with(density) { (if (isCompactBar) 128.dp else 112.dp).toPx() }
        val marginPx = with(density) { 10.dp.toPx() }

        val targetX = (anchorXPx - barWPx / 2f)
            .coerceIn(marginPx, (maxWPx - barWPx - marginPx).coerceAtLeast(marginPx))
        val placeAbove = anchorYPx > barHPx + with(density) { 64.dp.toPx() }
        val targetY = if (placeAbove) {
            (anchorYPx - barHPx - with(density) { 26.dp.toPx() }).coerceAtLeast(marginPx)
        } else {
            (anchorYPx + with(density) { 36.dp.toPx() }).coerceAtMost((maxHPx - barHPx - marginPx).coerceAtLeast(marginPx))
        }

        GlassSurface(
            tier = GlassTier.SHEET,
            modifier = Modifier
                .offset { IntOffset(targetX.roundToInt(), targetY.roundToInt()) }
                .width(targetWidthDp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = selectedText.replace('\n', ' ').take(16),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    ReaderThemes.HighlightColors.forEach { (_, hex) ->
                        val color = ReaderThemes.parseHexColor(hex) ?: Color(0xFFF5D76E)
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(1.dp, palette.divider, CircleShape)
                                .clickable { onHighlight(hex) }
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭",
                        tint = palette.textSecondary,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable(onClick = onDismiss)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("扩选:", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    ExpandChip("整句", onExpandSentence)
                    ExpandChip("整段", onExpandParagraph)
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
                    ActionPill(Icons.Outlined.EditNote, "笔记", palette.textPrimary, isCompactBar, onWriteNote)
                    ActionPill(Icons.Outlined.ContentCopy, "复制", palette.textPrimary, isCompactBar, onCopy)
                }
            }
        }
    }
}

@Composable
private fun ExpandChip(label: String, onClick: () -> Unit) {
    val palette = LocalReaderPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(palette.accent.copy(alpha = 0.12f))
            .border(0.6.dp, palette.accent.copy(alpha = 0.42f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 3.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.accent, fontWeight = FontWeight.Medium)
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
    if (vertical) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onClick)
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
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onClick)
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
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val density = LocalDensity.current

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
        val cardWPx = with(density) { cardWidthDp.toPx() }
        val estCardHPx = with(density) { 290.dp.toPx() }
        val marginPx = with(density) { 12.dp.toPx() }

        val targetX = (anchorXPx - cardWPx / 2f)
            .coerceIn(marginPx, (maxWPx - cardWPx - marginPx).coerceAtLeast(marginPx))
        val placeBelow = anchorYPx + estCardHPx + marginPx < maxHPx
        val targetY = if (placeBelow) {
            (anchorYPx + with(density) { 22.dp.toPx() }).coerceAtMost((maxHPx - estCardHPx - marginPx).coerceAtLeast(marginPx))
        } else {
            (anchorYPx - estCardHPx - with(density) { 16.dp.toPx() }).coerceAtLeast(marginPx)
        }

        GlassSurface(
            tier = GlassTier.SHEET,
            modifier = Modifier
                .offset { IntOffset(targetX.roundToInt(), targetY.roundToInt()) }
                .width(cardWidthDp)
                .heightIn(min = 120.dp, max = 340.dp)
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
                            // 音标 / 拼音
                            val phoneticLine = buildList {
                                if (!result.phoneticUs.isNullOrBlank()) add("美 /${result.phoneticUs}/")
                                if (!result.phoneticUk.isNullOrBlank() && result.phoneticUk != result.phoneticUs) {
                                    add("英 /${result.phoneticUk}/")
                                }
                            }.joinToString("   ")
                            if (phoneticLine.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = phoneticLine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.accent
                                )
                            }

                            // 词性、柯林斯星级、牛津、考纲标签
                            if (result.collins > 0 || result.oxford || !result.tag.isNullOrBlank() || !result.pos.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!result.pos.isNullOrBlank()) {
                                        DictBadge(result.pos, palette.accent)
                                    }
                                    if (result.oxford) {
                                        DictBadge("牛津核心", palette.accent)
                                    }
                                    if (result.collins > 0) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            repeat(result.collins.coerceAtMost(5)) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Star,
                                                    contentDescription = null,
                                                    tint = Color(0xFFD9A441),
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    }
                                    if (!result.tag.isNullOrBlank()) {
                                        result.tag.split(" ").filter { it.isNotBlank() }.take(3).forEach { tag ->
                                            DictBadge(tag.uppercase(), palette.textSecondary)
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
                        Text(
                            text = errorMessage ?: "未找到相关释义",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(vertical = 22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DictBadge(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(text = text, style = MaterialTheme.typography.labelSmall, color = color)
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
