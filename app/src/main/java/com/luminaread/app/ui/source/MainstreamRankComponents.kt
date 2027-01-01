package com.luminaread.app.ui.source

import android.content.ClipData
import android.content.ClipboardManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.core.source.MainstreamBookstoreService
import com.luminaread.app.core.source.MainstreamRankBook
import com.luminaread.app.core.source.MainstreamRankPlatform
import com.luminaread.app.core.source.MainstreamRankService
import com.luminaread.app.core.source.UnifiedMallPlatform
import com.luminaread.app.core.source.VerifiedSourceCandidate
import com.luminaread.app.core.source.VerifiedSourceMatchSnapshot
import com.luminaread.app.core.source.VerifiedSourceStatus
import com.luminaread.app.ui.components.BookCoverView
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaProgressBar
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.glass.GlassDockedEdge
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalBottomBarClearance
import com.luminaread.app.ui.glass.LocalIsActiveTab
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaDropdownItem
import com.luminaread.app.ui.glass.LuminaDropdownMenu
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.CoverPaletteExtractor
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberSemanticColors
import kotlinx.coroutines.launch

/**
 * 精致紧凑单行搜索栏：固定高度、光标严格单行居中、占位符单行截断；
 * 支持可选内嵌轻量「搜」触发胶囊，告别独立大黑块搜索按钮。
 */
@Composable
internal fun LuminaSingleLineSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    cornerRadius: Dp = 13.dp,
    showSearchActionChip: Boolean = false,
    onSearchAction: (() -> Unit)? = null
) {
    val palette = LocalReaderPalette.current
    val config = com.luminaread.app.ui.glass.LocalLuminaConfig.current
    var focused by remember { mutableStateOf(false) }
    val syncTracker = remember {
        object {
            var lastObservedExternal: String = value
            var lastLocalEditUptimeMs: Long = -10_000L
            val recentEmitted = ArrayDeque<String>(12)
        }
    }
    var tfvState by remember {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }
    val nowUptime = SystemClock.uptimeMillis()
    if (value == tfvState.text) {
        syncTracker.lastObservedExternal = value
    } else if (com.luminaread.app.ui.components.LuminaTextFieldSyncPolicy.shouldAcceptExternalValue(
            externalValue = value,
            localText = tfvState.text,
            lastObservedExternal = syncTracker.lastObservedExternal,
            recentEmittedValues = syncTracker.recentEmitted,
            isFocused = focused,
            elapsedSinceLocalEditMs = nowUptime - syncTracker.lastLocalEditUptimeMs
        )
    ) {
        val clampedCursor = tfvState.selection.end.coerceIn(0, value.length)
        tfvState = TextFieldValue(text = value, selection = if (focused) TextRange(clampedCursor) else TextRange(value.length))
        syncTracker.lastObservedExternal = value
        syncTracker.recentEmitted.clear()
    }
    val shape = remember(cornerRadius) { luminaShape(cornerRadius) }
    val actionChipShape = remember { luminaCapsuleShape() }
    val trackStyle = remember(
        focused,
        config.glassMode,
        config.activeGlassPresetId,
        config.glassOpacity,
        config.eInkFastMode,
        palette.isDark,
        palette.surface,
        palette.surfaceVariant,
        palette.divider,
        palette.accent
    ) {
        com.luminaread.app.ui.glass.resolveControlTrackStyle(
            config = config,
            isDark = palette.isDark,
            surfaceColor = palette.surface,
            surfaceVariantColor = palette.surfaceVariant,
            dividerColor = palette.divider,
            focused = focused,
            accentColor = palette.accent
        )
    }

    Row(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(trackStyle.containerBrush, shape)
            .border(trackStyle.borderWidth, trackStyle.borderBrush, shape)
            .padding(start = 11.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = if (focused) palette.accent else palette.textSecondary,
            modifier = Modifier
                .size(17.dp)
                .then(
                    if (onSearchAction != null) {
                        Modifier.luminaPressable(pressedScale = 0.92f, onClick = onSearchAction)
                    } else {
                        Modifier
                    }
                )
        )
        Spacer(modifier = Modifier.width(7.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (tfvState.text.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary.copy(alpha = 0.80f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = tfvState,
                onValueChange = { next ->
                    val cleaned = next.text.replace("\n", " ").replace("\r", "")
                    val adjusted = if (cleaned == next.text) next else next.copy(
                        text = cleaned,
                        selection = TextRange(
                            next.selection.start.coerceIn(0, cleaned.length),
                            next.selection.end.coerceIn(0, cleaned.length)
                        )
                    )
                    val prevText = tfvState.text
                    tfvState = adjusted
                    if (adjusted.text != prevText) {
                        syncTracker.lastLocalEditUptimeMs = SystemClock.uptimeMillis()
                        if (syncTracker.recentEmitted.size >= 12) {
                            syncTracker.recentEmitted.removeFirst()
                        }
                        syncTracker.recentEmitted.addLast(adjusted.text)
                        onValueChange(adjusted.text)
                    }
                },
                singleLine = true,
                maxLines = 1,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = if (onSearchAction != null) ImeAction.Search else ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onSearch = { onSearchAction?.invoke() },
                    onDone = { onSearchAction?.invoke() }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused }
            )
        }
        if (tfvState.text.isNotEmpty()) {
            IconButton(
                onClick = {
                    tfvState = TextFieldValue(text = "", selection = TextRange.Zero)
                    syncTracker.lastObservedExternal = ""
                    syncTracker.recentEmitted.clear()
                    onValueChange("")
                },
                modifier = Modifier.size(26.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "清空",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
        if (showSearchActionChip && tfvState.text.isNotBlank() && onSearchAction != null) {
            Spacer(modifier = Modifier.width(2.dp))
            Box(
                modifier = Modifier
                    .clip(actionChipShape)
                    .background(
                        palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.13f),
                        actionChipShape
                    )
                    .luminaPressable(pressedScale = 0.94f, onClick = onSearchAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "搜",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent
                )
            }
        }
    }
}

/**
 * Apple Music / App Store 风格轻盈文字平台栏：
 * 无重胶囊边框，选中以半粗主色 + 底部精致强调色短指示条点亮，视觉减重 60%+。
 */
@Composable
private fun EditorialPlatformTabRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val indicatorShape = remember { luminaCapsuleShape() }

    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (id, label) ->
            val isSelected = id == selected
            Column(
                modifier = Modifier
                    .luminaPressable(pressedScale = 0.96f) { onSelect(id) }
                    .padding(top = 3.dp, bottom = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = label,
                    style = if (isSelected) {
                        MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal
                        )
                    },
                    color = if (isSelected) palette.textPrimary else palette.textSecondary,
                    maxLines = 1,
                    softWrap = false
                )
                Box(
                    modifier = Modifier
                        .width(if (isSelected) 18.dp else 0.dp)
                        .height(2.5.dp)
                        .clip(indicatorShape)
                        .background(
                            if (isSelected) palette.accent else Color.Transparent,
                            indicatorShape
                        )
                )
            }
        }
    }
}

/**
 * 极轻盈次级榜单/分类文字条：
 * 选中采用极淡强调色柔底 + 半粗强调字，未选中纯文字零框线，彻底告别药丸叠罗汉。
 */
@Composable
private fun EditorialSubTabRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val chipShape = remember(config.cornerRadiusStyle) {
        com.luminaread.app.ui.glass.luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
    }
    val selectedGlaze = remember(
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
            surfaceColor = palette.surface
        )
    }

    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (key, label) ->
            val isSelected = key == selected
            Box(
                modifier = Modifier
                    .then(
                        if (isSelected && selectedGlaze.shadowElevation > 0.dp) {
                            Modifier.shadow(
                                elevation = selectedGlaze.shadowElevation,
                                shape = chipShape,
                                clip = false,
                                ambientColor = selectedGlaze.ambientShadowColor,
                                spotColor = selectedGlaze.spotShadowColor
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clip(chipShape)
                    .then(
                        if (isSelected) {
                            Modifier
                                .background(selectedGlaze.fillBrush, chipShape)
                                .border(0.75.dp, selectedGlaze.borderBrush, chipShape)
                        } else {
                            Modifier
                        }
                    )
                    .luminaPressable(pressedScale = 0.96f) { onSelect(key) }
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = if (isSelected) selectedGlaze.contentColor else palette.textSecondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * 主流大厂风向榜视图：
 * - 第一行（一级选项）：独立平台切换（小说：起点 / 七猫 / 纵横 / 微信读书；漫画：B站漫画 / 快看漫画 / 腾讯动漫）
 * - 第二行（二级选项）：该平台下的精准子榜（如男频大热 / 女频大热 / 畅销 / 月票 / 国漫 / 日漫等）
 */
@Composable
internal fun MainstreamRankPane(
    isComicMode: Boolean,
    selectedPlatformId: String,
    selectedBoardId: String,
    books: List<MainstreamRankBook>,
    isLoading: Boolean,
    errorMessage: String?,
    isExpanded: Boolean,
    startPadding: Dp,
    endPadding: Dp,
    onSelectPlatform: (String) -> Unit,
    onSelectSubBoard: (String) -> Unit,
    onRefresh: () -> Unit,
    onSelectRankBook: (MainstreamRankBook) -> Unit,
    onSwitchToMySources: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val bottomClearance = LocalBottomBarClearance.current
    val platforms: List<MainstreamRankPlatform> = remember(isComicMode) {
        if (isComicMode) MainstreamRankService.COMIC_PLATFORMS else MainstreamRankService.NOVEL_PLATFORMS
    }
    val activePlatform = remember(platforms, selectedPlatformId) {
        platforms.firstOrNull { it.id == selectedPlatformId } ?: platforms.first()
    }
    val platformOptions = remember(platforms) { platforms.map { it.id to it.name } }
    val subBoardOptions = remember(activePlatform) { activePlatform.subBoards.map { it.id to it.title } }
    val activeBoardId = remember(activePlatform, selectedBoardId) {
        if (activePlatform.subBoards.any { it.id == selectedBoardId }) selectedBoardId
        else activePlatform.subBoards.first().id
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 轻盈文字平台栏 + 刷新
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EditorialPlatformTabRow(
                options = platformOptions,
                selected = activePlatform.id,
                onSelect = onSelectPlatform,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            IconButton(
                onClick = onRefresh,
                enabled = !isLoading,
                modifier = Modifier.size(32.dp)
            ) {
                if (isLoading && books.isNotEmpty()) {
                    CircularProgressIndicator(
                        color = palette.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = "刷新榜单",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        HorizontalDivider(
            color = palette.divider.copy(alpha = 0.45f),
            thickness = 0.5.dp,
            modifier = Modifier.padding(start = startPadding, end = endPadding)
        )

        // 轻盈次级子榜单条
        EditorialSubTabRow(
            options = subBoardOptions,
            selected = activeBoardId,
            onSelect = onSelectSubBoard,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding, top = 6.dp, bottom = 6.dp)
        )

        when {
            isLoading && books.isEmpty() -> {
                BookstoreGlassSkeletonList(
                    statusLabel = "正在同步${activePlatform.name}实时热榜...",
                    horizontalStart = startPadding,
                    horizontalEnd = endPadding,
                    modifier = Modifier.fillMaxSize()
                )
            }

            !isLoading && books.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 28.dp)
                    ) {
                        Text(
                            text = errorMessage ?: "${activePlatform.name}榜单暂时不可用",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(onClick = onRefresh) {
                                Text("重试刷新", color = palette.accent)
                            }
                            TextButton(onClick = onSwitchToMySources) {
                                Text("切到我的书源发现", color = palette.accent)
                            }
                        }
                    }
                }
            }

            else -> {
                val cols = if (isExpanded) 2 else 1
                val heroBook = books.firstOrNull()
                val podiumBooks = remember(books) { if (books.size > 1) books.subList(1, minOf(3, books.size)) else emptyList() }
                val restBooks = remember(books) { if (books.size > 3) books.drop(3) else emptyList() }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    contentPadding = PaddingValues(
                        start = startPadding,
                        end = endPadding,
                        top = 2.dp,
                        bottom = bottomClearance
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (heroBook != null) {
                        item(
                            span = { GridItemSpan(cols) },
                            key = "hero_${heroBook.platformId}_${heroBook.rank}_${heroBook.title}",
                            contentType = "rank_hero_card"
                        ) {
                            RankHeroBookCard(
                                book = heroBook,
                                onClick = { onSelectRankBook(heroBook) }
                            )
                        }
                    }
                    if (podiumBooks.isNotEmpty()) {
                        item(
                            span = { GridItemSpan(cols) },
                            key = "podium_row_${activePlatform.id}_$activeBoardId",
                            contentType = "rank_podium_row"
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                podiumBooks.forEach { podiumBook ->
                                    RankPodiumBookCard(
                                        book = podiumBook,
                                        onClick = { onSelectRankBook(podiumBook) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (podiumBooks.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    itemsIndexed(
                        items = restBooks,
                        key = { idx, it -> "${idx + 3}_${it.platformId}_${it.rank}_${it.title}" },
                        contentType = { _, _ -> "rank_book_card" }
                    ) { _, book ->
                        MainstreamRankBookCard(
                            book = book,
                            onClick = { onSelectRankBook(book) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Top 1 / 2 / 3 低饱和金属微渐变徽标：香槟金 / 月银 / 古铜 + 0.5dp 顶缘高光描边。
 */
@Composable
private fun RankMedalBadge(
    rank: Int,
    modifier: Modifier = Modifier,
    labelPrefix: String = ""
) {
    val palette = LocalReaderPalette.current
    val shape = remember { luminaShape(topStart = 7.dp, topEnd = 3.dp, bottomEnd = 8.dp, bottomStart = 3.dp) }
    val topSpecBrush = remember {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.58f),
            0.45f to Color.White.copy(alpha = 0.14f),
            1f to Color.Transparent
        )
    }

    val (bgBrush, fgColor) = when (rank) {
        1 -> Brush.linearGradient(listOf(Color(0xFFC9A86A), Color(0xFFA68142))) to Color(0xFFFFFBF2)
        2 -> Brush.linearGradient(listOf(Color(0xFFA0AAB6), Color(0xFF7B8594))) to Color(0xFFF8FAFC)
        3 -> Brush.linearGradient(listOf(Color(0xFFB7845E), Color(0xFF8F5E3B))) to Color(0xFFFFF8F2)
        else -> SolidColor(Color(0xFF1A1F28).copy(alpha = 0.80f)) to Color.White
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(bgBrush, shape)
            .then(
                if (rank in 1..3) {
                    Modifier.border(0.5.dp, topSpecBrush, shape)
                } else {
                    Modifier.border(0.5.dp, Color.White.copy(alpha = 0.26f), shape)
                }
            )
            .padding(horizontal = if (labelPrefix.isNotEmpty()) 7.dp else 5.5.dp, vertical = 2.dp)
    ) {
        Text(
            text = "$labelPrefix$rank",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum"
            ),
            color = fgColor
        )
    }
}

/**
 * 榜单第 1 名全宽 Hero 杂志推荐卡：
 * 封面低饱和氛围渐变底 + 精致立体大封面 + 简介摘录 + 实测可看徽章。
 */
@Composable
private fun RankHeroBookCard(
    book: MainstreamRankBook,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    val context = LocalContext.current
    val moodColors by produceState(
        initialValue = palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.16f) to
            palette.accentGlowColor.copy(alpha = if (palette.isDark) 0.10f else 0.08f),
        key1 = book.title,
        key2 = book.coverUrl,
        key3 = palette.isDark
    ) {
        val coverAccent = CoverPaletteExtractor.extractAccentFromCover(context, book.coverUrl)
        if (coverAccent != null) {
            val tuned = CoverPaletteExtractor.adjustCoverAccentForTheme(coverAccent, palette.isDark)
            value = tuned.copy(alpha = if (palette.isDark) 0.24f else 0.18f) to
                tuned.copy(alpha = if (palette.isDark) 0.08f else 0.06f)
        } else {
            val mood = CoverPaletteExtractor.extractMood(
                bookId = "${book.platformId}_${book.title}",
                title = book.title,
                coverPathOrUrl = book.coverUrl,
                isDark = palette.isDark
            )
            value = Color(mood.primaryGlowArgb).copy(alpha = if (palette.isDark) 0.24f else 0.20f) to
                Color(mood.secondaryGlowArgb).copy(alpha = if (palette.isDark) 0.10f else 0.08f)
        }
    }
    val glowPrimary = moodColors.first
    val glowSecondary = moodColors.second
    val coverShape = remember { luminaShape(10.dp) }
    val eyebrowGold = if (palette.isDark) Color(0xFFE3C484) else Color(0xFF946E2B)

    GlassSurface(
        tier = GlassTier.CARD,
        modifier = modifier
            .fillMaxWidth()
            .luminaPressable(pressedScale = 0.985f, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        0f to glowPrimary.copy(alpha = glowPrimary.alpha * 0.85f),
                        0.58f to glowSecondary.copy(alpha = glowSecondary.alpha * 0.75f),
                        1f to Color.Transparent
                    )
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 精致立体大书封 + 香槟金 No.1 徽标
                Box(
                    modifier = Modifier.shadow(
                        elevation = if (palette.isDark) 8.dp else 6.dp,
                        shape = coverShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.22f),
                        spotColor = Color.Black.copy(alpha = 0.28f)
                    )
                ) {
                    BookCoverView(
                        title = book.title,
                        author = book.author,
                        coverPathOrUrl = book.coverUrl,
                        referer = null,
                        modifier = Modifier.width(88.dp),
                        cornerRadius = 10.dp
                    )
                    RankMedalBadge(
                        rank = book.rank.coerceAtLeast(1),
                        labelPrefix = "No.",
                        modifier = Modifier.align(Alignment.TopStart)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // 轻量化杂志眉标（去重框药丸，纯文字 + 微图标呼吸感）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoAwesome,
                                contentDescription = null,
                                tint = eyebrowGold,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "${book.platformName} · 榜首推荐",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = eyebrowGold,
                                maxLines = 1
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Verified,
                                contentDescription = null,
                                tint = semanticColors.success,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "实测找源",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = semanticColors.success,
                                maxLines = 1
                            )
                        }
                    }

                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold
                        ),
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    val metaLine = remember(book.author, book.category, book.badge) {
                        listOfNotNull(
                            book.author.takeIf { it.isNotBlank() },
                            book.category?.takeIf { it.isNotBlank() },
                            book.badge?.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")
                    }
                    if (metaLine.isNotEmpty()) {
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (!book.intro.isNullOrBlank()) {
                        Text(
                            text = book.intro,
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                            color = palette.textSecondary.copy(alpha = 0.90f),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * 榜单第 2–3 名双列精装卡：月银 / 古铜金属微渐变徽标 + 对齐双列精装书封与文字排版。
 */
@Composable
private fun RankPodiumBookCard(
    book: MainstreamRankBook,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val tagShape = remember { luminaShape(5.dp) }

    GlassSurface(
        tier = GlassTier.CARD,
        modifier = modifier.luminaPressable(pressedScale = 0.98f, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 108.dp)
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box {
                BookCoverView(
                    title = book.title,
                    author = book.author,
                    coverPathOrUrl = book.coverUrl,
                    referer = null,
                    modifier = Modifier.width(56.dp),
                    cornerRadius = 8.dp
                )
                RankMedalBadge(
                    rank = book.rank,
                    modifier = Modifier.align(Alignment.TopStart)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 18.sp
                    ),
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.author.isNotBlank()) {
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val label = book.category?.takeIf { it.isNotBlank() } ?: book.platformName
                Box(
                    modifier = Modifier
                        .clip(tagShape)
                        .background(palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.09f), tagShape)
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!book.intro.isNullOrBlank()) {
                    Text(
                        text = book.intro,
                        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                        color = palette.textSecondary.copy(alpha = 0.88f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun MainstreamRankBookCard(
    book: MainstreamRankBook,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val tagShape = remember { luminaShape(6.dp) }

    GlassSurface(
        tier = GlassTier.CARD,
        modifier = Modifier
            .fillMaxWidth()
            .luminaPressable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                BookCoverView(
                    title = book.title,
                    author = book.author,
                    coverPathOrUrl = book.coverUrl,
                    referer = null,
                    modifier = Modifier.width(56.dp),
                    cornerRadius = 7.dp
                )
                RankMedalBadge(
                    rank = book.rank,
                    modifier = Modifier.align(Alignment.TopStart)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(tagShape)
                            .background(palette.accent.copy(alpha = 0.12f), tagShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = book.platformName,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent,
                            maxLines = 1
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (book.author.isNotBlank()) {
                        Text(
                            text = book.author,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                    if (!book.category.isNullOrBlank()) {
                        Text(
                            text = book.category,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent,
                            maxLines = 1
                        )
                    }
                    if (!book.badge.isNullOrBlank()) {
                        Text(
                            text = book.badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (!book.intro.isNullOrBlank()) {
                    Text(
                        text = book.intro,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * 大厂热榜作品 → 流式三维对齐 & 真可看验货找源同窗口液态玻璃抽屉（小说与漫画通用）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RankBookSourceMatcherSheet(
    visible: Boolean,
    book: MainstreamRankBook?,
    snapshot: VerifiedSourceMatchSnapshot?,
    isMatching: Boolean,
    enabledSourceCount: Int,
    onReadNow: (OnlineBookDetail) -> Unit,
    onOpenDetail: (OnlineBookDetail) -> Unit,
    onResumeMore: () -> Unit,
    onGoManualSearch: (String) -> Unit,
    onGoImportSources: () -> Unit,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    val config = LocalLuminaConfig.current
    val isActiveTab = LocalIsActiveTab.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // 末帧数据缓存防止退场动画瞬间闪空
    var cachedBook by remember { mutableStateOf<MainstreamRankBook?>(null) }
    var cachedSnapshot by remember { mutableStateOf<VerifiedSourceMatchSnapshot?>(null) }
    if (book != null) {
        if (cachedBook?.title != book.title || cachedBook?.platformId != book.platformId) {
            cachedSnapshot = snapshot
        } else if (snapshot != null) {
            cachedSnapshot = snapshot
        }
        cachedBook = book
    }
    val activeBook = book ?: cachedBook
    val activeSnapshot = if (book != null) snapshot else cachedSnapshot

    BackHandler(enabled = isActiveTab && visible) {
        onDismiss()
    }

    val dragOffsetY = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 88.dp.toPx() }
    LaunchedEffect(visible, activeBook?.title, activeBook?.platformId) {
        if (visible) {
            dragOffsetY.snapTo(0f)
        }
    }
    val matcherNavBottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val smallBtnShape = remember { luminaShape(10.dp) }
    val handleShape = remember { luminaCapsuleShape() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(20f)
    ) {
        AnimatedVisibility(
            visible = visible && activeBook != null,
            enter = LuminaMotion.scrimEnter(config),
            exit = LuminaMotion.scrimExit(config),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (palette.isDark) 0.56f else 0.36f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }

        val useSideSheet = com.luminaread.app.ui.adaptive.LocalWindowLayoutState.current.isExpanded
        val matcherAdaptiveInsets = com.luminaread.app.ui.adaptive.LocalAdaptiveContentInsets.current
        AnimatedVisibility(
            visible = visible && activeBook != null,
            enter = LuminaMotion.sheetSlideEnter(fromEnd = useSideSheet, config = config),
            exit = LuminaMotion.sheetSlideExit(toEnd = useSideSheet, config = config),
            modifier = Modifier.align(if (useSideSheet) Alignment.CenterEnd else Alignment.BottomCenter)
        ) {
            val renderBook = activeBook ?: return@AnimatedVisibility
            val isComic = renderBook.mediaType == 2
            var showFailedList by remember(renderBook.title, renderBook.platformId) { mutableStateOf(false) }

            val candidates = activeSnapshot?.candidates.orEmpty()
            val verifiedList = remember(candidates) { candidates.filter { it.status == VerifiedSourceStatus.VERIFIED } }
            val verifyingList = remember(candidates) { candidates.filter { it.status == VerifiedSourceStatus.VERIFYING } }
            val failedList = remember(candidates) { candidates.filter { it.status == VerifiedSourceStatus.FAILED } }
            val firstVerifiedDetail = verifiedList.firstOrNull()?.prefetchedDetail

            GlassSurface(
                tier = GlassTier.SHEET,
                dockedEdge = if (useSideSheet) null else GlassDockedEdge.BOTTOM,
                modifier = (if (useSideSheet) {
                    Modifier
                        .padding(
                            top = matcherAdaptiveInsets.topInset + 12.dp,
                            end = matcherAdaptiveInsets.rightInset + 14.dp,
                            bottom = matcherNavBottomInset + 12.dp
                        )
                        .width(430.dp)
                        .fillMaxHeight()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 620.dp)
                        .fillMaxHeight(0.84f)
                        .graphicsLayer {
                            translationY = dragOffsetY.value.coerceAtLeast(0f)
                        }
                }).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            top = if (useSideSheet) 14.dp else 0.dp,
                            bottom = if (useSideSheet) 10.dp else matcherNavBottomInset
                        )
                ) {
                    // 仅手机/窄窗底部弹窗显示下拉抓手；平板悬浮侧卡彻底隐藏手机拖条
                    if (!useSideSheet) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(dismissThresholdPx, config) {
                                    detectVerticalDragGestures(
                                        onDragEnd = {
                                            if (dragOffsetY.value >= dismissThresholdPx) {
                                                onDismiss()
                                            } else {
                                                scope.launch {
                                                    dragOffsetY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            scope.launch {
                                                dragOffsetY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                            }
                                        },
                                        onVerticalDrag = { _, dragAmount ->
                                            val next = (dragOffsetY.value + dragAmount).coerceAtLeast(0f)
                                            scope.launch { dragOffsetY.snapTo(next) }
                                        }
                                    )
                                }
                                .padding(top = 10.dp, bottom = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(4.dp)
                                    .clip(handleShape)
                                    .background(palette.textSecondary.copy(alpha = 0.34f))
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 18.dp, vertical = 4.dp)
                    ) {
                        // 0ms 秒开：大厂作品头卡
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BookCoverView(
                                title = renderBook.title,
                                author = renderBook.author,
                                coverPathOrUrl = renderBook.coverUrl,
                                referer = null,
                                modifier = Modifier.width(68.dp),
                                cornerRadius = 8.dp
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = renderBook.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        append(renderBook.author.ifBlank { "未知作者" })
                                        append(" · ")
                                        append(renderBook.platformName)
                                        append(" #")
                                        append(renderBook.rank)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary
                                )
                                if (!renderBook.category.isNullOrBlank() || !renderBook.badge.isNullOrBlank()) {
                                    Text(
                                        text = listOfNotNull(renderBook.category, renderBook.badge).joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Outlined.Close, "关闭", tint = palette.textSecondary)
                            }
                        }

                        if (!renderBook.intro.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = renderBook.intro,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // 顶部快捷操作栏：首条实测绿源就绪即刻点亮「立即阅读」
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LuminaPrimaryButton(
                                onClick = { firstVerifiedDetail?.let(onReadNow) },
                                enabled = firstVerifiedDetail != null,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.MenuBook, null, modifier = Modifier.size(17.dp))
                                Text(
                                    text = if (firstVerifiedDetail != null) {
                                        if (isComic) "立即看漫（已验货秒开）" else "立即阅读（已验货秒开）"
                                    } else if (isMatching) {
                                        "正在全源精准验货..."
                                    } else {
                                        "暂未找到可用源"
                                    },
                                    maxLines = 1
                                )
                            }
                            LuminaSecondaryButton(
                                onClick = {
                                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("book_title", renderBook.title))
                                    onShowMessage("已复制书名「${renderBook.title}」")
                                },
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                modifier = Modifier.height(44.dp)
                            ) {
                                Icon(Icons.Outlined.ContentCopy, "复制书名", modifier = Modifier.size(16.dp))
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // 实时扫描与验货状态条
                        val scanned = activeSnapshot?.scannedSources ?: 0
                        val total = activeSnapshot?.totalSources ?: enabledSourceCount
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = when {
                                    enabledSourceCount == 0 -> "尚未启用任何${if (isComic) "漫画" else "小说"}源"
                                    isMatching -> "流式验货中：$scanned / $total 源 · 实测可看 ${verifiedList.size} 源"
                                    activeSnapshot?.pausedByQuota == true -> "已找到 ${verifiedList.size} 个实测可看源（已扫描 $scanned / $total 源）"
                                    else -> "扫描完成：$scanned / $total 源 · 实测可看 ${verifiedList.size} 源"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = if (verifiedList.isNotEmpty()) semanticColors.success else palette.accent
                            )
                            if (activeSnapshot?.pausedByQuota == true && activeSnapshot.hasMoreSources && !isMatching) {
                                TextButton(onClick = onResumeMore, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                                    Text("继续深挖更多源", color = palette.accent, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        if (isMatching && total > 0) {
                            Spacer(modifier = Modifier.height(4.dp))
                            LuminaProgressBar(
                                progress = { (scanned.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f) },
                                color = palette.accent,
                                trackColor = palette.divider.copy(alpha = 0.55f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(handleShape)
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        HorizontalDivider(color = palette.divider.copy(alpha = 0.7f))
                        Spacer(modifier = Modifier.height(6.dp))

                        // 主体候选源列表 / 三层搜不到兜底
                        when {
                            enabledSourceCount == 0 -> {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            "导入并启用${if (isComic) "漫画" else "小说"}书源后，点击热榜即可自动验货开读",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = palette.textSecondary
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        LuminaPrimaryButton(onClick = onGoImportSources) {
                                            Text("去导入书源")
                                        }
                                    }
                                }
                            }

                            !isMatching && verifiedList.isEmpty() && verifyingList.isEmpty() -> {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.padding(horizontal = 18.dp)
                                    ) {
                                        Text(
                                            text = "当前启用的 $enabledSourceCount 个${if (isComic) "漫画" else "小说"}源暂未验出可看正文",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = palette.textPrimary
                                        )
                                        Text(
                                            text = "可能是新书尚未收录，或书名带副标题；可改关键词手动搜，或导入更多书源。",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.textSecondary
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            LuminaPrimaryButton(onClick = { onGoManualSearch(renderBook.title) }) {
                                                Text("改关键词搜")
                                            }
                                            LuminaSecondaryButton(onClick = onGoImportSources) {
                                                Text("管理 / 导入源")
                                            }
                                        }
                                    }
                                }
                            }

                            else -> {
                                val matcherListState = rememberLazyListState()
                                LaunchedEffect(renderBook.title, renderBook.platformId) {
                                    matcherListState.scrollToItem(0)
                                }
                                LazyColumn(
                                    state = matcherListState,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clipToBounds()
                                ) {
                                    itemsIndexed(
                                        items = verifiedList,
                                        key = { idx, it -> "v_${idx}_${it.item.sourceUrl}_${it.item.bookUrl}" },
                                        contentType = { _, _ -> "verified_source_row" }
                                    ) { _, cand ->
                                        VerifiedSourceRow(
                                            candidate = cand,
                                            isComic = isComic,
                                            onClick = { cand.prefetchedDetail?.let(onOpenDetail) }
                                        )
                                    }
                                    itemsIndexed(
                                        items = verifyingList,
                                        key = { idx, it -> "p_${idx}_${it.item.sourceUrl}_${it.item.bookUrl}" },
                                        contentType = { _, _ -> "verifying_source_row" }
                                    ) { _, cand ->
                                        VerifiedSourceRow(
                                            candidate = cand,
                                            isComic = isComic,
                                            onClick = {}
                                        )
                                    }
                                    if (failedList.isNotEmpty()) {
                                        item(key = "failed_toggle", contentType = "failed_toggle") {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(smallBtnShape)
                                                    .luminaPressable(pressedScale = 0.985f) { showFailedList = !showFailedList }
                                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = "已自动过滤 ${failedList.size} 个不可看 / 残缺源",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = palette.textSecondary
                                                )
                                                Icon(
                                                    imageVector = if (showFailedList) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                                    contentDescription = null,
                                                    tint = palette.textSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        if (showFailedList) {
                                            itemsIndexed(
                                                items = failedList,
                                                key = { idx, it -> "f_${idx}_${it.item.sourceUrl}_${it.item.bookUrl}" },
                                                contentType = { _, _ -> "failed_source_row" }
                                            ) { _, cand ->
                                                VerifiedSourceRow(
                                                    candidate = cand,
                                                    isComic = isComic,
                                                    onClick = {}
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
    }
}

@Composable
private fun VerifiedSourceRow(
    candidate: VerifiedSourceCandidate,
    isComic: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    val isVerified = candidate.status == VerifiedSourceStatus.VERIFIED
    val isVerifying = candidate.status == VerifiedSourceStatus.VERIFYING
    val isPaginatedVerified = isVerified && candidate.tocIncomplete
    val toneColor = if (isPaginatedVerified) semanticColors.warning else semanticColors.success
    val bgColor = when (candidate.status) {
        VerifiedSourceStatus.VERIFIED -> toneColor.copy(alpha = if (palette.isDark) 0.14f else 0.08f)
        VerifiedSourceStatus.VERIFYING -> palette.surfaceVariant.copy(alpha = 0.55f)
        VerifiedSourceStatus.FAILED -> palette.surfaceVariant.copy(alpha = 0.30f)
    }
    val borderColor = when (candidate.status) {
        VerifiedSourceStatus.VERIFIED -> toneColor.copy(alpha = 0.38f)
        VerifiedSourceStatus.VERIFYING -> palette.divider
        VerifiedSourceStatus.FAILED -> palette.divider.copy(alpha = 0.5f)
    }

    LuminaSubCard(
        shape = luminaShape(12.dp),
        containerColor = bgColor,
        borderColor = borderColor,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        onClick = if (isVerified) onClick else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (candidate.status) {
                VerifiedSourceStatus.VERIFIED -> Icon(
                    if (isPaginatedVerified) Icons.Outlined.AutoAwesome else Icons.Outlined.CheckCircle,
                    null,
                    tint = toneColor,
                    modifier = Modifier.size(20.dp)
                )
                VerifiedSourceStatus.VERIFYING -> CircularProgressIndicator(
                    color = palette.accent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
                VerifiedSourceStatus.FAILED -> Icon(
                    Icons.Outlined.ErrorOutline,
                    null,
                    tint = palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = candidate.item.sourceName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isVerified || isVerifying) palette.textPrimary else palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = candidate.matchReason,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        maxLines = 1
                    )
                }
                val sub = when (candidate.status) {
                    VerifiedSourceStatus.VERIFIED -> buildString {
                        val unit = if (isComic) "话" else "章"
                        val chapterLabel = if (candidate.tocIncomplete) {
                            "${candidate.chapterCount}+$unit（分页目录）"
                        } else {
                            "${candidate.chapterCount}$unit"
                        }
                        append("✓ 实测可看 · $chapterLabel")
                        if (candidate.elapsedMs > 0L) append(" · ${candidate.elapsedMs}ms")
                        if (!candidate.previewSample.isNullOrBlank()) append(" · ${candidate.previewSample}")
                    }
                    VerifiedSourceStatus.VERIFYING -> "正在实测目录与首${if (isComic) "话出图" else "章正文"}..."
                    VerifiedSourceStatus.FAILED -> candidate.failReason ?: "目录或正文不可用"
                }
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (isVerified) toneColor else palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isVerified) {
                Text(
                    text = "详情",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent
                )
            }
        }
    }
}

/**
 * 紧凑下拉小胶囊（平台 / 地区 / 进度 / 排序），彻底解决多排平铺挤压屏幕问题。
 */
@Composable
private fun CompactFilterDropdownPill(
    label: String,
    accentHighlight: Boolean = false,
    options: List<Pair<String, String>>,
    selectedId: String,
    onSelect: (String) -> Unit
) {
    val palette = LocalReaderPalette.current
    val capsuleShape = remember { luminaCapsuleShape() }
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(capsuleShape)
                .background(
                    if (accentHighlight) palette.accent.copy(alpha = 0.14f)
                    else palette.surface.copy(alpha = if (palette.isDark) 0.55f else 0.78f),
                    capsuleShape
                )
                .border(
                    width = 0.65.dp,
                    color = if (accentHighlight) palette.accent.copy(alpha = 0.55f) else palette.divider,
                    shape = capsuleShape
                )
                .luminaPressable(pressedScale = 0.96f) { expanded = true }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (accentHighlight) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (accentHighlight) palette.accent else palette.textPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = if (accentHighlight) palette.accent else palette.textSecondary,
                modifier = Modifier.size(14.dp)
            )
        }
        LuminaDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { (id, text) ->
                LuminaDropdownItem(
                    text = text,
                    selected = id == selectedId,
                    onClick = {
                        expanded = false
                        onSelect(id)
                    }
                )
            }
        }
    }
}

/**
 * 统一大厂书城视图（热榜 + 全分类无限书库合一，极简 2 行紧凑控制条）：
 * - 行 A（34dp）：[ 平台 ▾ ] + 可选紧凑下拉筛选（仅全分类且支持时露出）+ [ 全部 ▾ ] 分组矩阵 + 刷新；
 * - 行 B（32dp）：同一行融合「🔥 实时热榜」与「全部分类（无限分页）」胶囊条；
 * - 列表向下滚动时通知外层柔和收起搜索栏，释放 ~80% 屏幕视野；点书无缝直通流式三维验货找源。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UnifiedMallPane(
    isComicMode: Boolean,
    selectedPlatformId: String,
    selectedTabId: String,
    selectedTabIsRank: Boolean,
    selectedRegionId: String,
    selectedStatusId: String,
    selectedSortId: String,
    books: List<MainstreamRankBook>,
    currentPage: Int,
    hasMore: Boolean,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    errorMessage: String?,
    isExpanded: Boolean,
    startPadding: Dp,
    endPadding: Dp,
    topContentPadding: Dp = 2.dp,
    searchHeaderSlot: (@Composable () -> Unit)? = null,
    onSelectPlatform: (String) -> Unit,
    onSelectTab: (tabId: String, isRank: Boolean) -> Unit,
    onSelectRegion: (String) -> Unit,
    onSelectStatus: (String) -> Unit,
    onSelectSort: (String) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onSelectBook: (MainstreamRankBook) -> Unit,
    onSwitchToMySources: () -> Unit,
    onScrolledDownChanged: (Boolean) -> Unit
) {
    val palette = LocalReaderPalette.current
    val bottomClearance = LocalBottomBarClearance.current
    val platforms: List<UnifiedMallPlatform> = remember(isComicMode) {
        if (isComicMode) MainstreamBookstoreService.COMIC_MALL_PLATFORMS else MainstreamBookstoreService.NOVEL_MALL_PLATFORMS
    }
    val activePlatform = remember(platforms, selectedPlatformId) {
        platforms.firstOrNull { it.id == selectedPlatformId } ?: platforms.first()
    }
    val platformOptions = remember(platforms) {
        platforms.map { p ->
            val shortName = when (p.id) {
                MainstreamBookstoreService.MALL_QIDIAN -> "起点"
                MainstreamBookstoreService.MALL_ZONGHENG -> "纵横"
                MainstreamBookstoreService.MALL_JJWXC -> "晋江"
                MainstreamBookstoreService.MALL_SFACG -> "菠萝包"
                MainstreamBookstoreService.MALL_QIMAO -> "七猫"
                MainstreamBookstoreService.MALL_17K -> "17K"
                MainstreamBookstoreService.MALL_KUAIKAN -> "快看"
                MainstreamBookstoreService.MALL_QQCOMIC -> "腾讯"
                MainstreamBookstoreService.MALL_BILICOMIC -> "B站"
                else -> p.name
            }
            p.id to shortName
        }
    }
    val allTabs = remember(activePlatform) { activePlatform.allTabs }
    val activeTab = remember(allTabs, selectedTabId, selectedTabIsRank) {
        allTabs.firstOrNull { it.id == selectedTabId && it.isRank == selectedTabIsRank }
            ?: allTabs.firstOrNull { it.id == selectedTabId }
            ?: allTabs.first()
    }
    val hasBothModes = activePlatform.rankTabs.isNotEmpty() && activePlatform.categoryTabs.isNotEmpty()
    val visibleTabs = remember(activePlatform, activeTab.isRank, hasBothModes) {
        when {
            !hasBothModes -> activePlatform.allTabs
            activeTab.isRank -> activePlatform.rankTabs
            else -> activePlatform.categoryTabs
        }
    }
    val tabOptions = remember(visibleTabs) {
        visibleTabs.map { tab ->
            val key = "${if (tab.isRank) "R" else "C"}::${tab.id}"
            key to tab.title
        }
    }
    val activeTabKey = "${if (activeTab.isRank) "R" else "C"}::${activeTab.id}"
    var expandCatalogMatrix by remember(activePlatform.id, activeTab.isRank) { mutableStateOf(false) }

    val gridState = rememberLazyGridState()
    val isScrolledDown by remember {
        derivedStateOf { gridState.firstVisibleItemIndex >= 2 }
    }
    LaunchedEffect(isScrolledDown) {
        onScrolledDownChanged(isScrolledDown)
    }

    val shouldTriggerLoadMore by remember(books.size, hasMore, isLoading, isLoadingMore, activeTab.isRank) {
        derivedStateOf {
            if (activeTab.isRank || !hasMore || isLoading || isLoadingMore || books.isEmpty()) {
                false
            } else {
                val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= books.size - 4
            }
        }
    }
    LaunchedEffect(shouldTriggerLoadMore) {
        if (shouldTriggerLoadMore) {
            onLoadMore()
        }
    }

    val showFilters = !activeTab.isRank &&
        (activePlatform.regions.isNotEmpty() || activePlatform.statuses.isNotEmpty() || activePlatform.sorts.isNotEmpty())
    val showExpandBtn = visibleTabs.size > 4 || showFilters

    val mallControlsHeader: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth()) {
            searchHeaderSlot?.invoke()
            // 第 3 层（平台与榜单去药丸减重）：Apple Music / App Store 风格轻盈文字平台栏 + 刷新
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EditorialPlatformTabRow(
                    options = platformOptions,
                    selected = activePlatform.id,
                    onSelect = onSelectPlatform,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onRefresh,
                    enabled = !isLoading,
                    modifier = Modifier.size(30.dp)
                ) {
                    if (isLoading && books.isNotEmpty()) {
                        CircularProgressIndicator(
                            color = palette.accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(15.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "刷新",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
            HorizontalDivider(
                color = palette.divider.copy(alpha = 0.45f),
                thickness = 0.5.dp
            )

            // 轻盈次级条：内联「热榜 / 分类」文字切换 + 极轻柔底子榜文字条 + 轻量「全部/筛选 ▾」
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
            if (hasBothModes) {
                val config = LocalLuminaConfig.current
                val modeShape = remember { luminaCapsuleShape() }
                val modeTrackStyle = remember(
                    config.glassMode,
                    config.activeGlassPresetId,
                    config.glassOpacity,
                    config.eInkFastMode,
                    palette.isDark,
                    palette.surface,
                    palette.surfaceVariant,
                    palette.divider
                ) {
                    com.luminaread.app.ui.glass.resolveControlTrackStyle(
                        config = config,
                        isDark = palette.isDark,
                        surfaceColor = palette.surface,
                        surfaceVariantColor = palette.surfaceVariant,
                        dividerColor = palette.divider
                    )
                }
                val modeGlaze = remember(
                    palette.accent,
                    palette.textPrimary,
                    palette.surface,
                    palette.isDark,
                    config.glassMode,
                    config.activeGlassPresetId,
                    config.glassOpacity,
                    config.eInkFastMode,
                    config.controlSurfaceStyle
                ) {
                    com.luminaread.app.ui.glass.AccentGlazeTokens.segmentedThumb(
                        accent = palette.accent,
                        textPrimary = palette.textPrimary,
                        isDark = palette.isDark,
                        config = config,
                        surfaceColor = palette.surface
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(modeShape)
                        .background(modeTrackStyle.containerBrush, modeShape)
                        .border(modeTrackStyle.borderWidth, modeTrackStyle.borderBrush, modeShape)
                        .padding(2.5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(true to "热榜", false to "分类").forEach { (isRankBtn, label) ->
                        val active = activeTab.isRank == isRankBtn
                        Box(
                            modifier = Modifier
                                .then(
                                    if (active && modeGlaze.shadowElevation > 0.dp) {
                                        Modifier.shadow(
                                            elevation = modeGlaze.shadowElevation,
                                            shape = modeShape,
                                            clip = false,
                                            ambientColor = modeGlaze.ambientShadowColor,
                                            spotColor = modeGlaze.spotShadowColor
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clip(modeShape)
                                .then(
                                    if (active) {
                                        Modifier
                                            .background(modeGlaze.fillBrush, modeShape)
                                            .border(0.75.dp, modeGlaze.borderBrush, modeShape)
                                    } else {
                                        Modifier
                                    }
                                )
                                .luminaPressable(pressedScale = 0.96f) {
                                    if (isRankBtn && !activeTab.isRank) {
                                        activePlatform.rankTabs.firstOrNull()?.let { onSelectTab(it.id, true) }
                                    } else if (!isRankBtn && activeTab.isRank) {
                                        activePlatform.categoryTabs.firstOrNull()?.let { onSelectTab(it.id, false) }
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 3.5.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (active) modeGlaze.contentColor else palette.textSecondary
                            )
                        }
                    }
                }
            }

            EditorialSubTabRow(
                options = tabOptions,
                selected = activeTabKey,
                onSelect = { key ->
                    val isRank = key.startsWith("R::")
                    val rawId = key.substringAfter("::")
                    onSelectTab(rawId, isRank)
                },
                modifier = Modifier.weight(1f)
            )

            if (showExpandBtn) {
                val expandCapsule = remember { luminaCapsuleShape() }
                Row(
                    modifier = Modifier
                        .clip(expandCapsule)
                        .background(
                            if (expandCatalogMatrix) {
                                palette.accent.copy(alpha = if (palette.isDark) 0.18f else 0.10f)
                            } else {
                                Color.Transparent
                            },
                            expandCapsule
                        )
                        .luminaPressable(pressedScale = 0.95f) { expandCatalogMatrix = !expandCatalogMatrix }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = when {
                            expandCatalogMatrix -> "收起"
                            showFilters -> "筛选"
                            else -> "全部"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = if (expandCatalogMatrix) palette.accent else palette.textSecondary
                    )
                    Icon(
                        imageVector = if (expandCatalogMatrix) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = if (expandCatalogMatrix) palette.accent else palette.textSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }

        // 展开面板：收拢全部细分分类 + 地区/进度/排序筛选，不占主屏行数
        LuminaAnimatedExpand(visible = expandCatalogMatrix) {
            GlassSurface(
                tier = GlassTier.CARD,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (showFilters) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (activePlatform.regions.isNotEmpty()) {
                                val cur = activePlatform.regions.firstOrNull { it.id == selectedRegionId } ?: activePlatform.regions.first()
                                CompactFilterDropdownPill(
                                    label = cur.name,
                                    options = activePlatform.regions.map { it.id to it.name },
                                    selectedId = cur.id,
                                    onSelect = onSelectRegion
                                )
                            }
                            if (activePlatform.statuses.isNotEmpty()) {
                                val cur = activePlatform.statuses.firstOrNull { it.id == selectedStatusId } ?: activePlatform.statuses.first()
                                CompactFilterDropdownPill(
                                    label = cur.name,
                                    options = activePlatform.statuses.map { it.id to it.name },
                                    selectedId = cur.id,
                                    onSelect = onSelectStatus
                                )
                            }
                            if (activePlatform.sorts.isNotEmpty()) {
                                val cur = activePlatform.sorts.firstOrNull { it.id == selectedSortId } ?: activePlatform.sorts.first()
                                CompactFilterDropdownPill(
                                    label = cur.name,
                                    options = activePlatform.sorts.map { it.id to it.name },
                                    selectedId = cur.id,
                                    onSelect = onSelectSort
                                )
                            }
                        }
                    }
                    Text(
                        text = if (activeTab.isRank) "🔥 ${activePlatform.name}全部热榜" else "${activePlatform.name}全部分类（下滑无限翻页）",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        visibleTabs.forEach { tab ->
                            val selected = tab.id == activeTab.id && tab.isRank == activeTab.isRank
                            CatalogMatrixChip(
                                label = tab.title,
                                selected = selected,
                                onClick = {
                                    expandCatalogMatrix = false
                                    onSelectTab(tab.id, tab.isRank)
                                }
                            )
                        }
                    }
                }
            }
        }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        when {
            isLoading && books.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = startPadding, end = endPadding, top = topContentPadding)
                ) {
                    mallControlsHeader()
                }
                BookstoreGlassSkeletonList(
                    statusLabel = "正在加载${activePlatform.name} · ${activeTab.title}...",
                    horizontalStart = startPadding,
                    horizontalEnd = endPadding,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }

            !isLoading && books.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = startPadding, end = endPadding, top = topContentPadding)
                ) {
                    mallControlsHeader()
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 28.dp)
                    ) {
                        Text(
                            text = errorMessage ?: "${activePlatform.name}暂时未能拉取数据（如开 VPN 可尝试切换其他书城）",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(onClick = onRefresh) { Text("重试刷新", color = palette.accent) }
                            TextButton(onClick = onSwitchToMySources) { Text("切到我的书源", color = palette.accent) }
                        }
                    }
                }
            }

            else -> {
                val cols = if (isExpanded) 2 else 1
                val useEditorialRankLayout = activeTab.isRank && books.isNotEmpty()
                val heroBook = if (useEditorialRankLayout) books.firstOrNull() else null
                val podiumBooks = remember(books, useEditorialRankLayout) {
                    if (useEditorialRankLayout && books.size > 1) books.subList(1, minOf(3, books.size)) else emptyList()
                }
                val listBooks = remember(books, useEditorialRankLayout) {
                    when {
                        !useEditorialRankLayout -> books
                        books.size > 3 -> books.drop(3)
                        else -> emptyList()
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    state = gridState,
                    contentPadding = PaddingValues(
                        start = startPadding,
                        end = endPadding,
                        top = topContentPadding,
                        bottom = bottomClearance
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(
                        span = { GridItemSpan(cols) },
                        key = "mall_controls_header",
                        contentType = "mall_controls_header"
                    ) {
                        mallControlsHeader()
                    }
                    if (heroBook != null) {
                        item(
                            span = { GridItemSpan(cols) },
                            key = "mall_hero_${heroBook.platformId}_${activeTabKey}_${heroBook.rank}_${heroBook.title}",
                            contentType = "rank_hero_card"
                        ) {
                            RankHeroBookCard(
                                book = heroBook,
                                onClick = { onSelectBook(heroBook) }
                            )
                        }
                    }
                    if (podiumBooks.isNotEmpty()) {
                        item(
                            span = { GridItemSpan(cols) },
                            key = "mall_podium_${activePlatform.id}_$activeTabKey",
                            contentType = "rank_podium_row"
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                podiumBooks.forEach { podiumBook ->
                                    RankPodiumBookCard(
                                        book = podiumBook,
                                        onClick = { onSelectBook(podiumBook) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (podiumBooks.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    itemsIndexed(
                        items = listBooks,
                        key = { idx, it -> "${idx}_${it.platformId}_${activeTabKey}_${it.rank}_${it.title}" },
                        contentType = { _, _ -> "unified_mall_book_card" }
                    ) { _, book ->
                        MainstreamRankBookCard(
                            book = book,
                            onClick = { onSelectBook(book) }
                        )
                    }

                    if (!activeTab.isRank) {
                        item(span = { GridItemSpan(cols) }, key = "mall_footer", contentType = "mall_footer") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                when {
                                    isLoadingMore -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                color = palette.accent,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "正在加载第 ${currentPage + 1} 页...",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = palette.textSecondary
                                            )
                                        }
                                    }
                                    hasMore -> {
                                        TextButton(onClick = onLoadMore) {
                                            Text(
                                                text = "已加载 ${books.size} 本 · 加载下一页",
                                                color = palette.accent,
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    }
                                    else -> {
                                        Text(
                                            text = "已展示全部 ${books.size} 本作品",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.textSecondary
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

@Composable
private fun CatalogMatrixChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val capsuleShape = remember { luminaCapsuleShape() }
    Box(
        modifier = Modifier
            .clip(capsuleShape)
            .background(
                if (selected) palette.accent.copy(alpha = 0.16f) else palette.surfaceVariant.copy(alpha = 0.65f),
                capsuleShape
            )
            .border(
                width = if (selected) 0.75.dp else 0.5.dp,
                color = if (selected) palette.accent.copy(alpha = 0.45f) else palette.divider.copy(alpha = 0.65f),
                shape = capsuleShape
            )
            .luminaPressable(pressedScale = 0.96f, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) palette.accent else palette.textPrimary
        )
    }
}

/**
 * 大厂目录秒搜结果页：先呈现主流平台干净高清封面/作者/简介，点中作品才触发本地 600+ 书源流式验货；
 * 底部常驻「没找到？直接搜我的书源」一键兜底，冷门小众书零遗漏。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MainstreamMetaSearchPane(
    isComicMode: Boolean,
    keyword: String,
    isSearching: Boolean,
    hasQueried: Boolean,
    results: List<MainstreamRankBook>,
    searchHistory: List<String>,
    enabledSourceCount: Int,
    isExpanded: Boolean,
    startPadding: Dp,
    endPadding: Dp,
    onClickHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onSelectMetaBook: (MainstreamRankBook) -> Unit,
    onFallbackDirectSourceSearch: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val bottomClearance = LocalBottomBarClearance.current
    val platformHint = if (isComicMode) "快看 · 腾讯动漫 · 漫客栈 · 咚漫" else "微信读书 · 起点 · 纵横 · 菠萝包 · 晋江"

    when {
        isSearching && results.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = palette.accent, strokeWidth = 2.5.dp)
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "正在秒搜主流大厂目录...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = platformHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
            }
        }

        !hasQueried && results.isEmpty() -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = startPadding, end = endPadding, top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "优先并发秒查 $platformHint 正版书库，点选心仪作品后再流式验货本地 $enabledSourceCount 个书源。",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textSecondary
                )
                if (searchHistory.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "搜索历史",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary
                        )
                        TextButton(onClick = onClearHistory) {
                            Text("清空", color = palette.textSecondary, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        searchHistory.forEach { term ->
                            CatalogMatrixChip(
                                label = term,
                                selected = false,
                                onClick = { onClickHistory(term) }
                            )
                        }
                    }
                }
            }
        }

        results.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 28.dp)
                ) {
                    Text(
                        text = "主流大厂目录暂未找到「$keyword」",
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "可能是冷门/同人/小众作品，可直接用你导入的本地书源全网并发直搜。",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary
                    )
                    LuminaPrimaryButton(onClick = onFallbackDirectSourceSearch) {
                        Text(text = "直接搜我的 $enabledSourceCount 个书源")
                    }
                }
            }
        }

        else -> {
            val cols = if (isExpanded) 2 else 1
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                contentPadding = PaddingValues(
                    start = startPadding,
                    end = endPadding,
                    top = 4.dp,
                    bottom = bottomClearance
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item(span = { GridItemSpan(cols) }, key = "meta_search_header", contentType = "meta_search_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isSearching) {
                            CircularProgressIndicator(
                                color = palette.accent,
                                strokeWidth = 1.8.dp,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Text(
                            text = if (isSearching) {
                                "已找到 ${results.size} 部 · 正在补充更多平台…"
                            } else {
                                "大厂目录匹配 ${results.size} 部"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textSecondary
                        )
                    }
                }
                itemsIndexed(
                    items = results,
                    key = { idx, it -> "meta_${idx}_${it.platformId}_${it.rank}_${it.title}_${it.author}" },
                    contentType = { _, _ -> "meta_search_book_card" }
                ) { _, book ->
                    MainstreamRankBookCard(
                        book = book,
                        onClick = { onSelectMetaBook(book) }
                    )
                }
                item(span = { GridItemSpan(cols) }, key = "meta_search_fallback_footer", contentType = "meta_search_fallback_footer") {
                    GlassSurface(
                        tier = GlassTier.CARD,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .luminaPressable(onClick = onFallbackDirectSourceSearch)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "没找到想要的？直接搜我的书源",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.textPrimary
                                )
                                Text(
                                    text = "立即对已启用的 $enabledSourceCount 个${if (isComicMode) "漫画" else "小说"}源并发直搜",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary
                                )
                            }
                            Text(
                                text = "全源直搜 ›",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 书城榜单/平台切换期间的克制玻璃微光骨架占位列表，消除突然空白跳出感。
 */
@Composable
private fun BookstoreGlassSkeletonList(
    statusLabel: String,
    horizontalStart: Dp,
    horizontalEnd: Dp,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val isActiveTab = LocalIsActiveTab.current
    val shimmerAlpha = if (!isActiveTab || config.eInkFastMode || LuminaMotion.isMotionDisabled(config)) {
        0.14f
    } else {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "bookstore_skeleton_pulse")
        val a by transition.animateFloat(
            initialValue = 0.08f,
            targetValue = 0.19f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                animation = androidx.compose.animation.core.tween(900),
                repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
            ),
            label = "bookstore_skeleton_alpha"
        )
        a
    }
    val cardShape = remember(config.cornerRadiusStyle) {
        luminaShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle))
    }
    val barColor = palette.textSecondary.copy(alpha = shimmerAlpha)
    Column(
        modifier = modifier.padding(start = horizontalStart, end = horizontalEnd, top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            if (isActiveTab && !config.eInkFastMode && !LuminaMotion.isMotionDisabled(config)) {
                CircularProgressIndicator(color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
            } else {
                CircularProgressIndicator(progress = { 0.35f }, color = palette.accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
            }
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelMedium,
                color = palette.textSecondary
            )
        }
        repeat(5) {
            GlassSurface(
                tier = GlassTier.CARD,
                shape = cardShape,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .height(78.dp)
                            .clip(luminaShape(7.dp))
                            .background(barColor)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.56f)
                                .height(15.dp)
                                .clip(luminaShape(6.dp))
                                .background(barColor)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.36f)
                                .height(11.dp)
                                .clip(luminaShape(5.dp))
                                .background(barColor)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.88f)
                                .height(11.dp)
                                .clip(luminaShape(5.dp))
                                .background(barColor)
                        )
                    }
                }
            }
        }
    }
}
