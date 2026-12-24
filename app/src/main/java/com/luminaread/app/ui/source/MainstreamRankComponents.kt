package com.luminaread.app.ui.source

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.core.source.BookstoreFilterOption
import com.luminaread.app.core.source.MainstreamBookstoreService
import com.luminaread.app.core.source.MainstreamRankBook
import com.luminaread.app.core.source.MainstreamRankPlatform
import com.luminaread.app.core.source.MainstreamRankService
import com.luminaread.app.core.source.UnifiedMallPlatform
import com.luminaread.app.core.source.VerifiedSourceCandidate
import com.luminaread.app.core.source.VerifiedSourceMatchSnapshot
import com.luminaread.app.core.source.VerifiedSourceStatus
import com.luminaread.app.ui.components.BookCoverView
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaBackdrop
import com.luminaread.app.ui.glass.LocalLuminaHazeState
import com.luminaread.app.ui.glass.LuminaDropdownItem
import com.luminaread.app.ui.glass.LuminaDropdownMenu
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes

/**
 * 精致紧凑单行搜索栏：固定 44dp 高度、光标严格单行居中、占位符单行截断，彻底解决两行撑高问题。
 */
@Composable
internal fun LuminaSingleLineSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    cornerRadius: Dp = 13.dp,
    onSearchAction: (() -> Unit)? = null
) {
    val palette = LocalReaderPalette.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(cornerRadius)
    val borderColor = if (focused) palette.accent else palette.divider

    Row(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(palette.surface)
            .border(if (focused) 1.25.dp else 0.75.dp, borderColor, shape)
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = if (focused) palette.accent else palette.textSecondary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary.copy(alpha = 0.85f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = { next -> onValueChange(next.replace("\n", " ").replace("\r", "")) },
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
        if (value.isNotEmpty()) {
            IconButton(
                onClick = { onValueChange("") },
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "清空",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(16.dp)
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
        // 第一行：一级大厂平台选项 + 刷新
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding, top = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f)) {
                GlassSlidingPillRow(
                    options = platformOptions,
                    selected = activePlatform.id,
                    onSelect = onSelectPlatform
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            IconButton(
                onClick = onRefresh,
                enabled = !isLoading,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "刷新榜单",
                    tint = palette.accent,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        // 第二行：二级精准子榜单
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassSlidingPillRow(
                options = subBoardOptions,
                selected = activeBoardId,
                onSelect = onSelectSubBoard,
                itemHorizontalPadding = 11.dp,
                itemVerticalPadding = 5.dp
            )
        }

        when {
            isLoading && books.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = palette.accent, strokeWidth = 2.5.dp)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "正在同步${activePlatform.name}实时热榜...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                }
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
                if (isLoading) {
                    LinearProgressIndicator(
                        color = palette.accent,
                        trackColor = Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = startPadding, end = endPadding, bottom = 4.dp)
                            .height(2.dp)
                    )
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(if (isExpanded) 2 else 1),
                    contentPadding = PaddingValues(
                        start = startPadding,
                        end = endPadding,
                        top = 2.dp,
                        bottom = 96.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = books,
                        key = { idx, it -> "${idx}_${it.platformId}_${it.rank}_${it.title}" },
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

@Composable
private fun MainstreamRankBookCard(
    book: MainstreamRankBook,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val rankBg = when (book.rank) {
        1 -> Color(0xFFD97706)
        2 -> Color(0xFF64748B)
        3 -> Color(0xFFB45309)
        else -> palette.surfaceVariant
    }
    val rankFg = if (book.rank <= 3) Color.White else palette.textSecondary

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
                    modifier = Modifier.width(60.dp),
                    cornerRadius = 7.dp
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .clip(RoundedCornerShape(topStart = 7.dp, bottomEnd = 7.dp))
                        .background(rankBg)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = "${book.rank}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = rankFg
                    )
                }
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
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.accent.copy(alpha = 0.12f))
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
 * 大厂热榜作品 → 流式三维对齐 & 真可看验货找源弹窗（小说与漫画通用）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RankBookSourceMatcherSheet(
    book: MainstreamRankBook,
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
    val context = LocalContext.current
    val isComic = book.mediaType == 2
    @Suppress("DEPRECATION")
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showFailedList by remember { mutableStateOf(false) }

    val candidates = snapshot?.candidates.orEmpty()
    val verifiedList = remember(candidates) { candidates.filter { it.status == VerifiedSourceStatus.VERIFIED } }
    val verifyingList = remember(candidates) { candidates.filter { it.status == VerifiedSourceStatus.VERIFYING } }
    val failedList = remember(candidates) { candidates.filter { it.status == VerifiedSourceStatus.FAILED } }
    val firstVerifiedDetail = verifiedList.firstOrNull()?.prefetchedDetail

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface
    ) {
        CompositionLocalProvider(
            LocalLuminaBackdrop provides null,
            LocalLuminaHazeState provides null
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.84f)
                    .padding(horizontal = 18.dp, vertical = 6.dp)
            ) {
                // 0ms 秒开：大厂作品头卡
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BookCoverView(
                        title = book.title,
                        author = book.author,
                        coverPathOrUrl = book.coverUrl,
                        referer = null,
                        modifier = Modifier.width(68.dp),
                        cornerRadius = 8.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = book.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append(book.author.ifBlank { "未知作者" })
                                append(" · ")
                                append(book.platformName)
                                append(" #")
                                append(book.rank)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                        if (!book.category.isNullOrBlank() || !book.badge.isNullOrBlank()) {
                            Text(
                                text = listOfNotNull(book.category, book.badge).joinToString(" · "),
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

                if (!book.intro.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = book.intro,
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
                    Button(
                        onClick = { firstVerifiedDetail?.let(onReadNow) },
                        enabled = firstVerifiedDetail != null,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.MenuBook, null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (firstVerifiedDetail != null) {
                                if (isComic) "立即看漫（已验货秒开）" else "立即阅读（已验货秒开）"
                            } else if (isMatching) {
                                "正在全源精准验货..."
                            } else {
                                "暂未找到可用源"
                            },
                            color = if (firstVerifiedDetail != null) ReaderThemes.contrastTextOn(palette.accent) else palette.textSecondary,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("book_title", book.title))
                            onShowMessage("已复制书名「${book.title}」")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(44.dp)
                    ) {
                        Icon(Icons.Outlined.ContentCopy, "复制书名", tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 实时扫描与验货状态条
                val scanned = snapshot?.scannedSources ?: 0
                val total = snapshot?.totalSources ?: enabledSourceCount
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            enabledSourceCount == 0 -> "尚未启用任何${if (isComic) "漫画" else "小说"}源"
                            isMatching -> "流式验货中：$scanned / $total 源 · 实测可看 ${verifiedList.size} 源"
                            snapshot?.pausedByQuota == true -> "已找到 ${verifiedList.size} 个实测可看源（已扫描 $scanned / $total 源）"
                            else -> "扫描完成：$scanned / $total 源 · 实测可看 ${verifiedList.size} 源"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (verifiedList.isNotEmpty()) Color(0xFF2E7D4F) else palette.accent
                    )
                    if (snapshot?.pausedByQuota == true && snapshot.hasMoreSources && !isMatching) {
                        TextButton(onClick = onResumeMore, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                            Text("继续深挖更多源", color = palette.accent, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                if (isMatching && total > 0) {
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { (scanned.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f) },
                        color = palette.accent,
                        trackColor = palette.divider,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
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
                                Button(onClick = onGoImportSources, shape = RoundedCornerShape(12.dp)) {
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
                                    Button(
                                        onClick = { onGoManualSearch(book.title) },
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("改关键词搜")
                                    }
                                    OutlinedButton(
                                        onClick = onGoImportSources,
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("管理 / 导入源")
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            itemsIndexed(
                                items = verifiedList,
                                key = { idx, it -> "v_${idx}_${it.item.sourceUrl}_${it.item.bookUrl}" }
                            ) { _, cand ->
                                VerifiedSourceRow(
                                    candidate = cand,
                                    isComic = isComic,
                                    onClick = { cand.prefetchedDetail?.let(onOpenDetail) }
                                )
                            }
                            itemsIndexed(
                                items = verifyingList,
                                key = { idx, it -> "p_${idx}_${it.item.sourceUrl}_${it.item.bookUrl}" }
                            ) { _, cand ->
                                VerifiedSourceRow(
                                    candidate = cand,
                                    isComic = isComic,
                                    onClick = {}
                                )
                            }
                            if (failedList.isNotEmpty()) {
                                item(key = "failed_toggle") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { showFailedList = !showFailedList }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "已自动过滤 ${failedList.size} 个不可看 / 0章源",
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
                                        key = { idx, it -> "f_${idx}_${it.item.sourceUrl}_${it.item.bookUrl}" }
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

@Composable
private fun VerifiedSourceRow(
    candidate: VerifiedSourceCandidate,
    isComic: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val isVerified = candidate.status == VerifiedSourceStatus.VERIFIED
    val isVerifying = candidate.status == VerifiedSourceStatus.VERIFYING
    val bgColor = when (candidate.status) {
        VerifiedSourceStatus.VERIFIED -> Color(0xFF2E7D4F).copy(alpha = 0.08f)
        VerifiedSourceStatus.VERIFYING -> palette.surfaceVariant.copy(alpha = 0.55f)
        VerifiedSourceStatus.FAILED -> palette.surfaceVariant.copy(alpha = 0.30f)
    }
    val borderColor = when (candidate.status) {
        VerifiedSourceStatus.VERIFIED -> Color(0xFF2E7D4F).copy(alpha = 0.35f)
        VerifiedSourceStatus.VERIFYING -> palette.divider
        VerifiedSourceStatus.FAILED -> palette.divider.copy(alpha = 0.5f)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.75.dp, borderColor, RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = isVerified, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (candidate.status) {
                VerifiedSourceStatus.VERIFIED -> Icon(
                    Icons.Outlined.CheckCircle,
                    null,
                    tint = Color(0xFF2E7D4F),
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
                        append("✓ 实测可看 · ${candidate.chapterCount}${if (isComic) "话" else "章"}")
                        if (candidate.elapsedMs > 0L) append(" · ${candidate.elapsedMs}ms")
                        if (!candidate.previewSample.isNullOrBlank()) append(" · ${candidate.previewSample}")
                    }
                    VerifiedSourceStatus.VERIFYING -> "正在实测目录与首${if (isComic) "话出图" else "章正文"}..."
                    VerifiedSourceStatus.FAILED -> candidate.failReason ?: "目录或正文不可用"
                }
                Text(
                    text = sub,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isVerified) Color(0xFF2E7D4F) else palette.textSecondary,
                    maxLines = 2,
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
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(
                    if (accentHighlight) palette.accent.copy(alpha = 0.14f)
                    else palette.surface.copy(alpha = if (palette.isDark) 0.55f else 0.78f)
                )
                .border(
                    width = 0.65.dp,
                    color = if (accentHighlight) palette.accent.copy(alpha = 0.55f) else palette.divider,
                    shape = RoundedCornerShape(50)
                )
                .clickable { expanded = true }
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
            val label = if (tab.isRank) "🔥 ${tab.title}" else tab.title
            key to label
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

    Column(modifier = Modifier.fillMaxSize()) {
        // 行 A：大厂书城全铺开横滑直选条（零留白浪费、一眼看全所有平台、一键直切）+ 刷新
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding, top = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                GlassSlidingPillRow(
                    options = platformOptions,
                    selected = activePlatform.id,
                    onSelect = onSelectPlatform,
                    itemHorizontalPadding = 11.dp,
                    itemVerticalPadding = 5.dp
                )
            }
            IconButton(
                onClick = onRefresh,
                enabled = !isLoading,
                modifier = Modifier.size(30.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "刷新",
                    tint = palette.accent,
                    modifier = Modifier.size(17.dp)
                )
            }
        }

        // 行 B：[ 热榜 | 分类 ] 前置秒切小胶囊 + 对应子榜/分类横滑条 + 右侧「全部/筛选 ▾」
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (hasBothModes) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(palette.surface.copy(alpha = if (palette.isDark) 0.50f else 0.76f))
                        .border(0.65.dp, palette.divider, RoundedCornerShape(50))
                        .padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val onAccent = ReaderThemes.contrastTextOn(palette.accent)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (activeTab.isRank) palette.accent else Color.Transparent)
                            .clickable {
                                if (!activeTab.isRank) {
                                    activePlatform.rankTabs.firstOrNull()?.let { onSelectTab(it.id, true) }
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "热榜",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (activeTab.isRank) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (activeTab.isRank) onAccent else palette.textSecondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (!activeTab.isRank) palette.accent else Color.Transparent)
                            .clickable {
                                if (activeTab.isRank) {
                                    activePlatform.categoryTabs.firstOrNull()?.let { onSelectTab(it.id, false) }
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "分类",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (!activeTab.isRank) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (!activeTab.isRank) onAccent else palette.textSecondary
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                GlassSlidingPillRow(
                    options = tabOptions,
                    selected = activeTabKey,
                    onSelect = { key ->
                        val isRank = key.startsWith("R::")
                        val rawId = key.substringAfter("::")
                        onSelectTab(rawId, isRank)
                    },
                    itemHorizontalPadding = 10.dp,
                    itemVerticalPadding = 5.dp
                )
            }

            if (showExpandBtn) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (expandCatalogMatrix) palette.accent.copy(alpha = 0.14f) else palette.surfaceVariant.copy(alpha = 0.72f))
                        .border(
                            width = 0.6.dp,
                            color = if (expandCatalogMatrix) palette.accent.copy(alpha = 0.55f) else palette.divider,
                            shape = RoundedCornerShape(50)
                        )
                        .clickable { expandCatalogMatrix = !expandCatalogMatrix }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = when {
                            expandCatalogMatrix -> "收起"
                            showFilters -> "筛选"
                            else -> "全部"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (expandCatalogMatrix) palette.accent else palette.textPrimary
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
        AnimatedVisibility(visible = expandCatalogMatrix) {
            GlassSurface(
                tier = GlassTier.CARD,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, bottom = 6.dp)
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

        when {
            isLoading && books.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = palette.accent, strokeWidth = 2.5.dp)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "正在加载${activePlatform.name} · ${activeTab.title}...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                }
            }

            !isLoading && books.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    state = gridState,
                    contentPadding = PaddingValues(
                        start = startPadding,
                        end = endPadding,
                        top = 2.dp,
                        bottom = 96.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = books,
                        key = { idx, it -> "${idx}_${it.platformId}_${activeTabKey}_${it.rank}_${it.title}" },
                        contentType = { _, _ -> "unified_mall_book_card" }
                    ) { _, book ->
                        MainstreamRankBookCard(
                            book = book,
                            onClick = { onSelectBook(book) }
                        )
                    }

                    if (!activeTab.isRank) {
                        item(span = { GridItemSpan(cols) }, key = "mall_footer") {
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
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) palette.accent.copy(alpha = 0.16f) else palette.surfaceVariant.copy(alpha = 0.65f))
            .border(
                width = if (selected) 0.85.dp else 0.5.dp,
                color = if (selected) palette.accent.copy(alpha = 0.65f) else palette.divider,
                shape = RoundedCornerShape(50)
            )
            .clickable(onClick = onClick)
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
    val platformHint = if (isComicMode) "快看 · 腾讯动漫 · 漫客栈 · 咚漫" else "微信读书 · 起点 · 纵横 · 菠萝包 · 晋江"

    when {
        isSearching -> {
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
                    Button(
                        onClick = onFallbackDirectSourceSearch,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                    ) {
                        Text(
                            text = "直接搜我的 $enabledSourceCount 个书源",
                            color = ReaderThemes.contrastTextOn(palette.accent)
                        )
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
                    bottom = 96.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                item(span = { GridItemSpan(cols) }, key = "meta_search_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "大厂目录匹配 ${results.size} 部 · 点击作品自动验货找源",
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
                item(span = { GridItemSpan(cols) }, key = "meta_search_fallback_footer") {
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
