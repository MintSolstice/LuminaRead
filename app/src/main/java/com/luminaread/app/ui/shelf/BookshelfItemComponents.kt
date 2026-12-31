package com.luminaread.app.ui.shelf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.ShelfBadgeLevel
import com.luminaread.app.ui.components.BookCoverView
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaProgressBar
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.glass.GlassOpticalRole
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.luminaCombinedPressable
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.staggeredEntrance
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.rememberSemanticColors
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 通透玻璃紧凑续读岛：
 * - 进度条拉齐文字区全宽，并增补章节与阅读时长微信息；
 * - 真实封面氛围流光（含在线书 Coil 缓存）锁在胶囊内部，绝不污染状态栏。
 */
@Composable
internal fun CompactContinueBar(
    book: BookEntity,
    onContinue: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val pct = (book.overallProgress * 100f).coerceIn(0f, 100f)
    val showCoverGlow = config.shelfStudyHeroEnabled &&
        !config.eInkFastMode &&
        config.glassMode != GlassMode.PURE_PAPER
    val coverGlowScale = if (config.glassMode == GlassMode.FROSTED_LITE) 0.56f else 1f
    val isDark = palette.isDark

    val coverMood = rememberBookCoverMood(
        book = book,
        isDark = isDark,
        enabled = showCoverGlow
    )

    val bleedPrimary = coverMood?.bleedPrimary
    val bleedSecondary = coverMood?.bleedSecondary
    val islandBorderColor = remember(palette.accent, bleedPrimary, isDark, config.glassMode) {
        if (config.glassMode == GlassMode.PURE_PAPER) {
            null
        } else if (bleedPrimary != null) {
            if (isDark) {
                lerp(Color.White.copy(alpha = 0.20f), bleedPrimary.copy(alpha = 0.56f), 0.45f)
            } else {
                lerp(Color.White.copy(alpha = 0.86f), bleedPrimary.copy(alpha = 0.46f), 0.40f)
            }
        } else if (isDark) {
            lerp(Color.White.copy(alpha = 0.20f), palette.accent.copy(alpha = 0.42f), 0.35f)
        } else {
            lerp(Color.White.copy(alpha = 0.84f), palette.accent.copy(alpha = 0.30f), 0.32f)
        }
    }

    val progressText = remember(book.currentChapterIndex, book.chapterCount, book.totalReadSeconds, pct) {
        val unit = if (book.originType.contains("COMIC")) "话" else "章"
        val base = if (book.chapterCount > 0) {
            val ch = (book.currentChapterIndex + 1).coerceIn(1, book.chapterCount)
            String.format(Locale.US, "第 %d / %d %s · %.1f%%", ch, book.chapterCount, unit, pct)
        } else {
            String.format(Locale.US, "%.1f%%", pct)
        }
        val dur = if (book.totalReadSeconds >= 60L) " · ${formatDurationChinese(book.totalReadSeconds)}" else ""
        "$base$dur"
    }

    GlassSurface(
        tier = GlassTier.CARD,
        opticalRole = GlassOpticalRole.HERO,
        borderColorOverride = islandBorderColor,
        modifier = Modifier
            .fillMaxWidth()
            .staggeredEntrance(0)
            .luminaPressable(onClick = onContinue)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            if (showCoverGlow && bleedPrimary != null && bleedSecondary != null) {
                val surfaceProtect = palette.surface
                Spacer(
                    modifier = Modifier
                        .matchParentSize()
                        .drawWithCache {
                            val leftRadius = (size.width * 0.56f).coerceAtLeast(150f)
                            val rightRadius = (size.width * 0.48f).coerceAtLeast(130f)
                            val flowBrush = Brush.horizontalGradient(
                                0.00f to bleedPrimary.copy(alpha = (if (isDark) 0.20f else 0.14f) * coverGlowScale),
                                0.40f to bleedPrimary.copy(alpha = (if (isDark) 0.10f else 0.07f) * coverGlowScale),
                                1.00f to surfaceProtect.copy(alpha = (if (isDark) 0.06f else 0.14f) * coverGlowScale)
                            )
                            val leftBrush = Brush.radialGradient(
                                0.00f to bleedPrimary.copy(alpha = (if (isDark) 0.48f else 0.36f) * coverGlowScale),
                                0.42f to bleedPrimary.copy(alpha = (if (isDark) 0.22f else 0.17f) * coverGlowScale),
                                1.00f to Color.Transparent,
                                center = Offset(size.width * 0.14f, size.height * 0.50f),
                                radius = leftRadius
                            )
                            val rightBrush = Brush.radialGradient(
                                0.00f to bleedSecondary.copy(alpha = (if (isDark) 0.28f else 0.20f) * coverGlowScale),
                                0.56f to bleedSecondary.copy(alpha = (if (isDark) 0.09f else 0.07f) * coverGlowScale),
                                1.00f to Color.Transparent,
                                center = Offset(size.width * 0.88f, size.height * 0.20f),
                                radius = rightRadius
                            )
                            onDrawBehind {
                                drawRect(flowBrush)
                                drawRect(leftBrush)
                                drawRect(rightBrush)
                            }
                        }
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 90.dp)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BookCoverView(
                    title = book.title,
                    author = book.author,
                    coverPathOrUrl = book.coverPath,
                    referer = book.sourceUrl?.trimEnd('/')?.plus("/"),
                    chapterCount = book.chapterCount,
                    modifier = Modifier.width(50.dp),
                    cornerRadius = 6.dp,
                    elevation = 3.dp
                )
                Spacer(modifier = Modifier.width(13.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.5.sp,
                            lineBreak = LineBreak.Heading
                        ),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(7.dp))
                    LuminaProgressBar(
                        progress = { book.overallProgress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                        color = palette.accent,
                        trackColor = palette.divider.copy(alpha = 0.58f)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                LuminaPrimaryButton(
                    onClick = onContinue,
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 7.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                    Text("继续", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/**
 * 书封独立插槽（供「精装宫格」「层板书柜」「极简纯享墙」统一复用）：
 * - 严格按 `ShelfBadgeLevel` 降噪，彻底移除 `"本地"`/`"在线"` 噪点黑块；
 * - 置顶使用独立极小图钉微徽章，永不被离线/云端状态标吞噬；
 * - 整理态选中项附加 `palette.accent` 微亮超椭圆描边，拖拽目标格绘制虚线落位框。
 */
@Composable
internal fun ShelfBookCoverSlot(
    book: BookEntity,
    badgeLevel: ShelfBadgeLevel,
    isOrganizing: Boolean = false,
    isSelected: Boolean = false,
    isDropTarget: Boolean = false,
    pureGallery: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val semantic = rememberSemanticColors(palette)
    val effectiveBadgeLevel = if (pureGallery) ShelfBadgeLevel.CLEAN else badgeLevel
    val badges = remember(book.originType, book.cachedChapterCount, book.chapterCount, book.isPinned, book.isFinished, book.unreadNewChapters, effectiveBadgeLevel, isOrganizing) {
        resolveShelfBadge(book, effectiveBadgeLevel, isOrganizing)
    }
    val selectionShape = remember { luminaShape(10.dp) }
    val unreadShape = remember { luminaShape(6.dp) }
    val galleryAmbientTint = remember(pureGallery, book.title, book.bookId, palette.isDark) {
        if (!pureGallery) {
            null
        } else {
            val seed = com.luminaread.app.ui.theme.CoverPaletteExtractor.deterministicSeedArgb(book.title.ifBlank { book.bookId })
            com.luminaread.app.ui.theme.CoverPaletteExtractor.toMorandiMood(seed, palette.isDark).accent
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .dragTargetDashedOutline(active = isDropTarget, accent = palette.accent, cornerRadius = 10.dp)
            .let { mod ->
                if (isSelected) {
                    mod
                        .clip(selectionShape)
                        .background(palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.10f))
                        .border(1.7.dp, palette.accent, selectionShape)
                        .padding(3.dp)
                } else {
                    mod
                }
            }
            .luminaCombinedPressable(onClick = onClick, onLongClick = onLongClick)
    ) {
        BookCoverView(
            title = book.title,
            author = book.author,
            coverPathOrUrl = book.coverPath,
            referer = book.sourceUrl?.trimEnd('/')?.plus("/"),
            badge = badges.statusBadge,
            progress = book.overallProgress,
            chapterCount = book.chapterCount,
            decodeWidthPx = if (pureGallery) 420 else 320,
            decodeHeightPx = if (pureGallery) 588 else 448,
            cornerRadius = if (pureGallery) 11.dp else 8.dp,
            elevation = if (pureGallery) 5.dp else 3.dp,
            ambientTintColor = galleryAmbientTint,
            modifier = Modifier.fillMaxWidth()
        )

        // 独立极小置顶图钉徽章：绝不与状态角标互斥（有左上状态标时落左下，否则落左上）
        if (badges.showPinBadge) {
            val pinAlign = if (!badges.statusBadge.isNullOrBlank()) Alignment.BottomStart else Alignment.TopStart
            Box(
                modifier = Modifier
                    .align(pinAlign)
                    .padding(
                        start = 5.dp,
                        top = if (pinAlign == Alignment.TopStart) 5.dp else 0.dp,
                        bottom = if (pinAlign == Alignment.BottomStart) 6.dp else 0.dp
                    )
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(palette.accent.copy(alpha = 0.90f))
                    .border(0.7.dp, Color.White.copy(alpha = 0.72f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = "置顶",
                    tint = ReaderThemes.contrastTextOn(palette.accent),
                    modifier = Modifier.size(10.dp)
                )
            }
        }

        // COMPACT 精简档离线微标：落封面右下角 18dp 半透磨砂圆点微图标，彻底不糊左上角封面书名
        if (badges.showOfflineDot && !isOrganizing) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = 5.dp,
                        bottom = if (book.overallProgress > 0.005f) 6.dp else 5.dp
                    )
                    .size(19.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF10141A).copy(alpha = 0.88f))
                    .border(1.dp, Color.White.copy(alpha = 0.86f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (badges.isFullOffline) Icons.Outlined.DownloadDone else Icons.Outlined.Download,
                    contentDescription = if (badges.isFullOffline) "全本已离线" else "已离线缓存",
                    tint = Color.White,
                    modifier = Modifier.size(11.dp)
                )
            }
        }

        if (isOrganizing) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) palette.accent else Color.Black.copy(alpha = 0.48f))
                    .border(1.2.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = "已选",
                        tint = ReaderThemes.contrastTextOn(palette.accent),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        } else if (badges.unreadNewLabel != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .clip(unreadShape)
                    .background(semantic.danger)
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
            ) {
                Text(
                    text = badges.unreadNewLabel,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = Color.White,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * 书架宫格项（支持「精装宫格」与「极简纯享墙」）：
 * - 无作者直接隐藏作者位，告别 `"未知"`；
 * - 封面底条已承载进度，文字行不再重复打印百分比。
 */
@Composable
internal fun ShelfGridItem(
    book: BookEntity,
    badgeLevel: ShelfBadgeLevel = ShelfBadgeLevel.COMPACT,
    pureGallery: Boolean = false,
    isOrganizing: Boolean = false,
    isSelected: Boolean = false,
    isDropTarget: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    Column(modifier = Modifier.fillMaxWidth()) {
        ShelfBookCoverSlot(
            book = book,
            badgeLevel = badgeLevel,
            isOrganizing = isOrganizing,
            isSelected = isSelected,
            isDropTarget = isDropTarget,
            pureGallery = pureGallery,
            onClick = onClick,
            onLongClick = onLongClick
        )
        if (!pureGallery) {
            Spacer(modifier = Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .luminaCombinedPressable(onClick = onClick, onLongClick = onLongClick)
            ) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        lineBreak = LineBreak.Heading
                    ),
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.author.isNotBlank()) {
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary.copy(alpha = 0.80f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp)
                    )
                }
            }
        }
    }
}

/**
 * 编辑列表卡片项（手机单列 / 平板双列精致卡片流）：
 * - 小封不画底条，进度交由右侧清晰文字 + 细进度条呈现（零重复）；
 * - 无作者时直接隐藏作者位；
 * - 整理态选中项高亮 `palette.accent` 超椭圆描边，拖拽目标绘虚线落位框。
 */
@Composable
internal fun ShelfListItem(
    book: BookEntity,
    badgeLevel: ShelfBadgeLevel = ShelfBadgeLevel.COMPACT,
    isOrganizing: Boolean = false,
    isSelected: Boolean = false,
    isDropTarget: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val semantic = rememberSemanticColors(palette)
    val badges = remember(book.originType, book.cachedChapterCount, book.chapterCount, book.isPinned, book.isFinished, book.unreadNewChapters, badgeLevel, isOrganizing) {
        resolveShelfBadge(book, badgeLevel, isOrganizing)
    }
    val unreadShape = remember { luminaShape(6.dp) }
    val pillShape = remember { luminaShape(5.dp) }

    val metaText = remember(book.author, book.overallProgress, book.originType, book.cachedChapterCount, book.chapterCount) {
        val parts = mutableListOf<String>()
        if (book.author.isNotBlank()) parts.add(book.author)
        if (book.chapterCount > 0) {
            val unit = if (book.originType.contains("COMIC")) "话" else "章"
            val ch = (book.currentChapterIndex + 1).coerceIn(1, book.chapterCount)
            parts.add("第${ch}/${book.chapterCount}$unit")
        }
        if (book.originType == BookOriginType.ONLINE.name && book.cachedChapterCount > 0) {
            parts.add("离线${book.cachedChapterCount}章")
        } else if (book.originType == BookOriginType.ONLINE_COMIC.name && book.cachedChapterCount > 0) {
            parts.add("离线${book.cachedChapterCount}话")
        }
        parts.joinToString(" · ")
    }

    GlassSurface(
        tier = GlassTier.CARD,
        borderColorOverride = if (isSelected) palette.accent else null,
        modifier = Modifier
            .fillMaxWidth()
            .dragTargetDashedOutline(active = isDropTarget, accent = palette.accent, cornerRadius = 14.dp)
            .luminaCombinedPressable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isSelected) palette.accent.copy(alpha = if (palette.isDark) 0.14f else 0.08f) else Color.Transparent)
                .padding(11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isOrganizing) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) palette.accent else palette.surfaceVariant)
                        .border(1.2.dp, if (isSelected) palette.accent else palette.divider, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Outlined.Check,
                            contentDescription = null,
                            tint = ReaderThemes.contrastTextOn(palette.accent),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
            }
            BookCoverView(
                title = book.title,
                author = book.author,
                coverPathOrUrl = book.coverPath,
                referer = book.sourceUrl?.trimEnd('/')?.plus("/"),
                progress = 0f,
                chapterCount = book.chapterCount,
                modifier = Modifier.width(46.dp),
                cornerRadius = 6.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (badges.showPinBadge) {
                        Icon(Icons.Rounded.PushPin, "置顶", tint = palette.accent, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        ),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!badges.statusBadge.isNullOrBlank()) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(pillShape)
                                .background(palette.accent.copy(alpha = if (palette.isDark) 0.20f else 0.12f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = badges.statusBadge,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = palette.accent,
                                maxLines = 1
                            )
                        }
                    }
                    if (badges.unreadNewLabel != null) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(unreadShape)
                                .background(semantic.danger)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = badges.unreadNewLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }
                }
                if (metaText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LuminaProgressBar(
                        progress = { book.overallProgress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .weight(1f)
                            .height(2.5.dp),
                        color = palette.accent,
                        trackColor = palette.divider.copy(alpha = 0.56f)
                    )
                    Text(
                        text = "${(book.overallProgress * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = if (book.overallProgress > 0.005f) palette.accent else palette.textSecondary
                    )
                }
            }
            if (isOrganizing) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Outlined.DragHandle,
                    contentDescription = "拖动排序",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * 纸墨线稿风空书架 + 统一超椭圆玻璃按钮。
 */
@Composable
internal fun EmptyShelfView(
    onImportFile: () -> Unit,
    onImportFolder: () -> Unit,
    onGoToSource: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 纸墨线稿风极简精装书卷与层板插画
        Canvas(modifier = Modifier.size(width = 136.dp, height = 96.dp)) {
            val ink = palette.textPrimary.copy(alpha = 0.72f)
            val subtle = palette.textSecondary.copy(alpha = 0.34f)
            val accent = palette.accent
            val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val thinStroke = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round)

            // 书架木纹层板线稿
            val shelfY = size.height * 0.80f
            drawLine(
                color = ink,
                start = Offset(size.width * 0.08f, shelfY),
                end = Offset(size.width * 0.92f, shelfY),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = subtle,
                start = Offset(size.width * 0.16f, shelfY + 6.dp.toPx()),
                end = Offset(size.width * 0.84f, shelfY + 6.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round
            )

            // 左立书脊（精装本）
            val book1Left = size.width * 0.22f
            val book1W = 16.dp.toPx()
            val book1H = 46.dp.toPx()
            drawRoundRect(
                color = accent.copy(alpha = 0.14f),
                topLeft = Offset(book1Left, shelfY - book1H),
                size = Size(book1W, book1H),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )
            drawRoundRect(
                color = ink,
                topLeft = Offset(book1Left, shelfY - book1H),
                size = Size(book1W, book1H),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = stroke
            )
            drawLine(
                color = accent,
                start = Offset(book1Left + 3.dp.toPx(), shelfY - book1H + 9.dp.toPx()),
                end = Offset(book1Left + book1W - 3.dp.toPx(), shelfY - book1H + 9.dp.toPx()),
                strokeWidth = 1.4.dp.toPx()
            )

            // 中间展开书卷线稿
            val openCenterX = size.width * 0.56f
            val openBottomY = shelfY - 3.dp.toPx()
            val openTopY = shelfY - 32.dp.toPx()
            val bookPath = Path().apply {
                moveTo(openCenterX, openBottomY)
                cubicTo(
                    openCenterX - 10.dp.toPx(), openBottomY - 5.dp.toPx(),
                    openCenterX - 20.dp.toPx(), openBottomY - 2.dp.toPx(),
                    openCenterX - 27.dp.toPx(), openBottomY - 6.dp.toPx()
                )
                lineTo(openCenterX - 27.dp.toPx(), openTopY)
                cubicTo(
                    openCenterX - 18.dp.toPx(), openTopY + 3.dp.toPx(),
                    openCenterX - 8.dp.toPx(), openTopY + 1.dp.toPx(),
                    openCenterX, openTopY + 6.dp.toPx()
                )
                cubicTo(
                    openCenterX + 8.dp.toPx(), openTopY + 1.dp.toPx(),
                    openCenterX + 18.dp.toPx(), openTopY + 3.dp.toPx(),
                    openCenterX + 27.dp.toPx(), openTopY
                )
                lineTo(openCenterX + 27.dp.toPx(), openBottomY - 6.dp.toPx())
                cubicTo(
                    openCenterX + 20.dp.toPx(), openBottomY - 2.dp.toPx(),
                    openCenterX + 10.dp.toPx(), openBottomY - 5.dp.toPx(),
                    openCenterX, openBottomY
                )
            }
            drawPath(bookPath, color = ink, style = stroke)
            drawLine(
                color = ink,
                start = Offset(openCenterX, openTopY + 6.dp.toPx()),
                end = Offset(openCenterX, openBottomY),
                strokeWidth = 1.4.dp.toPx()
            )
            // 页内极简排印线
            for (i in 0..2) {
                val ly = openTopY + (11 + i * 5).dp.toPx()
                drawLine(
                    color = subtle,
                    start = Offset(openCenterX + 6.dp.toPx(), ly),
                    end = Offset(openCenterX + 20.dp.toPx(), ly),
                    strokeWidth = thinStroke.width
                )
            }
            // 一枚强调色细书签带
            val ribbonPath = Path().apply {
                moveTo(openCenterX + 12.dp.toPx(), openTopY + 2.dp.toPx())
                lineTo(openCenterX + 12.dp.toPx(), openTopY - 10.dp.toPx())
                lineTo(openCenterX + 17.dp.toPx(), openTopY - 10.dp.toPx())
                lineTo(openCenterX + 17.dp.toPx(), openTopY + 2.dp.toPx())
            }
            drawPath(ribbonPath, color = accent, style = stroke)
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "一隅清净书房，静候第一卷",
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.SemiBold
            ),
            color = palette.textPrimary
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "支持导入 EPUB / TXT / CBZ，或前往在线书源探索",
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary
        )
        Spacer(modifier = Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LuminaPrimaryButton(
                onClick = onImportFile,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("导入书籍", style = MaterialTheme.typography.labelLarge)
            }
            LuminaSecondaryButton(
                onClick = onImportFolder,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("扫描目录", style = MaterialTheme.typography.labelLarge)
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "前往在线书源 →",
            style = MaterialTheme.typography.labelLarge,
            color = palette.accent,
            modifier = Modifier
                .luminaPressable(onClick = onGoToSource)
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

/**
 * 统一空筛选 / 空搜索态（覆盖全部 5 套书架样式，含「清除筛选」快捷按钮）。
 */
@Composable
internal fun EmptyFilterShelfView(
    query: String,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 56.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.FilterAltOff,
            contentDescription = null,
            tint = palette.textSecondary.copy(alpha = 0.65f),
            modifier = Modifier.size(34.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = if (query.isNotBlank()) "未找到包含「$query」的书籍" else "当前筛选条件下暂无书籍",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textSecondary
        )
        Spacer(modifier = Modifier.height(14.dp))
        LuminaSecondaryButton(
            onClick = onClearFilters,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Text(
                text = "清除筛选",
                style = MaterialTheme.typography.labelLarge,
                color = palette.accent
            )
        }
    }
}

fun formatDurationChinese(seconds: Long): String {
    if (seconds < 60L) return "${seconds}秒"
    val mins = seconds / 60L
    if (mins < 60L) return "${mins}分钟"
    val hours = mins / 60L
    val remainMins = mins % 60L
    return if (remainMins == 0L) "${hours}小时" else "${hours}小时${remainMins}分"
}
