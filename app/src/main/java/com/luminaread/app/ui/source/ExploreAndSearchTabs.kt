package com.luminaread.app.ui.source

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luminaread.app.core.model.OnlineBookItem
import com.luminaread.app.core.source.ExploreCategory
import com.luminaread.app.core.source.MainstreamRankBook
import com.luminaread.app.core.source.StandardPrimaryGroup
import com.luminaread.app.ui.components.BookCoverView
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.luminaTierShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.rememberSemanticColors
import com.luminaread.app.viewmodel.EXPLORE_ALL_KEY


@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExploreBooksTab(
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
    val config = LocalLuminaConfig.current
    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
    val searchBtnShape = remember(cardCorner) { luminaShape(cardCorner.coerceAtMost(13.dp)) }
    val modeChipShape = remember(cardCorner) { luminaShape((cardCorner - 6.dp).coerceIn(6.dp, 10.dp)) }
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
        LuminaAnimatedExpand(visible = !mallScrolledDown || exploreFeedMode != 0) {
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
                    shape = searchBtnShape,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.height(42.dp)
                ) {
                    Text(if (isComicMode) "搜漫" else "搜书", color = ReaderThemes.contrastTextOn(palette.accent))
                }
            }
        }

        // 精简双视角切换：精选书城（榜+全分类合一） | 我的书源
        val exploreFeedOptions = remember {
            listOf(
                0 to "精选书城",
                1 to "我的书源"
            )
        }
        GlassSegmentedControl(
            options = exploreFeedOptions,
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
                                .clip(modeChipShape)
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
            LuminaAnimatedExpand(visible = secondaryOptions.isNotEmpty()) {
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

                    // 展开的全量二级细分芯片矩阵（使用外层 GlassSurface + 内层饱和琉璃胶囊，严禁嵌套玻璃）
                    LuminaAnimatedExpand(visible = expandSubMatrix) {
                        val subConfig = LocalLuminaConfig.current
                        val subGlaze = remember(palette.accent, palette.isDark, subConfig) {
                            AccentGlazeTokens.saturated(palette.accent, palette.isDark, subConfig)
                        }
                        val subChipShape = remember(subConfig.cornerRadiusStyle) {
                            luminaTierShape(GlassTier.PILL, subConfig.cornerRadiusStyle)
                        }
                        GlassSurface(
                            tier = GlassTier.CARD,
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
                                    Box(
                                        modifier = Modifier
                                            .then(
                                                if (selected && subGlaze.shadowElevation > 0.dp) {
                                                    Modifier.shadow(
                                                        elevation = subGlaze.shadowElevation,
                                                        shape = subChipShape,
                                                        clip = false,
                                                        ambientColor = subGlaze.ambientShadowColor,
                                                        spotColor = subGlaze.spotShadowColor
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .clip(subChipShape)
                                            .then(
                                                if (selected) {
                                                    Modifier
                                                        .background(subGlaze.fillBrush, subChipShape)
                                                        .background(subGlaze.specularBrush, subChipShape)
                                                        .border(0.85.dp, subGlaze.borderBrush, subChipShape)
                                                } else {
                                                    Modifier
                                                        .background(palette.surfaceVariant.copy(alpha = 0.60f), subChipShape)
                                                        .border(0.6.dp, palette.divider.copy(alpha = 0.65f), subChipShape)
                                                }
                                            )
                                            .luminaPressable(pressedScale = 0.96f) {
                                                expandSubMatrix = false
                                                onSelectCategory(key)
                                            }
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (selected) subGlaze.contentColor else palette.textPrimary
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
internal fun SearchBooksTab(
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
    val config = LocalLuminaConfig.current
    val semanticColors = rememberSemanticColors(palette)
    val searchBtnShape = remember(config.cornerRadiusStyle) {
        luminaShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(13.dp))
    }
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
                val onDanger = ReaderThemes.contrastTextOn(semanticColors.danger)
                Button(
                    onClick = onStopSearch,
                    shape = searchBtnShape,
                    colors = ButtonDefaults.buttonColors(containerColor = semanticColors.danger),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.height(44.dp)
                ) {
                    Icon(Icons.Outlined.Stop, null, tint = onDanger, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("停止", color = onDanger)
                }
            } else {
                Button(
                    onClick = onSearch,
                    enabled = keyword.isNotBlank(),
                    shape = searchBtnShape,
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
            val exactConfig = LocalLuminaConfig.current
            val exactGlaze = remember(palette.accent, palette.isDark, exactConfig) {
                AccentGlazeTokens.saturated(palette.accent, palette.isDark, exactConfig)
            }
            val exactShape = remember(exactConfig.cornerRadiusStyle) {
                luminaTierShape(GlassTier.PILL, exactConfig.cornerRadiusStyle)
            }
            Box(
                modifier = Modifier
                    .then(
                        if (exactMatchOnly && exactGlaze.shadowElevation > 0.dp) {
                            Modifier.shadow(
                                elevation = exactGlaze.shadowElevation,
                                shape = exactShape,
                                clip = false,
                                ambientColor = exactGlaze.ambientShadowColor,
                                spotColor = exactGlaze.spotShadowColor
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clip(exactShape)
                    .then(
                        if (exactMatchOnly) {
                            Modifier
                                .background(exactGlaze.fillBrush, exactShape)
                                .background(exactGlaze.specularBrush, exactShape)
                                .border(0.85.dp, exactGlaze.borderBrush, exactShape)
                        } else {
                            Modifier
                                .background(palette.surfaceVariant.copy(alpha = 0.45f), exactShape)
                                .border(0.6.dp, palette.divider.copy(alpha = 0.6f), exactShape)
                        }
                    )
                    .luminaPressable(pressedScale = 0.96f) { onToggleExactMatch(!exactMatchOnly) }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = if (exactMatchOnly) "✓ 精准模式" else "精准模式",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (exactMatchOnly) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (exactMatchOnly) exactGlaze.contentColor else palette.textSecondary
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
                val historyOptions = remember(searchHistory) { searchHistory.map { it to it } }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GlassSlidingPillRow(
                        options = historyOptions,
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
        LuminaAnimatedExpand(visible = isSearching || totalSources > 0) {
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
                            .clip(luminaCapsuleShape()),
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
internal fun OnlineBookCard(
    book: OnlineBookItem,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val semanticColors = rememberSemanticColors(palette)
    val badgeShape = remember(config.cornerRadiusStyle) {
        luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) * 0.42f).coerceIn(4.dp, 7.dp))
    }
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
                                    .clip(badgeShape)
                                    .background(semanticColors.warning.copy(alpha = 0.16f))
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "🔥 ${book.consensusCount}源热推",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semanticColors.warning,
                                    maxLines = 1
                                )
                            }
                        }
                        if (totalSrcCount > 1) {
                            Box(
                                modifier = Modifier
                                    .clip(badgeShape)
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
                                .clip(badgeShape)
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
