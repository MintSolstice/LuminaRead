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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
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
import com.luminaread.app.core.source.BookstorePlatform
import com.luminaread.app.core.source.MainstreamBookstoreService
import com.luminaread.app.core.source.MainstreamRankBook
import com.luminaread.app.core.source.MainstreamRankPlatform
import com.luminaread.app.core.source.MainstreamRankService
import com.luminaread.app.core.source.VerifiedSourceCandidate
import com.luminaread.app.core.source.VerifiedSourceMatchSnapshot
import com.luminaread.app.core.source.VerifiedSourceStatus
import com.luminaread.app.ui.components.BookCoverView
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaBackdrop
import com.luminaread.app.ui.glass.LocalLuminaHazeState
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
                    items(
                        items = books,
                        key = { "${it.platformId}_${it.rank}_${it.title}" },
                        contentType = { "rank_book_card" }
                    ) { book ->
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
                            items(
                                items = verifiedList,
                                key = { "v_${it.item.sourceUrl}_${it.item.bookUrl}" }
                            ) { cand ->
                                VerifiedSourceRow(
                                    candidate = cand,
                                    isComic = isComic,
                                    onClick = { cand.prefetchedDetail?.let(onOpenDetail) }
                                )
                            }
                            items(
                                items = verifyingList,
                                key = { "p_${it.item.sourceUrl}_${it.item.bookUrl}" }
                            ) { cand ->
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
                                    items(
                                        items = failedList,
                                        key = { "f_${it.item.sourceUrl}_${it.item.bookUrl}" }
                                    ) { cand ->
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
 * 大厂全分类无限分页书库视图（小说：微信读书全量 28 类 + 纵横网文 20 类；漫画：快看 23 类 + 腾讯动漫 23 类）：
 * - 支持横向滚动 + 一键流式矩阵展开全部细分分类；
 * - 支持地区 / 连载完结 / 热门最新多维筛选；
 * - 列表滚近底部自动触发下一页无限加载；点击任意作品直通流式三维对齐 & 真可看验货找源弹窗。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MainstreamBookstorePane(
    isComicMode: Boolean,
    selectedPlatformId: String,
    selectedCategoryId: String,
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
    onSelectCategory: (String) -> Unit,
    onSelectRegion: (String) -> Unit,
    onSelectStatus: (String) -> Unit,
    onSelectSort: (String) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onSelectBook: (MainstreamRankBook) -> Unit,
    onSwitchToMySources: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val platforms: List<BookstorePlatform> = remember(isComicMode) {
        if (isComicMode) MainstreamBookstoreService.COMIC_PLATFORMS else MainstreamBookstoreService.NOVEL_PLATFORMS
    }
    val activePlatform = remember(platforms, selectedPlatformId) {
        platforms.firstOrNull { it.id == selectedPlatformId } ?: platforms.first()
    }
    val platformOptions = remember(platforms) { platforms.map { it.id to it.name } }
    val categoryOptions = remember(activePlatform) { activePlatform.categories.map { it.id to it.name } }
    val activeCatId = remember(activePlatform, selectedCategoryId) {
        if (activePlatform.categories.any { it.id == selectedCategoryId }) selectedCategoryId
        else activePlatform.categories.first().id
    }
    var expandAllCategories by remember(activePlatform.id) { mutableStateOf(false) }

    val gridState = rememberLazyGridState()
    val shouldTriggerLoadMore by remember(books.size, hasMore, isLoading, isLoadingMore) {
        derivedStateOf {
            if (!hasMore || isLoading || isLoadingMore || books.isEmpty()) {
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

    Column(modifier = Modifier.fillMaxSize()) {
        // 第一行：书库平台切换 + 展开全部分类按钮 + 刷新
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding, top = 2.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                GlassSlidingPillRow(
                    options = platformOptions,
                    selected = activePlatform.id,
                    onSelect = onSelectPlatform
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (expandAllCategories) palette.accent.copy(alpha = 0.14f) else palette.surfaceVariant.copy(alpha = 0.7f))
                    .border(
                        width = 0.6.dp,
                        color = if (expandAllCategories) palette.accent.copy(alpha = 0.55f) else palette.divider,
                        shape = RoundedCornerShape(50)
                    )
                    .clickable { expandAllCategories = !expandAllCategories }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (expandAllCategories) "收起分类" else "全部(${activePlatform.categories.size})",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (expandAllCategories) palette.accent else palette.textPrimary
                )
                Icon(
                    imageVector = if (expandAllCategories) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = if (expandAllCategories) palette.accent else palette.textSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
            IconButton(
                onClick = onRefresh,
                enabled = !isLoading,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "刷新书库",
                    tint = palette.accent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // 第二行：横向分类条 或 全量细分分类流式矩阵
        AnimatedVisibility(visible = !expandAllCategories) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassSlidingPillRow(
                    options = categoryOptions,
                    selected = activeCatId,
                    onSelect = onSelectCategory,
                    itemHorizontalPadding = 11.dp,
                    itemVerticalPadding = 5.dp
                )
            }
        }
        AnimatedVisibility(visible = expandAllCategories) {
            GlassSurface(
                tier = GlassTier.CARD,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, bottom = 6.dp)
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    activePlatform.categories.forEach { cat ->
                        val selected = cat.id == activeCatId
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (selected) palette.accent.copy(alpha = 0.16f)
                                    else palette.surfaceVariant.copy(alpha = 0.65f)
                                )
                                .border(
                                    width = if (selected) 0.85.dp else 0.5.dp,
                                    color = if (selected) palette.accent.copy(alpha = 0.65f) else palette.divider,
                                    shape = RoundedCornerShape(50)
                                )
                                .clickable {
                                    expandAllCategories = false
                                    onSelectCategory(cat.id)
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = cat.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) palette.accent else palette.textPrimary
                            )
                        }
                    }
                }
            }
        }

        // 第三行（可选）：地区 / 进度 / 排序紧凑多维筛选条
        if (activePlatform.regions.isNotEmpty() || activePlatform.statuses.isNotEmpty() || activePlatform.sorts.isNotEmpty()) {
            val activeRegion = selectedRegionId.ifBlank { activePlatform.regions.firstOrNull()?.id.orEmpty() }
            val activeStatus = selectedStatusId.ifBlank { activePlatform.statuses.firstOrNull()?.id.orEmpty() }
            val activeSort = selectedSortId.ifBlank { activePlatform.sorts.firstOrNull()?.id.orEmpty() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (activePlatform.regions.isNotEmpty()) {
                    GlassSlidingPillRow(
                        options = activePlatform.regions.map { it.id to it.name },
                        selected = activeRegion,
                        onSelect = onSelectRegion,
                        itemHorizontalPadding = 10.dp,
                        itemVerticalPadding = 4.dp
                    )
                }
                if (activePlatform.statuses.isNotEmpty() || activePlatform.sorts.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (activePlatform.statuses.isNotEmpty()) {
                            Box(modifier = Modifier.weight(1f)) {
                                GlassSlidingPillRow(
                                    options = activePlatform.statuses.map { it.id to it.name },
                                    selected = activeStatus,
                                    onSelect = onSelectStatus,
                                    itemHorizontalPadding = 9.dp,
                                    itemVerticalPadding = 4.dp
                                )
                            }
                        }
                        if (activePlatform.sorts.isNotEmpty()) {
                            Box(modifier = Modifier.weight(1f)) {
                                GlassSlidingPillRow(
                                    options = activePlatform.sorts.map { it.id to it.name },
                                    selected = activeSort,
                                    onSelect = onSelectSort,
                                    itemHorizontalPadding = 9.dp,
                                    itemVerticalPadding = 4.dp
                                )
                            }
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
                            text = "正在加载${activePlatform.name}作品...",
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
                            text = errorMessage ?: "${activePlatform.name}该分类暂无数据",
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
                    items(
                        items = books,
                        key = { "${it.platformId}_${activeCatId}_${it.rank}_${it.title}" },
                        contentType = { "bookstore_book_card" }
                    ) { book ->
                        MainstreamRankBookCard(
                            book = book,
                            onClick = { onSelectBook(book) }
                        )
                    }

                    // 无限分页底部状态条（自动加载中 / 点击继续加载 / 已到底部）
                    item(span = { GridItemSpan(cols) }, key = "bookstore_footer") {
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
