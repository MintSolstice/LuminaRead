package com.luminaread.app.ui.source

import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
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
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.BookCoverView
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaDropdownItem
import com.luminaread.app.ui.glass.LuminaDropdownMenu
import com.luminaread.app.ui.glass.LocalIsActiveTab
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.viewmodel.DownloadTaskState
import com.luminaread.app.viewmodel.EXPLORE_ALL_KEY
import com.luminaread.app.viewmodel.SourceViewModel
import kotlinx.coroutines.launch

internal val SOURCE_GROUP_SPLIT_RE = Regex("[;；,，/]+")

internal fun splitSourceGroups(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.split(SOURCE_GROUP_SPLIT_RE)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
}

internal const val UNGROUPED_SOURCE_KEY = "__UNGROUPED__"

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
    val config = LocalLuminaConfig.current
    val isActiveTab = LocalIsActiveTab.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // 0=精选书城主屏, 1=搜书结果页, 2=书源管理页（提升到 ViewModel，从阅读页退出后 0ms 原位恢复）
    val selectedTab = state.selectedSourceTab
    val setSelectedTab: (Int) -> Unit = viewModel::setSelectedSourceTab
    val mallScrolledDown = state.mallScrolledDown
    val setMallScrolledDown: (Boolean) -> Unit = viewModel::setMallScrolledDown

    BackHandler(enabled = isActiveTab && (state.selectedBookDetail != null || state.matchingRankBook != null || selectedTab != 0)) {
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
                        val managePillShape = remember(config.cornerRadiusStyle) {
                            RoundedCornerShape(glassCornerRadius(GlassTier.PILL, config.cornerRadiusStyle))
                        }
                        val isPlainPill = config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER
                        val manageSheen = remember(palette.isDark, isPlainPill) {
                            if (isPlainPill) null
                            else Brush.verticalGradient(
                                0f to Color.White.copy(alpha = if (palette.isDark) 0.14f else 0.44f),
                                0.55f to Color.Transparent
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(managePillShape)
                                .background(
                                    palette.surface.copy(
                                        alpha = if (isPlainPill) 1f else if (palette.isDark) 0.55f else 0.78f
                                    ),
                                    managePillShape
                                )
                                .then(if (manageSheen != null) Modifier.background(manageSheen, managePillShape) else Modifier)
                                .border(
                                    0.75.dp,
                                    if (isPlainPill) palette.divider else Color.White.copy(alpha = if (palette.isDark) 0.22f else 0.68f),
                                    managePillShape
                                )
                                .luminaPressable(pressedScale = 0.96f) { setSelectedTab(2) }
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
                            val importGlaze = remember(palette.accent, palette.isDark, config) {
                                AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
                            }
                            val importPillShape = remember(config.cornerRadiusStyle) {
                                RoundedCornerShape(glassCornerRadius(GlassTier.PILL, config.cornerRadiusStyle))
                            }
                            Box(
                                modifier = Modifier
                                    .then(
                                        if (importGlaze.shadowElevation > 0.dp) {
                                            Modifier.shadow(
                                                elevation = importGlaze.shadowElevation,
                                                shape = importPillShape,
                                                clip = false,
                                                ambientColor = importGlaze.ambientShadowColor,
                                                spotColor = importGlaze.spotShadowColor
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clip(importPillShape)
                                    .background(importGlaze.fillBrush, importPillShape)
                                    .background(importGlaze.specularBrush, importPillShape)
                                    .border(0.85.dp, importGlaze.borderBrush, importPillShape)
                                    .luminaPressable(pressedScale = 0.96f) { showImportMenu = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Outlined.Add, null, tint = importGlaze.contentColor, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text(
                                        "导入",
                                        color = importGlaze.contentColor,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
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
                LuminaAnimatedExpand(visible = state.downloadState.isDownloading || state.downloadState.completedBookId != null) {
                    val dl = state.downloadState
                    GlassSurface(
                        tier = GlassTier.CARD,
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

                val tabAnimMs = LuminaMotion.durationMs(LuminaMotion.STANDARD_MS, config)
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        if (tabAnimMs <= 0) {
                            EnterTransition.None togetherWith ExitTransition.None
                        } else {
                            val sign = if (targetState >= initialState) 1 else -1
                            (slideInHorizontally(tween(tabAnimMs, easing = LuminaMotion.StandardEasing)) { fullWidth -> sign * (fullWidth / 10) } +
                                fadeIn(tween(tabAnimMs, easing = LuminaMotion.StandardEasing)))
                                .togetherWith(
                                    slideOutHorizontally(tween(tabAnimMs, easing = LuminaMotion.StandardEasing)) { fullWidth -> -sign * (fullWidth / 12) } +
                                        fadeOut(tween(tabAnimMs, easing = LuminaMotion.StandardEasing))
                                )
                        }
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
            var cachedDetailForExit by remember { mutableStateOf(state.selectedBookDetail) }
            if (state.selectedBookDetail != null) {
                cachedDetailForExit = state.selectedBookDetail
            }
            AnimatedVisibility(
                visible = layout.isExpanded && state.selectedBookDetail != null,
                enter = LuminaMotion.sheetSlideEnter(fromEnd = true, config = config),
                exit = LuminaMotion.sheetSlideExit(toEnd = true, config = config)
            ) {
                val activeDetail = state.selectedBookDetail ?: cachedDetailForExit
                if (activeDetail != null) {
                    val wideSheetRadius = glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle)
                    GlassSurface(
                        tier = GlassTier.SHEET,
                        shape = RoundedCornerShape(topStart = wideSheetRadius, bottomStart = wideSheetRadius),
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

        // 主流风向榜作品流式三维对齐 & 真可看验货找源同窗口液态玻璃抽屉（打开某源详情时暂隐保留结果，返回详情后无缝恢复）
        val matchingBook = state.matchingRankBook
        RankBookSourceMatcherSheet(
            visible = matchingBook != null && state.selectedBookDetail == null,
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

        // 非宽屏模式下书籍详情同窗口液态玻璃抽屉（双层 AnimatedVisibility + 末帧缓存防退场闪空 + isActiveTab 门控 + 88dp 拖拽回弹）
        val showMobileDetailSheet = !layout.isExpanded && state.selectedBookDetail != null
        var cachedDetailForSheet by remember { mutableStateOf<OnlineBookDetail?>(null) }
        if (state.selectedBookDetail != null) {
            cachedDetailForSheet = state.selectedBookDetail
        }
        BackHandler(enabled = isActiveTab && showMobileDetailSheet) {
            viewModel.dismissBookDetail()
        }
        val detailDragOffsetY = remember { Animatable(0f) }
        val detailDismissThresholdPx = with(density) { 88.dp.toPx() }
        LaunchedEffect(showMobileDetailSheet, state.selectedBookDetail?.item?.bookUrl) {
            if (showMobileDetailSheet) {
                detailDragOffsetY.snapTo(0f)
            }
        }
        val detailSheetCornerRadius = glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle)
        val detailSheetShape = RoundedCornerShape(topStart = detailSheetCornerRadius, topEnd = detailSheetCornerRadius)

        AnimatedVisibility(
            visible = showMobileDetailSheet,
            enter = LuminaMotion.scrimEnter(config),
            exit = LuminaMotion.scrimExit(config),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(24f)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (palette.isDark) 0.56f else 0.36f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = viewModel::dismissBookDetail
                    )
            )
        }

        AnimatedVisibility(
            visible = showMobileDetailSheet && cachedDetailForSheet != null,
            enter = LuminaMotion.sheetSlideEnter(fromEnd = false, config = config),
            exit = LuminaMotion.sheetSlideExit(toEnd = false, config = config),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(25f)
        ) {
            val activeDetail = state.selectedBookDetail ?: cachedDetailForSheet
            if (activeDetail != null) {
                GlassSurface(
                    tier = GlassTier.SHEET,
                    shape = detailSheetShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 620.dp)
                        .fillMaxHeight(0.84f)
                        .graphicsLayer {
                            translationY = detailDragOffsetY.value.coerceAtLeast(0f)
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                    ) {
                        // 下拉抓手（跟手拖拽 + 88dp 阈值关闭 + spatialSpring 弹性回弹）
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(detailDismissThresholdPx, config) {
                                    detectVerticalDragGestures(
                                        onDragEnd = {
                                            if (detailDragOffsetY.value >= detailDismissThresholdPx) {
                                                viewModel.dismissBookDetail()
                                            } else {
                                                scope.launch {
                                                    detailDragOffsetY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            scope.launch {
                                                detailDragOffsetY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                            }
                                        },
                                        onVerticalDrag = { _, dragAmount ->
                                            val next = (detailDragOffsetY.value + dragAmount).coerceAtLeast(0f)
                                            scope.launch { detailDragOffsetY.snapTo(next) }
                                        }
                                    )
                                }
                                .padding(top = 10.dp, bottom = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(palette.textSecondary.copy(alpha = 0.34f))
                            )
                        }
                        Box(modifier = Modifier.weight(1f)) {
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
                val linkKeys = remember(state.discoveredLinks) {
                    buildUniqueLazyKeys(state.discoveredLinks) { it.url }
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().height(260.dp)
                ) {
                    itemsIndexed(
                        items = state.discoveredLinks,
                        key = { idx, _ -> linkKeys[idx] },
                        contentType = { _, _ -> "discovered_link_row" }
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

internal const val MAX_VISIBLE_GROUP_PILLS = 24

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
