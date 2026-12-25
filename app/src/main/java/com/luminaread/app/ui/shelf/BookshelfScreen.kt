package com.luminaread.app.ui.shelf

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewQuilt
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Reorder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.core.source.OfflineCacheScope
import com.luminaread.app.core.sync.SyncEngine
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.prefs.ShelfLayoutStyle
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.LuminaTextField
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalIsActiveTab
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaDropdownItem
import com.luminaread.app.ui.glass.LuminaDropdownMenu
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.rememberSemanticColors
import com.luminaread.app.viewmodel.AppServices
import com.luminaread.app.viewmodel.BookshelfViewModel
import com.luminaread.app.viewmodel.ShelfFilter
import com.luminaread.app.viewmodel.ShelfSort
import kotlinx.coroutines.launch

/**
 * 典藏级书架首页：
 * - 5 套可持久化陈列样式（精装宫格 / 层板书柜 / 极简纯享 / 书脊典藏 / 编辑列表）；
 * - 双形态沉浸续读 Hero（紧凑续读岛 / 沉浸大书房 + 平板双栏）；
 * - 动态氛围弥散书架背景 + 顶栏一键「书架陈列美学」玻璃浮层；
 * - 整理态视觉统一（超椭圆强调描边 + 拖拽目标虚线落位框 + 显式绑定色值底栏）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    viewModel: BookshelfViewModel,
    onOpenBook: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onGoToSource: () -> Unit,
    onGoToSettings: () -> Unit = {},
    onOpenNotesHub: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current
    val semantic = rememberSemanticColors(palette)
    val config = LocalLuminaConfig.current
    val isActiveTab = LocalIsActiveTab.current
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
    var showAestheticsSheet by remember { mutableStateOf(false) }
    var activeMenuBook by remember { mutableStateOf<BookEntity?>(null) }
    var pendingCoverBook by remember { mutableStateOf<BookEntity?>(null) }
    var groupEditBook by remember { mutableStateOf<BookEntity?>(null) }
    var infoBook by remember { mutableStateOf<BookEntity?>(null) }
    var deleteConfirmBook by remember { mutableStateOf<BookEntity?>(null) }
    var showWebArticleDialog by remember { mutableStateOf(false) }
    var exportTargetBook by remember { mutableStateOf<BookEntity?>(null) }

    // 零闪烁「整理书架」模式：同步偏移补偿 + 拖拽目标虚线落位框 + 松手弹簧柔和落位
    var isOrganizing by remember { mutableStateOf(false) }
    var selectedBookIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var organizeOrderList by remember { mutableStateOf<List<BookEntity>>(emptyList()) }
    var draggingBookId by remember { mutableStateOf<String?>(null) }
    var dragHoverTargetId by remember { mutableStateOf<String?>(null) }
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
    val editorialGridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    val boardListState = rememberLazyListState()
    val spineListState = rememberLazyListState()

    val enterOrganizeMode: (String?) -> Unit = { preselectId ->
        organizeOrderList = state.filteredBooks
        selectedBookIds = if (preselectId != null) setOf(preselectId) else emptySet()
        draggingBookId = null
        dragHoverTargetId = null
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
        dragHoverTargetId = null
        settlingBookId = null
        dragTranslation = Offset.Zero
    }

    val finishDragWithSpring: (bookId: String, fromScale: Float, shouldPersist: Boolean) -> Unit =
        { bookId, fromScale, shouldPersist ->
            val startOffset = dragTranslation
            draggingBookId = null
            dragHoverTargetId = null
            dragTranslation = Offset.Zero
            if (shouldPersist) {
                viewModel.saveCustomBookOrder(organizeOrderList.map { it.bookId })
            }
            val animateDrop = !LuminaMotion.isMotionDisabled(config) &&
                (kotlin.math.abs(startOffset.x) > 1f || kotlin.math.abs(startOffset.y) > 1f)
            if (animateDrop) {
                settlingBookId = bookId
                dragScope.launch {
                    settlingOffsetAnim.snapTo(startOffset)
                    settlingScaleAnim.snapTo(fromScale)
                    val moveJob = launch {
                        settlingOffsetAnim.animateTo(
                            Offset.Zero,
                            LuminaMotion.spatialSpring(config, dampingFluid = 0.82f, stiffnessBase = 520f)
                        )
                    }
                    val scaleJob = launch {
                        settlingScaleAnim.animateTo(
                            1f,
                            LuminaMotion.transformSpring(config, dampingFluid = 0.82f, stiffness = 520f)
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

    // 仅激活 Tab 时生效：优先退出整理态或收起搜索栏
    BackHandler(enabled = isActiveTab && (isOrganizing || showSearchBar)) {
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

    val startPadding = layout.shelfContentStartPaddingDp
    val endPadding = layout.shelfContentEndPaddingDp

    val recentHeroBooks = remember(state.allBooks, state.recentHeroBook) {
        val readBooks = state.allBooks
            .filter { it.lastReadAt > 0L }
            .sortedByDescending { it.lastReadAt }
            .take(3)
        if (readBooks.isNotEmpty()) {
            readBooks
        } else {
            listOfNotNull(state.recentHeroBook)
        }
    }

    val toggleSelection: (BookEntity) -> Unit = { book ->
        selectedBookIds = if (book.bookId in selectedBookIds) {
            selectedBookIds - book.bookId
        } else {
            selectedBookIds + book.bookId
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        // 动态氛围弥散书架背景（开启时 0 帧分配渲染最近阅读封面双色柔光）
        BookshelfAmbientCanvas(heroBook = recentHeroBooks.firstOrNull())

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent)
        ) {
            val headerMotionMs = LuminaMotion.durationMs(180, config)
            AnimatedContent(
                targetState = isOrganizing,
                transitionSpec = {
                    if (headerMotionMs <= 0) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(tween(headerMotionMs, easing = LuminaMotion.StandardEasing)) +
                            slideInVertically(tween(headerMotionMs, easing = LuminaMotion.StandardEasing)) {
                                if (targetState) -it / 4 else it / 4
                            })
                            .togetherWith(
                                fadeOut(
                                    tween(
                                        (headerMotionMs * 0.75f).toInt().coerceAtLeast(1),
                                        easing = LuminaMotion.StandardEasing
                                    )
                                )
                            ).using(SizeTransform(clip = false))
                    }
                },
                label = "shelf_header_mode_transition"
            ) { organizingHeader ->
                if (organizingHeader) {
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
                                color = if (allSelected) AccentGlazeTokens.saturatedContentColor(palette.accent) else palette.textPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                        val dragSupported = config.shelfLayoutStyle == ShelfLayoutStyle.CLASSIC_GRID ||
                            config.shelfLayoutStyle == ShelfLayoutStyle.GALLERY_PURE ||
                            config.shelfLayoutStyle == ShelfLayoutStyle.EDITORIAL_LIST
                        Text(
                            text = if (dragSupported) "拖曳可自定义排位 · 点选可批量操作" else "点选可批量操作 · 切至宫格或列表支持拖曳",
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
                    // 极简单行顶栏：左侧分组条（右端柔和渐隐遮罩）+ 右侧美学浮层入口与工具按钮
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

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                .drawWithContent {
                                    drawContent()
                                    val w = size.width
                                    if (w > 24f) {
                                        val fadeStart = (1f - 18.dp.toPx() / w).coerceIn(0.76f, 0.98f)
                                        drawRect(
                                            brush = Brush.horizontalGradient(
                                                0f to Color.Black,
                                                fadeStart to Color.Black,
                                                1f to Color.Transparent
                                            ),
                                            blendMode = BlendMode.DstIn
                                        )
                                    }
                                }
                        ) {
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
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Spacer(modifier = Modifier.width(if (layout.isCompact) 2.dp else 6.dp))

                        if (layout.isCompact) {
                            if (state.isRefreshingUpdates) {
                                CircularProgressIndicator(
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
                                    CircularProgressIndicator(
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

                        // 一键弹出「书架陈列美学」玻璃浮层（手机 & 平板顶栏直达）
                        val styleIcon = when (config.shelfLayoutStyle) {
                            ShelfLayoutStyle.CLASSIC_GRID -> Icons.Outlined.GridView
                            ShelfLayoutStyle.EDITORIAL_LIST -> Icons.Outlined.ViewAgenda
                            else -> Icons.AutoMirrored.Outlined.ViewQuilt
                        }
                        IconButton(
                            onClick = { showAestheticsSheet = true },
                            modifier = Modifier.size(if (layout.isCompact) 34.dp else 36.dp)
                        ) {
                            Icon(
                                imageVector = styleIcon,
                                contentDescription = "书架陈列美学",
                                tint = if (showAestheticsSheet) palette.accent else palette.textPrimary,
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
                                        text = "书架陈列美学（${config.shelfLayoutStyle.label}）",
                                        leadingIcon = Icons.AutoMirrored.Outlined.ViewQuilt,
                                        onClick = {
                                            showMoreActionsMenu = false
                                            showAestheticsSheet = true
                                        }
                                    )
                                    LuminaDropdownItem(
                                        text = "全书笔记与金句",
                                        leadingIcon = Icons.Outlined.FormatQuote,
                                        onClick = {
                                            showMoreActionsMenu = false
                                            onOpenNotesHub()
                                        }
                                    )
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
                                    }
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

                            IconButton(onClick = { enterOrganizeMode(null) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.Reorder, "整理排位", tint = palette.textPrimary, modifier = Modifier.size(20.dp))
                            }

                            IconButton(onClick = onOpenNotesHub, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.FormatQuote, "全书笔记与金句", tint = palette.textPrimary, modifier = Modifier.size(20.dp))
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
                }
            }

            if (showWebArticleDialog) {
                BookshelfWebArticleDialog(
                    onDismiss = { showWebArticleDialog = false },
                    onConfirm = { target ->
                        showWebArticleDialog = false
                        viewModel.openWebArticleUrl(target, onReady = onOpenBook)
                    }
                )
            }

            // 玻璃凹槽搜索栏（统一 LuminaTextField 原语）
            LuminaAnimatedExpand(visible = showSearchBar) {
                LuminaTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::setSearchQuery,
                    placeholder = "搜索书名或作者",
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = if (state.searchQuery.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { viewModel.setSearchQuery("") },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "清除",
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    } else null,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = startPadding, end = endPadding, top = 4.dp, bottom = 6.dp)
                )
            }

            LuminaAnimatedExpand(visible = globalDlState.isDownloading || globalDlState.completedBookId != null) {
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
                                    Text("取消", style = MaterialTheme.typography.labelSmall, color = semantic.danger)
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            val prog = if (globalDlState.total > 0) globalDlState.current.toFloat() / globalDlState.total else 0f
                            LinearProgressIndicator(
                                progress = { prog.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(luminaCapsuleShape()),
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
                                    Text(
                                        "重试失败(${globalDlState.failedChapterCount})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = semantic.warning
                                    )
                                }
                            }
                            TextButton(onClick = { services.globalDownloadManager.clearCompleted() }) {
                                Text("知道了", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                            }
                        }
                    }
                }
            }

            LuminaAnimatedExpand(visible = state.isImporting) {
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
                                .clip(luminaCapsuleShape()),
                            color = palette.accent,
                            trackColor = palette.divider
                        )
                    }
                }
            }

            val showHero = !isOrganizing &&
                config.showHeroBanner &&
                recentHeroBooks.isNotEmpty() &&
                state.searchQuery.isBlank() &&
                state.selectedFilter == ShelfFilter.ALL &&
                state.selectedGroup == null

            val displayedBooks = if (isOrganizing) organizeOrderList else state.filteredBooks
            val bottomContentPadding = if (isOrganizing) 136.dp else 108.dp
            val viewSwitchMs = LuminaMotion.durationMs(200, config)

            AnimatedContent(
                targetState = if (state.allBooks.isEmpty()) null else config.shelfLayoutStyle,
                transitionSpec = {
                    if (viewSwitchMs <= 0) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        (fadeIn(tween(viewSwitchMs, easing = LuminaMotion.StandardEasing)) +
                            scaleIn(tween(viewSwitchMs, easing = LuminaMotion.StandardEasing), initialScale = 0.985f))
                            .togetherWith(
                                fadeOut(
                                    tween(
                                        (viewSwitchMs * 0.75f).toInt().coerceAtLeast(1),
                                        easing = LuminaMotion.StandardEasing
                                    )
                                ) + scaleOut(
                                    tween(
                                        (viewSwitchMs * 0.75f).toInt().coerceAtLeast(1),
                                        easing = LuminaMotion.StandardEasing
                                    ),
                                    targetScale = 0.99f
                                )
                            )
                    }
                },
                modifier = Modifier.weight(1f),
                label = "shelf_layout_style_transition"
            ) { activeStyle ->
                when (activeStyle) {
                    null -> {
                        EmptyShelfView(
                            onImportFile = { openDocLauncher.launch(arrayOf("*/*")) },
                            onImportFolder = { openFolderLauncher.launch(null) },
                            onGoToSource = onGoToSource,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(start = startPadding, end = endPadding)
                        )
                    }

                    ShelfLayoutStyle.CLASSIC_GRID,
                    ShelfLayoutStyle.GALLERY_PURE -> {
                        val isPure = activeStyle == ShelfLayoutStyle.GALLERY_PURE
                        val cols = layout.shelfColumnsFor(config.shelfDensity)
                        val baseGap = layout.shelfHorizontalGapDp(config.shelfDensity)
                        val hGap = if (isPure) (baseGap * 0.78f).coerceAtLeast(8.dp) else baseGap
                        val vGap = if (isPure) {
                            (layout.shelfVerticalGapDp(config.shelfDensity) * 0.72f).coerceAtLeast(10.dp)
                        } else {
                            layout.shelfVerticalGapDp(config.shelfDensity)
                        }

                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(cols),
                            contentPadding = PaddingValues(
                                start = startPadding,
                                end = endPadding,
                                top = 6.dp,
                                bottom = bottomContentPadding
                            ),
                            horizontalArrangement = Arrangement.spacedBy(hGap),
                            verticalArrangement = Arrangement.spacedBy(vGap),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (showHero) {
                                item(span = { GridItemSpan(maxLineSpan) }, contentType = "hero_bar") {
                                    BookshelfHeroSection(
                                        recentBooks = recentHeroBooks,
                                        heroStyle = config.shelfHeroStyle,
                                        isExpanded = layout.isExpanded,
                                        onOpenBook = handleOpenBook
                                    )
                                }
                            }

                            if (displayedBooks.isEmpty()) {
                                item(span = { GridItemSpan(maxLineSpan) }, contentType = "empty_hint") {
                                    EmptyFilterShelfView(
                                        query = state.searchQuery,
                                        onClearFilters = {
                                            viewModel.clearAllFilters()
                                            showSearchBar = false
                                        }
                                    )
                                }
                            } else {
                                items(displayedBooks, key = { it.bookId }, contentType = { "book_grid_item" }) { book ->
                                    val isDraggingThis = isOrganizing && draggingBookId == book.bookId
                                    val isSettlingThis = isOrganizing && settlingBookId == book.bookId
                                    val isSelected = isOrganizing && book.bookId in selectedBookIds
                                    val isDropTarget = isOrganizing && dragHoverTargetId == book.bookId && !isDraggingThis
                                    val placementSpec = if (isDraggingThis || isSettlingThis) {
                                        null
                                    } else {
                                        LuminaMotion.intOffsetSpring(config)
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
                                                            dragHoverTargetId = null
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
                                                            dragHoverTargetId = targetInfo?.key as? String
                                                            val nowMs = System.currentTimeMillis()
                                                            if (targetInfo != null && nowMs - lastSwapAtMs >= 56L) {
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
                                            badgeLevel = config.shelfBadgeLevel,
                                            pureGallery = isPure,
                                            isOrganizing = isOrganizing,
                                            isSelected = isSelected,
                                            isDropTarget = isDropTarget,
                                            onClick = {
                                                if (isOrganizing) toggleSelection(book)
                                                else handleOpenBook(book)
                                            },
                                            onLongClick = {
                                                if (!isOrganizing) activeMenuBook = book
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    ShelfLayoutStyle.SHELF_BOARD -> {
                        val cols = layout.shelfColumnsFor(config.shelfDensity)
                        val hGap = layout.shelfHorizontalGapDp(config.shelfDensity)
                        val vGap = layout.shelfVerticalGapDp(config.shelfDensity)
                        val rows = remember(displayedBooks, cols) {
                            displayedBooks.chunked(cols)
                        }

                        LazyColumn(
                            state = boardListState,
                            contentPadding = PaddingValues(
                                start = startPadding,
                                end = endPadding,
                                top = 6.dp,
                                bottom = bottomContentPadding
                            ),
                            verticalArrangement = Arrangement.spacedBy(vGap),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (showHero) {
                                item(key = "board_hero", contentType = "hero_bar") {
                                    BookshelfHeroSection(
                                        recentBooks = recentHeroBooks,
                                        heroStyle = config.shelfHeroStyle,
                                        isExpanded = layout.isExpanded,
                                        onOpenBook = handleOpenBook
                                    )
                                }
                            }
                            if (rows.isEmpty()) {
                                item(key = "board_empty", contentType = "empty_hint") {
                                    EmptyFilterShelfView(
                                        query = state.searchQuery,
                                        onClearFilters = {
                                            viewModel.clearAllFilters()
                                            showSearchBar = false
                                        }
                                    )
                                }
                            } else {
                                itemsIndexed(
                                    items = rows,
                                    key = { idx, rowBooks -> "board_row_${idx}_${rowBooks.firstOrNull()?.bookId.orEmpty()}" },
                                    contentType = { _, _ -> "shelf_board_row" }
                                ) { _, rowBooks ->
                                    ShelfBoardRowItem(
                                        books = rowBooks,
                                        columns = cols,
                                        horizontalGap = hGap,
                                        material = config.shelfBoardMaterial,
                                        badgeLevel = config.shelfBadgeLevel,
                                        isOrganizing = isOrganizing,
                                        selectedBookIds = selectedBookIds,
                                        onBookClick = { book ->
                                            if (isOrganizing) toggleSelection(book)
                                            else handleOpenBook(book)
                                        },
                                        onBookLongClick = { book ->
                                            if (!isOrganizing) activeMenuBook = book
                                        }
                                    )
                                }
                            }
                        }
                    }

                    ShelfLayoutStyle.SPINE_LIBRARY -> {
                        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                            val usableWidthDp = (maxWidth - startPadding - endPadding - 12.dp).value.coerceAtLeast(120f)
                            val spineRows = remember(displayedBooks, usableWidthDp) {
                                packSpinesIntoRows(displayedBooks, availableWidthDp = usableWidthDp, gapDp = 4f)
                            }
                            LazyColumn(
                                state = spineListState,
                                contentPadding = PaddingValues(
                                    start = startPadding,
                                    end = endPadding,
                                    top = 6.dp,
                                    bottom = bottomContentPadding
                                ),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (showHero) {
                                    item(key = "spine_hero", contentType = "hero_bar") {
                                        BookshelfHeroSection(
                                            recentBooks = recentHeroBooks,
                                            heroStyle = config.shelfHeroStyle,
                                            isExpanded = layout.isExpanded,
                                            onOpenBook = handleOpenBook
                                        )
                                    }
                                }
                                if (spineRows.isEmpty()) {
                                    item(key = "spine_empty", contentType = "empty_hint") {
                                        EmptyFilterShelfView(
                                            query = state.searchQuery,
                                            onClearFilters = {
                                                viewModel.clearAllFilters()
                                                showSearchBar = false
                                            }
                                        )
                                    }
                                } else {
                                    itemsIndexed(
                                        items = spineRows,
                                        key = { idx, rowBooks -> "spine_row_${idx}_${rowBooks.firstOrNull()?.bookId.orEmpty()}" },
                                        contentType = { _, _ -> "spine_shelf_row" }
                                    ) { _, rowBooks ->
                                        BookSpineShelfRow(
                                            books = rowBooks,
                                            material = config.shelfBoardMaterial,
                                            isOrganizing = isOrganizing,
                                            selectedBookIds = selectedBookIds,
                                            onBookClick = { book ->
                                                if (isOrganizing) toggleSelection(book)
                                                else handleOpenBook(book)
                                            },
                                            onBookLongClick = { book ->
                                                if (!isOrganizing) activeMenuBook = book
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    ShelfLayoutStyle.EDITORIAL_LIST -> {
                        val listCols = layout.shelfEditorialListColumns
                        if (listCols > 1) {
                            // 平板 MEDIUM / EXPANDED：自动升级为 2 列精致卡片流 + 完整空筛选态
                            LazyVerticalGrid(
                                state = editorialGridState,
                                columns = GridCells.Fixed(listCols),
                                contentPadding = PaddingValues(
                                    start = startPadding,
                                    end = endPadding,
                                    top = 6.dp,
                                    bottom = bottomContentPadding
                                ),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (showHero) {
                                    item(span = { GridItemSpan(maxLineSpan) }, contentType = "hero_bar") {
                                        BookshelfHeroSection(
                                            recentBooks = recentHeroBooks,
                                            heroStyle = config.shelfHeroStyle,
                                            isExpanded = layout.isExpanded,
                                            onOpenBook = handleOpenBook
                                        )
                                    }
                                }
                                if (displayedBooks.isEmpty()) {
                                    item(span = { GridItemSpan(maxLineSpan) }, contentType = "empty_hint") {
                                        EmptyFilterShelfView(
                                            query = state.searchQuery,
                                            onClearFilters = {
                                                viewModel.clearAllFilters()
                                                showSearchBar = false
                                            }
                                        )
                                    }
                                } else {
                                    items(displayedBooks, key = { it.bookId }, contentType = { "book_list_card" }) { book ->
                                        val isDraggingThis = isOrganizing && draggingBookId == book.bookId
                                        val isSettlingThis = isOrganizing && settlingBookId == book.bookId
                                        val isSelected = isOrganizing && book.bookId in selectedBookIds
                                        val isDropTarget = isOrganizing && dragHoverTargetId == book.bookId && !isDraggingThis
                                        val placementSpec = if (isDraggingThis || isSettlingThis) null else LuminaMotion.intOffsetSpring(config)
                                        Box(
                                            modifier = Modifier
                                                .animateItem(placementSpec = placementSpec)
                                                .zIndex(if (isDraggingThis || isSettlingThis) 10f else 0f)
                                                .graphicsLayer {
                                                    when {
                                                        isDraggingThis -> {
                                                            translationX = dragTranslation.x
                                                            translationY = dragTranslation.y
                                                            scaleX = 1.03f
                                                            scaleY = 1.03f
                                                            alpha = 0.95f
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
                                                                dragHoverTargetId = null
                                                                dragTranslation = Offset.Zero
                                                                lastSwapAtMs = 0L
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            },
                                                            onDragEnd = { finishDragWithSpring(book.bookId, 1.03f, true) },
                                                            onDragCancel = { finishDragWithSpring(book.bookId, 1.03f, false) },
                                                            onDrag = { change, dragAmount ->
                                                                change.consume()
                                                                dragTranslation += dragAmount
                                                                val currentInfo = editorialGridState.layoutInfo.visibleItemsInfo
                                                                    .firstOrNull { it.key == book.bookId } ?: return@detectDragGestures
                                                                val centerX = currentInfo.offset.x + currentInfo.size.width / 2f + dragTranslation.x
                                                                val centerY = currentInfo.offset.y + currentInfo.size.height / 2f + dragTranslation.y
                                                                val targetInfo = editorialGridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                                                    if (info.key !is String || info.key == book.bookId) return@firstOrNull false
                                                                    val padX = info.size.width * 0.14f
                                                                    val padY = info.size.height * 0.14f
                                                                    centerX >= info.offset.x + padX &&
                                                                        centerX <= info.offset.x + info.size.width - padX &&
                                                                        centerY >= info.offset.y + padY &&
                                                                        centerY <= info.offset.y + info.size.height - padY
                                                                }
                                                                dragHoverTargetId = targetInfo?.key as? String
                                                                val nowMs = System.currentTimeMillis()
                                                                if (targetInfo != null && nowMs - lastSwapAtMs >= 56L) {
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
                                            ShelfListItem(
                                                book = book,
                                                badgeLevel = config.shelfBadgeLevel,
                                                isOrganizing = isOrganizing,
                                                isSelected = isSelected,
                                                isDropTarget = isDropTarget,
                                                onClick = {
                                                    if (isOrganizing) toggleSelection(book)
                                                    else handleOpenBook(book)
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
                            // 手机单列编辑列表 + 完整空筛选态
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(
                                    start = startPadding,
                                    end = endPadding,
                                    top = 6.dp,
                                    bottom = bottomContentPadding
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (showHero) {
                                    item(contentType = "hero_bar") {
                                        BookshelfHeroSection(
                                            recentBooks = recentHeroBooks,
                                            heroStyle = config.shelfHeroStyle,
                                            isExpanded = false,
                                            onOpenBook = handleOpenBook
                                        )
                                    }
                                }
                                if (displayedBooks.isEmpty()) {
                                    item(contentType = "empty_hint") {
                                        EmptyFilterShelfView(
                                            query = state.searchQuery,
                                            onClearFilters = {
                                                viewModel.clearAllFilters()
                                                showSearchBar = false
                                            }
                                        )
                                    }
                                } else {
                                    items(displayedBooks, key = { it.bookId }, contentType = { "book_list_item" }) { book ->
                                        val isDraggingThis = isOrganizing && draggingBookId == book.bookId
                                        val isSettlingThis = isOrganizing && settlingBookId == book.bookId
                                        val isSelected = isOrganizing && book.bookId in selectedBookIds
                                        val isDropTarget = isOrganizing && dragHoverTargetId == book.bookId && !isDraggingThis
                                        val placementSpec = if (isDraggingThis || isSettlingThis) null else LuminaMotion.intOffsetSpring(config)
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
                                                                dragHoverTargetId = null
                                                                dragTranslation = Offset.Zero
                                                                lastSwapAtMs = 0L
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            },
                                                            onDragEnd = { finishDragWithSpring(book.bookId, 1.02f, true) },
                                                            onDragCancel = { finishDragWithSpring(book.bookId, 1.02f, false) },
                                                            onDrag = { change, dragAmount ->
                                                                change.consume()
                                                                dragTranslation += dragAmount
                                                                val currentInfo = listState.layoutInfo.visibleItemsInfo
                                                                    .firstOrNull { it.key == book.bookId } ?: return@detectDragGestures
                                                                val centerY = currentInfo.offset + currentInfo.size / 2f + dragTranslation.y
                                                                val targetInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                                                    if (info.key !is String || info.key == book.bookId) return@firstOrNull false
                                                                    val padY = info.size * 0.14f
                                                                    centerY >= info.offset + padY && centerY <= info.offset + info.size - padY
                                                                }
                                                                dragHoverTargetId = targetInfo?.key as? String
                                                                val nowMs = System.currentTimeMillis()
                                                                if (targetInfo != null && nowMs - lastSwapAtMs >= 56L) {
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
                                                badgeLevel = config.shelfBadgeLevel,
                                                isOrganizing = isOrganizing,
                                                isSelected = isSelected,
                                                isDropTarget = isDropTarget,
                                                onClick = {
                                                    if (isOrganizing) toggleSelection(book)
                                                    else handleOpenBook(book)
                                                },
                                                onLongClick = {
                                                    if (!isOrganizing) activeMenuBook = book
                                                }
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

        // 整理态底部液态玻璃批量操作栏（4 按钮全部显式绑定 palette 色值与禁用透明度）
        AnimatedVisibility(
            visible = isOrganizing,
            enter = LuminaMotion.chromeBarEnter(fromTop = false, config = config),
            exit = LuminaMotion.chromeBarExit(toTop = false, config = config),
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
            val disabledColor = palette.textSecondary.copy(alpha = 0.42f)
            val normalTint = if (hasSel) palette.textPrimary else disabledColor
            val accentTint = if (hasSel) palette.accent else disabledColor
            val dangerTint = if (hasSel) semantic.danger else disabledColor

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
                        Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null, tint = normalTint, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("分组", color = normalTint, style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(
                        enabled = hasSel,
                        onClick = {
                            services.globalDownloadManager.enqueueBatchOfflineCache(
                                books = selectedBooks,
                                cacheScope = OfflineCacheScope.ALL,
                                onMessage = onShowMessage
                            )
                            exitOrganizeMode()
                        }
                    ) {
                        Icon(Icons.Outlined.Download, null, tint = accentTint, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("离线", color = accentTint, style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(
                        enabled = hasSel,
                        onClick = {
                            val shouldPin = selectedBooks.any { !it.isPinned }
                            viewModel.batchTogglePin(selectedBooks, shouldPin)
                        }
                    ) {
                        Icon(Icons.Outlined.PushPin, null, tint = normalTint, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("置顶", color = normalTint, style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(
                        enabled = hasSel,
                        onClick = { showBatchDeleteConfirm = true }
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, null, tint = dangerTint, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("删除", color = dangerTint, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // 同窗口液态玻璃长按书籍操作抽屉
        BookshelfBookActionGlassSheet(
            activeMenuBook = activeMenuBook,
            onDismiss = { activeMenuBook = null },
            onReplaceCover = { book ->
                pendingCoverBook = book
                activeMenuBook = null
                replaceCoverLauncher.launch(arrayOf("image/*"))
            },
            onResetCover = { book ->
                viewModel.resetBookCover(book)
                activeMenuBook = null
            },
            onOpenOfflineCache = { book ->
                activeMenuBook = null
                offlineCacheTargetBook = book
            },
            onOpenExport = { book ->
                activeMenuBook = null
                exportTargetBook = book
            },
            onEnterOrganize = { book ->
                activeMenuBook = null
                enterOrganizeMode(book.bookId)
            },
            onTogglePin = { book ->
                viewModel.togglePin(book)
                activeMenuBook = null
            },
            onOpenGroupEdit = { book ->
                activeMenuBook = null
                groupEditBook = book
            },
            onToggleFinished = { book ->
                viewModel.toggleFinished(book)
                activeMenuBook = null
            },
            onOpenInfo = { book ->
                activeMenuBook = null
                infoBook = book
            },
            onOpenDelete = { book ->
                activeMenuBook = null
                deleteConfirmBook = book
            }
        )

        // 顶栏一键「书架陈列美学」玻璃浮层
        BookshelfAestheticsSheet(
            visible = showAestheticsSheet,
            onDismiss = { showAestheticsSheet = false },
            onSelectLayoutStyle = viewModel::setShelfLayoutStyle,
            onSelectDensity = viewModel::setShelfDensity,
            onSelectBoardMaterial = viewModel::setShelfBoardMaterial,
            onSelectBadgeLevel = viewModel::setShelfBadgeLevel,
            onSelectHeroStyle = viewModel::setShelfHeroStyle,
            onToggleShowHero = viewModel::setShowHeroBanner,
            onToggleAmbientCanvas = viewModel::setAmbientShelfCanvas
        )
    }

    BookshelfDialogsHost(
        viewModel = viewModel,
        services = services,
        customGroups = state.customGroups,
        organizeOrderList = organizeOrderList,
        selectedBookIds = selectedBookIds,
        offlineCacheTargetBook = offlineCacheTargetBook,
        onDismissOfflineCache = { offlineCacheTargetBook = null },
        exportTargetBook = exportTargetBook,
        onDismissExport = { exportTargetBook = null },
        showBatchGroupDialog = showBatchGroupDialog,
        onDismissBatchGroup = { showBatchGroupDialog = false },
        showBatchDeleteConfirm = showBatchDeleteConfirm,
        onDismissBatchDelete = { showBatchDeleteConfirm = false },
        groupEditBook = groupEditBook,
        onDismissGroupEdit = { groupEditBook = null },
        infoBook = infoBook,
        onDismissInfo = { infoBook = null },
        deleteConfirmBook = deleteConfirmBook,
        onDismissDeleteConfirm = { deleteConfirmBook = null },
        lastImportErrorTitle = state.lastImportErrorTitle,
        lastImportErrorDetail = state.lastImportErrorDetail,
        onDismissImportError = viewModel::dismissImportError,
        onExitOrganizeMode = exitOrganizeMode,
        onShowMessage = onShowMessage
    )
}
