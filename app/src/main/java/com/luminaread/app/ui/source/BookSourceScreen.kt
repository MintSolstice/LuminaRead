package com.luminaread.app.ui.source

import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.core.model.BookSourceSummary
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.model.SourceDiagStatus
import com.luminaread.app.core.model.SourceDiagnosticReport
import com.luminaread.app.core.source.ExploreCategory
import com.luminaread.app.core.source.MainstreamRankBook
import com.luminaread.app.core.source.SniffedSourceLink
import com.luminaread.app.core.source.StandardExploreChannel
import com.luminaread.app.core.source.StandardPrimaryGroup
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.BookCoverView
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaDropdownItem
import com.luminaread.app.ui.glass.LuminaDropdownMenu
import com.luminaread.app.ui.glass.LocalLuminaBackdrop
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LocalLuminaHazeState
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.viewmodel.DownloadTaskState
import com.luminaread.app.viewmodel.EXPLORE_ALL_KEY
import com.luminaread.app.viewmodel.SourceViewModel

private val SOURCE_GROUP_SPLIT_RE = Regex("[;；,，/]+")

private fun splitSourceGroups(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.split(SOURCE_GROUP_SPLIT_RE)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
}

private const val UNGROUPED_SOURCE_KEY = "__UNGROUPED__"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookSourceScreen(
    viewModel: SourceViewModel,
    onOpenBook: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onOpenWebArticle: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current
    val context = LocalContext.current

    // 0=精选书城主屏, 1=搜书结果页, 2=书源管理页（提升到 ViewModel，从阅读页退出后 0ms 原位恢复）
    val selectedTab = state.selectedSourceTab
    val setSelectedTab: (Int) -> Unit = viewModel::setSelectedSourceTab
    val mallScrolledDown = state.mallScrolledDown
    val setMallScrolledDown: (Boolean) -> Unit = viewModel::setMallScrolledDown

    BackHandler(enabled = state.selectedBookDetail != null || state.matchingRankBook != null || selectedTab != 0) {
        when {
            state.selectedBookDetail != null -> viewModel.dismissBookDetail()
            state.matchingRankBook != null -> viewModel.dismissRankBookMatcher()
            selectedTab != 0 -> setSelectedTab(0)
        }
    }
    var showImportMenu by remember { mutableStateOf(false) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var showJsonDialog by remember { mutableStateOf(false) }
    var showWebArticleDialog by remember { mutableStateOf(false) }
    var showSubscriptionsDialog by remember { mutableStateOf(false) }

    val jsonFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importSourcesFromFileUri(uri)
    }

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let {
            onShowMessage(it)
            viewModel.consumeToast()
        }
    }

    val startPadding = if (layout.isCompact) 16.dp else 94.dp
    val endPadding = if (layout.isCompact) 16.dp else 24.dp
    val novelCount = remember(state.sources) { state.sources.count { it.bookSourceType == 0 } }
    val comicCount = remember(state.sources) { state.sources.count { it.bookSourceType == 2 } }
    val scopedSources = remember(state.sources, state.sourceMediaType) {
        state.sources.filter { it.bookSourceType == state.sourceMediaType }
    }
    val enabledCount = remember(scopedSources) { scopedSources.count { it.enabled } }
    val isComicMode = state.sourceMediaType == 2

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                // 极简单行顶栏（瘦身：小说/漫画切换 + 管理入口 + 导入，释放 ~120dp 列表视野）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = startPadding, end = endPadding, top = 10.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (selectedTab == 0) {
                        GlassSegmentedControl(
                            options = listOf(
                                0 to "小说",
                                2 to "漫画"
                            ),
                            selected = state.sourceMediaType,
                            height = 34.dp,
                            onSelect = {
                                setMallScrolledDown(false)
                                viewModel.setSourceMediaType(it)
                            },
                            modifier = Modifier.width(126.dp)
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(palette.surface.copy(alpha = if (palette.isDark) 0.55f else 0.78f))
                                .border(0.65.dp, palette.divider, RoundedCornerShape(50))
                                .clickable { setSelectedTab(2) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = "书源管理",
                                tint = palette.textPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "管理 · $enabledCount",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                color = palette.textPrimary
                            )
                        }
                    } else {
                        IconButton(
                            onClick = { setSelectedTab(0) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "返回书城",
                                tint = palette.textPrimary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (selectedTab == 1) {
                                    if (isComicMode) "搜索漫画" else "搜索小说"
                                } else {
                                    "${if (isComicMode) "漫画" else "小说"}书源管理"
                                },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.textPrimary
                            )
                            if (selectedTab == 2) {
                                Text(
                                    text = "已启用 $enabledCount / ${scopedSources.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }

                    if (selectedTab != 1) {
                        Box {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = palette.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable { showImportMenu = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val onAccent = ReaderThemes.contrastTextOn(palette.accent)
                                    Icon(Icons.Outlined.Add, null, tint = onAccent, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text("导入", color = onAccent, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            LuminaDropdownMenu(
                                expanded = showImportMenu,
                                onDismissRequest = { showImportMenu = false }
                            ) {
                                LuminaDropdownItem(
                                    text = "订阅 URL 导入",
                                    leadingIcon = Icons.Outlined.Link,
                                    onClick = {
                                        showImportMenu = false
                                        showUrlDialog = true
                                    }
                                )
                                LuminaDropdownItem(
                                    text = "本地 JSON 文件导入",
                                    leadingIcon = Icons.Outlined.FileOpen,
                                    onClick = {
                                        showImportMenu = false
                                        jsonFileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                    }
                                )
                                LuminaDropdownItem(
                                    text = "从剪贴板导入 JSON / URL",
                                    leadingIcon = Icons.Outlined.ContentPaste,
                                    onClick = {
                                        showImportMenu = false
                                        val cm = context.getSystemService(ClipboardManager::class.java)
                                        val clip = cm?.primaryClip?.takeIf { it.itemCount > 0 }
                                            ?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                                        if (clip.startsWith("http://") || clip.startsWith("https://")) {
                                            viewModel.importSourcesFromUrl(clip)
                                        } else if (clip.isNotBlank()) {
                                            viewModel.importSourcesFromJson(clip)
                                        } else {
                                            showJsonDialog = true
                                        }
                                    }
                                )
                                if (onOpenWebArticle != null) {
                                    HorizontalDivider(color = palette.divider.copy(alpha = 0.5f))
                                    LuminaDropdownItem(
                                        text = "网址净化阅读（免书源）",
                                        leadingIcon = Icons.Outlined.AutoStories,
                                        onClick = {
                                            showImportMenu = false
                                            showWebArticleDialog = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // 高速下载 EPUB 进度条横幅（支持一键取消）
                AnimatedVisibility(visible = state.downloadState.isDownloading || state.downloadState.completedBookId != null) {
                    val dl = state.downloadState
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = startPadding, end = endPadding, top = 4.dp, bottom = 6.dp)
                    ) {
                        if (dl.isDownloading) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "高速打包 EPUB：${dl.chapterTitle}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "${dl.current}/${dl.total}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = palette.accent
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    TextButton(
                                        onClick = viewModel::cancelDownload,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Text("取消", style = MaterialTheme.typography.labelSmall, color = Color(0xFFB84C4C))
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                val prog = if (dl.total > 0) dl.current.toFloat() / dl.total else 0f
                                LinearProgressIndicator(
                                    progress = { prog.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp)),
                                    color = palette.accent,
                                    trackColor = palette.divider
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "已生成《${dl.completedBookTitle.orEmpty()}》",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textPrimary,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                TextButton(onClick = {
                                    val id = dl.completedBookId ?: return@TextButton
                                    viewModel.clearCompletedDownload()
                                    onOpenBook(id)
                                }) {
                                    Text("立即阅读", color = palette.accent)
                                }
                                IconButton(
                                    onClick = viewModel::clearCompletedDownload,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Outlined.Close, null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }

                val motionConfig = LocalLuminaConfig.current
                val tabAnimMs = LuminaMotion.durationMs(LuminaMotion.STANDARD_MS, motionConfig)
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        val sign = if (targetState >= initialState) 1 else -1
                        (slideInHorizontally(tween(tabAnimMs, easing = LuminaMotion.StandardEasing)) { fullWidth -> sign * (fullWidth / 10) } +
                            fadeIn(tween(tabAnimMs, easing = LuminaMotion.StandardEasing)))
                            .togetherWith(
                                slideOutHorizontally(tween(tabAnimMs, easing = LuminaMotion.StandardEasing)) { fullWidth -> -sign * (fullWidth / 12) } +
                                    fadeOut(tween(tabAnimMs, easing = LuminaMotion.StandardEasing))
                            )
                    },
                    label = "source_tab_content",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) { tab ->
                    when (tab) {
                        0 -> ExploreBooksTab(
                        isComicMode = isComicMode,
                        exploreFeedMode = state.exploreFeedMode,
                        mallScrolledDown = mallScrolledDown,
                        selectedBookstorePlatformId = state.selectedBookstorePlatformId,
                        selectedBookstoreCategoryId = state.selectedBookstoreCategoryId,
                        selectedBookstoreTabIsRank = state.selectedBookstoreTabIsRank,
                        selectedBookstoreRegionId = state.selectedBookstoreRegionId,
                        selectedBookstoreStatusId = state.selectedBookstoreStatusId,
                        selectedBookstoreSortId = state.selectedBookstoreSortId,
                        bookstoreBooks = state.bookstoreBooks,
                        bookstorePage = state.bookstorePage,
                        bookstoreHasMore = state.bookstoreHasMore,
                        isLoadingBookstore = state.isLoadingBookstore,
                        isLoadingMoreBookstore = state.isLoadingMoreBookstore,
                        bookstoreError = state.bookstoreError,
                        keyword = state.searchKeyword,
                        books = state.exploreBooks,
                        primaryGroups = state.explorePrimaryGroups,
                        selectedPrimaryGroupId = state.selectedPrimaryGroupId,
                        selectedSubChannelId = state.selectedSubChannelId,
                        categories = state.exploreCategories,
                        selectedCategoryKey = state.selectedExploreCategoryKey,
                        activeSourceNames = state.activeExploreSourceNames,
                        isLoading = state.isLoadingExplore,
                        enabledSourceCount = enabledCount,
                        isExpanded = layout.isExpanded,
                        startPadding = startPadding,
                        endPadding = endPadding,
                        onSetExploreFeedMode = {
                            setMallScrolledDown(false)
                            viewModel.setExploreFeedMode(it)
                        },
                        onMallScrolledDownChanged = setMallScrolledDown,
                        onSelectBookstorePlatform = {
                            setMallScrolledDown(false)
                            viewModel.selectBookstorePlatform(it)
                        },
                        onSelectUnifiedMallTab = { tabId, isRank ->
                            setMallScrolledDown(false)
                            viewModel.selectUnifiedMallTab(tabId, isRank)
                        },
                        onSelectBookstoreRegion = viewModel::selectBookstoreRegion,
                        onSelectBookstoreStatus = viewModel::selectBookstoreStatus,
                        onSelectBookstoreSort = viewModel::selectBookstoreSort,
                        onRefreshBookstore = viewModel::refreshBookstore,
                        onLoadMoreBookstore = viewModel::loadMoreBookstorePage,
                        onSelectRankBook = viewModel::openRankBookMatcher,
                        onKeywordChange = viewModel::setSearchKeyword,
                        onQuickSearch = {
                            setSelectedTab(1)
                            if (state.searchKeyword.isNotBlank() && state.metaSearchMode == 0 && state.metaSearchResults.isEmpty()) {
                                viewModel.searchMainstreamCatalog()
                            }
                        },
                        onSelectPrimaryGroup = viewModel::selectPrimaryGroup,
                        onSelectCategory = { viewModel.selectExploreCategory(it) },
                        onRefresh = viewModel::refreshExploreNextBatch,
                        onSelectBook = viewModel::openBookDetail,
                        onGoManageSources = { setSelectedTab(2) }
                    )

                    1 -> Column(modifier = Modifier.fillMaxSize()) {
                        GlassSegmentedControl(
                            options = listOf(
                                0 to "大厂目录秒搜",
                                1 to "我的书源直搜 ($enabledCount)"
                            ),
                            selected = state.metaSearchMode,
                            onSelect = viewModel::setMetaSearchMode,
                            height = 34.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = startPadding, end = endPadding, top = 2.dp, bottom = 6.dp)
                        )

                        if (state.metaSearchMode == 0) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = startPadding, end = endPadding, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LuminaSingleLineSearchBar(
                                    value = state.searchKeyword,
                                    onValueChange = viewModel::setSearchKeyword,
                                    placeholder = if (isComicMode) "搜漫画名或作者（大厂秒搜）..." else "搜书名或作者（大厂秒搜）...",
                                    onSearchAction = viewModel::searchMainstreamCatalog,
                                    height = 42.dp,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = viewModel::searchMainstreamCatalog,
                                    enabled = state.searchKeyword.isNotBlank(),
                                    shape = RoundedCornerShape(13.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    modifier = Modifier.height(42.dp)
                                ) {
                                    Text(if (isComicMode) "搜漫" else "搜书", color = ReaderThemes.contrastTextOn(palette.accent))
                                }
                            }
                            MainstreamMetaSearchPane(
                                isComicMode = isComicMode,
                                keyword = state.searchKeyword,
                                isSearching = state.isMetaSearching,
                                hasQueried = state.metaSearchHasQueried,
                                results = state.metaSearchResults,
                                searchHistory = state.searchHistory,
                                enabledSourceCount = enabledCount,
                                isExpanded = layout.isExpanded,
                                startPadding = startPadding,
                                endPadding = endPadding,
                                onClickHistory = { term ->
                                    viewModel.setSearchKeyword(term)
                                    viewModel.searchMainstreamCatalog()
                                },
                                onClearHistory = viewModel::clearSearchHistory,
                                onSelectMetaBook = viewModel::openRankBookMatcher,
                                onFallbackDirectSourceSearch = {
                                    viewModel.setMetaSearchMode(1)
                                    viewModel.searchBooks()
                                }
                            )
                        } else {
                            SearchBooksTab(
                                isComicMode = isComicMode,
                                keyword = state.searchKeyword,
                                searchSessionId = state.searchSessionId,
                                isSearching = state.isSearching,
                                results = state.searchResults,
                                finishedSources = state.searchFinishedSources,
                                totalSources = state.searchTotalSources,
                                matchedSources = state.searchMatchedSources,
                                enabledSourceCount = enabledCount,
                                exactMatchOnly = state.exactMatchOnly,
                                selectedSourceGroup = state.searchSourceGroup,
                                availableGroups = remember(scopedSources, state.searchSourceGroup) {
                                    val freq = LinkedHashMap<String, Int>()
                                    for (src in scopedSources) {
                                        if (!src.enabled) continue
                                        splitSourceGroups(src.bookSourceGroup).forEach { g ->
                                            freq[g] = (freq[g] ?: 0) + 1
                                        }
                                    }
                                    val top = freq.entries.sortedByDescending { it.value }.take(MAX_VISIBLE_GROUP_PILLS).map { it.key }.toMutableList()
                                    val selected = state.searchSourceGroup
                                    if (!selected.isNullOrBlank() && selected !in top) {
                                        top.add(0, selected)
                                    }
                                    top
                                },
                                searchHistory = state.searchHistory,
                                startPadding = startPadding,
                                endPadding = endPadding,
                                onKeywordChange = viewModel::setSearchKeyword,
                                onSearch = viewModel::searchBooks,
                                onStopSearch = viewModel::stopSearch,
                                onToggleExactMatch = viewModel::setExactMatchOnly,
                                onSelectSourceGroup = viewModel::setSearchSourceGroup,
                                onClearHistory = viewModel::clearSearchHistory,
                                onSelectBook = viewModel::openBookDetail,
                                onGoManageSources = { setSelectedTab(2) },
                                initialScrollIndex = state.directSearchScrollIndex,
                                initialScrollOffset = state.directSearchScrollOffset,
                                onSaveScroll = viewModel::saveDirectSearchScroll
                            )
                        }
                    }

                    else -> ManageSourcesTab(
                        isComicMode = isComicMode,
                        sources = scopedSources,
                        selectedGroup = state.selectedGroup,
                        searchQuery = state.manageSearchQuery,
                        testingUrls = state.testingUrls,
                        testResults = state.testResults,
                        isBatchTesting = state.isBatchTesting,
                        batchTestDone = state.batchTestDone,
                        batchTestTotal = state.batchTestTotal,
                        failedCount = state.failedSourceUrls.size,
                        subscriptionCount = state.subscriptions.size,
                        startPadding = startPadding,
                        endPadding = endPadding,
                        onSearchQueryChange = viewModel::setManageSearchQuery,
                        onSelectGroup = viewModel::selectGroup,
                        onOpenSubscriptions = { showSubscriptionsDialog = true },
                        onBatchTest = { viewModel.batchTestAllEnabledSources(verifyToc = false) },
                        onDeepTest = { viewModel.batchTestAllEnabledSources(verifyToc = true) },
                        onRetestDisabled = viewModel::retestDisabledSources,
                        onCleanEncrypted = viewModel::cleanEncryptedSources,
                        onDisableFailed = viewModel::disableFailedSources,
                        onReclassifyAll = viewModel::reclassifyAllSources,
                        onSetFilteredEnabled = viewModel::setFilteredSourcesEnabled,
                        onDeleteFiltered = viewModel::deleteFilteredSources,
                        onToggleEnabled = viewModel::toggleSourceEnabled,
                        onToggleType = viewModel::toggleSourceType,
                        onTest = { viewModel.testSource(it) },
                        onDiagnose = { viewModel.runSourceDiagnostic(it) },
                        onDelete = viewModel::deleteSource
                    )
                    }
                }
            }

            // EXPANDED 宽屏下右侧双栏实时玻璃预览书籍详情与目录（完整滑入/返回滑出动效）
            val detailMotionConfig = com.luminaread.app.ui.glass.LocalLuminaConfig.current
            var cachedDetailForExit by remember { mutableStateOf(state.selectedBookDetail) }
            if (state.selectedBookDetail != null) {
                cachedDetailForExit = state.selectedBookDetail
            }
            val detailAnimMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, detailMotionConfig)
            AnimatedVisibility(
                visible = layout.isExpanded && state.selectedBookDetail != null,
                enter = slideInHorizontally(LuminaMotion.intOffsetSpring(detailMotionConfig)) { it } +
                    fadeIn(if (detailAnimMs <= 0) androidx.compose.animation.core.snap() else tween(detailAnimMs, easing = LuminaMotion.StandardEasing)),
                exit = slideOutHorizontally(if (detailAnimMs <= 0) androidx.compose.animation.core.snap() else tween(detailAnimMs, easing = LuminaMotion.StandardEasing)) { it } +
                    fadeOut(if (detailAnimMs <= 0) androidx.compose.animation.core.snap() else tween((detailAnimMs * 0.75f).toInt().coerceAtLeast(1), easing = LuminaMotion.StandardEasing))
            ) {
                val activeDetail = state.selectedBookDetail ?: cachedDetailForExit
                if (activeDetail != null) {
                    GlassSurface(
                        tier = GlassTier.SHEET,
                        shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
                        modifier = Modifier
                            .width(390.dp)
                            .fillMaxHeight()
                    ) {
                        BookDetailPane(
                            detail = activeDetail,
                            isLoading = state.isLoadingDetail,
                            downloadState = state.downloadState,
                            canReturnToMatcher = state.matchingRankBook != null,
                            onReadOnline = { viewModel.addOnlineBookToShelf(activeDetail, openReader = onOpenBook) },
                            onAddToShelfOnly = { viewModel.addOnlineBookToShelf(activeDetail, openReader = null) },
                            onOpenChapter = { idx -> viewModel.addOnlineBookToShelf(activeDetail, openReader = onOpenBook, startChapterIndex = idx) },
                            onDownloadEpub = { viewModel.downloadAsEpub(activeDetail) },
                            onCancelDownload = viewModel::cancelDownload,
                            onOpenDownloadedBook = { id ->
                                viewModel.clearCompletedDownload()
                                viewModel.dismissBookDetail()
                                onOpenBook(id)
                            },
                            onClose = viewModel::dismissBookDetail,
                            onSwitchSource = { alt -> viewModel.openBookDetail(alt) }
                        )
                    }
                }
            }
        }
    }

    // 主流风向榜作品流式三维对齐 & 真可看验货找源弹窗（打开某源详情时暂隐保留结果，返回详情后无缝恢复）
    val matchingBook = state.matchingRankBook
    if (matchingBook != null && state.selectedBookDetail == null) {
        RankBookSourceMatcherSheet(
            book = matchingBook,
            snapshot = state.rankMatchSnapshot,
            isMatching = state.isMatchingRankBook,
            enabledSourceCount = enabledCount,
            onReadNow = { prefetched ->
                // 保留已验货书源列表，阅读返回后若不满意可直接换下一个已验绿源，无需重新扫描
                viewModel.addOnlineBookToShelf(prefetched, openReader = onOpenBook)
            },
            onOpenDetail = { prefetched ->
                viewModel.openPrefetchedBookDetail(prefetched)
            },
            onResumeMore = viewModel::resumeRankBookMatcher,
            onGoManualSearch = { title ->
                viewModel.dismissRankBookMatcher()
                viewModel.setSearchKeyword(title)
                setSelectedTab(1)
                viewModel.setMetaSearchMode(1)
                viewModel.searchBooks()
            },
            onGoImportSources = {
                viewModel.dismissRankBookMatcher()
                setSelectedTab(2)
            },
            onShowMessage = onShowMessage,
            onDismiss = viewModel::dismissRankBookMatcher
        )
    }

    // 非宽屏模式下书籍详情走 BottomSheet（隔离主窗 Backdrop/HazeState）
    if (!layout.isExpanded && state.selectedBookDetail != null) {
        @Suppress("DEPRECATION")
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissBookDetail,
            sheetState = sheetState,
            containerColor = palette.surface
        ) {
            CompositionLocalProvider(
                LocalLuminaBackdrop provides null,
                LocalLuminaHazeState provides null
            ) {
                Box(modifier = Modifier.fillMaxHeight(0.84f)) {
                    BookDetailPane(
                        detail = state.selectedBookDetail!!,
                        isLoading = state.isLoadingDetail,
                        downloadState = state.downloadState,
                        canReturnToMatcher = state.matchingRankBook != null,
                        onReadOnline = { viewModel.addOnlineBookToShelf(state.selectedBookDetail!!, openReader = onOpenBook) },
                        onAddToShelfOnly = { viewModel.addOnlineBookToShelf(state.selectedBookDetail!!, openReader = null) },
                        onOpenChapter = { idx -> viewModel.addOnlineBookToShelf(state.selectedBookDetail!!, openReader = onOpenBook, startChapterIndex = idx) },
                        onDownloadEpub = { viewModel.downloadAsEpub(state.selectedBookDetail!!) },
                        onCancelDownload = viewModel::cancelDownload,
                        onOpenDownloadedBook = { id ->
                            viewModel.clearCompletedDownload()
                            viewModel.dismissBookDetail()
                            onOpenBook(id)
                        },
                        onClose = viewModel::dismissBookDetail,
                        onSwitchSource = { alt -> viewModel.openBookDetail(alt) }
                    )
                }
            }
        }
    }

    if (showUrlDialog) {
        var urlText by remember { mutableStateOf("") }
        LuminaAlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text("订阅 URL 导入书源", color = palette.textPrimary) },
            text = {
                OutlinedTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    placeholder = { Text("https://.../bookSources.json") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.importSourcesFromUrl(urlText)
                    showUrlDialog = false
                }) { Text("拉取导入") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) { Text("取消") }
            }
        )
    }

    if (showWebArticleDialog && onOpenWebArticle != null) {
        var webUrlText by remember {
            val cm = context.getSystemService(ClipboardManager::class.java)
            val clip = cm?.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            val detected = com.luminaread.app.core.source.WebArticlePurifier.extractFirstHttpUrl(clip).orEmpty()
            mutableStateOf(detected)
        }
        LuminaAlertDialog(
            onDismissRequest = { showWebArticleDialog = false },
            title = { Text("网址净化阅读", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "无需书源，纯原生 HTTP 净化正文排版并自动尝试识别下一章：",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    OutlinedTextField(
                        value = webUrlText,
                        onValueChange = { webUrlText = it },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = webUrlText.isNotBlank(),
                    onClick = {
                        val target = webUrlText
                        showWebArticleDialog = false
                        onOpenWebArticle(target)
                    }
                ) { Text("净化开读") }
            },
            dismissButton = {
                TextButton(onClick = { showWebArticleDialog = false }) { Text("取消") }
            }
        )
    }

    if (showSubscriptionsDialog) {
        SourceSubscriptionsDialog(
            subscriptions = state.subscriptions,
            isSyncing = state.isSyncingSubscriptions,
            onSyncOne = viewModel::syncSubscription,
            onSyncAll = viewModel::syncAllSubscriptions,
            onToggleAutoSync = viewModel::toggleSubscriptionAutoSync,
            onDelete = viewModel::deleteSubscription,
            onAddNew = {
                showSubscriptionsDialog = false
                showUrlDialog = true
            },
            onDismiss = { showSubscriptionsDialog = false }
        )
    }

    val diagSource = state.diagnosingSource
    if (diagSource != null) {
        SourceDiagnosticDialog(
            source = diagSource,
            isDiagnosing = state.isDiagnosing,
            report = state.diagnosticReport,
            onRetest = { viewModel.runSourceDiagnostic(diagSource) },
            onDisableSource = {
                if (diagSource.enabled) viewModel.toggleSourceEnabled(diagSource)
                viewModel.dismissSourceDiagnostic()
            },
            onDismiss = viewModel::dismissSourceDiagnostic
        )
    }

    if (showJsonDialog) {
        var jsonText by remember { mutableStateOf("") }
        LuminaAlertDialog(
            onDismissRequest = { showJsonDialog = false },
            title = { Text("粘贴书源 JSON", color = palette.textPrimary) },
            text = {
                OutlinedTextField(
                    value = jsonText,
                    onValueChange = { jsonText = it },
                    placeholder = { Text("[{ \"bookSourceName\": ... }]") },
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.importSourcesFromJson(jsonText)
                    showJsonDialog = false
                }) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { showJsonDialog = false }) { Text("取消") }
            }
        )
    }

    // 智能嗅探网页内发现的订阅链接勾选弹窗
    if (state.discoveredLinks.isNotEmpty()) {
        var selectedUrls by remember(state.discoveredLinks) {
            mutableStateOf(state.discoveredLinks.map { it.url }.toSet())
        }
        LuminaAlertDialog(
            onDismissRequest = viewModel::dismissDiscoveredLinks,
            title = {
                Text(
                    text = if (state.discoveredPageTitle.isNotBlank()) "发现订阅 · ${state.discoveredPageTitle.take(12)}" else "从网页发现书源订阅",
                    color = palette.textPrimary
                )
            },
            text = {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().height(260.dp)
                ) {
                    val linkKeys = buildUniqueLazyKeys(state.discoveredLinks) { it.url }
                    itemsIndexed(
                        items = state.discoveredLinks,
                        key = { idx, _ -> linkKeys[idx] }
                    ) { _, link ->
                        val checked = link.url in selectedUrls
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (checked) palette.accent.copy(alpha = 0.14f)
                                    else palette.surfaceVariant.copy(alpha = 0.4f)
                                )
                                .clickable {
                                    selectedUrls = if (checked) selectedUrls - link.url else selectedUrls + link.url
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(link.title, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(link.url, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (checked) "已选" else "未选", style = MaterialTheme.typography.labelSmall, color = if (checked) palette.accent else palette.textSecondary)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = selectedUrls.isNotEmpty(),
                    onClick = { viewModel.importSelectedDiscoveredLinks(selectedUrls.toList()) }
                ) { Text("导入 (${selectedUrls.size})") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDiscoveredLinks) { Text("取消") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExploreBooksTab(
    isComicMode: Boolean,
    exploreFeedMode: Int,
    mallScrolledDown: Boolean,
    selectedBookstorePlatformId: String,
    selectedBookstoreCategoryId: String,
    selectedBookstoreTabIsRank: Boolean,
    selectedBookstoreRegionId: String,
    selectedBookstoreStatusId: String,
    selectedBookstoreSortId: String,
    bookstoreBooks: List<MainstreamRankBook>,
    bookstorePage: Int,
    bookstoreHasMore: Boolean,
    isLoadingBookstore: Boolean,
    isLoadingMoreBookstore: Boolean,
    bookstoreError: String?,
    keyword: String,
    books: List<OnlineBookItem>,
    primaryGroups: List<StandardPrimaryGroup>,
    selectedPrimaryGroupId: String,
    selectedSubChannelId: String?,
    categories: List<ExploreCategory>,
    selectedCategoryKey: String,
    activeSourceNames: List<String>,
    isLoading: Boolean,
    enabledSourceCount: Int,
    isExpanded: Boolean,
    startPadding: Dp,
    endPadding: Dp,
    onSetExploreFeedMode: (Int) -> Unit,
    onMallScrolledDownChanged: (Boolean) -> Unit,
    onSelectBookstorePlatform: (String) -> Unit,
    onSelectUnifiedMallTab: (String, Boolean) -> Unit,
    onSelectBookstoreRegion: (String) -> Unit,
    onSelectBookstoreStatus: (String) -> Unit,
    onSelectBookstoreSort: (String) -> Unit,
    onRefreshBookstore: () -> Unit,
    onLoadMoreBookstore: () -> Unit,
    onSelectRankBook: (MainstreamRankBook) -> Unit,
    onKeywordChange: (String) -> Unit,
    onQuickSearch: () -> Unit,
    onSelectPrimaryGroup: (String) -> Unit,
    onSelectCategory: (String) -> Unit,
    onRefresh: () -> Unit,
    onSelectBook: (OnlineBookItem) -> Unit,
    onGoManageSources: () -> Unit
) {
    val palette = LocalReaderPalette.current
    var showRawBySource by remember(isComicMode) { mutableStateOf(false) }
    var selectedRawSourceUrl by remember(isComicMode, showRawBySource) { mutableStateOf<String?>(null) }
    var expandSubMatrix by remember(isComicMode, showRawBySource, selectedPrimaryGroupId, selectedRawSourceUrl) {
        mutableStateOf(false)
    }

    val rawSourceBuckets = remember(categories) {
        categories.groupBy { it.sourceUrl }
            .entries
            .map { (url, list) -> Triple(url, list.first().sourceName, list) }
            .sortedByDescending { it.third.size }
    }

    val activePrimaryGroup = remember(primaryGroups, selectedPrimaryGroupId) {
        primaryGroups.firstOrNull { it.id == selectedPrimaryGroupId }
    }
    val activeRawSourceBucket = remember(rawSourceBuckets, selectedRawSourceUrl) {
        val target = selectedRawSourceUrl ?: rawSourceBuckets.firstOrNull()?.first
        rawSourceBuckets.firstOrNull { it.first == target }
    }

    val secondaryOptions: List<Pair<String, String>> = remember(
        showRawBySource,
        activePrimaryGroup,
        activeRawSourceBucket
    ) {
        if (!showRawBySource) {
            activePrimaryGroup?.subChannels?.map { ch ->
                ch.id to if (ch.sourceCount > 1) "${ch.title} · ${ch.sourceCount}" else ch.title
            }.orEmpty()
        } else {
            activeRawSourceBucket?.third?.map { cat ->
                cat.key to cat.title
            }.orEmpty()
        }
    }
    val selectedSecondaryKey = if (!showRawBySource) {
        selectedSubChannelId.orEmpty()
    } else {
        selectedCategoryKey
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 统一单行搜索栏：书城向下滑动时柔和自动收起，释放近 80% 屏幕视野；点搜索走大厂目录秒搜
        AnimatedVisibility(visible = !mallScrolledDown || exploreFeedMode != 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, top = 2.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LuminaSingleLineSearchBar(
                    value = keyword,
                    onValueChange = onKeywordChange,
                    placeholder = if (isComicMode) "搜漫画名或作者（大厂秒搜）..." else "搜书名或作者（大厂秒搜）...",
                    onSearchAction = onQuickSearch,
                    height = 42.dp,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onQuickSearch,
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.height(42.dp)
                ) {
                    Text(if (isComicMode) "搜漫" else "搜书", color = ReaderThemes.contrastTextOn(palette.accent))
                }
            }
        }

        // 精简双视角切换：精选书城（榜+全分类合一） | 我的书源
        GlassSegmentedControl(
            options = listOf(
                0 to "精选书城",
                1 to "我的书源"
            ),
            selected = exploreFeedMode,
            onSelect = onSetExploreFeedMode,
            height = 34.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding, bottom = 5.dp)
        )

        if (exploreFeedMode == 0) {
            UnifiedMallPane(
                isComicMode = isComicMode,
                selectedPlatformId = selectedBookstorePlatformId,
                selectedTabId = selectedBookstoreCategoryId,
                selectedTabIsRank = selectedBookstoreTabIsRank,
                selectedRegionId = selectedBookstoreRegionId,
                selectedStatusId = selectedBookstoreStatusId,
                selectedSortId = selectedBookstoreSortId,
                books = bookstoreBooks,
                currentPage = bookstorePage,
                hasMore = bookstoreHasMore,
                isLoading = isLoadingBookstore,
                isLoadingMore = isLoadingMoreBookstore,
                errorMessage = bookstoreError,
                isExpanded = isExpanded,
                startPadding = startPadding,
                endPadding = endPadding,
                onSelectPlatform = onSelectBookstorePlatform,
                onSelectTab = onSelectUnifiedMallTab,
                onSelectRegion = onSelectBookstoreRegion,
                onSelectStatus = onSelectBookstoreStatus,
                onSelectSort = onSelectBookstoreSort,
                onRefresh = onRefreshBookstore,
                onLoadMore = onLoadMoreBookstore,
                onSelectBook = onSelectRankBook,
                onSwitchToMySources = { onSetExploreFeedMode(1) },
                onScrolledDownChanged = onMallScrolledDownChanged
            )
            return
        }

        // 第一排：一级大类条（小说：榜单/男频/女频/轻小说/专题；漫画：榜单/地区/题材/专题）+ 按源 + 换一批
        if (enabledSourceCount > 0) {
            val primaryOptions = remember(showRawBySource, primaryGroups, rawSourceBuckets) {
                if (!showRawBySource) {
                    buildList {
                        add(EXPLORE_ALL_KEY to "精选")
                        primaryGroups.forEach { g ->
                            add(g.id to g.title)
                        }
                    }
                } else {
                    rawSourceBuckets.map { (url, name, list) ->
                        url to "$name (${list.size})"
                    }
                }
            }
            val selectedPrimary = if (!showRawBySource) {
                selectedPrimaryGroupId
            } else {
                activeRawSourceBucket?.first.orEmpty()
            }

            if (primaryOptions.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = startPadding, end = endPadding, top = 2.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        GlassSlidingPillRow(
                            options = primaryOptions,
                            selected = selectedPrimary,
                            onSelect = { key ->
                                if (!showRawBySource) {
                                    onSelectPrimaryGroup(key)
                                } else {
                                    selectedRawSourceUrl = key
                                    val firstCat = rawSourceBuckets.firstOrNull { it.first == key }?.third?.firstOrNull()
                                    if (firstCat != null) onSelectCategory(firstCat.key)
                                }
                            }
                        )
                    }
                    if (categories.isNotEmpty() && primaryGroups.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.surfaceVariant.copy(alpha = 0.5f))
                                .clickable {
                                    showRawBySource = !showRawBySource
                                    if (showRawBySource) {
                                        val firstBucket = rawSourceBuckets.firstOrNull()
                                        selectedRawSourceUrl = firstBucket?.first
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (showRawBySource) "按频道" else "按源",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                    IconButton(
                        onClick = onRefresh,
                        enabled = !isLoading,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "换一批",
                            tint = palette.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // 第二排：二级子分类菜单条（超过 5 个支持一键展开网格矩阵）
            AnimatedVisibility(visible = secondaryOptions.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = startPadding, end = endPadding, bottom = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            GlassSlidingPillRow(
                                options = secondaryOptions,
                                selected = selectedSecondaryKey,
                                onSelect = onSelectCategory,
                                itemHorizontalPadding = 10.dp,
                                itemVerticalPadding = 5.dp
                            )
                        }
                        if (secondaryOptions.size > 5) {
                            Spacer(modifier = Modifier.width(4.dp))
                            IconButton(
                                onClick = { expandSubMatrix = !expandSubMatrix },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = if (expandSubMatrix) Icons.Outlined.ExpandLess else Icons.Outlined.GridView,
                                    contentDescription = if (expandSubMatrix) "收起分类" else "展开全部分类",
                                    tint = palette.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    // 展开的全量二级细分芯片矩阵（使用外层 GlassSurface + 内层纯 Surface，严禁嵌套玻璃）
                    AnimatedVisibility(visible = expandSubMatrix) {
                        GlassSurface(
                            tier = GlassTier.CARD,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp)
                            ) {
                                secondaryOptions.forEach { (key, label) ->
                                    val selected = key == selectedSecondaryKey
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) palette.accent else palette.surfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                expandSubMatrix = false
                                                onSelectCategory(key)
                                            }
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (selected) ReaderThemes.contrastTextOn(palette.accent) else palette.textPrimary,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (activeSourceNames.isNotEmpty()) {
                Text(
                    text = "优选源：${activeSourceNames.take(3).joinToString(" · ")}${if (activeSourceNames.size > 3) " 等 ${activeSourceNames.size} 个" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = startPadding, end = endPadding, bottom = 4.dp)
                )
            }
        }

        when {
            enabledSourceCount == 0 -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (isComicMode) "尚未导入或启用任何漫画源" else "尚未导入或启用任何小说书源",
                            color = palette.textSecondary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = onGoManageSources) {
                            Text(
                                if (isComicMode) "去导入漫画源 →" else "去导入 Legado 兼容书源 →",
                                color = palette.accent
                            )
                        }
                    }
                }
            }

            isLoading && books.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = palette.accent, strokeWidth = 2.5.dp)
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            if (isComicMode) "正在筛选可用漫画源并拉取榜单..." else "正在筛选可用书源并拉取热榜...",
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
                            if (isComicMode) "当前漫画源暂未拉取到榜单（上方可切换地区/题材或搜漫直达）"
                            else "当前书源暂未拉取到有效榜单（部分源可能失效或需验证）",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(onClick = onRefresh) {
                                Text("换一批 / 重试", color = palette.accent)
                            }
                            TextButton(onClick = onGoManageSources) {
                                Text("去管理页一键测速", color = palette.accent)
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
                val bookKeys = remember(books) {
                    buildUniqueLazyKeys(books) { "${it.sourceUrl}::${it.bookUrl}" }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(if (isExpanded) 2 else 1),
                    contentPadding = PaddingValues(
                        start = startPadding,
                        end = endPadding,
                        top = 4.dp,
                        bottom = 96.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = books,
                        key = { idx, _ -> bookKeys[idx] },
                        contentType = { _, _ -> "explore_book_card" }
                    ) { _, book ->
                        OnlineBookCard(
                            book = book,
                            onClick = { onSelectBook(book) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchBooksTab(
    isComicMode: Boolean,
    keyword: String,
    searchSessionId: Long,
    isSearching: Boolean,
    results: List<OnlineBookItem>,
    finishedSources: Int,
    totalSources: Int,
    matchedSources: Int,
    enabledSourceCount: Int,
    exactMatchOnly: Boolean,
    selectedSourceGroup: String?,
    availableGroups: List<String>,
    searchHistory: List<String>,
    startPadding: Dp,
    endPadding: Dp,
    onKeywordChange: (String) -> Unit,
    onSearch: () -> Unit,
    onStopSearch: () -> Unit,
    onToggleExactMatch: (Boolean) -> Unit,
    onSelectSourceGroup: (String?) -> Unit,
    onClearHistory: () -> Unit,
    onSelectBook: (OnlineBookItem) -> Unit,
    onGoManageSources: () -> Unit,
    initialScrollIndex: Int = 0,
    initialScrollOffset: Int = 0,
    onSaveScroll: (Int, Int) -> Unit = { _, _ -> }
) {
    val palette = LocalReaderPalette.current
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialScrollIndex,
        initialFirstVisibleItemScrollOffset = initialScrollOffset
    )
    androidx.compose.runtime.DisposableEffect(listState) {
        onDispose {
            onSaveScroll(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
    }
    var userScrolledAway by remember(searchSessionId) { mutableStateOf(initialScrollIndex > 0 || initialScrollOffset > 40) }

    LaunchedEffect(listState, searchSessionId) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) {
                if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 40) {
                    userScrolledAway = true
                }
            } else if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
                userScrolledAway = false
            }
        }
    }

    val topResultKey = results.firstOrNull()?.let { "${it.sourceUrl}::${it.bookUrl}" }
    LaunchedEffect(searchSessionId, results.size, topResultKey, isSearching) {
        if (!userScrolledAway && (searchSessionId > 0L || results.isNotEmpty())) {
            listState.scrollToItem(0)
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LuminaSingleLineSearchBar(
                value = keyword,
                onValueChange = onKeywordChange,
                placeholder = if (isComicMode) "漫名或「漫名 作者」全源高速搜..." else "书名或「书名 作者」全源高速搜...",
                onSearchAction = onSearch,
                modifier = Modifier.weight(1f)
            )
            if (isSearching) {
                Button(
                    onClick = onStopSearch,
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB84C4C)),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.height(44.dp)
                ) {
                    Icon(Icons.Outlined.Stop, null, tint = Color.White, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("停止", color = Color.White)
                }
            } else {
                Button(
                    onClick = onSearch,
                    enabled = keyword.isNotBlank(),
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.height(44.dp)
                ) {
                    Text("搜索", color = ReaderThemes.contrastTextOn(palette.accent))
                }
            }
        }

        // 精准匹配开关 + 书源分组筛选条
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (exactMatchOnly) palette.accent.copy(alpha = 0.16f) else palette.surfaceVariant.copy(alpha = 0.45f))
                    .clickable { onToggleExactMatch(!exactMatchOnly) }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = if (exactMatchOnly) "✓ 精准模式" else "精准模式",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (exactMatchOnly) palette.accent else palette.textSecondary
                )
            }
            if (availableGroups.isNotEmpty()) {
                val groupOpts = remember(availableGroups) {
                    listOf<Pair<String?, String>>(null to "全部分组") + availableGroups.map { it to it }
                }
                Box(modifier = Modifier.weight(1f)) {
                    GlassSlidingPillRow(
                        options = groupOpts,
                        selected = selectedSourceGroup,
                        onSelect = onSelectSourceGroup
                    )
                }
            }
        }

        // 最近搜索历史（输入为空且未搜索时显示）
        if (keyword.isBlank() && searchHistory.isNotEmpty() && results.isEmpty() && !isSearching) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("最近搜索", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Text(
                        text = "清空",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        modifier = Modifier.clickable(onClick = onClearHistory)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GlassSlidingPillRow(
                        options = searchHistory.map { it to it },
                        selected = "",
                        onSelect = { picked ->
                            onKeywordChange(picked)
                            onSearch()
                        }
                    )
                }
            }
        }

        // 流式搜索进度指示（实时展示已出结果，找到目标即可点停止）
        AnimatedVisibility(visible = isSearching || totalSources > 0) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, bottom = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isSearching) {
                            "高速并发${if (isComicMode) "搜漫" else "搜书"}：$finishedSources / $totalSources 源 · 已命中 $matchedSources 源"
                        } else {
                            "完成：$finishedSources / $totalSources 源 · 共 ${results.size} 条结果"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSearching) palette.accent else palette.textSecondary
                    )
                    if (isSearching && results.isNotEmpty()) {
                        Text(
                            text = "已先显示最快结果",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                }
                if (isSearching && totalSources > 0) {
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { (finishedSources.toFloat() / totalSources).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = palette.accent,
                        trackColor = palette.divider
                    )
                }
            }
        }

        if (enabledSourceCount == 0) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("尚未导入或启用任何书源", color = palette.textSecondary)
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = onGoManageSources) {
                        Text("去导入 Legado 兼容书源 →", color = palette.accent)
                    }
                }
            }
        } else {
            val resultKeys = remember(results) {
                buildUniqueLazyKeys(results) { "${it.sourceUrl}::${it.bookUrl}" }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = startPadding,
                    end = endPadding,
                    top = 4.dp,
                    bottom = 96.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(
                    items = results,
                    key = { idx, _ -> resultKeys[idx] },
                    contentType = { _, _ -> "search_book_card" }
                ) { _, book ->
                    OnlineBookCard(
                        book = book,
                        onClick = { onSelectBook(book) }
                    )
                }
            }
        }
    }
}

@Composable
private fun OnlineBookCard(
    book: OnlineBookItem,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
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
            BookCoverView(
                title = book.name,
                author = book.author,
                coverPathOrUrl = book.coverUrl,
                referer = (book.coverReferer ?: book.sourceUrl).trimEnd('/') + "/",
                modifier = Modifier.width(58.dp),
                cornerRadius = 7.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = book.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    val totalSrcCount = 1 + book.alternateSources.size
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (book.consensusCount >= 2) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFFE07A2B).copy(alpha = 0.16f))
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "🔥 ${book.consensusCount}源热推",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFD96B1F),
                                    maxLines = 1
                                )
                            }
                        }
                        if (totalSrcCount > 1) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.accent)
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${totalSrcCount}源",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ReaderThemes.contrastTextOn(palette.accent),
                                    maxLines = 1
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.accent.copy(alpha = 0.12f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = book.sourceName.take(8),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                maxLines = 1
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (book.author.isNotBlank()) {
                        Text(
                            text = book.author,
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!book.kind.isNullOrBlank()) {
                        Text(
                            text = "· ${book.kind.take(10)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent.copy(alpha = 0.85f),
                            maxLines = 1
                        )
                    }
                }
                if (!book.latestChapter.isNullOrBlank()) {
                    Text(
                        text = "最新：${book.latestChapter}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!book.intro.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = book.intro,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ManageSourcesTab(
    isComicMode: Boolean,
    sources: List<BookSourceSummary>,
    selectedGroup: String?,
    searchQuery: String,
    testingUrls: Set<String>,
    testResults: Map<String, String>,
    isBatchTesting: Boolean,
    batchTestDone: Int,
    batchTestTotal: Int,
    failedCount: Int,
    subscriptionCount: Int,
    startPadding: Dp,
    endPadding: Dp,
    onSearchQueryChange: (String) -> Unit,
    onSelectGroup: (String?) -> Unit,
    onOpenSubscriptions: () -> Unit,
    onBatchTest: () -> Unit,
    onDeepTest: () -> Unit,
    onRetestDisabled: () -> Unit,
    onCleanEncrypted: () -> Unit,
    onDisableFailed: () -> Unit,
    onReclassifyAll: () -> Unit,
    onSetFilteredEnabled: (List<String>, Boolean) -> Unit,
    onDeleteFiltered: (List<String>) -> Unit,
    onToggleEnabled: (BookSourceSummary) -> Unit,
    onToggleType: (BookSourceSummary) -> Unit,
    onTest: (BookSourceSummary) -> Unit,
    onDiagnose: (BookSourceSummary) -> Unit,
    onDelete: (BookSourceSummary) -> Unit
) {
    val palette = LocalReaderPalette.current
    var showBatchMenu by remember { mutableStateOf(false) }

    // 拆分复合分组标签（如 "💯【稳定】; ❕【发现】"）并统计数量，避免大量碎片分组
    val groupCounts = remember(sources) {
        val map = LinkedHashMap<String, Int>()
        var ungrouped = 0
        for (src in sources) {
            val tags = splitSourceGroups(src.bookSourceGroup)
            if (tags.isEmpty()) {
                ungrouped++
            } else {
                tags.forEach { t -> map[t] = (map[t] ?: 0) + 1 }
            }
        }
        val sorted = map.entries.sortedByDescending { it.value }.map { it.key to it.value }
        if (ungrouped > 0) sorted + (UNGROUPED_SOURCE_KEY to ungrouped) else sorted
    }

    val filtered = remember(sources, selectedGroup, searchQuery) {
        val q = searchQuery.trim().lowercase()
        sources.filter { src ->
            val matchGroup = when (selectedGroup) {
                null -> true
                UNGROUPED_SOURCE_KEY -> splitSourceGroups(src.bookSourceGroup).isEmpty()
                else -> selectedGroup in splitSourceGroups(src.bookSourceGroup)
            }
            val matchQuery = q.isEmpty() ||
                src.bookSourceName.lowercase().contains(q) ||
                src.bookSourceUrl.lowercase().contains(q) ||
                src.bookSourceGroup.orEmpty().lowercase().contains(q)
            matchGroup && matchQuery
        }.sortedByDescending { it.enabled } // 启用源优先，已停用源自动沉底
    }
    val enabledList = remember(filtered) { filtered.filter { it.enabled } }
    val disabledList = remember(filtered) { filtered.filter { !it.enabled } }
    val enabledKeys = remember(enabledList) { buildUniqueLazyKeys(enabledList) { it.bookSourceUrl } }
    val disabledKeys = remember(disabledList) { buildUniqueLazyKeys(disabledList) { it.bookSourceUrl } }

    Column(modifier = Modifier.fillMaxSize()) {
        // 顶部单行实时筛选输入框（仅筛选当前舱位：小说源或漫画源）
        if (sources.isNotEmpty()) {
            LuminaSingleLineSearchBar(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = if (isComicMode) "筛选漫画源名称 / 网址 / 分组..." else "筛选小说源名称 / 网址 / 分组...",
                height = 42.dp,
                cornerRadius = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, top = 4.dp, bottom = 6.dp)
            )
        }

        // 工具条：一键测速 / 停用失效 / 智能归类 / 批量更多菜单
        if (sources.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isBatchTesting) palette.accent.copy(alpha = 0.16f) else palette.surfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onBatchTest)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (isBatchTesting) Icons.Outlined.Stop else Icons.Outlined.Bolt,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isBatchTesting) "停止 ($batchTestDone/$batchTestTotal)" else "测速${if (isComicMode) "漫画" else "小说"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accent
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = palette.surfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onReclassifyAll)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AutoFixHigh,
                                contentDescription = null,
                                tint = palette.textPrimary,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "智能归类",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textPrimary
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = palette.surfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onOpenSubscriptions)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Link,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "我的订阅 ($subscriptionCount)",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textPrimary
                            )
                        }
                    }
                    if (failedCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFB84C4C).copy(alpha = 0.14f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = onDisableFailed)
                        ) {
                            Text(
                                text = "停用失效 ($failedCount)",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFB84C4C),
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
                Box {
                    IconButton(
                        onClick = { showBatchMenu = true },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = "批量操作",
                            tint = palette.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    LuminaDropdownMenu(
                        expanded = showBatchMenu,
                        onDismissRequest = { showBatchMenu = false }
                    ) {
                        val urls = filtered.map { it.bookSourceUrl }
                        val anyDisabled = sources.any { !it.enabled }
                        LuminaDropdownItem(
                            text = "深度体检（搜书+目录）",
                            leadingIcon = Icons.Outlined.Speed,
                            onClick = {
                                showBatchMenu = false
                                onDeepTest()
                            }
                        )
                        if (anyDisabled) {
                            LuminaDropdownItem(
                                text = "复测已停用源（复活检测）",
                                leadingIcon = Icons.Outlined.Refresh,
                                onClick = {
                                    showBatchMenu = false
                                    onRetestDisabled()
                                }
                            )
                        }
                        LuminaDropdownItem(
                            text = "清理异次元加密不兼容源",
                            leadingIcon = Icons.Outlined.AutoFixHigh,
                            onClick = {
                                showBatchMenu = false
                                onCleanEncrypted()
                            }
                        )
                        HorizontalDivider(color = palette.divider.copy(alpha = 0.6f))
                        LuminaDropdownItem(
                            text = "启用当前列表 (${urls.size})",
                            onClick = {
                                showBatchMenu = false
                                onSetFilteredEnabled(urls, true)
                            }
                        )
                        LuminaDropdownItem(
                            text = "停用当前列表 (${urls.size})",
                            onClick = {
                                showBatchMenu = false
                                onSetFilteredEnabled(urls, false)
                            }
                        )
                        LuminaDropdownItem(
                            text = "删除当前列表 (${urls.size})",
                            leadingIcon = Icons.Outlined.DeleteOutline,
                            onClick = {
                                showBatchMenu = false
                                onDeleteFiltered(urls)
                            }
                        )
                    }
                }
            }
        }

        if (groupCounts.isNotEmpty()) {
            val groupOptions = remember(groupCounts, sources.size, selectedGroup) {
                val ungroupedPair = groupCounts.firstOrNull { it.first == UNGROUPED_SOURCE_KEY }
                val regular = groupCounts.filter { it.first != UNGROUPED_SOURCE_KEY }
                val visibleRegular = regular.take(MAX_VISIBLE_GROUP_PILLS).toMutableList()
                if (selectedGroup != null && selectedGroup != UNGROUPED_SOURCE_KEY && visibleRegular.none { it.first == selectedGroup }) {
                    regular.firstOrNull { it.first == selectedGroup }?.let { visibleRegular.add(0, it) }
                }
                val combined = if (ungroupedPair != null) visibleRegular + ungroupedPair else visibleRegular
                listOf("" to "全部 (${sources.size})") + combined.map { (key, count) ->
                    val label = if (key == UNGROUPED_SOURCE_KEY) "未分组" else key
                    key to "$label ($count)"
                }
            }
            GlassSlidingPillRow(
                options = groupOptions,
                selected = selectedGroup.orEmpty(),
                onSelect = { key -> onSelectGroup(key.takeIf { it.isNotEmpty() }) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, top = 2.dp, bottom = 4.dp)
            )
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = when {
                        sources.isEmpty() && isComicMode -> "暂无漫画源，点击右上角「导入漫画源」添加"
                        sources.isEmpty() -> "暂无小说源，点击右上角「导入书源」添加"
                        else -> "当前筛选条件下没有匹配的源"
                    },
                    color = palette.textSecondary
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = startPadding,
                    end = endPadding,
                    top = 6.dp,
                    bottom = 96.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(
                    items = enabledList,
                    key = { idx, _ -> enabledKeys[idx] },
                    contentType = { _, _ -> "source_manage_card" }
                ) { _, src ->
                    SourceManageCard(
                        src = src,
                        isTesting = testingUrls.contains(src.bookSourceUrl),
                        testInfo = testResults[src.bookSourceUrl],
                        onToggleEnabled = onToggleEnabled,
                        onToggleType = onToggleType,
                        onTest = onTest,
                        onDiagnose = onDiagnose,
                        onDelete = onDelete
                    )
                }
                if (disabledList.isNotEmpty()) {
                    item(key = "__disabled_header__", contentType = "disabled_divider") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (enabledList.isEmpty()) 2.dp else 10.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HorizontalDivider(modifier = Modifier.weight(1f), color = palette.divider)
                            Text(
                                text = "已停用 (${disabledList.size}) · 不参与搜书与发现",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                            HorizontalDivider(modifier = Modifier.weight(1f), color = palette.divider)
                        }
                    }
                    itemsIndexed(
                        items = disabledList,
                        key = { idx, _ -> disabledKeys[idx] },
                        contentType = { _, _ -> "source_manage_card" }
                    ) { _, src ->
                        SourceManageCard(
                            src = src,
                            isTesting = testingUrls.contains(src.bookSourceUrl),
                            testInfo = testResults[src.bookSourceUrl],
                            onToggleEnabled = onToggleEnabled,
                            onToggleType = onToggleType,
                            onTest = onTest,
                            onDiagnose = onDiagnose,
                            onDelete = onDelete
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceManageCard(
    src: BookSourceSummary,
    isTesting: Boolean,
    testInfo: String?,
    onToggleEnabled: (BookSourceSummary) -> Unit,
    onToggleType: (BookSourceSummary) -> Unit,
    onTest: (BookSourceSummary) -> Unit,
    onDiagnose: (BookSourceSummary) -> Unit,
    onDelete: (BookSourceSummary) -> Unit
) {
    val palette = LocalReaderPalette.current
    GlassSurface(
        tier = GlassTier.CARD,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (src.enabled) 1f else 0.58f)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = src.bookSourceName,
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (src.bookSourceType == 2) palette.accent.copy(alpha = 0.16f)
                                    else palette.surfaceVariant.copy(alpha = 0.6f)
                                )
                                .clickable { onToggleType(src) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SwapHoriz,
                                contentDescription = null,
                                tint = if (src.bookSourceType == 2) palette.accent else palette.textSecondary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = if (src.bookSourceType == 2) "转小说" else "转漫画",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (src.bookSourceType == 2) palette.accent else palette.textSecondary
                            )
                        }
                        if (src.requiresWebView) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFFB87A35).copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = "需WebView",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFB87A35),
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = src.bookSourceUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                com.luminaread.app.ui.components.LuminaSwitch(
                    checked = src.enabled,
                    onCheckedChange = { onToggleEnabled(src) }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = when {
                        isTesting -> "正在测速..."
                        testInfo != null -> testInfo
                        src.respondTime in 1L..60_000L -> "延迟 ${src.respondTime}ms"
                        !src.bookSourceGroup.isNullOrBlank() -> "分组：${src.bookSourceGroup}"
                        else -> "未分组"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        testInfo?.startsWith("可用") == true -> palette.accent
                        testInfo?.startsWith("失败") == true -> Color(0xFFB84C4C)
                        else -> palette.textSecondary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { onDiagnose(src) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("诊断", color = palette.accent)
                    }
                    TextButton(
                        onClick = { onTest(src) },
                        enabled = !isTesting,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Icon(Icons.Outlined.Speed, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("测试")
                    }
                    IconButton(
                        onClick = { onDelete(src) },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = "删除书源",
                            tint = Color(0xFFB84C4C),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

private const val MAX_VISIBLE_GROUP_PILLS = 24

@Composable
private fun SourceSubscriptionsDialog(
    subscriptions: List<com.luminaread.app.data.db.SourceSubscriptionEntity>,
    isSyncing: Boolean,
    onSyncOne: (String) -> Unit,
    onSyncAll: () -> Unit,
    onToggleAutoSync: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onAddNew: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("我的书源订阅", color = palette.textPrimary)
                if (subscriptions.isNotEmpty()) {
                    TextButton(onClick = onSyncAll, enabled = !isSyncing) {
                        Text(if (isSyncing) "同步中…" else "全部同步", color = palette.accent)
                    }
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "增量同步不会覆盖你手动停用的失效书源。",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                if (subscriptions.isEmpty()) {
                    Text(
                        text = "暂无保存的订阅记录。通过「订阅 URL 导入」添加后会自动归档在此处。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((subscriptions.size * 86).coerceIn(100, 320).dp)
                    ) {
                        val subKeys = buildUniqueLazyKeys(subscriptions) { it.url }
                        itemsIndexed(
                            items = subscriptions,
                            key = { idx, _ -> subKeys[idx] }
                        ) { _, sub ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.surfaceVariant.copy(alpha = 0.55f))
                                    .padding(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = sub.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = palette.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = sub.url,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    com.luminaread.app.ui.components.LuminaSwitch(
                                        checked = sub.autoSync,
                                        onCheckedChange = { onToggleAutoSync(sub.url, it) }
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    val statusText = when {
                                        !sub.lastError.isNullOrBlank() -> "失败：${sub.lastError.take(18)}"
                                        sub.lastImportedCount > 0 -> "共 ${sub.lastImportedCount} 条 · 上次新增 ${sub.lastAddedCount}"
                                        else -> "待同步"
                                    }
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (!sub.lastError.isNullOrBlank()) Color(0xFFB84C4C) else palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(
                                            onClick = { onSyncOne(sub.url) },
                                            enabled = !isSyncing,
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                        ) {
                                            Text("同步", color = palette.accent)
                                        }
                                        IconButton(
                                            onClick = { onDelete(sub.url) },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                Icons.Outlined.DeleteOutline,
                                                contentDescription = "删除订阅",
                                                tint = Color(0xFFB84C4C),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onAddNew) { Text("新增订阅") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

/**
 * 为 Compose Lazy 列表生成 100% 唯一的稳定 key：
 * 首个出现保留原始 key（不破坏滚动锚点），重复项自动追加 `#2`、`#3`…，
 * 从根本上杜绝异常书源重复 bookUrl 导致的 IllegalArgumentException 崩溃。
 */
internal fun <T> buildUniqueLazyKeys(items: List<T>, baseKey: (T) -> String): List<String> {
    if (items.isEmpty()) return emptyList()
    val counts = HashMap<String, Int>(items.size)
    return ArrayList<String>(items.size).apply {
        for (item in items) {
            val base = baseKey(item)
            val seen = (counts[base] ?: 0) + 1
            counts[base] = seen
            add(if (seen == 1) base else "$base#$seen")
        }
    }
}

@Composable
private fun BookDetailPane(
    detail: OnlineBookDetail,
    isLoading: Boolean,
    downloadState: DownloadTaskState,
    canReturnToMatcher: Boolean = false,
    onReadOnline: () -> Unit,
    onAddToShelfOnly: () -> Unit = {},
    onOpenChapter: (Int) -> Unit = { _ -> onReadOnline() },
    onDownloadEpub: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenDownloadedBook: (String) -> Unit,
    onSwitchSource: (OnlineBookItem) -> Unit = {},
    onClose: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val item = detail.item
    val thisBookKey = "${item.sourceUrl}::${item.bookUrl}"
    val isThisDownloading = downloadState.isDownloading && downloadState.bookKey == thisBookKey
    val isOtherDownloading = downloadState.isDownloading && !isThisDownloading
    val isThisCompleted = !downloadState.isDownloading &&
        downloadState.completedBookId != null &&
        downloadState.bookKey == thisBookKey

    var showSwitchInDetail by remember(item.bookUrl) { mutableStateOf(false) }
    val totalSourcesForDetail = 1 + item.alternateSources.size
    val onOpenDetailBook: (OnlineBookItem) -> Unit = { alt ->
        showSwitchInDetail = false
        onSwitchSource(alt)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canReturnToMatcher) {
                TextButton(
                    onClick = onClose,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text("‹ 返回选源", color = palette.accent, style = MaterialTheme.typography.labelLarge)
                }
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = "书籍详情与目录",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = palette.textPrimary,
                modifier = Modifier.weight(1f)
            )
            if (totalSourcesForDetail > 1) {
                TextButton(onClick = { showSwitchInDetail = true }) {
                    Text("换源 ($totalSourcesForDetail)", color = palette.accent, style = MaterialTheme.typography.labelMedium)
                }
            }
            IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Outlined.Close, null, tint = palette.textSecondary)
            }
        }
        if (showSwitchInDetail) {
            SourceSwitchDialog(
                title = item.name,
                author = item.author,
                currentSourceUrl = item.sourceUrl,
                mediaType = item.bookSourceType,
                onSelectSource = onOpenDetailBook,
                onDismiss = { showSwitchInDetail = false }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BookCoverView(
                title = item.name,
                author = item.author,
                coverPathOrUrl = item.coverUrl,
                referer = (item.coverReferer ?: item.sourceUrl).trimEnd('/') + "/",
                modifier = Modifier.width(74.dp),
                cornerRadius = 8.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${item.author.ifBlank { "未知作者" }} · ${item.sourceName}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!item.latestChapter.isNullOrBlank()) {
                    Text(
                        text = item.latestChapter,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (!item.intro.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = item.intro,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }

        val isComicDetail = item.bookSourceType == 2
        val hasChapters = detail.chapters.isNotEmpty()
        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onReadOnline,
                enabled = isLoading || hasChapters,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    disabledContainerColor = palette.surfaceVariant.copy(alpha = 0.7f)
                ),
                modifier = Modifier.weight(1f)
            ) {
                val onAccent = ReaderThemes.contrastTextOn(palette.accent)
                val fg = if (isLoading || hasChapters) onAccent else palette.textSecondary
                Icon(Icons.Outlined.AutoStories, null, tint = fg, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (isComicDetail) "在线看漫" else "在线阅读", color = fg)
            }
            if (isComicDetail) {
                Button(
                    onClick = if (!isLoading && !hasChapters) ({ showSwitchInDetail = true }) else onAddToShelfOnly,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceVariant),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (!isLoading && !hasChapters) Icons.Outlined.SwapHoriz else Icons.Outlined.Add,
                        contentDescription = null,
                        tint = palette.textPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (!isLoading && !hasChapters) "换其他源" else "加入书架",
                        color = palette.textPrimary,
                        maxLines = 1
                    )
                }
            } else {
                Button(
                    onClick = {
                        if (isThisCompleted) {
                            onOpenDownloadedBook(requireNotNull(downloadState.completedBookId))
                        } else {
                            onDownloadEpub()
                        }
                    },
                    enabled = isThisCompleted || (!downloadState.isDownloading && hasChapters),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isThisCompleted) palette.accent.copy(alpha = 0.16f) else palette.surfaceVariant,
                        disabledContainerColor = palette.surfaceVariant.copy(alpha = 0.7f)
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    when {
                        isThisDownloading -> {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = palette.accent,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "打包中 ${downloadState.current}/${downloadState.total.coerceAtLeast(1)}",
                                color = palette.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        isThisCompleted -> {
                            Icon(Icons.Outlined.AutoStories, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("已打包 · 去阅读", color = palette.accent, maxLines = 1)
                        }
                        isOtherDownloading -> {
                            Text("另有任务打包中", color = palette.textSecondary, maxLines = 1)
                        }
                        else -> {
                            Icon(Icons.Outlined.Download, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("打包 EPUB", color = palette.textPrimary, maxLines = 1)
                        }
                    }
                }
            }
        }

        AnimatedVisibility(visible = downloadState.isDownloading) {
            val total = downloadState.total.coerceAtLeast(1)
            val prog = (downloadState.current.toFloat() / total).coerceIn(0f, 1f)
            val pct = (prog * 100f).toInt()
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = palette.accent.copy(alpha = 0.08f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "正在打包《${downloadState.bookTitle.ifBlank { item.name }}》 · $pct%",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${downloadState.current}/$total 章 · ${downloadState.chapterTitle}",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = onCancelDownload,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("取消", style = MaterialTheme.typography.labelSmall, color = Color(0xFFB84C4C))
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { prog },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = palette.accent,
                        trackColor = palette.divider
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = palette.divider)
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "目录（共 ${detail.chapters.size} 章）",
                style = MaterialTheme.typography.labelLarge,
                color = palette.textPrimary
            )
            if (detail.isHeuristicToc) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xFFB87A35).copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "智能兜底提取",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFB87A35),
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "换源",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent,
                    modifier = Modifier.clickable { showSwitchInDetail = true }
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = palette.accent)
            }
        } else if (detail.chapters.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    Text(
                        text = detail.diagnosticReason
                            ?: if (isComicDetail) "该漫画源暂未解析出目录（可能规则失效或需换源）" else "该书源暂未解析出目录，建议切换其他源",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                    TextButton(onClick = { showSwitchInDetail = true }) {
                        Icon(Icons.Outlined.SwapHoriz, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("搜索其他可用源", color = palette.accent)
                    }
                }
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                val chapterKeys = buildUniqueLazyKeys(detail.chapters) { "${it.index}::${it.url}" }
                itemsIndexed(
                    items = detail.chapters,
                    key = { idx, _ -> chapterKeys[idx] }
                ) { _, ch ->
                    Text(
                        text = ch.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (ch.isVolume) palette.accent else palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .let { mod ->
                                if (ch.isVolume) mod else mod.clickable { onOpenChapter(ch.index) }
                            }
                            .padding(vertical = 9.dp)
                    )
                    HorizontalDivider(color = palette.divider.copy(alpha = 0.5f))
                }
            }
        }
    }
}

@Composable
private fun SourceDiagnosticDialog(
    source: BookSourceSummary,
    isDiagnosing: Boolean,
    report: SourceDiagnosticReport?,
    onRetest: () -> Unit,
    onDisableSource: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "书源诊断 · ${source.bookSourceName}",
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = source.bookSourceUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isDiagnosing || report == null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 12.dp)
                    ) {
                        CircularProgressIndicator(
                            color = palette.accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "正在依次体检：搜索 → 详情 → 目录 → ${if (source.bookSourceType == 2) "图片" else "正文"}…",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                } else {
                    report.steps.forEach { step ->
                        val badgeColor = when (step.status) {
                            SourceDiagStatus.PASS -> Color(0xFF2E8B57)
                            SourceDiagStatus.WARN -> Color(0xFFB87A35)
                            SourceDiagStatus.FAIL -> Color(0xFFB84C4C)
                            SourceDiagStatus.SKIPPED -> palette.textSecondary
                        }
                        val badgeText = when (step.status) {
                            SourceDiagStatus.PASS -> "通过"
                            SourceDiagStatus.WARN -> "兜底"
                            SourceDiagStatus.FAIL -> "失败"
                            SourceDiagStatus.SKIPPED -> "跳过"
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = step.stepName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = palette.textPrimary
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (step.elapsedMs > 0L) {
                                            Text(
                                                text = "${step.elapsedMs}ms",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.textSecondary
                                            )
                                        }
                                        Text(
                                            text = badgeText,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = badgeColor
                                        )
                                    }
                                }
                                Text(
                                    text = step.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textPrimary
                                )
                                if (!step.detail.isNullOrBlank()) {
                                    Text(
                                        text = step.detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = palette.divider)
                    Text(
                        text = report.conclusion,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = if (report.steps.any { it.status == SourceDiagStatus.FAIL }) Color(0xFFB84C4C) else palette.accent
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (report != null && source.enabled && report.steps.any { it.status == SourceDiagStatus.FAIL }) {
                    TextButton(onClick = onDisableSource) {
                        Text("停用该源", color = Color(0xFFB84C4C))
                    }
                }
                TextButton(onClick = onRetest, enabled = !isDiagnosing) {
                    Text("重新诊断")
                }
                Button(onClick = onDismiss) {
                    Text("关闭")
                }
            }
        }
    )
}
