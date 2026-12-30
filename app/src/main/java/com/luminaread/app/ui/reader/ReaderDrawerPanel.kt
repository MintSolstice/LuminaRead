package com.luminaread.app.ui.reader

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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.model.ChapterMeta
import com.luminaread.app.core.model.TocItem
import com.luminaread.app.core.reader.ReadingEtaCalculator
import com.luminaread.app.data.db.BookmarkEntity
import com.luminaread.app.data.db.HighlightEntity
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.LuminaTextField
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassDockedEdge
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.luminaTierShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.rememberSemanticColors
import com.luminaread.app.viewmodel.ReaderUiState
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 目录 / 书签 / 批注 / 全书搜索 液态玻璃抽屉（宽屏右侧滑入，手机同窗口底部滑出支持下拉关闭）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ReaderDrawerPanel(
    visible: Boolean,
    initialTab: Int,
    state: ReaderUiState,
    onJumpToChapter: (chapterIndex: Int, charOffset: Int) -> Unit,
    onJumpToTocItem: ((TocItem) -> Unit)? = null,
    onJumpToSearchHit: ((chapterIndex: Int, charOffset: Int, query: String) -> Unit)? = null,
    onDeleteBookmark: (Long) -> Unit,
    onDeleteHighlight: (Long) -> Unit,
    onSearchInBook: (String) -> Unit,
    onExportNotesMarkdown: () -> Unit,
    onShareNotesMarkdown: () -> Unit,
    onDismiss: () -> Unit
) {
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    val drawerConfig = state.effectiveConfig
    var selectedTab by remember { mutableIntStateOf(initialTab) }
    LaunchedEffect(visible, initialTab) {
        if (visible) selectedTab = initialTab
    }
    var searchText by remember { mutableStateOf("") }
    var lastSubmittedQuery by remember { mutableStateOf<String?>(null) }
    var pendingDeleteHighlight by remember { mutableStateOf<HighlightEntity?>(null) }
    val tabOptions = remember { listOf("目录", "书签", "批注", "搜索").mapIndexed { idx, label -> idx to label } }

    pendingDeleteHighlight?.let { targetHl ->
        LuminaAlertDialog(
            onDismissRequest = { pendingDeleteHighlight = null },
            title = { Text("删除这条批注？", color = palette.textPrimary) },
            text = {
                Text(
                    text = "笔记内容「${targetHl.note.take(40)}」删除后无法恢复。",
                    color = palette.textSecondary
                )
            },
            confirmButton = {
                LuminaPrimaryButton(
                    containerColor = semanticColors.danger,
                    onClick = {
                        onDeleteHighlight(targetHl.id)
                        pendingDeleteHighlight = null
                    }
                ) { Text("删除") }
            },
            dismissButton = {
                LuminaSecondaryButton(onClick = { pendingDeleteHighlight = null }) { Text("取消") }
            }
        )
    }

    val rawTopInset = com.luminaread.app.ui.glass.resolveReaderOverlayTopInsetDp(
        statusBarMode = drawerConfig.statusBarMode,
        extendIntoCutout = drawerConfig.extendIntoCutout,
        statusBarTopDp = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
        cutoutTopDp = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    )
    val topBarInset = 0.dp

    val body: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 8.dp, top = topBarInset + 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.bookEntity?.title.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, "关闭", tint = palette.textSecondary)
                }
            }

            GlassSegmentedControl(
                options = tabOptions,
                selected = selectedTab,
                onSelect = { selectedTab = it },
                height = 38.dp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
            )

            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val ms = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, state.effectiveConfig)
                    if (ms <= 0) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        val sign = if (targetState >= initialState) 1 else -1
                        (slideInHorizontally(tween(ms, easing = LuminaMotion.StandardEasing)) { sign * 28 } +
                            fadeIn(LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, state.effectiveConfig)))
                            .togetherWith(
                                slideOutHorizontally(tween(ms, easing = LuminaMotion.ExitEasing)) { -sign * 22 } +
                                    fadeOut(LuminaMotion.exitAlphaSpec(LuminaMotion.QUICK_MS, state.effectiveConfig))
                            )
                    }
                },
                label = "reader_drawer_tab",
                modifier = Modifier.weight(1f)
            ) { tab ->
                Column(modifier = Modifier.fillMaxSize()) {
                    when (tab) {
                        0 -> {
                            CollapsibleTocTabContent(
                                toc = state.parsedBook?.toc.orEmpty(),
                                spine = state.parsedBook?.spine.orEmpty(),
                                currentChapterIndex = state.currentChapterIndex,
                                bookmarks = state.bookmarks,
                                highlights = state.highlights,
                                config = state.effectiveConfig,
                                isOnlineBook = state.bookEntity?.originType == BookOriginType.ONLINE.name,
                                cachedChapterIndices = state.cachedChapterIndices,
                                onJumpToChapter = onJumpToChapter,
                                onJumpToTocItem = onJumpToTocItem,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        1 -> {
                            if (state.bookmarks.isEmpty()) {
                                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Text("暂无书签", color = palette.textSecondary)
                                }
                            } else {
                                LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                                    items(
                                        items = state.bookmarks,
                                        key = { it.id },
                                        contentType = { "bookmark" }
                                    ) { bm ->
                                        LuminaSubCard(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp),
                                            contentPadding = PaddingValues(12.dp),
                                            onClick = { onJumpToChapter(bm.chapterIndex, bm.charOffset) }
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(bm.chapterTitle, style = MaterialTheme.typography.labelMedium, color = palette.accent)
                                                    Spacer(modifier = Modifier.height(2.dp))
                                                    Text(bm.snippet, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, maxLines = 2)
                                                }
                                                IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                                    Icon(Icons.Outlined.DeleteOutline, "删除", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        2 -> {
                            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                if (state.highlights.isNotEmpty() || state.bookmarks.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TextButton(
                                            onClick = onExportNotesMarkdown,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Icon(Icons.Outlined.FileDownload, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("导出 Markdown", color = palette.accent, style = MaterialTheme.typography.labelLarge)
                                        }
                                        TextButton(
                                            onClick = onShareNotesMarkdown,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Icon(Icons.Outlined.Share, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("分享", color = palette.textPrimary, style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                    HorizontalDivider(color = palette.divider.copy(alpha = 0.45f))
                                }
                                if (state.highlights.isEmpty()) {
                                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        Text("长按正文划词即可添加高亮与批注", color = palette.textSecondary)
                                    }
                                } else {
                                    LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
                                        items(
                                            items = state.highlights,
                                            key = { it.id },
                                            contentType = { "highlight" }
                                        ) { hl ->
                                            val barColor = ReaderThemes.parseHexColor(hl.colorHex) ?: palette.accent
                                            LuminaSubCard(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp),
                                                contentPadding = PaddingValues(12.dp),
                                                onClick = { onJumpToChapter(hl.chapterIndex, hl.startOffset) }
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(IntrinsicSize.Min)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .width(3.5.dp)
                                                            .fillMaxHeight()
                                                            .padding(vertical = 2.dp)
                                                            .clip(luminaCapsuleShape())
                                                            .background(barColor)
                                                    )
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(hl.chapterTitle, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                                        Text(hl.selectedText, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, maxLines = 3)
                                                        if (hl.note.isNotBlank()) {
                                                            Spacer(modifier = Modifier.height(4.dp))
                                                            Text("笔记：${hl.note}", style = MaterialTheme.typography.labelMedium, color = palette.accent)
                                                        }
                                                    }
                                                    IconButton(onClick = {
                                                        if (hl.note.isNotBlank()) {
                                                            pendingDeleteHighlight = hl
                                                        } else {
                                                            onDeleteHighlight(hl.id)
                                                        }
                                                    }) {
                                                        Icon(Icons.Outlined.DeleteOutline, "删除", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        3 -> {
                            val triggerSearch = {
                                val trimmed = searchText.trim()
                                lastSubmittedQuery = trimmed.takeIf { it.isNotEmpty() }
                                onSearchInBook(searchText)
                            }
                            Column(modifier = Modifier.weight(1f).padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LuminaTextField(
                                        value = searchText,
                                        onValueChange = {
                                            searchText = it
                                            if (it.isBlank()) {
                                                lastSubmittedQuery = null
                                                onSearchInBook("")
                                            }
                                        },
                                        placeholder = "输入关键词全书检索...",
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(onSearch = { triggerSearch() }),
                                        trailingIcon = if (searchText.isNotEmpty()) {
                                            {
                                                IconButton(
                                                    onClick = {
                                                        searchText = ""
                                                        lastSubmittedQuery = null
                                                        onSearchInBook("")
                                                    },
                                                    modifier = Modifier.size(26.dp)
                                                ) {
                                                    Icon(Icons.Outlined.Close, "清空", tint = palette.textSecondary, modifier = Modifier.size(15.dp))
                                                }
                                            }
                                        } else null,
                                        modifier = Modifier.weight(1f)
                                    )
                                    LuminaPrimaryButton(
                                        enabled = searchText.isNotBlank(),
                                        onClick = triggerSearch,
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                                        modifier = Modifier.height(42.dp)
                                    ) {
                                        Text("搜", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                if (state.isSearchingInBook) {
                                    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(color = palette.accent)
                                    }
                                } else if (state.searchHits.isEmpty()) {
                                    val isOnline = state.bookEntity?.originType == BookOriginType.ONLINE.name
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxWidth()
                                            .padding(horizontal = 18.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = if (lastSubmittedQuery != null) {
                                                    "未找到包含「$lastSubmittedQuery」的内容"
                                                } else {
                                                    "输入人名、地名或台词快速定位"
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = palette.textSecondary
                                            )
                                            if (isOnline) {
                                                Text(
                                                    text = "在线书籍仅检索已缓存的 ${state.cachedChapterIndices.size} 章",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.textSecondary.copy(alpha = 0.78f)
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    val activeQuery = lastSubmittedQuery.orEmpty().ifBlank { searchText.trim() }
                                    LazyColumn(modifier = Modifier.weight(1f)) {
                                        items(
                                            items = state.searchHits,
                                            key = { "${it.chapterIndex}_${it.charOffset}_${it.matchLength}" },
                                            contentType = { "search_hit" }
                                        ) { hit ->
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .luminaPressable(pressedScale = 0.99f) {
                                                        if (onJumpToSearchHit != null && activeQuery.isNotEmpty()) {
                                                            onJumpToSearchHit(hit.chapterIndex, hit.charOffset, activeQuery)
                                                        } else {
                                                            onJumpToChapter(hit.chapterIndex, hit.charOffset)
                                                        }
                                                    }
                                                    .padding(vertical = 10.dp)
                                            ) {
                                                Text(hit.chapterTitle, style = MaterialTheme.typography.labelMedium, color = palette.accent)
                                                Text(hit.snippet, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, maxLines = 2)
                                            }
                                            HorizontalDivider(color = palette.divider.copy(alpha = 0.45f))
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

    if (layout.isExpanded) {
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = visible,
                enter = LuminaMotion.scrimEnter(drawerConfig),
                exit = LuminaMotion.scrimExit(drawerConfig)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.16f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                )
            }
            AnimatedVisibility(
                visible = visible,
                enter = LuminaMotion.sheetSlideEnter(fromEnd = true, config = drawerConfig),
                exit = LuminaMotion.sheetSlideExit(toEnd = true, config = drawerConfig),
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                val safeEndInset = maxOf(
                    WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
                    WindowInsets.displayCutout.asPaddingValues().calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
                )
                val safeBottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
                // 4A：平板悬浮圆角液态玻璃侧卡（四周留呼吸边距 + 精确避让状态栏）
                GlassSurface(
                    tier = GlassTier.SHEET,
                    modifier = Modifier
                        .padding(
                            top = rawTopInset + 12.dp,
                            end = safeEndInset + 14.dp,
                            bottom = safeBottomInset + 12.dp
                        )
                        .fillMaxHeight()
                        .width(396.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        body()
                    }
                }
            }
        }
    } else {
        // 手机端统一升级为同窗口真·液态玻璃底部滑出抽屉（支持下拉手势关闭）
        val drawerScope = rememberCoroutineScope()
        val drawerDensity = LocalDensity.current
        val dismissThresholdPx = with(drawerDensity) { 88.dp.toPx() }
        val sheetDragY = remember { Animatable(0f) }
        val bottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
        LaunchedEffect(visible) {
            if (visible) sheetDragY.snapTo(0f)
        }
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = visible,
                enter = LuminaMotion.scrimEnter(drawerConfig),
                exit = LuminaMotion.scrimExit(drawerConfig)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.22f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                )
            }
            AnimatedVisibility(
                visible = visible,
                enter = LuminaMotion.sheetSlideEnter(fromEnd = false, config = drawerConfig),
                exit = LuminaMotion.sheetSlideExit(toEnd = false, config = drawerConfig),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                GlassSurface(
                    tier = GlassTier.SHEET,
                    dockedEdge = GlassDockedEdge.BOTTOM,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .fillMaxHeight(0.82f)
                        .offset { IntOffset(0, sheetDragY.value.coerceAtLeast(0f).roundToInt()) }
                        .pointerInput(dismissThresholdPx, drawerConfig) {
                            detectVerticalDragGestures(
                                onDragCancel = {
                                    drawerScope.launch {
                                        sheetDragY.animateTo(0f, LuminaMotion.spatialSpring(drawerConfig))
                                    }
                                },
                                onDragEnd = {
                                    if (sheetDragY.value > dismissThresholdPx) {
                                        onDismiss()
                                    } else {
                                        drawerScope.launch {
                                            sheetDragY.animateTo(0f, LuminaMotion.spatialSpring(drawerConfig))
                                        }
                                    }
                                },
                                onVerticalDrag = { _, dragAmount ->
                                    val next = (sheetDragY.value + dragAmount).coerceAtLeast(0f)
                                    drawerScope.launch { sheetDragY.snapTo(next) }
                                }
                            )
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .imePadding()
                            .padding(bottom = bottomInset)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(top = 10.dp, bottom = 2.dp)
                                .width(38.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(palette.textSecondary.copy(alpha = 0.28f))
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            body()
                        }
                    }
                }
            }
        }
    }
}

private data class FlatTocRow(
    val key: String,
    val item: TocItem,
    val depth: Int,
    val hasChildren: Boolean,
    val childCount: Int,
    val isExpanded: Boolean
)

@Composable
private fun CollapsibleTocTabContent(
    toc: List<TocItem>,
    spine: List<ChapterMeta>,
    currentChapterIndex: Int,
    bookmarks: List<BookmarkEntity>,
    highlights: List<HighlightEntity>,
    config: ReaderConfig,
    isOnlineBook: Boolean = false,
    cachedChapterIndices: Set<Int> = emptySet(),
    onJumpToChapter: (chapterIndex: Int, charOffset: Int) -> Unit,
    onJumpToTocItem: ((TocItem) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var filterQuery by remember { mutableStateOf("") }
    var reversed by remember { mutableStateOf(false) }
    var onlyAnnotated by remember { mutableStateOf(false) }

    val annotationCounts = remember(bookmarks, highlights) {
        ReadingEtaCalculator.buildChapterAnnotationCounts(bookmarks, highlights)
    }
    val activeGlaze = remember(palette.accent, palette.isDark, config.glassMode, config.eInkFastMode) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }
    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
    val pillShape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
    }
    val groupCardShape = remember(cardCorner) { luminaShape(cardCorner.coerceAtMost(14.dp)) }
    val microBadgeShape = remember(cardCorner) { luminaShape((cardCorner * 0.42f).coerceIn(4.dp, 7.dp)) }

    // 构建统一节点（优先用多级 TocItem 树，空则回退 spine）
    val roots = remember(toc, spine) {
        if (toc.isNotEmpty()) {
            toc
        } else {
            spine.map { ch ->
                TocItem(
                    title = ch.title.ifBlank { "第 ${ch.index + 1} 章" },
                    href = ch.href,
                    chapterIndex = ch.index,
                    level = 0
                )
            }
        }
    }

    val effectiveRoots = remember(roots, onlyAnnotated, annotationCounts) {
        if (onlyAnnotated) {
            ReadingEtaCalculator.filterTocByAnnotations(roots, annotationCounts)
        } else {
            roots
        }
    }

    // 收集包含当前章的父分卷路径，默认自动展开
    val defaultExpandedKeys: Set<String> = remember(effectiveRoots, currentChapterIndex) {
        val set = mutableSetOf<String>()
        fun walk(items: List<TocItem>, prefix: String): Boolean {
            var hit = false
            items.forEachIndexed { idx, item ->
                val key = "$prefix/$idx:${item.title}"
                val childHit = item.children.isNotEmpty() && walk(item.children, key)
                if (childHit) {
                    set.add(key)
                    hit = true
                }
                if (item.chapterIndex == currentChapterIndex) hit = true
            }
            return hit
        }
        walk(effectiveRoots, "r")
        set.toSet()
    }

    var expandedKeys by remember(defaultExpandedKeys) { mutableStateOf<Set<String>>(defaultExpandedKeys) }

    val allParentKeys = remember(effectiveRoots) {
        val set = mutableSetOf<String>()
        fun collect(items: List<TocItem>, prefix: String) {
            items.forEachIndexed { idx, item ->
                val key = "$prefix/$idx:${item.title}"
                if (item.children.isNotEmpty()) {
                    set.add(key)
                    collect(item.children, key)
                }
            }
        }
        collect(effectiveRoots, "r")
        set
    }

    val q = filterQuery.trim().lowercase()
    val isLargeToc = remember(effectiveRoots) { effectiveRoots.size > 160 }
    fun buildFlatRows(
        itemsRoot: List<TocItem>,
        expKeys: Set<String>,
        query: String,
        rev: Boolean,
        onlyAnn: Boolean
    ): List<FlatTocRow> {
        val out = ArrayList<FlatTocRow>(itemsRoot.size.coerceAtLeast(16))
        fun countLeaves(item: TocItem): Int =
            if (item.children.isEmpty()) 1 else item.children.sumOf(::countLeaves)

        fun flatten(items: List<TocItem>, prefix: String, depth: Int) {
            val ordered = if (rev) items.asReversed() else items
            ordered.forEachIndexed { idx, item ->
                val origIdx = if (rev) items.lastIndex - idx else idx
                val key = "$prefix/$origIdx:${item.title}"
                val hasKids = item.children.isNotEmpty()
                val matchesSelf = query.isEmpty() || item.title.lowercase().contains(query)
                val isExp = query.isNotEmpty() || onlyAnn || expKeys.contains(key)
                if (query.isEmpty()) {
                    out.add(FlatTocRow(key, item, depth, hasKids, countLeaves(item), isExp))
                    if (hasKids && isExp) flatten(item.children, key, depth + 1)
                } else {
                    if (matchesSelf) {
                        out.add(FlatTocRow(key, item, depth, hasKids, countLeaves(item), true))
                    }
                    if (hasKids) flatten(item.children, key, depth + 1)
                }
            }
        }
        flatten(itemsRoot, "r", 0)
        return out
    }

    // 小目录同步 0 帧直出；3000+ 章超长网文目录自动下沉至 Dispatchers.Default 异步展平，确保抽屉滑入 120Hz 满帧不掉帧
    val rows by androidx.compose.runtime.produceState(
        initialValue = if (!isLargeToc) buildFlatRows(effectiveRoots, expandedKeys, q, reversed, onlyAnnotated) else emptyList(),
        key1 = effectiveRoots,
        key2 = expandedKeys,
        key3 = Triple(q, reversed, onlyAnnotated)
    ) {
        value = if (!isLargeToc) {
            buildFlatRows(effectiveRoots, expandedKeys, q, reversed, onlyAnnotated)
        } else {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                buildFlatRows(effectiveRoots, expandedKeys, q, reversed, onlyAnnotated)
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 顶部快捷操作条：搜索 + 展开/收起 + 倒序 + 定位当前章
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            LuminaTextField(
                value = filterQuery,
                onValueChange = { filterQuery = it },
                placeholder = "搜目录...",
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                trailingIcon = if (filterQuery.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = { filterQuery = "" },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(Icons.Outlined.Close, "清空", tint = palette.textSecondary, modifier = Modifier.size(14.dp))
                        }
                    }
                } else null,
                modifier = Modifier.weight(1f)
            )
            if (allParentKeys.isNotEmpty()) {
                val allOpen = expandedKeys.size >= allParentKeys.size
                IconButton(
                    onClick = {
                        expandedKeys = if (allOpen) emptySet() else allParentKeys
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (allOpen) Icons.Outlined.UnfoldLess else Icons.Outlined.UnfoldMore,
                        contentDescription = "全部展开/收起",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            IconButton(
                onClick = { reversed = !reversed },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.SwapVert,
                    contentDescription = "正/倒序",
                    tint = if (reversed) palette.accent else palette.textSecondary,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(
                onClick = {
                    val idx = rows.indexOfFirst { it.item.chapterIndex == currentChapterIndex && !it.hasChildren }
                        .takeIf { it >= 0 } ?: rows.indexOfFirst { it.item.chapterIndex == currentChapterIndex }
                    if (idx >= 0) {
                        scope.launch { listState.animateScrollToItem(idx) }
                    }
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.MyLocation,
                    contentDescription = "定位当前章",
                    tint = palette.accent,
                    modifier = Modifier.size(19.dp)
                )
            }
        }

        // 目录过滤琉璃胶囊：「仅看有笔记章节」 + 笔记密度汇总
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val annotatedCount = annotationCounts.size
            Box(
                modifier = Modifier
                    .then(
                        if (onlyAnnotated && activeGlaze.shadowElevation > 0.dp) {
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
                        if (onlyAnnotated) {
                            Modifier
                                .background(activeGlaze.fillBrush, pillShape)
                                .background(activeGlaze.specularBrush, pillShape)
                                .border(0.85.dp, activeGlaze.borderBrush, pillShape)
                        } else {
                            Modifier
                                .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.45f else 0.62f), pillShape)
                                .border(0.6.dp, palette.divider.copy(alpha = 0.68f), pillShape)
                        }
                    )
                    .luminaPressable(pressedScale = 0.94f) { onlyAnnotated = !onlyAnnotated }
                    .padding(horizontal = 11.dp, vertical = 5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FilterList,
                        contentDescription = null,
                        tint = if (onlyAnnotated) activeGlaze.contentColor else palette.accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (annotatedCount > 0) "仅看有笔记章节 ($annotatedCount)" else "仅看有笔记章节",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (onlyAnnotated) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (onlyAnnotated) activeGlaze.contentColor else palette.textPrimary
                    )
                }
            }

            Text(
                text = if (onlyAnnotated) {
                    "已筛 ${rows.count { !it.hasChildren }} 章"
                } else {
                    "共 ${spine.size.coerceAtLeast(rows.count { !it.hasChildren })} 章"
                },
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
        }

        HorizontalDivider(color = palette.divider.copy(alpha = 0.55f))

        if (rows.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = when {
                            q.isNotEmpty() -> "没有匹配「${filterQuery.trim()}」的章节"
                            onlyAnnotated -> "暂无带书签或批注的章节，长按正文划词或添加书签后可在此筛选"
                            else -> "暂无目录条目"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    if (q.isNotEmpty() || onlyAnnotated) {
                        LuminaSecondaryButton(
                            onClick = {
                                filterQuery = ""
                                onlyAnnotated = false
                            }
                        ) { Text("清除筛选") }
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 6.dp)
            ) {
                items(
                    items = rows,
                    key = { it.key },
                    contentType = { if (it.hasChildren) "toc_group" else "toc_chapter" }
                ) { row ->
                    val isCurrent = row.item.chapterIndex == currentChapterIndex
                    if (row.hasChildren) {
                        // 可折叠分卷/分册次级卡片头
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .clip(groupCardShape)
                                .background(palette.surfaceVariant.copy(alpha = 0.65f))
                                .luminaPressable(pressedScale = 0.985f) {
                                    expandedKeys = if (expandedKeys.contains(row.key)) {
                                        expandedKeys - row.key
                                    } else {
                                        expandedKeys + row.key
                                    }
                                }
                                .padding(start = (12 + row.depth * 14).dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (row.isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = row.item.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Box(
                                modifier = Modifier
                                    .clip(microBadgeShape)
                                    .background(palette.accent.copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${row.childCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent
                                )
                            }
                        }
                    } else {
                        val densityBadge = annotationCounts[row.item.chapterIndex]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .luminaPressable(pressedScale = 0.99f) {
                                    if (onJumpToTocItem != null) onJumpToTocItem(row.item)
                                    else onJumpToChapter(row.item.chapterIndex, 0)
                                }
                                .background(if (isCurrent) palette.accent.copy(alpha = 0.10f) else Color.Transparent)
                                .padding(start = (18 + row.depth * 16).dp, end = 14.dp, top = 11.dp, bottom = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isOnlineBook) {
                                val isCached = row.item.chapterIndex in cachedChapterIndices
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (isCached) semanticColors.success else palette.divider)
                                )
                            }
                            Text(
                                text = row.item.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isCurrent) palette.accent else palette.textPrimary,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (densityBadge != null) {
                                if (densityBadge.bookmarkCount > 0) {
                                    TocDensityMicroBadge(
                                        icon = Icons.Outlined.Bookmark,
                                        count = densityBadge.bookmarkCount,
                                        tint = palette.accent,
                                        containerColor = palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.12f)
                                    )
                                }
                                if (densityBadge.highlightCount > 0) {
                                    TocDensityMicroBadge(
                                        icon = Icons.Outlined.EditNote,
                                        count = densityBadge.highlightCount,
                                        tint = semanticColors.warning,
                                        containerColor = semanticColors.warning.copy(alpha = if (palette.isDark) 0.24f else 0.14f)
                                    )
                                }
                            }
                            if (isCurrent) {
                                Text("当前", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                            }
                        }
                        HorizontalDivider(color = palette.divider.copy(alpha = 0.35f), modifier = Modifier.padding(start = (18 + row.depth * 16).dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TocDensityMicroBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    count: Int,
    tint: Color,
    containerColor: Color
) {
    val config = LocalLuminaConfig.current
    val badgeShape = remember(config.cornerRadiusStyle) {
        luminaShape((glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle) * 0.42f).coerceIn(4.dp, 7.dp))
    }
    Row(
        modifier = Modifier
            .clip(badgeShape)
            .background(containerColor)
            .padding(horizontal = 5.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(11.dp)
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum"
            ),
            color = tint
        )
    }
}
