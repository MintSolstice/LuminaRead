package com.luminaread.app.ui.notes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminaread.app.core.reader.NoteHubEntry
import com.luminaread.app.core.reader.NoteHubFilter
import com.luminaread.app.core.reader.NotesHubAggregator
import com.luminaread.app.core.reader.QuotePosterInput
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.prefs.CustomFontEntry
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.LuminaTextField
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassDockedEdge
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.luminaTierShape
import com.luminaread.app.ui.reader.QuotePosterDialog
import com.luminaread.app.ui.theme.FontCatalog
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.viewmodel.AppServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val noteCardTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm", Locale.US)

/**
 * 全书笔记与金句聚合中心（同窗口双层液态玻璃抽屉）：
 * - 跨书关键词检索、按书/按高亮色/仅含批注实时筛选；
 * - 一键回跳原书原章节原偏移位置；
 * - 复用 [QuotePosterDialog] 生成高清金句海报；
 * - 一键复制 / 分享当前筛选结果的 Obsidian & Notion 兼容多书 Markdown 合集。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun NotesHubSheet(
    visible: Boolean,
    customFonts: List<CustomFontEntry> = emptyList(),
    onJumpToNote: (NoteHubEntry) -> Unit,
    onJumpToBookmark: ((bookId: String, chapterIndex: Int, charOffset: Int) -> Unit)? = null,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val layout = LocalWindowLayoutState.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val db = remember(context) { AppServices.get(context).container.database }
    var allEntries by remember { mutableStateOf<List<NoteHubEntry>>(emptyList()) }
    var allBookmarks by remember { mutableStateOf<List<Pair<com.luminaread.app.data.db.BookmarkEntity, String>>>(emptyList()) }
    var activeHubTab by remember { mutableStateOf(0) } // 0=笔记与金句, 1=全书书签
    var searchQuery by remember { mutableStateOf("") }
    var selectedBookId by remember { mutableStateOf<String?>(null) }
    var selectedColorHex by remember { mutableStateOf<String?>(null) }
    var onlyWithNote by remember { mutableStateOf(false) }
    var posterEntry by remember { mutableStateOf<NoteHubEntry?>(null) }

    // 仅在抽屉开启时订阅数据库流，退场动画期间保留末帧数据避免闪烁空白
    var editingNoteEntry by remember { mutableStateOf<NoteHubEntry?>(null) }
    var deletingNoteEntry by remember { mutableStateOf<NoteHubEntry?>(null) }
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        combine(
            db.highlightDao().observeAllOrdered(),
            db.bookDao().observeAll()
        ) { highlights, shelfBooks ->
            val bookMap = shelfBooks.associateBy { it.bookId }
            val extraLookup = mutableMapOf<String, BookEntity?>()
            highlights.map { hl ->
                val book = bookMap[hl.bookId] ?: extraLookup.getOrPut(hl.bookId) {
                    db.bookDao().getById(hl.bookId)
                }
                NoteHubEntry(
                    highlight = hl,
                    bookTitle = book?.title?.ifBlank { "未命名书籍" } ?: "已移除书籍",
                    bookAuthor = book?.author.orEmpty(),
                    coverPath = book?.coverPath
                )
            }
        }
            .flowOn(Dispatchers.IO)
            .collect { entries ->
                allEntries = entries
            }
    }

    LaunchedEffect(visible, activeHubTab) {
        if (!visible) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            val bookMap = db.bookDao().getAll().associateBy { it.bookId }
            db.bookmarkDao().getAll().sortedByDescending { it.createdAt }.map { bm ->
                val title = bookMap[bm.bookId]?.title?.ifBlank { "未命名书籍" } ?: "已移除书籍"
                bm to title
            }
        }
        allBookmarks = loaded
    }

    val bookFacets = remember(allEntries) { NotesHubAggregator.extractBookFacets(allEntries) }
    val colorFacets = remember(allEntries) {
        val standard = ReaderThemes.HighlightColors.map { (_, hex) ->
            NotesHubAggregator.normalizeColorHex(hex) ?: hex
        }
        val fromEntries = NotesHubAggregator.extractColorFacets(allEntries)
        (standard + fromEntries).distinct()
    }

    // 若筛选中的书籍已无笔记，自动回落为全部书籍
    LaunchedEffect(bookFacets, selectedBookId) {
        val currentBook = selectedBookId
        if (currentBook != null && bookFacets.none { it.bookId == currentBook }) {
            selectedBookId = null
        }
    }

    val filter = remember(searchQuery, selectedBookId, selectedColorHex, onlyWithNote) {
        NoteHubFilter(
            query = searchQuery,
            bookId = selectedBookId,
            colorHex = selectedColorHex,
            onlyWithNote = onlyWithNote
        )
    }
    val hasActiveFilter = searchQuery.isNotBlank() ||
        selectedBookId != null ||
        selectedColorHex != null ||
        onlyWithNote

    val filteredResult = remember(allEntries, filter) {
        NotesHubAggregator.filterAndGroup(allEntries, filter)
    }

    BackHandler(enabled = visible) {
        if (posterEntry != null) {
            posterEntry = null
        } else {
            onDismiss()
        }
    }

    val activeGlaze = remember(palette.accent, palette.isDark, config) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }
    val sheetCorner = glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle)
    val pillShape = remember(config.cornerRadiusStyle) { luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle) }
    val dismissThresholdPx = with(density) { 88.dp.toPx() }

    val topBarInset = if (layout.isExpanded) {
        com.luminaread.app.ui.glass.resolveEffectiveMainTopInsetDp(
            statusBarMode = config.statusBarMode,
            extendIntoCutout = config.extendIntoCutout,
            statusBarTopDp = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
            cutoutTopDp = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
        )
    } else 0.dp
    val bottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val safeEndInset = if (layout.isExpanded) {
        maxOf(
            WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
            WindowInsets.displayCutout.asPaddingValues().calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
        )
    } else 0.dp

    val sheetDragY = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) sheetDragY.snapTo(0f)
    }

    val copyMarkdown: () -> Unit = {
        val target = filteredResult.entries
        if (target.isEmpty()) {
            onShowMessage("当前没有可复制的书摘")
        } else {
            scope.launch {
                val md = withContext(Dispatchers.Default) {
                    NotesHubAggregator.exportMultiBookMarkdown(target)
                }
                copyToClipboard(context, "LuminaRead 笔记合集", md)
                onShowMessage("已复制 ${target.size} 条书摘的 Markdown 合集")
            }
        }
    }

    val shareMarkdown: () -> Unit = {
        val target = filteredResult.entries
        if (target.isEmpty()) {
            onShowMessage("当前没有可分享的书摘")
        } else {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val md = NotesHubAggregator.exportMultiBookMarkdown(target)
                        val shareDir = java.io.File(context.cacheDir, "shared_notes").apply { mkdirs() }
                        val outFile = java.io.File(shareDir, "LuminaRead_Notes.md")
                        outFile.writeText(md, Charsets.UTF_8)
                        androidx.core.content.FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            outFile
                        )
                    }
                }
                res.onSuccess { fileUri ->
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/markdown"
                        putExtra(Intent.EXTRA_SUBJECT, "LuminaRead 读书笔记与金句合集")
                        putExtra(Intent.EXTRA_STREAM, fileUri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    val chooser = Intent.createChooser(intent, "分享 Markdown 读书笔记文件").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(chooser) }
                        .onFailure { onShowMessage("分享失败：${it.message}") }
                }.onFailure { err ->
                    onShowMessage("生成笔记文件失败：${err.message}")
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = LuminaMotion.scrimEnter(config),
            exit = LuminaMotion.scrimExit(config)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.24f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = LuminaMotion.sheetSlideEnter(fromEnd = layout.isExpanded, config = config),
            exit = LuminaMotion.sheetSlideExit(toEnd = layout.isExpanded, config = config),
            modifier = Modifier.align(if (layout.isExpanded) Alignment.CenterEnd else Alignment.BottomCenter)
        ) {
            GlassSurface(
                tier = GlassTier.SHEET,
                dockedEdge = if (layout.isExpanded) null else GlassDockedEdge.BOTTOM,
                modifier = (if (layout.isExpanded) {
                    Modifier
                        .padding(
                            top = topBarInset + 12.dp,
                            end = safeEndInset + 14.dp,
                            bottom = bottomInset + 12.dp
                        )
                        .width(440.dp)
                        .fillMaxHeight()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .fillMaxHeight(0.88f)
                        .offset { IntOffset(0, sheetDragY.value.coerceAtLeast(0f).roundToInt()) }
                }).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .imePadding()
                        .padding(
                            top = if (layout.isExpanded) 14.dp else 8.dp,
                            bottom = if (layout.isExpanded) 10.dp else bottomInset + 10.dp
                        )
                ) {
                    // 手机端顶部抓手条区域支持下拉关闭
                    if (!layout.isExpanded) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(dismissThresholdPx, config) {
                                    detectVerticalDragGestures(
                                        onDragCancel = {
                                            scope.launch {
                                                sheetDragY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                            }
                                        },
                                        onDragEnd = {
                                            if (sheetDragY.value > dismissThresholdPx) {
                                                onDismiss()
                                            } else {
                                                scope.launch {
                                                    sheetDragY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                                }
                                            }
                                        },
                                        onVerticalDrag = { _, dragAmount ->
                                            val next = (sheetDragY.value + dragAmount).coerceAtLeast(0f)
                                            scope.launch { sheetDragY.snapTo(next) }
                                        }
                                    )
                                }
                                .padding(top = 2.dp, bottom = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(38.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(palette.textSecondary.copy(alpha = 0.30f))
                            )
                        }
                    }

                    // 顶栏：标题 + 数量徽章 + 批量复制/分享 Markdown + 关闭
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FormatQuote,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = "笔记与金句",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = palette.textPrimary
                        )
                        Box(
                            modifier = Modifier
                                .then(
                                    if (activeGlaze.shadowElevation > 0.dp) {
                                        Modifier.shadow(
                                            elevation = activeGlaze.shadowElevation,
                                            shape = pillShape,
                                            clip = false,
                                            ambientColor = activeGlaze.ambientShadowColor,
                                            spotColor = activeGlaze.spotShadowColor
                                        )
                                    } else Modifier
                                )
                                .clip(pillShape)
                                .background(activeGlaze.fillBrush, pillShape)
                                .background(activeGlaze.specularBrush, pillShape)
                                .border(0.8.dp, activeGlaze.borderBrush, pillShape)
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        ) {
                            val badgeText = if (hasActiveFilter && filteredResult.totalCount != allEntries.size) {
                                "${filteredResult.totalCount}/${allEntries.size}"
                            } else {
                                "${filteredResult.totalCount} 条"
                            }
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = activeGlaze.contentColor
                            )
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        IconButton(
                            onClick = copyMarkdown,
                            enabled = filteredResult.entries.isNotEmpty(),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentCopy,
                                contentDescription = "复制 Markdown 合集",
                                tint = if (filteredResult.entries.isNotEmpty()) palette.textPrimary else palette.textSecondary.copy(alpha = 0.4f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = shareMarkdown,
                            enabled = filteredResult.entries.isNotEmpty(),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = "分享 Markdown 合集",
                                tint = if (filteredResult.entries.isNotEmpty()) palette.accent else palette.textSecondary.copy(alpha = 0.4f),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "关闭",
                                tint = palette.textSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // 苹果玻璃凹槽搜索框
                    LuminaTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "搜索书摘、批注、书名或作者…",
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                tint = palette.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = "清除搜索",
                                        tint = palette.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        } else null,
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // 横向滑动琉璃筛选条：全部书籍 / 仅看含批注 / 按书筛选
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NotesGlazeFilterPill(
                            label = "全部书籍",
                            selected = selectedBookId == null,
                            pillShape = pillShape,
                            onClick = { selectedBookId = null }
                        )
                        NotesGlazeFilterPill(
                            label = "仅看含批注",
                            selected = onlyWithNote,
                            pillShape = pillShape,
                            leadingIcon = Icons.Outlined.EditNote,
                            onClick = { onlyWithNote = !onlyWithNote }
                        )
                        bookFacets.forEach { facet ->
                            val isSelected = selectedBookId == facet.bookId
                            val shortTitle = if (facet.bookTitle.length > 10) {
                                "${facet.bookTitle.take(10)}…"
                            } else {
                                facet.bookTitle
                            }
                            NotesGlazeFilterPill(
                                label = "$shortTitle · ${facet.count}",
                                selected = isSelected,
                                pillShape = pillShape,
                                onClick = {
                                    selectedBookId = if (isSelected) null else facet.bookId
                                }
                            )
                        }
                    }

                    // 高亮颜色圆点筛选条
                    if (allEntries.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "色标",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                            NotesGlazeFilterPill(
                                label = "全色",
                                selected = selectedColorHex == null,
                                pillShape = pillShape,
                                compact = true,
                                onClick = { selectedColorHex = null }
                            )
                            colorFacets.forEach { hex ->
                                val isSel = selectedColorHex == hex
                                val dotColor = ReaderThemes.parseHexColor(hex) ?: palette.accent
                                val checkTint = if (dotColor.luminance() > 0.52f) Color(0xFF18181B) else Color.White
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .then(
                                            if (isSel && activeGlaze.shadowElevation > 0.dp) {
                                                Modifier.shadow(
                                                    elevation = activeGlaze.shadowElevation,
                                                    shape = CircleShape,
                                                    clip = false,
                                                    ambientColor = activeGlaze.ambientShadowColor,
                                                    spotColor = activeGlaze.spotShadowColor
                                                )
                                            } else Modifier
                                        )
                                        .clip(CircleShape)
                                        .background(dotColor, CircleShape)
                                        .border(
                                            width = if (isSel) 2.dp else 1.dp,
                                            color = if (isSel) palette.textPrimary else palette.divider.copy(alpha = 0.85f),
                                            shape = CircleShape
                                        )
                                        .luminaPressable(pressedScale = 0.90f) {
                                            selectedColorHex = if (isSel) null else hex
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSel) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = "已选颜色",
                                            tint = checkTint,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                            if (hasActiveFilter) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "重置筛选",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = palette.accent,
                                    modifier = Modifier
                                        .clip(pillShape)
                                        .luminaPressable(pressedScale = 0.94f) {
                                            searchQuery = ""
                                            selectedBookId = null
                                            selectedColorHex = null
                                            onlyWithNote = false
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    // 顶层视图切换：书摘笔记 / 全书书签
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        NotesGlazeFilterPill(
                            label = "笔记金句 (${allEntries.size})",
                            selected = activeHubTab == 0,
                            pillShape = pillShape,
                            onClick = { activeHubTab = 0 }
                        )
                        NotesGlazeFilterPill(
                            label = "全书书签 (${allBookmarks.size})",
                            selected = activeHubTab == 1,
                            pillShape = pillShape,
                            onClick = { activeHubTab = 1 }
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(
                        color = palette.divider.copy(alpha = 0.45f),
                        modifier = Modifier.padding(horizontal = 18.dp)
                    )

                    // 内容列表 / 苹果轻透次级空态卡（绝不在 SHEET 内嵌套 GlassSurface）
                    if (activeHubTab == 1) {
                        val filteredBookmarks = remember(allBookmarks, searchQuery) {
                            val q = searchQuery.trim().lowercase()
                            if (q.isEmpty()) allBookmarks
                            else allBookmarks.filter { (bm, title) ->
                                title.lowercase().contains(q) ||
                                    bm.chapterTitle.lowercase().contains(q) ||
                                    bm.snippet.lowercase().contains(q)
                            }
                        }
                        if (filteredBookmarks.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (allBookmarks.isEmpty()) "暂无书签，阅读时点击右上角书签即可收藏位置" else "没有匹配的书签",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(filteredBookmarks, key = { (bm, _) -> "bm_${bm.id}" }) { (bm, bookTitle) ->
                                    LuminaSubCard(
                                        onClick = { onJumpToBookmark?.invoke(bm.bookId, bm.chapterIndex, bm.charOffset) },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = "《$bookTitle》 · ${bm.chapterTitle.ifBlank { "第 ${bm.chapterIndex + 1} 章" }}",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = palette.accent,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (bm.snippet.isNotBlank()) {
                                                    Text(
                                                        text = bm.snippet,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = palette.textPrimary,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Text(
                                                    text = noteCardTimeFormatter.format(
                                                        Instant.ofEpochMilli(bm.createdAt).atZone(ZoneId.systemDefault())
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.textSecondary
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    scope.launch {
                                                        withContext(Dispatchers.IO) { db.bookmarkDao().deleteById(bm.id) }
                                                        allBookmarks = allBookmarks.filterNot { it.first.id == bm.id }
                                                        onShowMessage("已删除书签")
                                                    }
                                                },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.DeleteOutline,
                                                    contentDescription = "删除书签",
                                                    tint = palette.textSecondary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (allEntries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            LuminaSubCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(CircleShape)
                                            .background(palette.accent.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.FormatQuote,
                                            contentDescription = null,
                                            tint = palette.accent,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                    Text(
                                        text = "还没有沉淀书摘与金句",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = "阅读时长按正文划词即可高亮收藏金句，或使用 AI 伴读将精彩解析一键存为读书笔记。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary,
                                        lineHeight = 20.sp
                                    )
                                }
                            }
                        }
                    } else if (filteredResult.entries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            LuminaSubCard(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "没有找到匹配的书摘",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = "尝试换个关键词，或清空当前书籍与色标筛选条件。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    NotesGlazeFilterPill(
                                        label = "清空全部筛选",
                                        selected = true,
                                        pillShape = pillShape,
                                        onClick = {
                                            searchQuery = ""
                                            selectedBookId = null
                                            selectedColorHex = null
                                            onlyWithNote = false
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(
                                start = 18.dp,
                                end = 18.dp,
                                top = 12.dp,
                                bottom = 18.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(
                                items = filteredResult.entries,
                                key = { it.highlight.id },
                                contentType = { "note_hub_card" }
                            ) { entry ->
                                NoteHubTimelineCard(
                                    entry = entry,
                                    onJumpToOrigin = { onJumpToNote(entry) },
                                    onGeneratePoster = { posterEntry = entry },
                                    onEditNote = { editingNoteEntry = entry },
                                    onDelete = { deletingNoteEntry = entry },
                                    onCopy = {
                                        copyToClipboard(
                                            context,
                                            "书摘金句",
                                            NotesHubAggregator.formatSingleEntryShareText(entry)
                                        )
                                        onShowMessage("已复制书摘与出处")
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 复用现有高清金句书摘海报生成对话框
    val activePoster = posterEntry
    if (activePoster != null) {
        val posterTypeface = remember(context, config.fontId, customFonts, config.fontWeight) {
            FontCatalog.resolveTypeface(
                context = context,
                fontId = config.fontId,
                customFonts = customFonts,
                weight = config.fontWeight
            )
        }
        val posterInput = remember(activePoster) {
            QuotePosterInput(
                quoteText = activePoster.highlight.selectedText,
                bookTitle = activePoster.bookTitle,
                author = activePoster.bookAuthor,
                chapterTitle = activePoster.highlight.chapterTitle,
                noteText = activePoster.highlight.note,
                coverPathOrUrl = activePoster.coverPath
            )
        }
        QuotePosterDialog(
            input = posterInput,
            typeface = posterTypeface,
            onMessage = onShowMessage,
            onDismiss = { posterEntry = null }
        )
    }

    // 编辑批注弹窗
    val activeEdit = editingNoteEntry
    if (activeEdit != null) {
        var noteDraft by remember(activeEdit.highlight.id) { mutableStateOf(activeEdit.highlight.note) }
        com.luminaread.app.ui.glass.LuminaAlertDialog(
            onDismissRequest = { editingNoteEntry = null },
            title = { Text("编辑想法批注", color = palette.textPrimary) },
            text = {
                com.luminaread.app.ui.components.LuminaTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    placeholder = "写下此刻的阅读想法…",
                    singleLine = false,
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                com.luminaread.app.ui.components.LuminaPrimaryButton(
                    onClick = {
                        val hl = activeEdit.highlight
                        scope.launch(Dispatchers.IO) {
                            db.highlightDao().updateAnnotation(
                                id = hl.id,
                                note = noteDraft.trim(),
                                colorHex = hl.colorHex,
                                style = hl.style
                            )
                        }
                        editingNoteEntry = null
                        onShowMessage("已保存批注")
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { editingNoteEntry = null }) {
                    Text("取消")
                }
            }
        )
    }

    // 删除确认弹窗（同步记录云同步墓碑，防止删后复活）
    val activeDelete = deletingNoteEntry
    if (activeDelete != null) {
        com.luminaread.app.ui.glass.LuminaAlertDialog(
            onDismissRequest = { deletingNoteEntry = null },
            title = { Text("删除这条书摘？", color = palette.textPrimary) },
            text = {
                Text(
                    text = "删除后将同时移除对应的原文高亮与想法批注。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                com.luminaread.app.ui.components.LuminaPrimaryButton(
                    containerColor = com.luminaread.app.ui.theme.rememberSemanticColors(palette).danger,
                    onClick = {
                        val hl = activeDelete.highlight
                        val services = AppServices.get(context)
                        scope.launch(Dispatchers.IO) {
                            val book = db.bookDao().getById(hl.bookId)
                            val syncKey = book?.syncKey?.takeIf { it.isNotBlank() }
                                ?: book?.let { com.luminaread.app.core.sync.BookFingerprintMatcher.computeForBook(it) }
                            if (!syncKey.isNullOrBlank()) {
                                val entityKey = com.luminaread.app.core.sync.BookFingerprintMatcher.highlightKey(
                                    syncKey, hl.chapterIndex, hl.startOffset, hl.endOffset, hl.selectedText
                                )
                                services.syncEngine.recordDeletionTombstone(
                                    com.luminaread.app.core.sync.SyncEntityTypes.HIGHLIGHT,
                                    entityKey
                                )
                            }
                            db.highlightDao().deleteById(hl.id)
                        }
                        deletingNoteEntry = null
                        onShowMessage("已删除书摘")
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { deletingNoteEntry = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun NotesGlazeFilterPill(
    label: String,
    selected: Boolean,
    pillShape: Shape,
    leadingIcon: ImageVector? = null,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val activeGlaze = remember(palette.accent, palette.isDark, config) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }
    val contentColor = if (selected) activeGlaze.contentColor else palette.textPrimary

    Box(
        modifier = Modifier
            .then(
                if (selected && activeGlaze.shadowElevation > 0.dp) {
                    Modifier.shadow(
                        elevation = activeGlaze.shadowElevation,
                        shape = pillShape,
                        clip = false,
                        ambientColor = activeGlaze.ambientShadowColor,
                        spotColor = activeGlaze.spotShadowColor
                    )
                } else Modifier
            )
            .clip(pillShape)
            .then(
                if (selected) {
                    Modifier
                        .background(activeGlaze.fillBrush, pillShape)
                        .background(activeGlaze.specularBrush, pillShape)
                        .border(0.85.dp, activeGlaze.borderBrush, pillShape)
                } else {
                    Modifier
                        .background(
                            palette.surface.copy(alpha = if (palette.isDark) 0.44f else 0.62f),
                            pillShape
                        )
                        .border(0.6.dp, palette.divider.copy(alpha = 0.72f), pillShape)
                }
            )
            .luminaPressable(pressedScale = 0.94f, onClick = onClick)
            .padding(
                horizontal = if (compact) 10.dp else 12.dp,
                vertical = if (compact) 5.dp else 6.dp
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun NoteHubTimelineCard(
    entry: NoteHubEntry,
    onJumpToOrigin: () -> Unit,
    onGeneratePoster: () -> Unit,
    onEditNote: () -> Unit,
    onDelete: () -> Unit,
    onCopy: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val hl = entry.highlight
    val barColor = remember(hl.colorHex, palette.accent) {
        ReaderThemes.parseHexColor(hl.colorHex) ?: palette.accent
    }
    val formattedTime = remember(hl.createdAt) {
        Instant.ofEpochMilli(hl.createdAt)
            .atZone(ZoneId.systemDefault())
            .format(noteCardTimeFormatter)
    }
    val chapterLabel = remember(hl.chapterTitle, hl.chapterIndex) {
        hl.chapterTitle.trim().ifBlank { "第 ${hl.chapterIndex + 1} 章" }
    }
    val noteShape = remember(config.cornerRadiusStyle) {
        luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) - 4.dp).coerceAtLeast(6.dp))
    }

    LuminaSubCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            // 顶部：书名 / 章节 + 时间
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "《${entry.bookTitle}》",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Text(
                    text = "· $chapterLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = palette.textSecondary.copy(alpha = 0.85f)
                )
            }

            // 中部：左侧高亮色竖条（IntrinsicSize.Min 精准贴合句高）+ 衬线体金句原文
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .width(3.5.dp)
                        .fillMaxHeight()
                        .padding(vertical = 2.dp)
                        .clip(luminaCapsuleShape())
                        .background(barColor)
                )
                Text(
                    text = hl.selectedText.trim(),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Serif,
                        lineHeight = 23.sp
                    ),
                    color = palette.textPrimary,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            // 批注框（若有批注）
            if (hl.note.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(noteShape)
                        .background(
                            palette.surface.copy(alpha = if (palette.isDark) 0.40f else 0.56f),
                            noteShape
                        )
                        .border(0.5.dp, palette.divider.copy(alpha = 0.65f), noteShape)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(15.dp)
                    )
                    Text(
                        text = hl.note.trim(),
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                        color = palette.textPrimary.copy(alpha = 0.92f),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 底部轻量操作栏：回跳原文 / 海报 / 批注 / 复制 / 删除
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NoteCardActionChip(
                    icon = Icons.AutoMirrored.Outlined.MenuBook,
                    label = "回跳",
                    tint = palette.accent,
                    onClick = onJumpToOrigin
                )
                NoteCardActionChip(
                    icon = Icons.Outlined.EditNote,
                    label = if (hl.note.isBlank()) "批注" else "改批注",
                    tint = palette.textPrimary,
                    onClick = onEditNote
                )
                NoteCardActionChip(
                    icon = Icons.Outlined.Image,
                    label = "海报",
                    tint = palette.textPrimary,
                    onClick = onGeneratePoster
                )
                NoteCardActionChip(
                    icon = Icons.Outlined.ContentCopy,
                    label = "复制",
                    tint = palette.textSecondary,
                    onClick = onCopy
                )
                NoteCardActionChip(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "删除",
                    tint = com.luminaread.app.ui.theme.rememberSemanticColors(palette).danger,
                    onClick = onDelete
                )
            }
        }
    }
}

@Composable
private fun NoteCardActionChip(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val chipShape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
    }
    Row(
        modifier = Modifier
            .clip(chipShape)
            .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.36f else 0.50f), chipShape)
            .luminaPressable(pressedScale = 0.94f, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = tint
        )
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}
