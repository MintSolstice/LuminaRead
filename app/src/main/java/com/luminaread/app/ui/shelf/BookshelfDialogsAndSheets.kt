package com.luminaread.app.ui.shelf

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Reorder
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.source.OfflineCacheScope
import com.luminaread.app.core.source.WebArticlePurifier
import com.luminaread.app.core.sync.SyncEngine
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.ui.components.BookCoverView
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.LuminaSwitch
import com.luminaread.app.ui.components.LuminaTextField
import com.luminaread.app.ui.glass.GlassDockedEdge
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalIsActiveTab
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberSemanticColors
import com.luminaread.app.viewmodel.AppServices
import com.luminaread.app.viewmodel.BookshelfViewModel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 同窗口液态玻璃长按书籍操作抽屉（重构版）：
 * - 头部：实体精装封 + 书名/作者 + 进度 / 时长 / 离线胶囊；
 * - 4 格高频图标区（置顶 / 离线或导出 / 分组 / 换封）；
 * - 精简次级列表（单卡聚合 + 语义色）；
 * - 严格保留双层 AnimatedVisibility + 末帧缓存防退场闪空 + LocalIsActiveTab 门控 BackHandler + 88dp 拖拽回弹。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BoxScope.BookshelfBookActionGlassSheet(
    activeMenuBook: BookEntity?,
    onDismiss: () -> Unit,
    onReplaceCover: (BookEntity) -> Unit,
    onResetCover: (BookEntity) -> Unit,
    onOpenOfflineCache: (BookEntity) -> Unit,
    onOpenExport: (BookEntity) -> Unit,
    onEnterOrganize: (BookEntity) -> Unit,
    onTogglePin: (BookEntity) -> Unit,
    onOpenGroupEdit: (BookEntity) -> Unit,
    onOpenMetadataEdit: (BookEntity) -> Unit = {},
    onToggleFinished: (BookEntity) -> Unit,
    onOpenInfo: (BookEntity) -> Unit,
    onOpenDelete: (BookEntity) -> Unit
) {
    val palette = LocalReaderPalette.current
    val semantic = rememberSemanticColors(palette)
    val config = LocalLuminaConfig.current
    val isActiveTab = LocalIsActiveTab.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var cachedMenuBook by remember { mutableStateOf<BookEntity?>(null) }
    if (activeMenuBook != null) {
        cachedMenuBook = activeMenuBook
    }
    BackHandler(enabled = isActiveTab && activeMenuBook != null) {
        onDismiss()
    }
    val menuDragOffsetY = remember { Animatable(0f) }
    val menuDismissThresholdPx = with(density) { 88.dp.toPx() }
    LaunchedEffect(activeMenuBook) {
        if (activeMenuBook != null) {
            menuDragOffsetY.snapTo(0f)
        }
    }
    val navBottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()

    AnimatedVisibility(
        visible = activeMenuBook != null,
        enter = LuminaMotion.scrimEnter(config),
        exit = LuminaMotion.scrimExit(config),
        modifier = Modifier
            .fillMaxSize()
            .zIndex(20f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (palette.isDark) 0.56f else 0.36f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } }
        )
    }

    AnimatedVisibility(
        visible = activeMenuBook != null && cachedMenuBook != null,
        enter = LuminaMotion.sheetSlideEnter(fromEnd = false, config = config),
        exit = LuminaMotion.sheetSlideExit(toEnd = false, config = config),
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .zIndex(21f)
    ) {
        val book = activeMenuBook ?: cachedMenuBook
        if (book != null) {
            val isOnline = book.originType == BookOriginType.ONLINE.name ||
                book.originType == BookOriginType.ONLINE_COMIC.name
            val isComic = book.originType == BookOriginType.LOCAL_COMIC.name ||
                book.originType == BookOriginType.ONLINE_COMIC.name
            val unit = if (isComic) "话" else "章"
            val progressPct = (book.overallProgress * 100f).roundToInt()

            GlassSurface(
                tier = GlassTier.SHEET,
                dockedEdge = GlassDockedEdge.BOTTOM,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .graphicsLayer {
                        translationY = menuDragOffsetY.value.coerceAtLeast(0f)
                    }
                    .pointerInput(Unit) { detectTapGestures {} }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = navBottomInset)
                ) {
                    // 下拉抓手（跟手拖拽 + 88dp 阈值关闭 + spatialSpring 弹性回弹）
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(menuDismissThresholdPx, config) {
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        if (menuDragOffsetY.value >= menuDismissThresholdPx) {
                                            onDismiss()
                                        } else {
                                            scope.launch {
                                                menuDragOffsetY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        scope.launch {
                                            menuDragOffsetY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                        }
                                    },
                                    onVerticalDrag = { _, dragAmount ->
                                        val next = (menuDragOffsetY.value + dragAmount).coerceAtLeast(0f)
                                        scope.launch { menuDragOffsetY.snapTo(next) }
                                    }
                                )
                            }
                            .padding(top = 10.dp, bottom = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(luminaCapsuleShape())
                                .background(palette.textSecondary.copy(alpha = 0.34f))
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 580.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // 1. 头部信息区：精装封面 + 书名/作者 + 进度/时长/离线胶囊
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BookCoverView(
                                title = book.title,
                                author = book.author,
                                coverPathOrUrl = book.coverPath,
                                referer = book.sourceUrl?.trimEnd('/')?.plus("/"),
                                chapterCount = book.chapterCount,
                                modifier = Modifier.width(56.dp),
                                cornerRadius = 7.dp
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = book.title,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = FontFamily.Serif,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = palette.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (book.author.isNotBlank()) {
                                    Text(
                                        text = book.author,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    SheetMetaChip(label = "进度 $progressPct%", highlight = progressPct > 0)
                                    if (book.totalReadSeconds >= 60L) {
                                        SheetMetaChip(label = formatDurationChinese(book.totalReadSeconds))
                                    }
                                    if (isOnline) {
                                        val cacheText = if (book.cachedChapterCount > 0) {
                                            "离线 ${book.cachedChapterCount}$unit"
                                        } else {
                                            "在线未缓存"
                                        }
                                        SheetMetaChip(label = cacheText, highlight = book.cachedChapterCount > 0)
                                    } else if (book.groupName.isNotBlank() && book.groupName != "默认书架") {
                                        SheetMetaChip(label = book.groupName)
                                    }
                                }
                            }
                        }

                        // 2. 4 格高频图标区（置顶 / 离线或导出 / 分组 / 换封）
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SheetQuickActionTile(
                                icon = Icons.Outlined.PushPin,
                                label = if (book.isPinned) "已置顶" else "置顶",
                                highlighted = book.isPinned,
                                onClick = { onTogglePin(book) },
                                modifier = Modifier.weight(1f)
                            )
                            if (isOnline) {
                                SheetQuickActionTile(
                                    icon = Icons.Outlined.Download,
                                    label = if (isComic) "离线" else "离线缓存",
                                    highlighted = book.cachedChapterCount > 0,
                                    onClick = { onOpenOfflineCache(book) },
                                    modifier = Modifier.weight(1f)
                                )
                            } else if (!isComic) {
                                SheetQuickActionTile(
                                    icon = Icons.Outlined.SaveAlt,
                                    label = "导出",
                                    onClick = { onOpenExport(book) },
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                SheetQuickActionTile(
                                    icon = Icons.Outlined.Reorder,
                                    label = "排位",
                                    onClick = { onEnterOrganize(book) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            SheetQuickActionTile(
                                icon = Icons.Outlined.CreateNewFolder,
                                label = "分组",
                                onClick = { onOpenGroupEdit(book) },
                                modifier = Modifier.weight(1f)
                            )
                            SheetQuickActionTile(
                                icon = Icons.Outlined.Image,
                                label = "换封",
                                onClick = { onReplaceCover(book) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // 3. 精简次级列表（单卡聚合）
                        LuminaSubCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                var hasPrev = false
                                @Composable
                                fun DividerIfNeeded() {
                                    if (hasPrev) {
                                        HorizontalDivider(
                                            color = palette.divider.copy(alpha = 0.55f),
                                            modifier = Modifier.padding(horizontal = 14.dp)
                                        )
                                    }
                                    hasPrev = true
                                }

                                if (!book.coverPath.isNullOrBlank()) {
                                    DividerIfNeeded()
                                    SheetActionRow(
                                        icon = Icons.Outlined.Restore,
                                        label = "恢复默认装帧",
                                        onClick = { onResetCover(book) }
                                    )
                                }
                                if (isOnline && !isComic) {
                                    DividerIfNeeded()
                                    SheetActionRow(
                                        icon = Icons.Outlined.SaveAlt,
                                        label = "导出到手机 Download（EPUB / TXT）",
                                        onClick = { onOpenExport(book) }
                                    )
                                }
                                if (!(isComic && !isOnline)) {
                                    DividerIfNeeded()
                                    SheetActionRow(
                                        icon = Icons.Outlined.Reorder,
                                        label = "整理书架与拖拽排位",
                                        onClick = { onEnterOrganize(book) }
                                    )
                                }
                                DividerIfNeeded()
                                SheetActionRow(
                                    icon = Icons.Outlined.Edit,
                                    label = "编辑书名与作者",
                                    subtitle = book.author.ifBlank { "点击整理标题或更换作者名" },
                                    onClick = { onOpenMetadataEdit(book) }
                                )
                                DividerIfNeeded()
                                SheetActionRow(
                                    icon = Icons.Outlined.CheckCircle,
                                    label = if (book.isFinished) "标记为在读" else "标记为已读完",
                                    onClick = { onToggleFinished(book) }
                                )
                                DividerIfNeeded()
                                SheetActionRow(
                                    icon = Icons.Outlined.Info,
                                    label = "书籍信息",
                                    subtitle = book.groupName,
                                    onClick = { onOpenInfo(book) }
                                )
                                DividerIfNeeded()
                                SheetActionRow(
                                    icon = Icons.Outlined.DeleteOutline,
                                    label = "删除书籍",
                                    tint = semantic.danger,
                                    onClick = { onOpenDelete(book) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetMetaChip(
    label: String,
    highlight: Boolean = false
) {
    val palette = LocalReaderPalette.current
    val shape = remember { luminaCapsuleShape() }
    Box(
        modifier = Modifier
            .clip(shape)
            .background(
                if (highlight) palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.13f)
                else palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.56f else 0.70f)
            )
            .padding(horizontal = 8.dp, vertical = 2.5.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            color = if (highlight) palette.accent else palette.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun SheetQuickActionTile(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val tint = if (highlighted) palette.accent else palette.textPrimary
    LuminaSubCard(
        onClick = onClick,
        selected = highlighted,
        contentPadding = PaddingValues(vertical = 11.dp, horizontal = 6.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun BookshelfWebArticleDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    var webUrlText by remember {
        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
        val clip = cm?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        val detected = WebArticlePurifier.extractFirstHttpUrl(clip).orEmpty()
        mutableStateOf(detected)
    }
    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("网址净化阅读", color = palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "粘贴小说章节或文章链接：",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                LuminaTextField(
                    value = webUrlText,
                    onValueChange = { webUrlText = it },
                    placeholder = "https://...",
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (webUrlText.isNotBlank()) onConfirm(webUrlText)
                    }),
                    trailingIcon = if (webUrlText.isNotEmpty()) {
                        {
                            IconButton(onClick = { webUrlText = "" }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Outlined.Close, "清空", tint = palette.textSecondary, modifier = Modifier.size(15.dp))
                            }
                        }
                    } else null,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            LuminaPrimaryButton(
                enabled = webUrlText.isNotBlank(),
                onClick = { onConfirm(webUrlText) }
            ) { Text("净化开读") }
        },
        dismissButton = {
            LuminaSecondaryButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
internal fun BookshelfDialogsHost(
    viewModel: BookshelfViewModel,
    services: AppServices,
    customGroups: List<String>,
    organizeOrderList: List<BookEntity>,
    selectedBookIds: Set<String>,
    offlineCacheTargetBook: BookEntity?,
    onDismissOfflineCache: () -> Unit,
    exportTargetBook: BookEntity?,
    onDismissExport: () -> Unit,
    showBatchGroupDialog: Boolean,
    onDismissBatchGroup: () -> Unit,
    showBatchDeleteConfirm: Boolean,
    onDismissBatchDelete: () -> Unit,
    groupEditBook: BookEntity?,
    onDismissGroupEdit: () -> Unit,
    metadataEditBook: BookEntity? = null,
    onDismissMetadataEdit: () -> Unit = {},
    onPickCoverForBook: (BookEntity) -> Unit = {},
    infoBook: BookEntity?,
    onDismissInfo: () -> Unit,
    deleteConfirmBook: BookEntity?,
    onDismissDeleteConfirm: () -> Unit,
    lastImportErrorTitle: String?,
    lastImportErrorDetail: String?,
    onDismissImportError: () -> Unit,
    onExitOrganizeMode: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val palette = LocalReaderPalette.current
    val semantic = rememberSemanticColors(palette)

    offlineCacheTargetBook?.let { book ->
        val isComic = book.originType == BookOriginType.ONLINE_COMIC.name
        var forceOverwrite by remember(book.bookId) { mutableStateOf(false) }
        LuminaAlertDialog(
            onDismissRequest = onDismissOfflineCache,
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
                        LuminaSwitch(checked = forceOverwrite, onCheckedChange = { forceOverwrite = it })
                    }
                    OfflineCacheScope.entries.forEach { sc ->
                        val label = when {
                            isComic && sc == OfflineCacheScope.NEXT_50 -> "后 10 话"
                            isComic -> sc.label.replace("章", "话")
                            else -> sc.label
                        }
                        if (sc == OfflineCacheScope.NEXT_50) {
                            LuminaPrimaryButton(
                                onClick = {
                                    onDismissOfflineCache()
                                    services.globalDownloadManager.startOfflineCacheForBook(
                                        book = book,
                                        cacheScope = sc,
                                        forceOverwrite = forceOverwrite,
                                        onMessage = onShowMessage
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("离线缓存 · $label（推荐）")
                            }
                        } else {
                            LuminaSecondaryButton(
                                onClick = {
                                    onDismissOfflineCache()
                                    services.globalDownloadManager.startOfflineCacheForBook(
                                        book = book,
                                        cacheScope = sc,
                                        forceOverwrite = forceOverwrite,
                                        onMessage = onShowMessage
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("离线缓存 · $label")
                            }
                        }
                    }
                    if (!isComic) {
                        LuminaSecondaryButton(
                            onClick = {
                                onDismissOfflineCache()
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
                LuminaSecondaryButton(onClick = onDismissOfflineCache) { Text("取消") }
            }
        )
    }

    exportTargetBook?.let { book ->
        val isOnlinePartial = (book.originType == BookOriginType.ONLINE.name ||
            book.originType == BookOriginType.WEB_ARTICLE.name) &&
            book.chapterCount > 0 &&
            book.cachedChapterCount < book.chapterCount
        LuminaAlertDialog(
            onDismissRequest = onDismissExport,
            title = { Text("导出《${book.title}》到手机 Download") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isOnlinePartial) {
                        val warnColor = com.luminaread.app.ui.theme.rememberSemanticColors(palette).warning
                        Text(
                            text = "当前仅缓存 ${book.cachedChapterCount}/${book.chapterCount} 章，将只导出已缓存内容。",
                            style = MaterialTheme.typography.labelMedium,
                            color = warnColor
                        )
                    }
                    Text(
                        text = "保存至 Download/LuminaRead/",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    LuminaPrimaryButton(
                        onClick = {
                            onDismissExport()
                            viewModel.exportBookToPublicDownloads(book, asTxt = false)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("导出为标准 EPUB")
                    }
                    LuminaSecondaryButton(
                        onClick = {
                            onDismissExport()
                            viewModel.exportBookToPublicDownloads(book, asTxt = true)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("导出为净化排版 TXT")
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                LuminaSecondaryButton(onClick = onDismissExport) { Text("取消") }
            }
        )
    }

    if (showBatchGroupDialog) {
        var batchGroupText by remember { mutableStateOf("默认书架") }
        LuminaAlertDialog(
            onDismissRequest = onDismissBatchGroup,
            title = { Text("批量移动 ${selectedBookIds.size} 本书到分组") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LuminaTextField(
                        value = batchGroupText,
                        onValueChange = { batchGroupText = it },
                        label = "目标分组名称",
                        placeholder = "输入分组名称",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            viewModel.batchMoveGroup(selectedBookIds, batchGroupText)
                            onDismissBatchGroup()
                            onExitOrganizeMode()
                        }),
                        trailingIcon = if (batchGroupText.isNotEmpty()) {
                            {
                                IconButton(onClick = { batchGroupText = "" }, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.Outlined.Close, "清空", tint = palette.textSecondary, modifier = Modifier.size(15.dp))
                                }
                            }
                        } else null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (customGroups.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            customGroups.forEach { g ->
                                GlassPill(
                                    selected = batchGroupText == g,
                                    modifier = Modifier.luminaPressable { batchGroupText = g }
                                ) {
                                    Text(
                                        text = g,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (batchGroupText == g) FontWeight.SemiBold else FontWeight.Medium
                                        ),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                LuminaPrimaryButton(
                    onClick = {
                        viewModel.batchMoveGroup(selectedBookIds, batchGroupText)
                        onDismissBatchGroup()
                        onExitOrganizeMode()
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                LuminaSecondaryButton(onClick = onDismissBatchGroup) { Text("取消") }
            }
        )
    }

    if (showBatchDeleteConfirm) {
        val targets = organizeOrderList.filter { it.bookId in selectedBookIds }
        LuminaAlertDialog(
            onDismissRequest = onDismissBatchDelete,
            title = { Text("批量删除 ${targets.size} 本书？") },
            text = { Text("将移除选中书籍及其书签与批注，此操作不可撤销。", color = palette.textSecondary) },
            confirmButton = {
                LuminaPrimaryButton(
                    containerColor = semantic.danger,
                    onClick = {
                        viewModel.batchDeleteBooks(targets)
                        onDismissBatchDelete()
                        onExitOrganizeMode()
                    }
                ) { Text("确认删除") }
            },
            dismissButton = {
                LuminaSecondaryButton(onClick = onDismissBatchDelete) { Text("取消") }
            }
        )
    }

    groupEditBook?.let { book ->
        var text by remember(book) { mutableStateOf(book.groupName) }
        LuminaAlertDialog(
            onDismissRequest = onDismissGroupEdit,
            title = { Text("设置分组", color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LuminaTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = "分组名称",
                        placeholder = "输入分组名称",
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            viewModel.updateBookGroup(book, text)
                            onDismissGroupEdit()
                        }),
                        trailingIcon = if (text.isNotEmpty()) {
                            {
                                IconButton(onClick = { text = "" }, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.Outlined.Close, "清空", tint = palette.textSecondary, modifier = Modifier.size(15.dp))
                                }
                            }
                        } else null,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (customGroups.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            customGroups.forEach { g ->
                                GlassPill(
                                    selected = text == g,
                                    modifier = Modifier.luminaPressable { text = g }
                                ) {
                                    Text(
                                        text = g,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (text == g) FontWeight.SemiBold else FontWeight.Medium
                                        ),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                LuminaPrimaryButton(
                    onClick = {
                        viewModel.updateBookGroup(book, text)
                        onDismissGroupEdit()
                    }
                ) { Text("确定") }
            },
            dismissButton = {
                LuminaSecondaryButton(onClick = onDismissGroupEdit) { Text("取消") }
            }
        )
    }

    infoBook?.let { book ->
        val progressPct = (book.overallProgress * 100f).roundToInt()
        LuminaAlertDialog(
            onDismissRequest = onDismissInfo,
            title = { Text(book.title, color = palette.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (book.author.isNotBlank()) {
                        InfoLine("作者", book.author)
                    }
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
                LuminaSecondaryButton(onClick = onDismissInfo) { Text("关闭") }
            }
        )
    }

    metadataEditBook?.let { book ->
        var editTitle by remember(book.bookId, book.title) { mutableStateOf(book.title) }
        var editAuthor by remember(book.bookId, book.author) { mutableStateOf(book.author) }
        LuminaAlertDialog(
            onDismissRequest = onDismissMetadataEdit,
            title = { Text("编辑书籍信息") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LuminaTextField(
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        label = "书名",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LuminaTextField(
                        value = editAuthor,
                        onValueChange = { editAuthor = it },
                        label = "作者（选填）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LuminaSecondaryButton(
                        onClick = {
                            if (editTitle.isNotBlank() && (editTitle.trim() != book.title || editAuthor.trim() != book.author)) {
                                viewModel.updateBookMetadata(book, editTitle, editAuthor)
                            }
                            onDismissMetadataEdit()
                            onPickCoverForBook(book)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("从相册更换高清封面")
                    }
                }
            },
            confirmButton = {
                LuminaPrimaryButton(
                    enabled = editTitle.isNotBlank(),
                    onClick = {
                        viewModel.updateBookMetadata(book, editTitle, editAuthor)
                        onDismissMetadataEdit()
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                LuminaSecondaryButton(onClick = onDismissMetadataEdit) {
                    Text("取消")
                }
            }
        )
    }

    deleteConfirmBook?.let { book ->
        LuminaAlertDialog(
            onDismissRequest = onDismissDeleteConfirm,
            title = { Text("确认删除？", color = palette.textPrimary) },
            text = { Text("将移除《${book.title}》与相关书签批注。", color = palette.textSecondary) },
            confirmButton = {
                LuminaPrimaryButton(
                    containerColor = semantic.danger,
                    onClick = {
                        viewModel.deleteBook(book)
                        onDismissDeleteConfirm()
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                LuminaSecondaryButton(onClick = onDismissDeleteConfirm) { Text("取消") }
            }
        )
    }

    if (lastImportErrorDetail != null) {
        LuminaAlertDialog(
            onDismissRequest = onDismissImportError,
            title = { Text(lastImportErrorTitle ?: "导入失败", color = palette.textPrimary) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(lastImportErrorDetail, style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
            },
            confirmButton = {
                LuminaPrimaryButton(onClick = onDismissImportError) { Text("知道了") }
            }
        )
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    subtitle: String? = null,
    tint: Color = LocalReaderPalette.current.textPrimary,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .luminaPressable(pressedScale = 0.985f, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = tint,
            modifier = Modifier.weight(1f)
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    val palette = LocalReaderPalette.current
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "$label：",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.textSecondary,
            modifier = Modifier.widthIn(min = 76.dp)
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
    }
}
