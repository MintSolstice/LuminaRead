package com.luminaread.app.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.ChapterMeta
import com.luminaread.app.core.reader.ReadingEtaCalculator
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.LuminaThinSlider
import com.luminaread.app.ui.glass.GlassDockedEdge
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaDropdownItem
import com.luminaread.app.ui.glass.LuminaDropdownMenu
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import java.util.Locale
import kotlin.math.roundToInt

private val ToolbarButtonShape = luminaShape(10.dp)
private val PromoteShelfPillShape = luminaCapsuleShape()

/**
 * 顶部液态玻璃轻量控制栏 + 下方 8.dp 独立漂浮「最近阅读」高通透轻盈胶囊行：
 * - 独立漂浮胶囊行显式不套 GlassSurface / 不跑 AGSL drawBackdrop，0 离屏 Pass、0 文字抖动、0 掉帧。
 */
@Composable
internal fun ReaderTopControlBar(
    visible: Boolean,
    bookId: String,
    bookEntity: BookEntity?,
    currentChapterTitle: String,
    recentBooks: List<BookEntity>,
    config: ReaderConfig,
    topBarInset: Dp,
    chromeCorner: Dp,
    isAmbientActive: Boolean,
    isCurrentBookmarked: Boolean,
    onRequestExit: () -> Unit,
    onOpenAmbient: () -> Unit,
    onToggleAiPanel: () -> Unit,
    onOpenDownloadScope: () -> Unit,
    onPromoteToShelf: () -> Unit,
    onOpenSwitchSource: () -> Unit,
    onOpenSearch: () -> Unit,
    onToggleBookmark: () -> Unit,
    onSwitchBook: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current

    val orderedRecent = remember(recentBooks, bookEntity, bookId) {
        val current = bookEntity ?: recentBooks.firstOrNull { it.bookId == bookId }
        buildList {
            if (current != null) add(current)
            recentBooks.forEach { rb ->
                if (rb.bookId != bookId) add(rb)
            }
        }
    }
    val primaryBooks = remember(orderedRecent) { orderedRecent.take(4) }
    val overflowBooks = remember(orderedRecent) { orderedRecent.drop(4) }
    var showMoreBooksMenu by remember(visible) { mutableStateOf(false) }
    var showTopOverflowMenu by remember(visible) { mutableStateOf(false) }
    val isOnlineBook = bookEntity?.originType == BookOriginType.ONLINE.name

    AnimatedVisibility(
        visible = visible,
        enter = LuminaMotion.chromeBarEnter(fromTop = true, config = config),
        exit = LuminaMotion.chromeBarExit(toTop = true, config = config),
        modifier = modifier
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            GlassSurface(
                tier = GlassTier.CHROME,
                dockedEdge = GlassDockedEdge.TOP,
                modifier = Modifier.fillMaxWidth()
            ) {
                val cutoutPadding = WindowInsets.displayCutout.asPaddingValues()
                val leftCutout = cutoutPadding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
                val rightCutout = cutoutPadding.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = topBarInset, start = leftCutout + 4.dp, end = rightCutout + 6.dp)
                        .height(54.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onRequestExit) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = palette.textPrimary)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = bookEntity?.title.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = currentChapterTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    // 高频直达：护眼暖光与沉浸声景（保留外显）
                    IconButton(onClick = onOpenAmbient) {
                        Icon(
                            imageVector = Icons.Outlined.MusicNote,
                            contentDescription = "护眼暖光与白噪音",
                            tint = if (isAmbientActive) palette.accent else palette.textPrimary
                        )
                    }
                    // 高频直达：AI 伴读（保留外显）
                    IconButton(onClick = onToggleAiPanel) {
                        Icon(Icons.Outlined.AutoAwesome, "AI 伴读", tint = palette.accent)
                    }
                    // 高频直达：离线下载 / 导出 EPUB（在线书保留外显）
                    if (isOnlineBook) {
                        IconButton(onClick = onOpenDownloadScope) {
                            Icon(Icons.Outlined.Download, "离线下载", tint = palette.textPrimary)
                        }
                    }

                    if (!layout.isCompact) {
                        // 平板宽屏：空间宽裕，保持展开直达
                        if (bookEntity?.isInShelf == false) {
                            TextButton(
                                onClick = onPromoteToShelf,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .padding(end = 2.dp)
                                    .clip(PromoteShelfPillShape)
                                    .background(palette.accent.copy(alpha = 0.14f))
                                    .height(30.dp)
                            ) {
                                Text("+ 书架", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                            }
                        }
                        if (isOnlineBook) {
                            IconButton(onClick = onOpenSwitchSource) {
                                Icon(Icons.Outlined.SwapHoriz, "切换书源", tint = palette.textPrimary)
                            }
                        }
                        IconButton(onClick = onOpenSearch) {
                            Icon(Icons.Outlined.Search, "全书搜索", tint = palette.textPrimary)
                        }
                        IconButton(onClick = onToggleBookmark) {
                            Icon(
                                imageVector = if (isCurrentBookmarked) Icons.Outlined.BookmarkAdded else Icons.Outlined.BookmarkAdd,
                                contentDescription = "书签",
                                tint = if (isCurrentBookmarked) palette.accent else palette.textPrimary
                            )
                        }
                    } else {
                        // 手机紧凑顶栏：书签 / 搜索 / 换源 / 加书架优雅收纳进「更多」液态玻璃菜单，书名宽敞不拥挤
                        Box {
                            IconButton(onClick = { showTopOverflowMenu = true }) {
                                Box {
                                    Icon(Icons.Outlined.MoreVert, "更多操作", tint = palette.textPrimary)
                                    if (isCurrentBookmarked) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(palette.accent)
                                        )
                                    }
                                }
                            }
                            LuminaDropdownMenu(
                                expanded = showTopOverflowMenu,
                                onDismissRequest = { showTopOverflowMenu = false }
                            ) {
                                LuminaDropdownItem(
                                    text = if (isCurrentBookmarked) "取消本页书签" else "添加书签",
                                    leadingIcon = if (isCurrentBookmarked) Icons.Outlined.BookmarkAdded else Icons.Outlined.BookmarkAdd,
                                    selected = isCurrentBookmarked,
                                    onClick = {
                                        showTopOverflowMenu = false
                                        onToggleBookmark()
                                    }
                                )
                                LuminaDropdownItem(
                                    text = "全书搜索",
                                    leadingIcon = Icons.Outlined.Search,
                                    onClick = {
                                        showTopOverflowMenu = false
                                        onOpenSearch()
                                    }
                                )
                                if (isOnlineBook) {
                                    LuminaDropdownItem(
                                        text = "切换书源",
                                        leadingIcon = Icons.Outlined.SwapHoriz,
                                        onClick = {
                                            showTopOverflowMenu = false
                                            onOpenSwitchSource()
                                        }
                                    )
                                }
                                if (bookEntity?.isInShelf == false) {
                                    LuminaDropdownItem(
                                        text = "加入书架",
                                        leadingIcon = Icons.Outlined.LibraryAdd,
                                        onClick = {
                                            showTopOverflowMenu = false
                                            onPromoteToShelf()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 顶栏下方独立漂浮「最近阅读」小胶囊行：
            // 100% 保留独立小胶囊轻盈悬浮形态 + 纯硬件圆角 0 抖动，同时背后铺一层无边界极柔背景羽化渐变光幕，
            // 温柔隐去胶囊缝隙下的正文残字，彻底杜绝缝隙卡半个黑字的视觉杂乱。
            if (orderedRecent.size > 1) {
                val baseSurface = remember(palette.surface, palette.isDark) {
                    if (palette.isDark) {
                        lerp(palette.surface, Color(0xFF1C1F26), 0.45f)
                    } else {
                        lerp(palette.surface, Color(0xFFFFFCF7), 0.40f)
                    }
                }
                val activeGlaze = remember(
                    palette.accent,
                    palette.textPrimary,
                    palette.surface,
                    palette.isDark,
                    config.glassMode,
                    config.eInkFastMode,
                    config.controlSurfaceStyle
                ) {
                    com.luminaread.app.ui.glass.AccentGlazeTokens.selectedPill(
                        accent = palette.accent,
                        textPrimary = palette.textPrimary,
                        isDark = palette.isDark,
                        config = config,
                        surfaceColor = baseSurface
                    )
                }
                val idleBg = remember(baseSurface, palette.isDark, config.eInkFastMode) {
                    if (config.eInkFastMode) {
                        baseSurface
                    } else if (palette.isDark) {
                        Color(0xFF1E222B).copy(alpha = 0.92f)
                    } else {
                        Color(0xFFF1F2F4).copy(alpha = 0.96f)
                    }
                }
                val idleBorder = remember(palette.divider, palette.isDark) {
                    if (palette.isDark) Color.White.copy(alpha = 0.14f) else Color(0xFF0F172A).copy(alpha = 0.08f)
                }
                val pillElevation = if (config.eInkFastMode) 0.dp else 3.dp
                val shadowColor = remember(palette.isDark) {
                    Color.Black.copy(alpha = if (palette.isDark) 0.34f else 0.13f)
                }
                val featherBgBrush = remember(palette.background, config.eInkFastMode) {
                    if (config.eInkFastMode) {
                        androidx.compose.ui.graphics.SolidColor(palette.background)
                    } else {
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0f to palette.background.copy(alpha = 0.92f),
                            0.68f to palette.background.copy(alpha = 0.84f),
                            1f to palette.background.copy(alpha = 0f)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(featherBgBrush)
                        .padding(top = 8.dp, bottom = 10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 14.dp, end = 16.dp, top = 2.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        primaryBooks.forEach { rb ->
                            val isCurrent = rb.bookId == bookId
                            Box(
                                modifier = Modifier
                                    .shadow(
                                        elevation = if (isCurrent) activeGlaze.shadowElevation.coerceAtLeast(pillElevation) else pillElevation,
                                        shape = CircleShape,
                                        clip = false,
                                        ambientColor = if (isCurrent) activeGlaze.ambientShadowColor else shadowColor,
                                        spotColor = if (isCurrent) activeGlaze.spotShadowColor else shadowColor
                                    )
                                    .clip(CircleShape)
                                    .then(
                                        if (isCurrent) {
                                            Modifier
                                                .background(activeGlaze.fillBrush, CircleShape)
                                                .border(0.85.dp, activeGlaze.borderBrush, CircleShape)
                                        } else {
                                            Modifier
                                                .background(idleBg, CircleShape)
                                                .border(0.65.dp, idleBorder, CircleShape)
                                        }
                                    )
                                    .luminaPressable(pressedScale = 0.95f) {
                                        if (!isCurrent) onSwitchBook(rb.bookId)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 5.5.dp)
                            ) {
                                Text(
                                    text = rb.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isCurrent) activeGlaze.contentColor else palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 124.dp)
                                )
                            }
                        }

                        if (overflowBooks.isNotEmpty()) {
                            Box {
                                Row(
                                    modifier = Modifier
                                        .shadow(
                                            elevation = pillElevation,
                                            shape = CircleShape,
                                            clip = false,
                                            ambientColor = shadowColor,
                                            spotColor = shadowColor
                                        )
                                        .clip(CircleShape)
                                        .background(idleBg, CircleShape)
                                        .border(0.65.dp, idleBorder, CircleShape)
                                        .luminaPressable(pressedScale = 0.95f) { showMoreBooksMenu = true }
                                        .padding(start = 11.dp, end = 7.dp, top = 5.5.dp, bottom = 5.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "更多 +${overflowBooks.size}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = if (showMoreBooksMenu) palette.accent else palette.textPrimary,
                                        maxLines = 1
                                    )
                                    Icon(
                                        imageVector = Icons.Outlined.KeyboardArrowDown,
                                        contentDescription = "展开更多最近阅读书籍",
                                        tint = if (showMoreBooksMenu) palette.accent else palette.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }

                                LuminaDropdownMenu(
                                    expanded = showMoreBooksMenu,
                                    onDismissRequest = { showMoreBooksMenu = false }
                                ) {
                                    overflowBooks.forEach { rb ->
                                        val progressPct = (rb.overallProgress * 100f).roundToInt().coerceIn(0, 100)
                                        val subLabel = buildString {
                                            if (rb.author.isNotBlank()) {
                                                append(rb.author)
                                                append(" · ")
                                            }
                                            append("已读 ")
                                            append(progressPct)
                                            append('%')
                                        }
                                        LuminaDropdownItem(
                                            text = rb.title,
                                            subtitle = subLabel,
                                            onClick = {
                                                showMoreBooksMenu = false
                                                onSwitchBook(rb.bookId)
                                            },
                                            modifier = Modifier.widthIn(min = 180.dp, max = 280.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 底部液态玻璃轻量控制栏（含亮度条展开区、章节/总进度滑块与快捷工具栏）。
 */
@Composable
internal fun ReaderBottomControlBar(
    visible: Boolean,
    config: ReaderConfig,
    currentChapterIndex: Int,
    chapterCount: Int,
    overallProgress: Float,
    chapterEtaText: String = "",
    isScrubbingProgress: Boolean,
    scrubbingProgress: Float,
    isTtsPlaying: Boolean,
    isAutoReading: Boolean,
    showBrightnessBar: Boolean,
    bottomBarInset: Dp,
    chromeCorner: Dp,
    onBottomBarHeightChanged: (Int) -> Unit,
    onBrightnessChange: (Float?) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    onOpenToc: () -> Unit,
    onOpenTts: () -> Unit,
    onToggleAutoRead: () -> Unit,
    onToggleFocusGuide: () -> Unit,
    onToggleBrightnessBar: () -> Unit,
    onToggleDarkMode: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current
    val lastChapterIdx = (chapterCount - 1).coerceAtLeast(0)
    val brightnessPillShape = remember(config.cornerRadiusStyle) {
        com.luminaread.app.ui.glass.luminaTierShape(GlassTier.CARD, config.cornerRadiusStyle)
    }
    val brightnessPillBg = remember(palette.surface, palette.isDark, config.glassMode) {
        if (config.glassMode == com.luminaread.app.data.prefs.GlassMode.PURE_PAPER) {
            if (palette.isDark) {
                androidx.compose.ui.graphics.lerp(palette.surface, Color.White, 0.055f)
            } else {
                androidx.compose.ui.graphics.lerp(palette.surface, Color.White, 0.56f)
            }
        } else if (palette.isDark) {
            palette.surface.copy(alpha = 0.92f)
        } else {
            androidx.compose.ui.graphics.lerp(palette.surface, Color.White, 0.45f).copy(alpha = 0.94f)
        }
    }
    val brightnessPillBorder = remember(palette.isDark, palette.divider, config.glassMode) {
        if (config.glassMode == com.luminaread.app.data.prefs.GlassMode.PURE_PAPER) {
            if (palette.isDark) Color.White.copy(alpha = 0.11f) else Color(0xFF2B2620).copy(alpha = 0.095f)
        } else if (palette.isDark) {
            Color.White.copy(alpha = 0.12f)
        } else {
            palette.divider.copy(alpha = 0.55f)
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = LuminaMotion.chromeBarEnter(fromTop = false, config = config),
        exit = LuminaMotion.chromeBarExit(toTop = false, config = config),
        modifier = modifier
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 独立悬浮亮度条移至底栏 AGSL 容器正上方，展开/收起零 AGSL RenderTarget 重建
            LuminaAnimatedExpand(visible = showBrightnessBar) {
                val bVal = config.brightnessOverride ?: 0.5f
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(brightnessPillShape)
                        .background(brightnessPillBg)
                        .border(0.6.dp, brightnessPillBorder, brightnessPillShape)
                        .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    Icon(Icons.Outlined.Brightness6, null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    LuminaThinSlider(
                        value = bVal,
                        onValueChange = { v -> onBrightnessChange(v) },
                        valueRange = 0.05f..1.0f,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onBrightnessChange(null) }) {
                        Text("自动", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            GlassSurface(
                tier = GlassTier.CHROME,
                dockedEdge = GlassDockedEdge.BOTTOM,
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { onBottomBarHeightChanged(it.height) }
            ) {
                val bottomCutoutPadding = WindowInsets.displayCutout.asPaddingValues()
                val bottomLeftCutout = bottomCutoutPadding.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
                val bottomRightCutout = bottomCutoutPadding.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = bottomLeftCutout + 16.dp,
                            end = bottomRightCutout + 16.dp,
                            top = 10.dp,
                            bottom = bottomBarInset + 8.dp
                        )
                ) {

                // 本章进度与剩余阅读时长 ETA 信息条（零查库、纯内存计算）
                val displayProgress = (if (isScrubbingProgress) scrubbingProgress else overallProgress).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "第 ${currentChapterIndex + 1}/${chapterCount.coerceAtLeast(1)} 章 · ${String.format(Locale.US, "%.1f%%", displayProgress * 100f)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (chapterEtaText.isNotBlank()) {
                        Text(
                            text = chapterEtaText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum"
                            ),
                            color = palette.accent,
                            maxLines = 1
                        )
                    }
                }

                // 章节与总进度滑块
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onPrevChapter,
                        enabled = currentChapterIndex > 0
                    ) { Text("上一章", style = MaterialTheme.typography.labelMedium) }

                    LuminaThinSlider(
                        value = if (isScrubbingProgress) scrubbingProgress else overallProgress.coerceIn(0f, 1f),
                        onValueChange = onScrubChange,
                        onValueChangeFinished = onScrubFinished,
                        modifier = Modifier.weight(1f)
                    )

                    TextButton(
                        onClick = onNextChapter,
                        enabled = currentChapterIndex < lastChapterIdx
                    ) { Text("下一章", style = MaterialTheme.typography.labelMedium) }
                }

                // 快捷工具栏（含聚光带与自动阅读一键开关）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ToolbarIconButton(
                        icon = Icons.AutoMirrored.Outlined.FormatListBulleted,
                        label = "目录",
                        compact = layout.isCompact,
                        onClick = onOpenToc
                    )
                    ToolbarIconButton(
                        icon = Icons.Outlined.Headphones,
                        label = "听书",
                        compact = layout.isCompact,
                        tintOverride = if (isTtsPlaying) palette.accent else null,
                        onClick = onOpenTts
                    )
                    ToolbarIconButton(
                        icon = if (isAutoReading) Icons.Outlined.PauseCircle else Icons.Outlined.PlayCircle,
                        label = if (isAutoReading) "暂停" else "自动",
                        compact = layout.isCompact,
                        onClick = onToggleAutoRead
                    )
                    if (config.readingMode != com.luminaread.app.data.prefs.ReadingMode.SCROLLED) {
                        ToolbarIconButton(
                            icon = Icons.Outlined.CenterFocusStrong,
                            label = "聚光",
                            compact = layout.isCompact,
                            tintOverride = if (config.focusGuideEnabled) palette.accent else null,
                            onClick = onToggleFocusGuide
                        )
                    }
                    ToolbarIconButton(
                        icon = Icons.Outlined.Brightness6,
                        label = "亮度",
                        compact = layout.isCompact,
                        onClick = onToggleBrightnessBar
                    )
                    ToolbarIconButton(
                        icon = if (palette.isDark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                        label = if (palette.isDark) "日间" else "夜间",
                        compact = layout.isCompact,
                        onClick = onToggleDarkMode
                    )
                    ToolbarIconButton(
                        icon = Icons.Outlined.Tune,
                        label = "美化",
                        compact = layout.isCompact,
                        onClick = onOpenSettings
                    )
                }
            }
            }
        }
    }
}

/**
 * 解耦至底栏外层的拖动进度悬浮预览卡（悬浮在底栏上方 10.dp，消除底栏高度跳动并享真 AGSL 模糊）。
 */
@Composable
internal fun ReaderScrubPreviewCard(
    visible: Boolean,
    scrubbingProgress: Float,
    spine: List<ChapterMeta>,
    totalCharCount: Long,
    config: ReaderConfig,
    bottomBarHeightPxState: IntState = remember { mutableIntStateOf(0) },
    currentChapterIndex: Int = 0,
    chapterEtaText: String = "",
    readingSpeedCpm: Int? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val density = LocalDensity.current
    AnimatedVisibility(
        visible = visible,
        enter = LuminaMotion.pillEnter(config),
        exit = LuminaMotion.pillExit(config),
        modifier = modifier
    ) {
        val bottomBarOffsetDp = with(density) { bottomBarHeightPxState.intValue.toDp() }
        val targetIdx = if (spine.isNotEmpty()) {
            (scrubbingProgress * spine.lastIndex).roundToInt().coerceIn(0, spine.lastIndex)
        } else 0
        val targetChapter = spine.getOrNull(targetIdx)
        val targetTitle = targetChapter?.title?.ifBlank { "第 ${targetIdx + 1} 章" } ?: ""
        val effectiveSpeed = ReadingEtaCalculator.resolveReadingSpeed(readingSpeedCpm)
        val safeTotalChars = totalCharCount.coerceAtLeast(1000L)
        val remainMin = ReadingEtaCalculator.estimateBookRemainingMinutes(
            totalBookChars = safeTotalChars,
            progress = scrubbingProgress,
            charsPerMinute = effectiveSpeed
        )
        val chapterEtaSnippet = when {
            targetIdx == currentChapterIndex && chapterEtaText.isNotBlank() -> chapterEtaText
            (targetChapter?.charCount ?: 0) > 0 -> {
                val chapterChars = targetChapter?.charCount ?: 0
                val targetEta = ReadingEtaCalculator.calculateChapterEta(
                    chapterTotalChars = chapterChars,
                    currentCharOffset = 0,
                    charsPerMinute = effectiveSpeed
                )
                if (targetEta.shortDisplayText.isNotBlank()) "该章${targetEta.shortDisplayText}" else ""
            }
            else -> ""
        }

        GlassSurface(
            tier = GlassTier.PILL,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = bottomBarOffsetDp + 10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = targetTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "${String.format(Locale.US, "%.1f%%", scrubbingProgress * 100f)} · 全书约剩 ${remainMin} 分",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = palette.accent
                    )
                }
                if (chapterEtaSnippet.isNotBlank()) {
                    Text(
                        text = chapterEtaSnippet,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = palette.textSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolbarIconButton(
    icon: ImageVector,
    label: String,
    compact: Boolean = false,
    tintOverride: Color? = null,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val tint = tintOverride ?: palette.textPrimary
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(ToolbarButtonShape)
            .luminaPressable(pressedScale = 0.90f, onClick = onClick)
            .padding(horizontal = if (compact) 4.dp else 8.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(if (compact) 19.dp else 21.dp))
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = tintOverride ?: palette.textSecondary,
            maxLines = 1
        )
    }
}
