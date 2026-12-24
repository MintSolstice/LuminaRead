package com.luminaread.app.ui.shelf

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Reorder
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.sync.SyncEngine
import com.luminaread.app.data.db.BookEntity
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.luminaread.app.viewmodel.AppServices
import kotlinx.coroutines.launch
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.BookCoverView
import androidx.compose.runtime.CompositionLocalProvider
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaDropdownItem
import com.luminaread.app.ui.glass.LuminaDropdownMenu
import com.luminaread.app.ui.glass.LocalLuminaBackdrop
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LocalLuminaHazeState
import com.luminaread.app.ui.glass.luminaCombinedPressable
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.staggeredEntrance
import com.luminaread.app.ui.theme.CoverPaletteExtractor
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.MorandiCoverMood
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.viewmodel.BookshelfViewModel
import com.luminaread.app.viewmodel.ShelfFilter
import com.luminaread.app.viewmodel.ShelfSort
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 极简高密书架（无应用名顶栏、小巧 Adaptive 书封墙、紧凑继续阅读条、智慧低清封面换封）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    viewModel: BookshelfViewModel,
    onOpenBook: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onGoToSource: () -> Unit,
    onGoToSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val services = remember(context) { AppServices.get(context) }
    val syncEngine = services.syncEngine
    val globalDlState by services.globalDownloadManager.state.collectAsStateWithLifecycle()
    var offlineCacheTargetBook by remember { mutableStateOf<BookEntity?>(null) }

    val handleOpenBook: (BookEntity) -> Unit = remember(onOpenBook, onShowMessage, syncEngine) {
        { book ->
            if (book.originType == SyncEngine.ORIGIN_CLOUD_PENDING) {
                onShowMessage("正在从云端下载《${book.title}》…")
                scope.launch {
                    val res = syncEngine.downloadCloudBook(book)
                    res.fold(
                        onSuccess = { downloadedId -> onOpenBook(downloadedId) },
                        onFailure = { onShowMessage("下载失败：${it.message}") }
                    )
                }
            } else {
                onOpenBook(book.bookId)
            }
        }
    }

    var showSearchBar by remember { mutableStateOf(false) }
    var showImportMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showMoreActionsMenu by remember { mutableStateOf(false) }
    var activeMenuBook by remember { mutableStateOf<BookEntity?>(null) }
    var pendingCoverBook by remember { mutableStateOf<BookEntity?>(null) }
    var groupEditBook by remember { mutableStateOf<BookEntity?>(null) }
    var infoBook by remember { mutableStateOf<BookEntity?>(null) }
    var deleteConfirmBook by remember { mutableStateOf<BookEntity?>(null) }
    var showWebArticleDialog by remember { mutableStateOf(false) }
    var exportTargetBook by remember { mutableStateOf<BookEntity?>(null) }

    // v2.3.0 零闪烁「整理书架」模式：同步偏移补偿 + 禁用拖拽项 placement 冲突 + 松手弹簧柔和落位
    var isOrganizing by remember { mutableStateOf(false) }
    var selectedBookIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var organizeOrderList by remember { mutableStateOf<List<BookEntity>>(emptyList()) }
    var draggingBookId by remember { mutableStateOf<String?>(null) }
    var settlingBookId by remember { mutableStateOf<String?>(null) }
    var dragTranslation by remember { mutableStateOf(Offset.Zero) }
    var lastSwapAtMs by remember { mutableStateOf(0L) }
    val settlingOffsetAnim = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val settlingScaleAnim = remember { Animatable(1f) }
    val dragScope = rememberCoroutineScope()
    var showBatchGroupDialog by remember { mutableStateOf(false) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()

    val enterOrganizeMode: (String?) -> Unit = { preselectId ->
        organizeOrderList = state.filteredBooks
        selectedBookIds = if (preselectId != null) setOf(preselectId) else emptySet()
        draggingBookId = null
        settlingBookId = null
        dragTranslation = Offset.Zero
        isOrganizing = true
    }

    val exitOrganizeMode: () -> Unit = {
        if (organizeOrderList.isNotEmpty() && state.selectedSort == ShelfSort.CUSTOM) {
            viewModel.saveCustomBookOrder(organizeOrderList.map { it.bookId })
        }
        isOrganizing = false
        selectedBookIds = emptySet()
        draggingBookId = null
        settlingBookId = null
        dragTranslation = Offset.Zero
    }

    val finishDragWithSpring: (bookId: String, fromScale: Float, shouldPersist: Boolean) -> Unit = { bookId, fromScale, shouldPersist ->
        val startOffset = dragTranslation
        draggingBookId = null
        dragTranslation = Offset.Zero
        if (shouldPersist) {
            viewModel.saveCustomBookOrder(organizeOrderList.map { it.bookId })
        }
        val animateDrop = !config.eInkFastMode &&
            config.motionStyle != com.luminaread.app.data.prefs.MotionStyle.OFF &&
            (kotlin.math.abs(startOffset.x) > 1f || kotlin.math.abs(startOffset.y) > 1f)
        if (animateDrop) {
            settlingBookId = bookId
            dragScope.launch {
                settlingOffsetAnim.snapTo(startOffset)
                settlingScaleAnim.snapTo(fromScale)
                val moveJob = launch {
                    settlingOffsetAnim.animateTo(
                        Offset.Zero,
                        com.luminaread.app.ui.glass.LuminaMotion.spatialSpring(config, dampingFluid = 0.82f, stiffnessBase = 520f)
                    )
                }
                val scaleJob = launch {
                    settlingScaleAnim.animateTo(
                        1f,
                        com.luminaread.app.ui.glass.LuminaMotion.transformSpring(config, dampingFluid = 0.82f, stiffness = 520f)
                    )
                }
                moveJob.join()
                scaleJob.join()
                if (settlingBookId == bookId) settlingBookId = null
            }
        } else {
            settlingBookId = null
        }
    }

    LaunchedEffect(state.filteredBooks, isOrganizing) {
        if (isOrganizing) {
            val map = state.filteredBooks.associateBy { it.bookId }
            val kept = organizeOrderList.mapNotNull { map[it.bookId] }
            val added = state.filteredBooks.filter { b -> kept.none { it.bookId == b.bookId } }
            organizeOrderList = kept + added
            selectedBookIds = selectedBookIds.filter { it in map }.toSet()
        }
    }

    // 在书架首页按返回：优先退出整理态或收起搜索栏，其次直接交给系统退回桌面
    BackHandler(enabled = isOrganizing || showSearchBar) {
        when {
            isOrganizing -> exitOrganizeMode()
            showSearchBar -> {
                showSearchBar = false
                viewModel.setSearchQuery("")
            }
        }
    }

    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importSingleUri(uri)
    }

    val openFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) viewModel.importFolderTree(treeUri)
    }

    val openComicFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) viewModel.importComicFolder(treeUri)
    }

    val replaceCoverLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val target = pendingCoverBook
        pendingCoverBook = null
        if (uri != null && target != null) {
            viewModel.replaceBookCover(target, uri)
        }
    }

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let {
            onShowMessage(it)
            viewModel.consumeToast()
        }
    }

    val startPadding = if (layout.isCompact) 14.dp else 94.dp
    val endPadding = if (layout.isCompact) 14.dp else 24.dp
    val studyHeroBook = if (config.shelfStudyHeroEnabled) state.recentHeroBook else null
    var studyTopMood by remember(studyHeroBook?.bookId, studyHeroBook?.coverPath, palette.isDark) {
        mutableStateOf<MorandiCoverMood?>(null)
    }
    LaunchedEffect(studyHeroBook?.bookId, studyHeroBook?.coverPath, palette.isDark) {
        studyTopMood = if (studyHeroBook != null) {
            CoverPaletteExtractor.extractMood(
                bookId = studyHeroBook.bookId,
                title = studyHeroBook.title,
                coverPathOrUrl = studyHeroBook.coverPath,
                isDark = palette.isDark
            )
        } else null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
    // 沉浸大书房全幅顶部莫兰迪氛围漫射柔光（随当前在读书封自动流转，与顶栏/状态栏浑然一体）
    if (config.shelfStudyHeroEnabled && studyHeroBook != null) {
        val moodAccent = studyTopMood?.accent ?: palette.accent
        val moodPrimary = studyTopMood?.primaryGlow ?: palette.surface
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (layout.isCompact) 360.dp else 320.dp)
                .align(Alignment.TopCenter)
                .drawWithCache {
                    val topWash = Brush.verticalGradient(
                        0f to moodPrimary.copy(alpha = if (palette.isDark) 0.62f else 0.72f),
                        0.55f to moodPrimary.copy(alpha = if (palette.isDark) 0.24f else 0.30f),
                        1f to Color.Transparent
                    )
                    val cornerAura = Brush.radialGradient(
                        colors = listOf(
                            moodAccent.copy(alpha = if (palette.isDark) 0.28f else 0.20f),
                            moodAccent.copy(alpha = if (palette.isDark) 0.10f else 0.06f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.22f, size.height * 0.24f),
                        radius = size.width * 0.85f
                    )
                    onDrawBehind {
                        drawRect(topWash)
                        drawRect(cornerAura)
                    }
                }
        )
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        val headerMotionMs = com.luminaread.app.ui.glass.LuminaMotion.durationMs(180, config)
        AnimatedContent(
            targetState = isOrganizing,
            transitionSpec = {
                if (headerMotionMs <= 0) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    (fadeIn(tween(headerMotionMs, easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing)) +
                        slideInVertically(tween(headerMotionMs, easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing)) { if (targetState) -it / 4 else it / 4 })
                        .togetherWith(
                            fadeOut(tween((headerMotionMs * 0.75f).toInt().coerceAtLeast(1), easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing))
                        ).using(SizeTransform(clip = false))
                }
            },
            label = "shelf_header_mode_transition"
        ) { organizingHeader ->
        if (organizingHeader) {
            // 整理态专属顶栏：全选 / 拖拽提示 / 完成
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, top = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val allSelected = organizeOrderList.isNotEmpty() && selectedBookIds.size == organizeOrderList.size
                GlassPill(
                    selected = allSelected,
                    modifier = Modifier.luminaPressable {
                        selectedBookIds = if (allSelected) emptySet() else organizeOrderList.map { it.bookId }.toSet()
                    }
                ) {
                    Text(
                        text = if (allSelected) "取消全选" else "全选 (${selectedBookIds.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (allSelected) palette.accent else palette.textPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                Text(
                    text = "拖曳可自定义排位 · 点选可批量操作",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                GlassSurface(
                    tier = GlassTier.PILL,
                    tintOverride = palette.accent,
                    modifier = Modifier.luminaPressable { exitOrganizeMode() }
                ) {
                    Text(
                        text = "完成",
                        style = MaterialTheme.typography.labelLarge,
                        color = ReaderThemes.contrastTextOn(palette.accent),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        } else {
        // 极简单行顶栏：左侧分组胶囊，右侧紧凑工具按钮 + 导入胶囊（无应用名！）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = startPadding, end = endPadding, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val filterOptions = remember(state.customGroups) {
                buildList {
                    ShelfFilter.entries.forEach { add("f:${it.name}" to it.label) }
                    state.customGroups.forEach { add("g:$it" to it) }
                }
            }
            val selectedKey = if (state.selectedGroup != null) "g:${state.selectedGroup}" else "f:${state.selectedFilter.name}"
            GlassSlidingPillRow(
                options = filterOptions,
                selected = selectedKey,
                onSelect = { key ->
                    if (key.startsWith("f:")) {
                        val f = ShelfFilter.entries.firstOrNull { "f:${it.name}" == key } ?: ShelfFilter.ALL
                        viewModel.setFilter(f)
                    } else {
                        val g = key.removePrefix("g:")
                        viewModel.setGroup(if (state.selectedGroup == g) null else g)
                    }
                },
                itemHorizontalPadding = if (layout.isCompact) 10.dp else 12.dp,
                itemVerticalPadding = 6.dp,
                itemSpacing = if (layout.isCompact) 4.dp else 6.dp,
                modifier = Modifier.weight(1f)
            )

            Spacer(modifier = Modifier.width(if (layout.isCompact) 4.dp else 6.dp))

            if (layout.isCompact) {
                if (state.isRefreshingUpdates) {
                    androidx.compose.material3.CircularProgressIndicator(
                        color = palette.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .size(16.dp)
                    )
                }
            } else if (state.hasOnlineBooks) {
                IconButton(
                    onClick = { viewModel.refreshOnlineBooksUpdates() },
                    enabled = !state.isRefreshingUpdates,
                    modifier = Modifier.size(36.dp)
                ) {
                    if (state.isRefreshingUpdates) {
                        androidx.compose.material3.CircularProgressIndicator(
                            color = palette.accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "刷新追更",
                            tint = palette.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            IconButton(
                onClick = {
                    showSearchBar = !showSearchBar
                    if (!showSearchBar) viewModel.setSearchQuery("")
                },
                modifier = Modifier.size(if (layout.isCompact) 34.dp else 36.dp)
            ) {
                Icon(
                    imageVector = if (showSearchBar) Icons.Outlined.Close else Icons.Outlined.Search,
                    contentDescription = "搜索",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }

            if (layout.isCompact) {
                Box {
                    IconButton(onClick = { showMoreActionsMenu = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.MoreVert, "更多操作", tint = palette.textPrimary, modifier = Modifier.size(20.dp))
                    }
                    LuminaDropdownMenu(
                        expanded = showMoreActionsMenu,
                        onDismissRequest = { showMoreActionsMenu = false }
                    ) {
                        LuminaDropdownItem(
                            text = "整理书架与拖拽排位",
                            leadingIcon = Icons.Outlined.Reorder,
                            onClick = {
                                showMoreActionsMenu = false
                                enterOrganizeMode(null)
                            }
                        )
                        if (state.hasOnlineBooks) {
                            LuminaDropdownItem(
                                text = if (state.isRefreshingUpdates) "正在刷新追更..." else "刷新在线追更",
                                leadingIcon = Icons.Outlined.Refresh,
                                enabled = !state.isRefreshingUpdates,
                                onClick = {
                                    showMoreActionsMenu = false
                                    viewModel.refreshOnlineBooksUpdates()
                                }
                            )
                            HorizontalDivider(color = palette.divider.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 4.dp))
                        }
                        LuminaDropdownItem(
                            text = if (config.shelfStudyHeroEnabled) "切回经典书架" else "开启沉浸大书房",
                            leadingIcon = Icons.Outlined.AutoStories,
                            onClick = {
                                showMoreActionsMenu = false
                                val next = !config.shelfStudyHeroEnabled
                                scope.launch {
                                    services.container.readerPreferences.updateGlobalConfig {
                                        it.copy(shelfStudyHeroEnabled = next)
                                    }
                                }
                                onShowMessage(if (next) "已开启沉浸大书房封面柔光" else "已切回经典紧凑书架")
                            }
                        )
                        LuminaDropdownItem(
                            text = if (state.isGridView) "切换列表视图" else "切换宫格视图",
                            leadingIcon = if (state.isGridView) Icons.Outlined.ViewAgenda else Icons.Outlined.GridView,
                            onClick = {
                                showMoreActionsMenu = false
                                viewModel.toggleViewMode()
                            }
                        )
                        LuminaDropdownItem(
                            text = "外观与设置",
                            leadingIcon = Icons.Outlined.Palette,
                            onClick = {
                                showMoreActionsMenu = false
                                onGoToSettings()
                            }
                        )
                        HorizontalDivider(color = palette.divider.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 4.dp))
                        ShelfSort.entries.forEach { sort ->
                            LuminaDropdownItem(
                                text = "排序：${sort.label}",
                                selected = state.selectedSort == sort,
                                onClick = {
                                    showMoreActionsMenu = false
                                    viewModel.setSort(sort)
                                }
                            )
                        }
                    }
                }
            } else {
                Box {
                    IconButton(onClick = { showSortMenu = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Sort, "排序", tint = palette.textPrimary, modifier = Modifier.size(20.dp))
                    }
                    LuminaDropdownMenu(
                        expanded = showSortMenu,
                        onDismissRequest = { showSortMenu = false }
                    ) {
                        ShelfSort.entries.forEach { sort ->
                            LuminaDropdownItem(
                                text = sort.label,
                                selected = state.selectedSort == sort,
                                onClick = {
                                    viewModel.setSort(sort)
                                    showSortMenu = false
                                }
                            )
                        }
                    }
                }

                IconButton(onClick = { viewModel.toggleViewMode() }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (state.isGridView) Icons.Outlined.ViewAgenda else Icons.Outlined.GridView,
                        contentDescription = "视图",
                        tint = palette.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                IconButton(onClick = { enterOrganizeMode(null) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.Reorder, "整理排位", tint = palette.textPrimary, modifier = Modifier.size(20.dp))
                }

                IconButton(onClick = onGoToSettings, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.Palette, "外观", tint = palette.accent, modifier = Modifier.size(20.dp))
                }
            }

            Box {
                val onAccent = ReaderThemes.contrastTextOn(palette.accent)
                GlassSurface(
                    tier = GlassTier.PILL,
                    tintOverride = palette.accent,
                    borderColorOverride = Color.White.copy(alpha = 0.25f),
                    elevation = 4.dp,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .luminaPressable { showImportMenu = true }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = if (layout.isCompact) 10.dp else 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Add, "导入", tint = onAccent, modifier = Modifier.size(16.dp))
                        if (!layout.isCompact) {
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("导入", color = onAccent, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                LuminaDropdownMenu(
                    expanded = showImportMenu,
                    onDismissRequest = { showImportMenu = false }
                ) {
                    LuminaDropdownItem(
                        text = "导入 EPUB / TXT / CBZ",
                        leadingIcon = Icons.Outlined.AutoStories,
                        onClick = {
                            showImportMenu = false
                            openDocLauncher.launch(arrayOf("*/*"))
                        }
                    )
                    LuminaDropdownItem(
                        text = "导入漫画文件夹",
                        leadingIcon = Icons.Outlined.Image,
                        onClick = {
                            showImportMenu = false
                            openComicFolderLauncher.launch(null)
                        }
                    )
                    LuminaDropdownItem(
                        text = "扫描书库文件夹批量导入",
                        leadingIcon = Icons.Outlined.FolderOpen,
                        onClick = {
                            showImportMenu = false
                            openFolderLauncher.launch(null)
                        }
                    )
                    LuminaDropdownItem(
                        text = "网址净化阅读（免书源）",
                        leadingIcon = Icons.Outlined.Link,
                        onClick = {
                            showImportMenu = false
                            showWebArticleDialog = true
                        }
                    )
                }
            }
        }
        } // end if (organizingHeader) else
        } // end AnimatedContent(isOrganizing)

        if (showWebArticleDialog) {
            var webUrlText by remember {
                val cm = context.getSystemService(android.content.ClipboardManager::class.java)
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
                            text = "粘贴小说章节或文章链接（无需书源、纯原生净化排版，自动尝试识别下一章）：",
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
                            viewModel.openWebArticleUrl(target, onReady = onOpenBook)
                        }
                    ) { Text("净化开读") }
                },
                dismissButton = {
                    TextButton(onClick = { showWebArticleDialog = false }) { Text("取消") }
                }
            )
        }

        com.luminaread.app.ui.glass.LuminaAnimatedExpand(visible = showSearchBar) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::setSearchQuery,
                placeholder = { Text("搜索书名或作者", color = palette.textSecondary) },
                leadingIcon = { Icon(Icons.Outlined.Search, null, tint = palette.textSecondary) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setSearchQuery("") }) {
                            Icon(Icons.Outlined.Close, null, tint = palette.textSecondary)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.accent,
                    unfocusedBorderColor = palette.divider,
                    focusedContainerColor = palette.surface.copy(alpha = 0.72f),
                    unfocusedContainerColor = palette.surface.copy(alpha = 0.56f),
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, top = 4.dp, bottom = 4.dp)
            )
        }

        com.luminaread.app.ui.glass.LuminaAnimatedExpand(visible = globalDlState.isDownloading || globalDlState.completedBookId != null) {
            GlassSurface(
                tier = GlassTier.CARD,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, top = 4.dp, bottom = 6.dp)
            ) {
                if (globalDlState.isDownloading) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = buildString {
                                    append("${globalDlState.modeLabel}《${globalDlState.bookTitle}》· ${globalDlState.chapterTitle}")
                                    if (globalDlState.queuedCount > 0) append("（排队 ${globalDlState.queuedCount}）")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "${globalDlState.current}/${globalDlState.total}",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent
                            )
                            TextButton(
                                onClick = { services.globalDownloadManager.cancel() },
                                contentPadding = PaddingValues(horizontal = 6.dp),
                                modifier = Modifier.height(26.dp)
                            ) {
                                Text("取消", style = MaterialTheme.typography.labelSmall, color = Color(0xFFB84C4C))
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        val prog = if (globalDlState.total > 0) globalDlState.current.toFloat() / globalDlState.total else 0f
                        LinearProgressIndicator(
                            progress = { prog.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = palette.accent,
                            trackColor = palette.divider
                        )
                    }
                } else if (globalDlState.completedBookId != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = globalDlState.completedSummary ?: "已完成：${globalDlState.completedBookTitle.orEmpty()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (globalDlState.canRetryFailed) {
                            TextButton(onClick = {
                                services.globalDownloadManager.retryFailedChapters(onShowMessage)
                            }) {
                                Text("重试失败(${globalDlState.failedChapterCount})", style = MaterialTheme.typography.labelSmall, color = Color(0xFFB87A35))
                            }
                        }
                        TextButton(onClick = { services.globalDownloadManager.clearCompleted() }) {
                            Text("知道了", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                        }
                    }
                }
            }
        }

        com.luminaread.app.ui.glass.LuminaAnimatedExpand(visible = state.isImporting) {
            GlassSurface(
                tier = GlassTier.CARD,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = startPadding, end = endPadding, top = 6.dp, bottom = 6.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = state.importStatusText ?: "正在导入...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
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

        val showHero = !isOrganizing &&
            config.showHeroBanner &&
            state.recentHeroBook != null &&
            state.searchQuery.isBlank() &&
            state.selectedFilter == ShelfFilter.ALL &&
            state.selectedGroup == null

        val displayedBooks = if (isOrganizing) organizeOrderList else state.filteredBooks

        val viewSwitchMs = com.luminaread.app.ui.glass.LuminaMotion.durationMs(200, config)
        AnimatedContent(
            targetState = if (state.allBooks.isEmpty()) 0 else if (state.isGridView) 1 else 2,
            transitionSpec = {
                if (viewSwitchMs <= 0) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    (fadeIn(tween(viewSwitchMs, easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing)) +
                        scaleIn(tween(viewSwitchMs, easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing), initialScale = 0.985f))
                        .togetherWith(
                            fadeOut(tween((viewSwitchMs * 0.75f).toInt().coerceAtLeast(1), easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing)) +
                                scaleOut(tween((viewSwitchMs * 0.75f).toInt().coerceAtLeast(1), easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing), targetScale = 0.99f)
                        )
                }
            },
            modifier = Modifier.weight(1f),
            label = "shelf_view_mode_transition"
        ) { viewMode ->
        if (viewMode == 0) {
            EmptyShelfView(
                onImportFile = { openDocLauncher.launch(arrayOf("*/*")) },
                onImportFolder = { openFolderLauncher.launch(null) },
                onGoToSource = onGoToSource,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = startPadding, end = endPadding)
            )
        } else if (viewMode == 1) {
            val isStudyMode = config.shelfStudyHeroEnabled
            val baseMinCover = layout.shelfMinCoverDp(config.shelfDensity)
            val minCover = if (isStudyMode) {
                if (layout.isCompact) maxOf(baseMinCover, 108.dp) else maxOf(baseMinCover, 134.dp)
            } else {
                baseMinCover
            }
            val gap = if (isStudyMode) {
                if (layout.isCompact) 16.dp else 22.dp
            } else {
                layout.shelfHorizontalGapDp(config.shelfDensity)
            }
            val studyColumns = if (isStudyMode && layout.isCompact) {
                GridCells.Fixed(3)
            } else {
                GridCells.Adaptive(minSize = minCover)
            }
            LazyVerticalGrid(
                state = gridState,
                columns = studyColumns,
                contentPadding = PaddingValues(
                    start = startPadding,
                    end = endPadding,
                    top = 6.dp,
                    bottom = if (isOrganizing) 136.dp else 108.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(if (isStudyMode) 22.dp else 18.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (showHero) {
                    val hero = state.recentHeroBook!!
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = "hero_bar") {
                        if (isStudyMode) {
                            val recentOthers = remember(state.allBooks, hero.bookId) {
                                state.allBooks
                                    .filter { it.bookId != hero.bookId && it.lastReadAt > 0L }
                                    .sortedByDescending { it.lastReadAt }
                                    .take(3)
                            }
                            ImmersiveStudyHeroCard(
                                book = hero,
                                recentOthers = recentOthers,
                                totalBookCount = state.allBooks.size,
                                mood = studyTopMood,
                                isWide = !layout.isCompact,
                                onContinue = { handleOpenBook(hero) },
                                onOpenOther = { handleOpenBook(it) }
                            )
                        } else {
                            CompactContinueBar(
                                book = hero,
                                onContinue = { handleOpenBook(hero) }
                            )
                        }
                    }
                    if (isStudyMode && displayedBooks.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, contentType = "study_section_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(3.dp)
                                            .height(14.dp)
                                            .clip(CircleShape)
                                            .background(studyTopMood?.accent ?: palette.accent)
                                    )
                                    Text(
                                        text = "书架典藏",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontFamily = FontFamily.Serif,
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 0.8.sp
                                        ),
                                        color = palette.textPrimary
                                    )
                                }
                                Text(
                                    text = "共 ${displayedBooks.size} 卷",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary
                                )
                            }
                        }
                    }
                }

                if (displayedBooks.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = "empty_hint") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("没有匹配的书籍", color = palette.textSecondary)
                        }
                    }
                } else {
                    items(displayedBooks, key = { it.bookId }, contentType = { "book_grid_item" }) { book ->
                        val isDraggingThis = isOrganizing && draggingBookId == book.bookId
                        val isSettlingThis = isOrganizing && settlingBookId == book.bookId
                        val isSelected = isOrganizing && book.bookId in selectedBookIds
                        val placementSpec = if (isDraggingThis || isSettlingThis) {
                            null
                        } else {
                            com.luminaread.app.ui.glass.LuminaMotion.intOffsetSpring(config)
                        }
                        Box(
                            modifier = Modifier
                                .animateItem(placementSpec = placementSpec)
                                .zIndex(if (isDraggingThis || isSettlingThis) 10f else 0f)
                                .graphicsLayer {
                                    when {
                                        isDraggingThis -> {
                                            translationX = dragTranslation.x
                                            translationY = dragTranslation.y
                                            scaleX = 1.05f
                                            scaleY = 1.05f
                                            alpha = 0.94f
                                        }
                                        isSettlingThis -> {
                                            translationX = settlingOffsetAnim.value.x
                                            translationY = settlingOffsetAnim.value.y
                                            val s = settlingScaleAnim.value
                                            scaleX = s
                                            scaleY = s
                                        }
                                    }
                                }
                                .let { mod ->
                                    if (!isOrganizing) mod
                                    else mod.pointerInput(book.bookId, isOrganizing) {
                                        detectDragGestures(
                                            onDragStart = {
                                                settlingBookId = null
                                                draggingBookId = book.bookId
                                                dragTranslation = Offset.Zero
                                                lastSwapAtMs = 0L
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDragEnd = {
                                                finishDragWithSpring(book.bookId, 1.05f, true)
                                            },
                                            onDragCancel = {
                                                finishDragWithSpring(book.bookId, 1.05f, false)
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragTranslation += dragAmount
                                                val nowMs = System.currentTimeMillis()
                                                if (nowMs - lastSwapAtMs < 48L) return@detectDragGestures
                                                val currentInfo = gridState.layoutInfo.visibleItemsInfo
                                                    .firstOrNull { it.key == book.bookId } ?: return@detectDragGestures
                                                val centerX = currentInfo.offset.x + currentInfo.size.width / 2f + dragTranslation.x
                                                val centerY = currentInfo.offset.y + currentInfo.size.height / 2f + dragTranslation.y
                                                val targetInfo = gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                                    if (info.key !is String || info.key == book.bookId) return@firstOrNull false
                                                    val padX = info.size.width * 0.14f
                                                    val padY = info.size.height * 0.14f
                                                    centerX >= info.offset.x + padX &&
                                                        centerX <= info.offset.x + info.size.width - padX &&
                                                        centerY >= info.offset.y + padY &&
                                                        centerY <= info.offset.y + info.size.height - padY
                                                }
                                                if (targetInfo != null) {
                                                    val fromIdx = organizeOrderList.indexOfFirst { it.bookId == book.bookId }
                                                    val toIdx = organizeOrderList.indexOfFirst { it.bookId == targetInfo.key }
                                                    if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                                                        val mutable = organizeOrderList.toMutableList()
                                                        val moved = mutable.removeAt(fromIdx)
                                                        mutable.add(toIdx, moved)
                                                        organizeOrderList = mutable
                                                        dragTranslation = Offset(
                                                            dragTranslation.x - (targetInfo.offset.x - currentInfo.offset.x),
                                                            dragTranslation.y - (targetInfo.offset.y - currentInfo.offset.y)
                                                        )
                                                        lastSwapAtMs = nowMs
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                        ) {
                            ShelfGridItem(
                                book = book,
                                isOrganizing = isOrganizing,
                                isSelected = isSelected,
                                onClick = {
                                    if (isOrganizing) {
                                        selectedBookIds = if (isSelected) selectedBookIds - book.bookId else selectedBookIds + book.bookId
                                    } else {
                                        handleOpenBook(book)
                                    }
                                },
                                onLongClick = {
                                    if (!isOrganizing) activeMenuBook = book
                                }
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = startPadding,
                    end = endPadding,
                    top = 6.dp,
                    bottom = if (isOrganizing) 136.dp else 108.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (showHero) {
                    val hero = state.recentHeroBook!!
                    item(contentType = "hero_bar") {
                        if (config.shelfStudyHeroEnabled) {
                            val recentOthers = remember(state.allBooks, hero.bookId) {
                                state.allBooks
                                    .filter { it.bookId != hero.bookId && it.lastReadAt > 0L }
                                    .sortedByDescending { it.lastReadAt }
                                    .take(3)
                            }
                            ImmersiveStudyHeroCard(
                                book = hero,
                                recentOthers = recentOthers,
                                totalBookCount = state.allBooks.size,
                                mood = studyTopMood,
                                isWide = !layout.isCompact,
                                onContinue = { handleOpenBook(hero) },
                                onOpenOther = { handleOpenBook(it) }
                            )
                        } else {
                            CompactContinueBar(
                                book = hero,
                                onContinue = { handleOpenBook(hero) }
                            )
                        }
                    }
                }
                items(displayedBooks, key = { it.bookId }, contentType = { "book_list_item" }) { book ->
                    val isDraggingThis = isOrganizing && draggingBookId == book.bookId
                    val isSettlingThis = isOrganizing && settlingBookId == book.bookId
                    val isSelected = isOrganizing && book.bookId in selectedBookIds
                    val placementSpec = if (isDraggingThis || isSettlingThis) {
                        null
                    } else {
                        com.luminaread.app.ui.glass.LuminaMotion.intOffsetSpring(config)
                    }
                    Box(
                        modifier = Modifier
                            .animateItem(placementSpec = placementSpec)
                            .zIndex(if (isDraggingThis || isSettlingThis) 10f else 0f)
                            .graphicsLayer {
                                when {
                                    isDraggingThis -> {
                                        translationY = dragTranslation.y
                                        scaleX = 1.02f
                                        scaleY = 1.02f
                                        alpha = 0.95f
                                    }
                                    isSettlingThis -> {
                                        translationY = settlingOffsetAnim.value.y
                                        val s = settlingScaleAnim.value
                                        scaleX = s
                                        scaleY = s
                                    }
                                }
                            }
                            .let { mod ->
                                if (!isOrganizing) mod
                                else mod.pointerInput(book.bookId, isOrganizing) {
                                    detectDragGestures(
                                        onDragStart = {
                                            settlingBookId = null
                                            draggingBookId = book.bookId
                                            dragTranslation = Offset.Zero
                                            lastSwapAtMs = 0L
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDragEnd = {
                                            finishDragWithSpring(book.bookId, 1.02f, true)
                                        },
                                        onDragCancel = {
                                            finishDragWithSpring(book.bookId, 1.02f, false)
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragTranslation += dragAmount
                                            val nowMs = System.currentTimeMillis()
                                            if (nowMs - lastSwapAtMs < 48L) return@detectDragGestures
                                            val currentInfo = listState.layoutInfo.visibleItemsInfo
                                                .firstOrNull { it.key == book.bookId } ?: return@detectDragGestures
                                            val centerY = currentInfo.offset + currentInfo.size / 2f + dragTranslation.y
                                            val targetInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                                if (info.key !is String || info.key == book.bookId) return@firstOrNull false
                                                val padY = info.size * 0.14f
                                                centerY >= info.offset + padY && centerY <= info.offset + info.size - padY
                                            }
                                            if (targetInfo != null) {
                                                val fromIdx = organizeOrderList.indexOfFirst { it.bookId == book.bookId }
                                                val toIdx = organizeOrderList.indexOfFirst { it.bookId == targetInfo.key }
                                                if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                                                    val mutable = organizeOrderList.toMutableList()
                                                    val moved = mutable.removeAt(fromIdx)
                                                    mutable.add(toIdx, moved)
                                                    organizeOrderList = mutable
                                                    dragTranslation = Offset(0f, dragTranslation.y - (targetInfo.offset - currentInfo.offset))
                                                    lastSwapAtMs = nowMs
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                    ) {
                        ShelfListItem(
                            book = book,
                            isOrganizing = isOrganizing,
                            isSelected = isSelected,
                            onClick = {
                                if (isOrganizing) {
                                    selectedBookIds = if (isSelected) selectedBookIds - book.bookId else selectedBookIds + book.bookId
                                } else {
                                    handleOpenBook(book)
                                }
                            },
                            onLongClick = {
                                if (!isOrganizing) activeMenuBook = book
                            }
                        )
                    }
                }
            }
        }
        } // end AnimatedContent(viewMode)
    }

    // 整理态底部液态玻璃批量操作栏
    val organizeBarMs = com.luminaread.app.ui.glass.LuminaMotion.durationMs(200, config)
    AnimatedVisibility(
        visible = isOrganizing,
        enter = slideInVertically(com.luminaread.app.ui.glass.LuminaMotion.intOffsetSpring(config)) { it } +
            fadeIn(if (organizeBarMs <= 0) androidx.compose.animation.core.snap() else tween(organizeBarMs, easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing)),
        exit = slideOutVertically(if (organizeBarMs <= 0) androidx.compose.animation.core.snap() else tween(organizeBarMs, easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing)) { it } +
            fadeOut(if (organizeBarMs <= 0) androidx.compose.animation.core.snap() else tween((organizeBarMs * 0.75f).toInt().coerceAtLeast(1), easing = com.luminaread.app.ui.glass.LuminaMotion.StandardEasing)),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(
                start = startPadding,
                end = endPadding,
                bottom = if (layout.isCompact) 84.dp else 20.dp
            )
    ) {
        val selectedBooks = remember(organizeOrderList, selectedBookIds) {
            organizeOrderList.filter { it.bookId in selectedBookIds }
        }
        val hasSel = selectedBooks.isNotEmpty()
        GlassSurface(
            tier = GlassTier.CHROME,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    enabled = hasSel,
                    onClick = { showBatchGroupDialog = true }
                ) {
                    Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("分组", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    enabled = hasSel,
                    onClick = {
                        services.globalDownloadManager.enqueueBatchOfflineCache(
                            books = selectedBooks,
                            cacheScope = com.luminaread.app.core.source.OfflineCacheScope.ALL,
                            onMessage = onShowMessage
                        )
                        exitOrganizeMode()
                    }
                ) {
                    Icon(Icons.Outlined.Download, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("离线", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    enabled = hasSel,
                    onClick = {
                        val shouldPin = selectedBooks.any { !it.isPinned }
                        viewModel.batchTogglePin(selectedBooks, shouldPin)
                    }
                ) {
                    Icon(Icons.Outlined.PushPin, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("置顶", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    enabled = hasSel,
                    onClick = { showBatchDeleteConfirm = true }
                ) {
                    Icon(Icons.Outlined.DeleteOutline, null, tint = if (hasSel) Color(0xFFB84C4C) else palette.textSecondary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("删除", color = if (hasSel) Color(0xFFB84C4C) else palette.textSecondary, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    } // end outer Box

    // 长按书籍操作 Sheet（含更换封面 / 恢复默认装帧）
    activeMenuBook?.let { book ->
        @Suppress("DEPRECATION")
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { activeMenuBook = null },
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
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BookCoverView(
                        title = book.title,
                        author = book.author,
                        coverPathOrUrl = book.coverPath,
                        referer = book.sourceUrl?.trimEnd('/')?.plus("/"),
                        modifier = Modifier.width(48.dp),
                        cornerRadius = 6.dp
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = book.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (book.author.isNotBlank()) {
                            Text(book.author, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = palette.divider)
                SheetActionRow(
                    icon = Icons.Outlined.Image,
                    label = "更换封面图片",
                    onClick = {
                        pendingCoverBook = book
                        activeMenuBook = null
                        replaceCoverLauncher.launch(arrayOf("image/*"))
                    }
                )
                if (!book.coverPath.isNullOrBlank()) {
                    SheetActionRow(
                        icon = Icons.Outlined.Restore,
                        label = "恢复默认装帧",
                        onClick = {
                            viewModel.resetBookCover(book)
                            activeMenuBook = null
                        }
                    )
                }
                if (book.originType == BookOriginType.ONLINE.name || book.originType == BookOriginType.ONLINE_COMIC.name) {
                    SheetActionRow(
                        icon = androidx.compose.material.icons.Icons.Outlined.Download,
                        label = if (book.originType == BookOriginType.ONLINE_COMIC.name) "离线缓存漫画" else "离线下载 / 打包 EPUB",
                        onClick = {
                            activeMenuBook = null
                            offlineCacheTargetBook = book
                        }
                    )
                }
                if (book.originType != BookOriginType.LOCAL_COMIC.name && book.originType != BookOriginType.ONLINE_COMIC.name) {
                    SheetActionRow(
                        icon = Icons.Outlined.SaveAlt,
                        label = "导出到手机 Download（EPUB / TXT）",
                        onClick = {
                            activeMenuBook = null
                            exportTargetBook = book
                        }
                    )
                }
                SheetActionRow(
                    icon = Icons.Outlined.Reorder,
                    label = "整理书架与拖拽排位",
                    onClick = {
                        activeMenuBook = null
                        enterOrganizeMode(book.bookId)
                    }
                )
                SheetActionRow(
                    icon = Icons.Outlined.PushPin,
                    label = if (book.isPinned) "取消置顶" else "置顶到书架",
                    onClick = {
                        viewModel.togglePin(book)
                        activeMenuBook = null
                    }
                )
                SheetActionRow(
                    icon = Icons.Outlined.CreateNewFolder,
                    label = "移动分组（${book.groupName}）",
                    onClick = {
                        activeMenuBook = null
                        groupEditBook = book
                    }
                )
                SheetActionRow(
                    icon = Icons.Outlined.CheckCircle,
                    label = if (book.isFinished) "标记在读" else "标记已读完",
                    onClick = {
                        viewModel.toggleFinished(book)
                        activeMenuBook = null
                    }
                )
                SheetActionRow(
                    icon = Icons.Outlined.Info,
                    label = "书籍信息",
                    onClick = {
                        activeMenuBook = null
                        infoBook = book
                    }
                )
                SheetActionRow(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "删除书籍",
                    tint = Color(0xFFB84C4C),
                    onClick = {
                        activeMenuBook = null
                        deleteConfirmBook = book
                    }
                )
            }
            }
        }
    }

    offlineCacheTargetBook?.let { book ->
        val isComic = book.originType == BookOriginType.ONLINE_COMIC.name
        var forceOverwrite by remember(book.bookId) { mutableStateOf(false) }
        LuminaAlertDialog(
            onDismissRequest = { offlineCacheTargetBook = null },
            title = { Text(if (isComic) "离线缓存漫画《${book.title}》" else "离线下载《${book.title}》") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isComic) {
                            "图片缓存在原书中（当前已离线 ${book.cachedChapterCount} 话），缓存后自动出现在「本地·离线」。"
                        } else {
                            "缓存保存在原书中（当前已离线 ${book.cachedChapterCount}/${book.chapterCount.coerceAtLeast(1)} 章），缓存后自动入架并出现在「本地·离线」，不生成重复书。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("强制重新下载（覆盖旧缓存）", style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
                            Text("若之前抓取不全或换源后需刷新请开启", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        }
                        com.luminaread.app.ui.components.LuminaSwitch(checked = forceOverwrite, onCheckedChange = { forceOverwrite = it })
                    }
                    com.luminaread.app.core.source.OfflineCacheScope.entries.forEach { sc ->
                        val label = if (isComic && sc == com.luminaread.app.core.source.OfflineCacheScope.NEXT_50) {
                            "后 10 话"
                        } else sc.label
                        Button(
                            onClick = {
                                offlineCacheTargetBook = null
                                services.globalDownloadManager.startOfflineCacheForBook(
                                    book = book,
                                    cacheScope = sc,
                                    forceOverwrite = forceOverwrite,
                                    onMessage = onShowMessage
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("离线缓存 · $label")
                        }
                    }
                    if (!isComic) {
                        TextButton(
                            onClick = {
                                offlineCacheTargetBook = null
                                services.globalDownloadManager.startEpubDownloadForShelfBook(book, onShowMessage)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("打包为独立本地 EPUB（继承进度）", color = palette.accent)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { offlineCacheTargetBook = null }) { Text("取消") }
            }
        )
    }

    exportTargetBook?.let { book ->
        LuminaAlertDialog(
            onDismissRequest = { exportTargetBook = null },
            title = { Text("导出《${book.title}》到手机 Download") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "文件将保存到系统公开目录 Download/LuminaRead/（文件管理器直接可见）。导出 TXT 会自动应用当前净化规则与智能分段排版。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    Button(
                        onClick = {
                            exportTargetBook = null
                            viewModel.exportBookToPublicDownloads(book, asTxt = false)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("导出为标准 EPUB")
                    }
                    Button(
                        onClick = {
                            exportTargetBook = null
                            viewModel.exportBookToPublicDownloads(book, asTxt = true)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceVariant),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("导出为净化排版 TXT", color = palette.textPrimary)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { exportTargetBook = null }) { Text("取消") }
            }
        )
    }

    if (showBatchGroupDialog) {
        var batchGroupText by remember { mutableStateOf("默认书架") }
        LuminaAlertDialog(
            onDismissRequest = { showBatchGroupDialog = false },
            title = { Text("批量移动 ${selectedBookIds.size} 本书到分组") },
            text = {
                Column {
                    OutlinedTextField(
                        value = batchGroupText,
                        onValueChange = { batchGroupText = it },
                        label = { Text("目标分组名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (state.customGroups.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.customGroups.forEach { g ->
                                GlassPill(
                                    selected = batchGroupText == g,
                                    modifier = Modifier.luminaPressable { batchGroupText = g }
                                ) {
                                    Text(
                                        text = g,
                                        color = if (batchGroupText == g) palette.accent else palette.textPrimary,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.batchMoveGroup(selectedBookIds, batchGroupText)
                    showBatchGroupDialog = false
                    exitOrganizeMode()
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showBatchGroupDialog = false }) { Text("取消") }
            }
        )
    }

    if (showBatchDeleteConfirm) {
        val targets = organizeOrderList.filter { it.bookId in selectedBookIds }
        LuminaAlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text("批量删除 ${targets.size} 本书？") },
            text = { Text("将移除选中书籍及其书签与批注，此操作不可撤销。", color = palette.textSecondary) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB84C4C)),
                    onClick = {
                        viewModel.batchDeleteBooks(targets)
                        showBatchDeleteConfirm = false
                        exitOrganizeMode()
                    }
                ) { Text("确认删除", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) { Text("取消") }
            }
        )
    }

    groupEditBook?.let { book ->
        var text by remember(book) { mutableStateOf(book.groupName) }
        LuminaAlertDialog(
            onDismissRequest = { groupEditBook = null },
            title = { Text("设置分组", color = palette.textPrimary) },
            text = {
                Column {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("分组名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (state.customGroups.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            state.customGroups.forEach { g ->
                                GlassPill(
                                    selected = text == g,
                                    modifier = Modifier.luminaPressable { text = g }
                                ) {
                                    Text(
                                        text = g,
                                        color = if (text == g) palette.accent else palette.textPrimary,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateBookGroup(book, text)
                    groupEditBook = null
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { groupEditBook = null }) { Text("取消") }
            }
        )
    }

    infoBook?.let { book ->
        val progressPct = (book.overallProgress * 100f).roundToInt()
        LuminaAlertDialog(
            onDismissRequest = { infoBook = null },
            title = { Text(book.title, color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    InfoLine("作者", book.author.ifBlank { "未知" })
                    InfoLine(
                        "来源",
                        when (book.originType) {
                            BookOriginType.LOCAL_TXT.name -> "本地 TXT"
                            BookOriginType.LOCAL_EPUB.name -> "本地 EPUB"
                            BookOriginType.LOCAL_COMIC.name -> "本地漫画"
                            BookOriginType.ONLINE.name -> "在线小说书源"
                            BookOriginType.ONLINE_COMIC.name -> "在线漫画书源"
                            BookOriginType.WEB_ARTICLE.name -> "网页净化阅读"
                            SyncEngine.ORIGIN_CLOUD_PENDING -> "云端待下载"
                            else -> book.originType
                        }
                    )
                    InfoLine("章节", "${book.chapterCount} ${if (book.originType.contains("COMIC")) "话" else "章"}")
                    if (book.originType == BookOriginType.ONLINE.name || book.originType == BookOriginType.ONLINE_COMIC.name) {
                        val unit = if (book.originType == BookOriginType.ONLINE_COMIC.name) "话" else "章"
                        InfoLine("离线缓存", "${book.cachedChapterCount} / ${book.chapterCount.coerceAtLeast(book.cachedChapterCount)} $unit")
                    }
                    InfoLine("进度", "$progressPct%")
                    InfoLine("时长", formatDurationChinese(book.totalReadSeconds))
                }
            },
            confirmButton = {
                TextButton(onClick = { infoBook = null }) { Text("关闭") }
            }
        )
    }

    deleteConfirmBook?.let { book ->
        LuminaAlertDialog(
            onDismissRequest = { deleteConfirmBook = null },
            title = { Text("确认删除？", color = palette.textPrimary) },
            text = { Text("将移除《${book.title}》与相关书签批注。", color = palette.textSecondary) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB84C4C)),
                    onClick = {
                        viewModel.deleteBook(book)
                        deleteConfirmBook = null
                    }
                ) { Text("删除", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmBook = null }) { Text("取消") }
            }
        )
    }

    val errDetail = state.lastImportErrorDetail
    if (errDetail != null) {
        LuminaAlertDialog(
            onDismissRequest = viewModel::dismissImportError,
            title = { Text(state.lastImportErrorTitle ?: "导入失败", color = palette.textPrimary) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(errDetail, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::dismissImportError) { Text("知道了") }
            }
        )
    }
}

/**
 * v3.0.0「沉浸大书房」杂志风 Hero 续读卡：
 * - 后台毫秒级提取在读书封莫兰迪双色氛围柔光（drawWithCache 零每帧分配）
 * - 左侧立体实体纸书质感（书脊高光 + 右侧 3.5dp 纸页厚度叠边）
 * - 宽屏平板右侧优雅展示最近翻阅微缩书架；随时可一键切回经典紧凑条。
 */
@Composable
private fun ImmersiveStudyHeroCard(
    book: BookEntity,
    recentOthers: List<BookEntity>,
    totalBookCount: Int,
    mood: MorandiCoverMood?,
    isWide: Boolean,
    onContinue: () -> Unit,
    onOpenOther: (BookEntity) -> Unit
) {
    val palette = LocalReaderPalette.current
    val pct = (book.overallProgress * 100f).coerceIn(0f, 100f)
    val moodAccent = mood?.accent ?: palette.accent
    val onMoodAccent = ReaderThemes.contrastTextOn(moodAccent)
    val glow1 = mood?.primaryGlow ?: palette.surface
    val glow2 = mood?.secondaryGlow ?: palette.background
    val cardShape = RoundedCornerShape(26.dp)
    val borderCol = if (palette.isDark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.80f)
    val readDurationLabel = remember(book.totalReadSeconds) {
        val mins = (book.totalReadSeconds / 60L).toInt()
        when {
            mins >= 60 -> "已伴读 ${mins / 60}h ${mins % 60}m"
            mins >= 1 -> "已伴读 ${mins} 分钟"
            else -> "案头新启"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .staggeredEntrance(0)
            .shadow(
                elevation = if (palette.isDark) 14.dp else 10.dp,
                shape = cardShape,
                ambientColor = moodAccent.copy(alpha = 0.22f),
                spotColor = moodAccent.copy(alpha = 0.24f)
            )
            .clip(cardShape)
            .drawWithCache {
                val baseGrad = Brush.linearGradient(
                    colors = listOf(
                        glow1.copy(alpha = if (palette.isDark) 0.84f else 0.88f),
                        glow2.copy(alpha = if (palette.isDark) 0.90f else 0.92f)
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height)
                )
                val radialAura = Brush.radialGradient(
                    colors = listOf(
                        moodAccent.copy(alpha = if (palette.isDark) 0.28f else 0.20f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.16f, size.height * 0.22f),
                    radius = size.width * 0.78f
                )
                val topSheen = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (palette.isDark) 0.10f else 0.42f),
                    0.35f to Color.Transparent
                )
                onDrawBehind {
                    drawRect(baseGrad)
                    drawRect(radialAura)
                    drawRect(topSheen)
                }
            }
            .border(0.85.dp, borderCol, cardShape)
            .luminaPressable(pressedScale = 0.988f, onClick = onContinue)
            .padding(horizontal = 18.dp, vertical = 16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 顶部书房栏眉：私人书房 · 正在研读 + 累计伴读时长
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(moodAccent)
                    )
                    Text(
                        text = "私人书房 · 正在研读",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp
                        ),
                        color = moodAccent
                    )
                }
                Text(
                    text = "$readDurationLabel · $totalBookCount 册",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
            }

            // 中部核心精装立体书台
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 更大气的精装立体实体纸边书封（书页厚度 + 书脊立体阴影）
                Box(modifier = Modifier.width(if (isWide) 104.dp else 90.dp)) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .width(8.dp)
                            .height(if (isWide) 136.dp else 118.dp)
                            .clip(RoundedCornerShape(topEnd = 7.dp, bottomEnd = 7.dp))
                            .background(
                                if (palette.isDark) Color(0xFFD0C9BC).copy(alpha = 0.45f)
                                else Color(0xFFF6F2E9)
                            )
                            .border(
                                0.5.dp,
                                palette.divider.copy(alpha = 0.72f),
                                RoundedCornerShape(topEnd = 7.dp, bottomEnd = 7.dp)
                            )
                    )
                    BookCoverView(
                        title = book.title,
                        author = book.author,
                        coverPathOrUrl = book.coverPath,
                        referer = book.sourceUrl?.trimEnd('/')?.plus("/"),
                        modifier = Modifier
                            .padding(end = 4.5.dp)
                            .fillMaxWidth(),
                        cornerRadius = 9.dp,
                        elevation = 8.dp
                    )
                }

                // 杂志排版信息区
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = if (isWide) 21.sp else 18.sp,
                            lineHeight = if (isWide) 27.sp else 24.sp
                        ),
                        color = palette.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (book.author.isNotBlank()) {
                            Text(
                                text = book.author,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text("·", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        }
                        Text(
                            text = if (book.chapterCount > 0) {
                                "第 ${book.currentChapterIndex + 1} / ${book.chapterCount} 章"
                            } else {
                                String.format(Locale.US, "已读 %.1f%%", pct)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LinearProgressIndicator(
                            progress = { book.overallProgress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = moodAccent,
                            trackColor = palette.divider.copy(alpha = 0.55f)
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f%%", pct),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = moodAccent
                        )
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(moodAccent)
                            .border(0.6.dp, Color.White.copy(alpha = 0.30f), CircleShape)
                            .padding(horizontal = 16.dp, vertical = 7.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = onMoodAccent, modifier = Modifier.size(16.dp))
                            Text(
                                text = "续读此卷",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = onMoodAccent
                            )
                        }
                    }
                }

                // 宽屏平板右侧：最近翻阅微缩书架
                if (isWide && recentOthers.isNotEmpty()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            text = "案头近期",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            recentOthers.forEach { other ->
                                BookCoverView(
                                    title = other.title,
                                    author = other.author,
                                    coverPathOrUrl = other.coverPath,
                                    referer = other.sourceUrl?.trimEnd('/')?.plus("/"),
                                    modifier = Modifier
                                        .width(50.dp)
                                        .luminaPressable { onOpenOther(other) },
                                    cornerRadius = 6.dp,
                                    elevation = 4.dp
                                )
                            }
                        }
                    }
                }
            }

            // 手机端案头近期快捷切换胶囊条（和经典书架彻底拉开大书房交互层次）
            if (!isWide && recentOthers.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "案头",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.textSecondary
                    )
                    recentOthers.forEach { other ->
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.surface.copy(alpha = if (palette.isDark) 0.45f else 0.68f))
                                .border(0.6.dp, borderCol.copy(alpha = 0.65f), CircleShape)
                                .luminaPressable(pressedScale = 0.94f) { onOpenOther(other) }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = other.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 100.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 经典紧凑继续阅读条（当用户关闭沉浸大书房时 100% 退回此清爽形态）。
 */
@Composable
private fun CompactContinueBar(
    book: BookEntity,
    onContinue: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val pct = (book.overallProgress * 100f).coerceIn(0f, 100f)
    val onAccent = ReaderThemes.contrastTextOn(palette.accent)

    GlassSurface(
        tier = GlassTier.CARD,
        modifier = Modifier
            .fillMaxWidth()
            .staggeredEntrance(0)
            .luminaPressable(onClick = onContinue)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookCoverView(
                title = book.title,
                author = book.author,
                coverPathOrUrl = book.coverPath,
                referer = book.sourceUrl?.trimEnd('/')?.plus("/"),
                modifier = Modifier.width(44.dp),
                cornerRadius = 6.dp,
                elevation = 2.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Serif),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = { book.overallProgress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .width(96.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = palette.accent,
                        trackColor = palette.divider
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = String.format(Locale.US, "%.1f%%", pct),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.accent)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = onAccent, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(2.dp))
                    Text("继续", color = onAccent, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun ShelfGridItem(
    book: BookEntity,
    isOrganizing: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val badge = when {
        book.originType == SyncEngine.ORIGIN_CLOUD_PENDING -> "云端"
        book.originType == BookOriginType.ONLINE_COMIC.name && book.cachedChapterCount > 0 ->
            if (book.chapterCount > 0 && book.cachedChapterCount >= book.chapterCount) "全漫离线" else "离线${book.cachedChapterCount}话"
        book.originType == BookOriginType.LOCAL_COMIC.name -> "本地漫"
        book.originType == BookOriginType.ONLINE_COMIC.name -> "漫画"
        book.originType == BookOriginType.WEB_ARTICLE.name -> "网页"
        book.originType == BookOriginType.ONLINE.name && book.cachedChapterCount > 0 ->
            if (book.chapterCount > 0 && book.cachedChapterCount >= book.chapterCount) "全本离线" else "离线${book.cachedChapterCount}章"
        book.isPinned -> "置顶"
        book.isFinished -> "完结"
        book.originType == BookOriginType.ONLINE.name -> "在线"
        else -> "本地"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .luminaCombinedPressable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            BookCoverView(
                title = book.title,
                author = book.author,
                coverPathOrUrl = book.coverPath,
                referer = book.sourceUrl?.trimEnd('/')?.plus("/"),
                badge = badge,
                progress = book.overallProgress,
                cornerRadius = 8.dp,
                elevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            )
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
            } else if (book.unreadNewChapters > 0) {
                val label = if (book.unreadNewChapters > 99) "+99" else "+${book.unreadNewChapters}"
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFFD9534F))
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                ) {
                    Text(
                        text = label,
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
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = book.title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 12.5.sp,
                lineHeight = 16.sp
            ),
            color = palette.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 1.dp)
        ) {
            Text(
                text = book.author.ifBlank { "未知" },
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary.copy(alpha = 0.80f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (book.overallProgress > 0.005f) {
                Text(
                    text = "${(book.overallProgress * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent
                )
            }
        }
    }
}

@Composable
private fun ShelfListItem(
    book: BookEntity,
    isOrganizing: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    GlassSurface(
        tier = GlassTier.CARD,
        modifier = Modifier
            .fillMaxWidth()
            .luminaCombinedPressable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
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
                progress = book.overallProgress,
                modifier = Modifier.width(44.dp),
                cornerRadius = 6.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (book.isPinned) {
                        Icon(Icons.Rounded.PushPin, null, tint = palette.accent, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!isOrganizing && book.unreadNewChapters > 0) {
                        val label = if (book.unreadNewChapters > 99) "+99" else "+${book.unreadNewChapters}"
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xFFD9534F))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = label,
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
                val offlineHint = when {
                    book.originType == BookOriginType.ONLINE.name && book.cachedChapterCount > 0 ->
                        " · 离线 ${book.cachedChapterCount}章"
                    book.originType == BookOriginType.ONLINE_COMIC.name && book.cachedChapterCount > 0 ->
                        " · 离线 ${book.cachedChapterCount}话"
                    else -> ""
                }
                Text(
                    text = "${book.author.ifBlank { "未知" }} · ${(book.overallProgress * 100f).roundToInt()}%$offlineHint",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
            }
            if (isOrganizing) {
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

@Composable
private fun EmptyShelfView(
    onImportFile: () -> Unit,
    onImportFolder: () -> Unit,
    onGoToSource: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val onAccent = ReaderThemes.contrastTextOn(palette.accent)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(68.dp)
                .clip(CircleShape)
                .background(palette.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Book, null, tint = palette.accent, modifier = Modifier.size(32.dp))
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text("书架空空如也", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
        Spacer(modifier = Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onImportFile,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
            ) {
                Icon(Icons.Outlined.Add, null, tint = onAccent, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("导入书籍", color = onAccent)
            }
            GlassPill(modifier = Modifier.luminaPressable(onClick = onImportFolder)) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.FolderOpen, null, tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("扫描目录", color = palette.textPrimary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        TextButton(onClick = onGoToSource) {
            Text("前往在线书源 →", color = palette.accent)
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = LocalReaderPalette.current.textPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Text(text = label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    val palette = LocalReaderPalette.current
    Row(modifier = Modifier.fillMaxWidth()) {
        Text("$label：", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary, modifier = Modifier.width(56.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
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
