package com.luminaread.app.ui.source

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Tune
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.core.model.OnlineBookDetail
import com.luminaread.app.ui.adaptive.LocalAdaptiveContentInsets
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaProgressBar
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.LuminaTextField
import com.luminaread.app.ui.glass.FloatingGlassHeaderScaffold
import com.luminaread.app.ui.glass.GlassDockedEdge
import com.luminaread.app.ui.glass.GlassSegmentedControl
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
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberSemanticColors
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BookSourceScreen(
    viewModel: SourceViewModel,
    onOpenBook: (String) -> Unit,
    onShowMessage: (String) -> Unit,
    onOpenWebArticle: ((String) -> Unit)? = null,
    onModalSheetVisibleChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val layout = LocalWindowLayoutState.current
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val isActiveTab = LocalIsActiveTab.current
    LaunchedEffect(isActiveTab) {
        if (isActiveTab) {
            viewModel.ensureInitialNetworkLoaded()
        }
    }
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
    var pendingExportSourcesJson by remember { mutableStateOf<String?>(null) }

    val jsonFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) viewModel.importSourcesFromFileUri(uri)
    }

    val exportSourcesFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        val payload = pendingExportSourcesJson
        pendingExportSourcesJson = null
        if (uri != null && !payload.isNullOrBlank()) {
            scope.launch {
                val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { os ->
                            os.write(payload.toByteArray(Charsets.UTF_8))
                        } ?: error("无法打开写入目标")
                    }
                }
                res.onSuccess { onShowMessage("已导出书源 JSON 文件") }
                    .onFailure { onShowMessage("导出失败：${it.message}") }
            }
        }
    }

    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let {
            onShowMessage(it)
            viewModel.consumeToast()
        }
    }

    val hasSourceModalSheet = state.matchingRankBook != null || (!layout.isExpanded && state.selectedBookDetail != null)
    LaunchedEffect(hasSourceModalSheet) {
        onModalSheetVisibleChanged(hasSourceModalSheet)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onModalSheetVisibleChanged(false) }
    }

    val adaptiveInsets = LocalAdaptiveContentInsets.current
    val splitGeo = remember(layout, adaptiveInsets, state.selectedBookDetail != null) {
        layout.computeBookSourceSplitWidths(
            detailOpen = layout.isExpanded && state.selectedBookDetail != null,
            adaptiveInsets = adaptiveInsets
        )
    }
    val startPadding = splitGeo.leftHeaderStart
    val endPadding = splitGeo.leftHeaderEnd
    val semanticColors = rememberSemanticColors(palette)
    val scopedSources = remember(state.sources, state.sourceMediaType) {
        state.sources.filter { it.bookSourceType == state.sourceMediaType }
    }
    val enabledCount = remember(scopedSources) { scopedSources.count { it.enabled } }
    val isComicMode = state.sourceMediaType == 2
    val capsuleShape = remember { luminaCapsuleShape() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            FloatingGlassHeaderScaffold(
                defaultHeaderHeight = 56.dp,
                headerHorizontalStart = startPadding,
                headerHorizontalEnd = endPadding,
                headerTopPadding = 6.dp,
                extraTopClearance = 6.dp,
                scrollResetKey = Triple(selectedTab, state.exploreFeedMode, state.selectedBookstorePlatformId),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                headerContent = { headerBackdrop ->
                    // 第 1 层（真·液态玻璃悬浮顶栏）：支持三级页方向性丝滑切换与弹簧高度变形
                    val sourceHeaderMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, config)
                    val sourceHeaderDisabled = LuminaMotion.isMotionDisabled(config) || sourceHeaderMs <= 0
                    GlassSurface(
                        tier = GlassTier.CHROME,
                        backdrop = headerBackdrop,
                        scrollAdaptive = true,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        AnimatedContent(
                            targetState = selectedTab,
                            transitionSpec = {
                                if (sourceHeaderDisabled) {
                                    EnterTransition.None togetherWith ExitTransition.None
                                } else {
                                    val pushForward = targetState > initialState
                                    val exitMs = (sourceHeaderMs * 0.76f).toInt().coerceAtLeast(1)
                                    (slideInHorizontally(tween(sourceHeaderMs, easing = LuminaMotion.StandardEasing)) { w ->
                                        if (pushForward) w / 14 else -w / 14
                                    } + fadeIn(tween(sourceHeaderMs, easing = LuminaMotion.StandardEasing)))
                                        .togetherWith(
                                            slideOutHorizontally(tween(exitMs, easing = LuminaMotion.ExitEasing)) { w ->
                                                if (pushForward) -w / 18 else w / 18
                                            } + fadeOut(tween(exitMs, easing = LuminaMotion.ExitFadeEasing))
                                        ).using(
                                            SizeTransform(clip = false) { _, _ ->
                                                LuminaMotion.intSizeSpring(config)
                                            }
                                        )
                                }
                            },
                            label = "source_header_mode"
                        ) { headerTab ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                    if (headerTab == 0) {
                        Text(
                            text = "书源",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.3).sp
                            ),
                            color = palette.textPrimary
                        )
                        GlassSegmentedControl(
                            options = listOf(
                                0 to "小说",
                                2 to "漫画"
                            ),
                            selected = state.sourceMediaType,
                            height = 30.dp,
                            onSelect = {
                                setMallScrolledDown(false)
                                viewModel.setSourceMediaType(it)
                            },
                            modifier = Modifier.width(104.dp)
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        val manageTrack = remember(
                            config.glassMode,
                            config.activeGlassPresetId,
                            config.glassOpacity,
                            config.eInkFastMode,
                            palette.isDark,
                            palette.surface,
                            palette.surfaceVariant,
                            palette.divider
                        ) {
                            com.luminaread.app.ui.glass.resolveControlTrackStyle(
                                config = config,
                                isDark = palette.isDark,
                                surfaceColor = palette.surface,
                                surfaceVariantColor = palette.surfaceVariant,
                                dividerColor = palette.divider
                            )
                        }
                        val manageAccent = com.luminaread.app.ui.glass.readableAccentOnGlass(
                            palette.accent,
                            palette.isDark,
                            palette.textPrimary
                        )
                        Row(
                            modifier = Modifier
                                .clip(capsuleShape)
                                .background(palette.accent.copy(alpha = if (palette.isDark) 0.18f else 0.10f), capsuleShape)
                                .border(0.65.dp, palette.accent.copy(alpha = if (palette.isDark) 0.32f else 0.22f), capsuleShape)
                                .luminaPressable(pressedScale = 0.96f) { setSelectedTab(2) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = "书源管理",
                                tint = manageAccent,
                                modifier = Modifier.size(14.dp)
                            )
                            if (!splitGeo.compactHeaderActions) {
                                Text(
                                    text = "管理 · $enabledCount",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = manageAccent
                                )
                            }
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
                                text = if (headerTab == 1) {
                                    if (isComicMode) "搜索漫画" else "搜索小说"
                                } else {
                                    "${if (isComicMode) "漫画" else "小说"}书源管理"
                                },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.textPrimary
                            )
                            if (headerTab == 2) {
                                Text(
                                    text = "已启用 $enabledCount / ${scopedSources.size}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = palette.textSecondary
                                )
                            }
                        }
                        if (headerTab == 1) {
                            // 搜索子页常驻保留「小说 | 漫画」一键切舱重搜，告别退回书城才能切换
                            GlassSegmentedControl(
                                options = listOf(0 to "小说", 2 to "漫画"),
                                selected = state.sourceMediaType,
                                height = 28.dp,
                                onSelect = { nextType ->
                                    if (nextType != state.sourceMediaType) {
                                        viewModel.setSourceMediaType(nextType)
                                        if (state.searchKeyword.isNotBlank()) {
                                            if (state.metaSearchMode == 0) viewModel.searchMainstreamCatalog()
                                            else viewModel.searchBooks()
                                        }
                                    }
                                },
                                modifier = Modifier.width(96.dp)
                            )
                        }
                    }

                    if (headerTab != 1) {
                        val isCrystalGlass = !config.eInkFastMode &&
                            com.luminaread.app.data.prefs.GlassPresetProfiles.resolveActivePresetId(config) ==
                            com.luminaread.app.data.prefs.GlassPresetProfiles.PRESET_CRYSTAL
                        val importBorderBrush = remember(isCrystalGlass, palette.isDark, palette.accent) {
                            if (isCrystalGlass && !palette.isDark) {
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = 0.85f),
                                    0.45f to palette.accent.copy(alpha = 0.24f),
                                    1f to palette.accent.copy(alpha = 0.32f)
                                )
                            } else {
                                androidx.compose.ui.graphics.SolidColor(
                                    palette.accent.copy(alpha = if (palette.isDark) 0.36f else 0.24f)
                                )
                            }
                        }
                        Box {
                            Row(
                                modifier = Modifier
                                    .clip(capsuleShape)
                                    .background(
                                        palette.accent.copy(alpha = if (palette.isDark) 0.14f else 0.085f),
                                        capsuleShape
                                    )
                                    .border(
                                        0.75.dp,
                                        importBorderBrush,
                                        capsuleShape
                                    )
                                    .luminaPressable(pressedScale = 0.96f) { showImportMenu = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(Icons.Outlined.Add, null, tint = palette.accent, modifier = Modifier.size(15.dp))
                                Text(
                                    text = "导入",
                                    color = palette.accent,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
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
                                        if (clip.startsWith("http://", ignoreCase = true) ||
                                            clip.startsWith("https://", ignoreCase = true) ||
                                            clip.startsWith("yuedu://", ignoreCase = true) ||
                                            clip.startsWith("legado://", ignoreCase = true)
                                        ) {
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
                        }
                    }
                },
                bodyContent = { topHeaderClearance ->
                    val useFullBleedMallScroll = selectedTab == 0 &&
                        state.exploreFeedMode == 0 &&
                        !state.downloadState.isDownloading &&
                        state.downloadState.completedBookId == null
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = if (useFullBleedMallScroll) 0.dp else topHeaderClearance)
                    ) {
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
                                        text = "下载中《${dl.bookTitle.ifBlank { "书籍" }}》· ${dl.chapterTitle}",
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
                                        Text("取消", style = MaterialTheme.typography.labelSmall, color = semanticColors.danger)
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                val prog = if (dl.total > 0) dl.current.toFloat() / dl.total else 0f
                                LuminaProgressBar(
                                    progress = { prog.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(capsuleShape),
                                    color = palette.accent,
                                    trackColor = palette.divider.copy(alpha = 0.55f)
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
                            val isPush = targetState > initialState
                            val exitMs = (tabAnimMs * 0.78f).toInt().coerceAtLeast(1)
                            if (isPush) {
                                // iOS 景深 Push：新层轻滑压入，旧层柔和微退并轻缩放
                                (slideInHorizontally(tween(tabAnimMs, easing = LuminaMotion.EmphasizedEasing)) { fullWidth -> fullWidth / 8 } +
                                    fadeIn(tween(tabAnimMs, easing = LuminaMotion.StandardEasing)))
                                    .togetherWith(
                                        slideOutHorizontally(tween(exitMs, easing = LuminaMotion.StandardEasing)) { fullWidth -> -fullWidth / 16 } +
                                            scaleOut(tween(exitMs, easing = LuminaMotion.StandardEasing), targetScale = 0.985f) +
                                            fadeOut(tween(exitMs, easing = LuminaMotion.ExitEasing))
                                    ).using(SizeTransform(clip = false))
                            } else {
                                // iOS 景深 Pop：底层轻浮回原位，顶层顺势右滑退场
                                (slideInHorizontally(tween(tabAnimMs, easing = LuminaMotion.EmphasizedEasing)) { fullWidth -> -fullWidth / 16 } +
                                    scaleIn(tween(tabAnimMs, easing = LuminaMotion.EmphasizedEasing), initialScale = 0.985f) +
                                    fadeIn(tween(tabAnimMs, easing = LuminaMotion.StandardEasing)))
                                    .togetherWith(
                                        slideOutHorizontally(tween(exitMs, easing = LuminaMotion.ExitEasing)) { fullWidth -> fullWidth / 8 } +
                                            fadeOut(tween(exitMs, easing = LuminaMotion.ExitEasing))
                                    ).using(SizeTransform(clip = false))
                            }
                        }
                    },
                    label = "source_tab_content",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) { tab ->
                    when (tab) {
                        0 -> AnimatedContent(
                            targetState = state.sourceMediaType,
                            transitionSpec = {
                                val mediaMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, config)
                                if (mediaMs <= 0) {
                                    EnterTransition.None togetherWith ExitTransition.None
                                } else {
                                    fadeIn(tween(mediaMs, easing = LuminaMotion.StandardEasing)) togetherWith
                                        fadeOut(tween((mediaMs * 0.72f).toInt().coerceAtLeast(1), easing = LuminaMotion.ExitEasing))
                                }
                            },
                            label = "source_media_channel_fade",
                            modifier = Modifier.fillMaxSize()
                        ) { mediaType ->
                        ExploreBooksTab(
                        isComicMode = mediaType == 2,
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
                        topContentPadding = if (useFullBleedMallScroll) topHeaderClearance else 2.dp,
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
                            if (state.searchKeyword.isNotBlank()) {
                                if (state.metaSearchMode == 0) viewModel.searchMainstreamCatalog()
                                else viewModel.searchBooks()
                            }
                        },
                        onSelectPrimaryGroup = viewModel::selectPrimaryGroup,
                        onSelectCategory = { viewModel.selectExploreCategory(it) },
                        onRefresh = viewModel::refreshExploreNextBatch,
                        onSelectBook = viewModel::openBookDetail,
                        onGoManageSources = { setSelectedTab(2) }
                    )
                        }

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
                                if (state.isMetaSearching) {
                                    com.luminaread.app.ui.components.LuminaSecondaryButton(
                                        onClick = viewModel::stopSearch,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                        modifier = Modifier.height(42.dp)
                                    ) {
                                        Text("停止")
                                    }
                                } else {
                                    LuminaPrimaryButton(
                                        onClick = viewModel::searchMainstreamCatalog,
                                        enabled = state.searchKeyword.isNotBlank(),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                        modifier = Modifier.height(42.dp)
                                    ) {
                                        Text(if (isComicMode) "搜漫" else "搜书")
                                    }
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
                        onCopyExportSources = { urls ->
                            scope.launch {
                                val json = viewModel.exportSourcesJson(urls)
                                if (!json.isNullOrBlank()) {
                                    val cm = context.getSystemService(ClipboardManager::class.java)
                                    cm?.setPrimaryClip(ClipData.newPlainText("LuminaRead Sources", json))
                                    onShowMessage("已复制 ${urls.size} 个书源 JSON 到剪贴板")
                                } else {
                                    onShowMessage("当前没有可导出的书源")
                                }
                            }
                        },
                        onExportSourcesToFile = { urls ->
                            scope.launch {
                                val json = viewModel.exportSourcesJson(urls)
                                if (!json.isNullOrBlank()) {
                                    pendingExportSourcesJson = json
                                    val prefix = if (isComicMode) "LuminaRead-漫画源" else "LuminaRead-小说源"
                                    exportSourcesFileLauncher.launch("$prefix-${urls.size}.json")
                                } else {
                                    onShowMessage("当前没有可导出的书源")
                                }
                            }
                        },
                        onToggleEnabled = viewModel::toggleSourceEnabled,
                        onToggleType = viewModel::toggleSourceType,
                        onTest = { viewModel.testSource(it) },
                        onDiagnose = { viewModel.runSourceDiagnostic(it) },
                        onDelete = viewModel::deleteSource,
                        onOpenImportMenu = { showImportMenu = true }
                    )
                    }
                }
                    }
                }
            )

            // EXPANDED 宽屏下右侧双栏实时玻璃预览书籍详情与目录（响应式宽度 + 右挖孔安全区，杜绝挤压左顶栏）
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
                    // 4A：平板书源右侧详情与找源侧卡统一为悬浮圆角液态玻璃侧卡
                    GlassSurface(
                        tier = GlassTier.SHEET,
                        modifier = Modifier
                            .padding(
                                top = adaptiveInsets.topInset + 12.dp,
                                end = adaptiveInsets.rightInset + 14.dp,
                                bottom = adaptiveInsets.bottomInset + 12.dp
                            )
                            .width(splitGeo.detailPaneWidth.coerceAtLeast(330.dp))
                            .fillMaxHeight()
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize()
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

        // 主流风向榜作品流式三维对齐 & 真可看验货找源同窗口液态玻璃抽屉（打开某源详情时暂隐保留结果，返回详情后无缝恢复）
        val matchingBook = state.matchingRankBook
        RankBookSourceMatcherSheet(
            visible = matchingBook != null && state.selectedBookDetail == null && selectedTab != 2,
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
        val detailNavBottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()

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
                    dockedEdge = GlassDockedEdge.BOTTOM,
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
                            .padding(bottom = detailNavBottomInset)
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
                LuminaTextField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    placeholder = "https://.../bookSources.json",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                LuminaPrimaryButton(
                    enabled = urlText.isNotBlank(),
                    onClick = {
                        viewModel.importSourcesFromUrl(urlText)
                        showUrlDialog = false
                    }
                ) { Text("拉取导入") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) { Text("取消", color = palette.textSecondary) }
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
                    LuminaTextField(
                        value = webUrlText,
                        onValueChange = { webUrlText = it },
                        placeholder = "https://...",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                LuminaPrimaryButton(
                    enabled = webUrlText.isNotBlank(),
                    onClick = {
                        val target = webUrlText
                        showWebArticleDialog = false
                        onOpenWebArticle(target)
                    }
                ) { Text("净化开读") }
            },
            dismissButton = {
                TextButton(onClick = { showWebArticleDialog = false }) { Text("取消", color = palette.textSecondary) }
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
                LuminaTextField(
                    value = jsonText,
                    onValueChange = { jsonText = it },
                    placeholder = "[{ \"bookSourceName\": ... }]",
                    singleLine = false,
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                LuminaPrimaryButton(
                    enabled = jsonText.isNotBlank(),
                    onClick = {
                        viewModel.importSourcesFromJson(jsonText)
                        showJsonDialog = false
                    }
                ) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { showJsonDialog = false }) { Text("取消", color = palette.textSecondary) }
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
                val linkRowShape = remember { luminaShape(10.dp) }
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
                        LuminaSubCard(
                            selected = checked,
                            shape = linkRowShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            onClick = {
                                selectedUrls = if (checked) selectedUrls - link.url else selectedUrls + link.url
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(link.title, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(link.url, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (checked) "已选" else "未选",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (checked) palette.accent else palette.textSecondary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                LuminaPrimaryButton(
                    enabled = selectedUrls.isNotEmpty(),
                    onClick = { viewModel.importSelectedDiscoveredLinks(selectedUrls.toList()) }
                ) { Text("导入 (${selectedUrls.size})") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDiscoveredLinks) { Text("取消", color = palette.textSecondary) }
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
