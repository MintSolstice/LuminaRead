package com.luminaread.app.ui.shelf

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.luminaread.app.ui.theme.LocalReaderPalette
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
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

        AnimatedVisibility(visible = showSearchBar) {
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

        AnimatedVisibility(visible = globalDlState.isDownloading || globalDlState.completedBookId != null) {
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
                                text = "${globalDlState.modeLabel}《${globalDlState.bookTitle}》· ${globalDlState.chapterTitle}",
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
                            text = "已完成：${globalDlState.completedSummary ?: globalDlState.completedBookTitle.orEmpty()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(onClick = { services.globalDownloadManager.clearCompleted() }) {
                            Text("知道了", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                        }
                    }
                }
            }
        }

        AnimatedVisibility(visible = state.isImporting) {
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

        val showHero = config.showHeroBanner &&
            state.recentHeroBook != null &&
            state.searchQuery.isBlank() &&
            state.selectedFilter == ShelfFilter.ALL &&
            state.selectedGroup == null

        if (state.allBooks.isEmpty()) {
            EmptyShelfView(
                onImportFile = { openDocLauncher.launch(arrayOf("*/*")) },
                onImportFolder = { openFolderLauncher.launch(null) },
                onGoToSource = onGoToSource,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = startPadding, end = endPadding)
            )
        } else if (state.isGridView) {
            val minCover = layout.shelfMinCoverDp(config.shelfDensity)
            val gap = layout.shelfHorizontalGapDp(config.shelfDensity)
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = minCover),
                contentPadding = PaddingValues(
                    start = startPadding,
                    end = endPadding,
                    top = 6.dp,
                    bottom = 108.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (showHero) {
                    val hero = state.recentHeroBook!!
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = "hero_bar") {
                        CompactContinueBar(
                            book = hero,
                            onContinue = { onOpenBook(hero.bookId) }
                        )
                    }
                }

                if (state.filteredBooks.isEmpty()) {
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
                    items(state.filteredBooks, key = { it.bookId }, contentType = { "book_grid_item" }) { book ->
                        ShelfGridItem(
                            book = book,
                            onClick = { handleOpenBook(book) },
                            onLongClick = { activeMenuBook = book }
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = startPadding,
                    end = endPadding,
                    top = 6.dp,
                    bottom = 108.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (showHero) {
                    val hero = state.recentHeroBook!!
                    item(contentType = "hero_bar") {
                        CompactContinueBar(
                            book = hero,
                            onContinue = { onOpenBook(hero.bookId) }
                        )
                    }
                }
                items(state.filteredBooks, key = { it.bookId }, contentType = { "book_list_item" }) { book ->
                    ShelfListItem(
                        book = book,
                        onClick = { handleOpenBook(book) },
                        onLongClick = { activeMenuBook = book }
                    )
                }
            }
        }
    }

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
        LuminaAlertDialog(
            onDismissRequest = { offlineCacheTargetBook = null },
            title = { Text(if (isComic) "离线缓存漫画《${book.title}》" else "离线下载《${book.title}》") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (isComic) "图片缓存在原书中，断网可看。" else "离线缓存保存在原书中，不生成重复书，保留阅读进度与笔记。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    com.luminaread.app.core.source.OfflineCacheScope.entries.forEach { sc ->
                        val label = if (isComic && sc == com.luminaread.app.core.source.OfflineCacheScope.NEXT_50) {
                            "后 10 话"
                        } else sc.label
                        Button(
                            onClick = {
                                offlineCacheTargetBook = null
                                services.globalDownloadManager.startOfflineCacheForBook(book, sc, onShowMessage)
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
                            Text("打包导出为本地 EPUB（继承进度）", color = palette.accent)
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
                            BookOriginType.ONLINE.name -> "在线书源"
                            else -> "本地 EPUB"
                        }
                    )
                    InfoLine("章节", "${book.chapterCount} 章")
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
 * 紧凑精致继续阅读玻璃横条（高度约 84dp，不抢占书封墙视觉面积）。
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
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val badge = when {
        book.originType == SyncEngine.ORIGIN_CLOUD_PENDING -> "云端"
        book.originType == BookOriginType.LOCAL_COMIC.name ||
            book.originType == BookOriginType.ONLINE_COMIC.name -> "漫画"
        book.originType == BookOriginType.WEB_ARTICLE.name -> "网页"
        book.isPinned -> "置顶"
        book.isFinished -> "完结"
        book.originType == BookOriginType.ONLINE.name -> "在线"
        else -> null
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
            if (book.unreadNewChapters > 0) {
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
                    if (book.unreadNewChapters > 0) {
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
                Text(
                    text = "${book.author.ifBlank { "未知" }} · ${(book.overallProgress * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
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
