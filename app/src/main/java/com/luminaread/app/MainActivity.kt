package com.luminaread.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Brush
import com.luminaread.app.ui.glass.luminaSelectionPop
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.sync.SyncProviderType
import com.luminaread.app.core.update.AppReleaseInfo
import com.luminaread.app.core.update.UpdateCheckResult
import com.luminaread.app.ui.comic.ComicReaderScreen
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.viewmodel.AppServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import com.luminaread.app.ui.components.LuminaToastOverlay
import com.luminaread.app.ui.components.LuminaToastState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.ReaderPreferencesState
import com.luminaread.app.data.prefs.StatusBarMode
import com.luminaread.app.ui.adaptive.ProvideWindowLayoutState
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.LocalLuminaBackdrop
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LocalLuminaHazeState
import com.luminaread.app.ui.glass.LuminaBackdrop
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.reader.ReaderScreen
import com.luminaread.app.ui.reader.VolumeKeyDirection
import com.luminaread.app.ui.settings.SettingsScreen
import com.luminaread.app.ui.shelf.BookshelfScreen
import com.luminaread.app.ui.source.BookSourceScreen
import com.luminaread.app.ui.stats.ReadingStatsScreen
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.LuminaTheme
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.viewmodel.BookshelfViewModel
import com.luminaread.app.viewmodel.LuminaViewModelFactory
import com.luminaread.app.viewmodel.ReaderViewModel
import com.luminaread.app.viewmodel.SourceViewModel
import com.luminaread.app.viewmodel.StatsViewModel
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

private enum class LuminaTab(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector
) {
    SHELF("书架", Icons.Outlined.AutoStories, Icons.Rounded.AutoStories),
    STATS("统计", Icons.Outlined.BarChart, Icons.Rounded.BarChart),
    SOURCE("书源", Icons.Outlined.Explore, Icons.Rounded.Explore),
    SETTINGS("设置", Icons.Outlined.Settings, Icons.Rounded.Settings)
}

class MainActivity : ComponentActivity() {

    private val _volumeKeyEvents = MutableSharedFlow<VolumeKeyDirection>(extraBufferCapacity = 4)
    private val volumeKeyEvents = _volumeKeyEvents.asSharedFlow()

    @Volatile
    private var interceptVolumeKeys: Boolean = false

    private val pendingOpenUri = mutableStateOf<Uri?>(null)
    private val pendingOAuthDone = mutableStateOf(false)
    private val pendingSourceImportUrl = mutableStateOf<String?>(null)
    private val pendingWebArticleUrl = mutableStateOf<String?>(null)

    private var lastStatusBarMode: StatusBarMode = StatusBarMode.HIDE_IN_READER
    private var lastIsInReader: Boolean = false
    private var lastShowReaderOverlay: Boolean = false
    private var lastIsDarkPalette: Boolean = false
    private var lastExtendIntoCutout: Boolean = true
    private var lastHighRefreshEnabled: Boolean = true
    private var appliedSystemBarsInitialized: Boolean = false
    private var appliedExtendIntoCutout: Boolean? = null
    private var appliedIsDarkPalette: Boolean? = null
    private var appliedShouldHideStatusBar: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        applyPreferredHighRefreshRate(enableHighRefresh = true)
        handleIncomingIntent(intent)

        setContent {
            val app = application as LuminaApp
            val prefState by app.container.readerPreferences.stateFlow.collectAsStateWithLifecycle(
                initialValue = ReaderPreferencesState()
            )
            val factory = remember { LuminaViewModelFactory(this) }

            var activeTab by rememberSaveable { mutableStateOf(LuminaTab.SHELF) }
            val visitedTabs = remember { androidx.compose.runtime.mutableStateListOf(LuminaTab.SHELF) }
            val tabBackStack = remember { androidx.compose.runtime.mutableStateListOf<LuminaTab>() }
            var savedSettingsCategoryName by rememberSaveable { mutableStateOf("APPEARANCE") }
            val settingsScrollMap = remember { mutableMapOf<String, Pair<Int, Int>>() }
            val navigateToTab: (LuminaTab) -> Unit = { target ->
                if (target !in visitedTabs) visitedTabs.add(target)
                if (target != activeTab) {
                    if (target == LuminaTab.SHELF) {
                        // 回到首页即清空返回栈，保证在书架按返回直接退回桌面，绝不再乱跳设置页
                        tabBackStack.clear()
                    } else {
                        tabBackStack.remove(target)
                        if (activeTab != LuminaTab.SHELF) {
                            tabBackStack.add(activeTab)
                            while (tabBackStack.size > 4) tabBackStack.removeAt(0)
                        }
                    }
                    activeTab = target
                }
            }
            var openingBookId by rememberSaveable { mutableStateOf<String?>(null) }
            var readerOverlayVisible by remember { mutableStateOf(false) }
            val incomingUri by pendingOpenUri
            val oauthDone by pendingOAuthDone
            val incomingSourceUrl by pendingSourceImportUrl
            val incomingWebArticleUrl by pendingWebArticleUrl
            val services = remember { AppServices.get(this) }
            var availableRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }
            var showUpdateDialog by remember { mutableStateOf(false) }
            var updateDownloadPct by remember { mutableStateOf<Int?>(null) }
            var pendingInstallApk by remember { mutableStateOf<java.io.File?>(null) }

            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            androidx.compose.runtime.DisposableEffect(lifecycleOwner, pendingInstallApk) {
                val apkToInstall = pendingInstallApk
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME &&
                        apkToInstall != null &&
                        apkToInstall.isFile &&
                        services.appUpdateManager.canRequestPackageInstalls()
                    ) {
                        pendingInstallApk = null
                        startActivity(services.appUpdateManager.buildInstallApkIntent(apkToInstall))
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            BackHandler(enabled = openingBookId == null && activeTab != LuminaTab.SHELF) {
                activeTab = if (tabBackStack.isNotEmpty()) {
                    tabBackStack.removeAt(tabBackStack.lastIndex)
                } else {
                    LuminaTab.SHELF
                }
            }

            val effectiveConfig = remember(prefState, openingBookId) {
                prefState.effectiveConfig(openingBookId)
            }
            val palette = remember(effectiveConfig) {
                ReaderThemes.resolve(effectiveConfig)
            }

            LaunchedEffect(effectiveConfig.eInkFastMode) {
                applyPreferredHighRefreshRate(enableHighRefresh = !effectiveConfig.eInkFastMode)
            }

            LaunchedEffect(
                effectiveConfig.statusBarMode,
                effectiveConfig.extendIntoCutout,
                openingBookId,
                readerOverlayVisible,
                palette.isDark
            ) {
                applySystemBars(
                    statusBarMode = effectiveConfig.statusBarMode,
                    isInReader = openingBookId != null,
                    showReaderOverlay = readerOverlayVisible,
                    isDarkPalette = palette.isDark,
                    extendIntoCutout = effectiveConfig.extendIntoCutout
                )
            }

            LuminaTheme(palette = palette) {
                CompositionLocalProvider(LocalLuminaConfig provides effectiveConfig) {
                    ProvideWindowLayoutState { layout ->
                        val toastState = remember { LuminaToastState() }
                        val scope = rememberCoroutineScope()
                        val showMessage: (String) -> Unit = remember(toastState) {
                            { msg -> toastState.show(msg) }
                        }

                        val shelfVm: BookshelfViewModel = viewModel(factory = factory)

                        LaunchedEffect(incomingWebArticleUrl) {
                            val raw = incomingWebArticleUrl ?: return@LaunchedEffect
                            pendingWebArticleUrl.value = null
                            shelfVm.openWebArticleUrl(raw) { bookId ->
                                openingBookId = bookId
                            }
                        }

                        LaunchedEffect(incomingSourceUrl) {
                            val url = incomingSourceUrl ?: return@LaunchedEffect
                            pendingSourceImportUrl.value = null
                            openingBookId = null
                            navigateToTab(LuminaTab.SOURCE)
                            showMessage("已收到一键导入书源链接，正在智能拉取…")
                            val res = withContext(Dispatchers.IO) {
                                services.onlineBookService.importSourcesFromUrlSmart(url)
                            }
                            res.onSuccess { outcome ->
                                when (outcome) {
                                    is com.luminaread.app.core.source.SourceImportOutcome.Imported -> {
                                        val note = if (outcome.comicCount > 0) "（漫画源 ${outcome.comicCount}）" else ""
                                        showMessage("已导入 ${outcome.totalCount} 个书源$note")
                                    }
                                    is com.luminaread.app.core.source.SourceImportOutcome.DiscoveredLinks -> {
                                        showMessage("检测到网页含 ${outcome.links.size} 条订阅，请在书源页粘贴导入勾选")
                                    }
                                }
                            }.onFailure { err ->
                                showMessage(err.message ?: "导入失败")
                            }
                        }

                        LaunchedEffect(oauthDone) {
                            if (oauthDone) {
                                pendingOAuthDone.value = false
                                navigateToTab(LuminaTab.SETTINGS)
                                showMessage("已返回 LuminaRead，可在「云同步」查看授权状态")
                            }
                        }

                        // 启动静默清理超 7 天且无书签/高亮/AI记录的临时试读书，检查新版与自动同步
                        LaunchedEffect(Unit) {
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    app.container.database.bookDao().deleteStalePreviewBooks(
                                        System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000L
                                    )
                                }
                            }
                            val cfg = app.container.readerPreferences.getSnapshot().globalConfig
                            if (cfg.syncAutoEnabled && SyncProviderType.parse(cfg.syncProvider) != SyncProviderType.NONE) {
                                scope.launch {
                                    services.syncEngine.syncNow(activeBookId = null, silent = true)
                                }
                            }
                            val res = services.appUpdateManager.checkLatestRelease(
                                lastCheckedAt = cfg.updateLastCheckedAt,
                                ignoredVersion = cfg.updateIgnoredVersion,
                                useMirrorFallback = cfg.updateUseMirrorFallback,
                                force = false
                            )
                            if (res !is UpdateCheckResult.Skipped) {
                                app.container.readerPreferences.updateGlobalConfig {
                                    it.copy(updateLastCheckedAt = System.currentTimeMillis())
                                }
                            }
                            if (res is UpdateCheckResult.UpdateAvailable) {
                                availableRelease = res.release
                                showUpdateDialog = true
                            }
                        }

                        LaunchedEffect(incomingUri) {
                            val uri = incomingUri ?: return@LaunchedEffect
                            pendingOpenUri.value = null
                            shelfVm.importSingleUri(
                                uri = uri,
                                openAfterImport = true,
                                onOpened = { bookId -> openingBookId = bookId }
                            )
                        }

                        val motionMs = LuminaMotion.durationMs(LuminaMotion.STANDARD_MS, effectiveConfig)
                        val quickMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, effectiveConfig)

                        Box(modifier = Modifier.fillMaxSize()) {
                            // 进书 / 退书 景深空间缩放转场（对齐 Apple Books 柔和景深）
                            AnimatedContent(
                                targetState = openingBookId,
                                transitionSpec = {
                                    if (effectiveConfig.motionStyle == MotionStyle.OFF) {
                                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                    } else if (targetState != null) {
                                        (scaleIn(
                                            initialScale = 0.94f,
                                            animationSpec = tween(motionMs, easing = LuminaMotion.EmphasizedEasing)
                                        ) + fadeIn(tween(motionMs, easing = LuminaMotion.StandardEasing)))
                                            .togetherWith(
                                                scaleOut(
                                                    targetScale = 0.97f,
                                                    animationSpec = tween(quickMs, easing = LuminaMotion.StandardEasing)
                                                ) + fadeOut(tween(quickMs, easing = LuminaMotion.StandardEasing))
                                            )
                                    } else {
                                        (scaleIn(
                                            initialScale = 0.97f,
                                            animationSpec = tween(motionMs, easing = LuminaMotion.EmphasizedEasing)
                                        ) + fadeIn(tween(motionMs, easing = LuminaMotion.StandardEasing)))
                                            .togetherWith(
                                                scaleOut(
                                                    targetScale = 0.95f,
                                                    animationSpec = tween(quickMs, easing = LuminaMotion.StandardEasing)
                                                ) + fadeOut(tween(quickMs, easing = LuminaMotion.StandardEasing))
                                            )
                                    }.using(SizeTransform(clip = false))
                                },
                                label = "book_open_transition"
                            ) { bookId ->
                                if (bookId != null) {
                                    var isComicBook by remember(bookId) {
                                        mutableStateOf<Boolean?>(
                                            if (bookId.startsWith("comic_")) true else null
                                        )
                                    }
                                    LaunchedEffect(bookId) {
                                        if (isComicBook == null) {
                                            val origin = withContext(Dispatchers.IO) {
                                                app.container.database.bookDao().getById(bookId)?.originType
                                            }
                                            isComicBook = origin == BookOriginType.LOCAL_COMIC.name ||
                                                origin == BookOriginType.ONLINE_COMIC.name
                                        }
                                    }
                                    if (isComicBook == true) {
                                        ComicReaderScreen(
                                            bookId = bookId,
                                            config = effectiveConfig,
                                            volumeKeyEvents = volumeKeyEvents,
                                            onUpdateGlobalConfig = { transform ->
                                                scope.launch {
                                                    app.container.readerPreferences.updateGlobalConfig(transform)
                                                }
                                            },
                                            onBack = {
                                                interceptVolumeKeys = false
                                                readerOverlayVisible = false
                                                openingBookId = null
                                            },
                                            onShowMessage = showMessage,
                                            onVolumeTurnEnabledChanged = { enabled ->
                                                interceptVolumeKeys = enabled
                                            },
                                            onOverlayVisibilityChanged = { visible ->
                                                readerOverlayVisible = visible
                                            }
                                        )
                                    } else if (isComicBook == false) {
                                        val readerVm: ReaderViewModel = viewModel(key = "reader_$bookId", factory = factory)
                                        ReaderScreen(
                                            bookId = bookId,
                                            viewModel = readerVm,
                                            volumeKeyEvents = volumeKeyEvents,
                                            onBack = {
                                                interceptVolumeKeys = false
                                                readerOverlayVisible = false
                                                openingBookId = null
                                            },
                                            onShowMessage = showMessage,
                                            onVolumeTurnEnabledChanged = { enabled ->
                                                interceptVolumeKeys = enabled
                                            },
                                            onOverlayVisibilityChanged = { visible ->
                                                readerOverlayVisible = visible
                                            },
                                            onSwitchBook = { targetId ->
                                                if (targetId != bookId) {
                                                    readerOverlayVisible = false
                                                    openingBookId = targetId
                                                }
                                            }
                                        )
                                    } else {
                                        Box(modifier = Modifier.fillMaxSize().background(palette.background))
                                    }
                                } else {
                                    MainAdaptiveGlassShell(
                                        isCompact = layout.isCompact,
                                        activeTab = activeTab,
                                        onSelectTab = navigateToTab,
                                        hasAppUpdate = availableRelease != null
                                    ) {
                                        // 120Hz 主 Tab 视图保活容器：保留已访问 Tab 状态零销毁重建，非激活 Tab 零绘制零触控拦截
                                        Box(modifier = Modifier.fillMaxSize()) {
                                            LuminaTab.entries.forEach { tab ->
                                                if (tab in visitedTabs || tab == activeTab) {
                                                    val isSelected = tab == activeTab
                                                    val tabAlpha = animateFloatAsState(
                                                        targetValue = if (isSelected) 1f else 0f,
                                                        animationSpec = if (effectiveConfig.motionStyle == MotionStyle.OFF || effectiveConfig.eInkFastMode) {
                                                            snap()
                                                        } else {
                                                            tween(quickMs, easing = LuminaMotion.StandardEasing)
                                                        },
                                                        label = "tab_keepalive_alpha_${tab.name}"
                                                    )
                                                    val tabShiftPx = animateFloatAsState(
                                                        targetValue = if (isSelected) 0f else 18f,
                                                        animationSpec = if (effectiveConfig.motionStyle == MotionStyle.OFF || effectiveConfig.eInkFastMode) {
                                                            snap()
                                                        } else {
                                                            LuminaMotion.spatialSpring(effectiveConfig, dampingFluid = 0.86f, stiffnessBase = 480f)
                                                        },
                                                        label = "tab_keepalive_shift_${tab.name}"
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .layout { measurable, constraints ->
                                                                if (!isSelected && tabAlpha.value <= 0.01f) {
                                                                    layout(0, 0) {}
                                                                } else {
                                                                    val placeable = measurable.measure(constraints)
                                                                    layout(placeable.width, placeable.height) {
                                                                        placeable.placeRelative(0, 0)
                                                                    }
                                                                }
                                                            }
                                                            .graphicsLayer {
                                                                alpha = tabAlpha.value
                                                                if (layout.isCompact) {
                                                                    translationX = tabShiftPx.value
                                                                } else {
                                                                    translationY = tabShiftPx.value
                                                                }
                                                            }
                                                    ) {
                                                        when (tab) {
                                                            LuminaTab.SHELF -> BookshelfScreen(
                                                                viewModel = shelfVm,
                                                                onOpenBook = { openingBookId = it },
                                                                onShowMessage = showMessage,
                                                                onGoToSource = { navigateToTab(LuminaTab.SOURCE) },
                                                                onGoToSettings = { navigateToTab(LuminaTab.SETTINGS) }
                                                            )

                                                            LuminaTab.STATS -> {
                                                                val statsVm: StatsViewModel = viewModel(factory = factory)
                                                                ReadingStatsScreen(
                                                                    viewModel = statsVm,
                                                                    onOpenBook = { openingBookId = it }
                                                                )
                                                            }

                                                            LuminaTab.SOURCE -> {
                                                                val sourceVm: SourceViewModel = viewModel(factory = factory)
                                                                BookSourceScreen(
                                                                    viewModel = sourceVm,
                                                                    onOpenBook = { openingBookId = it },
                                                                    onShowMessage = showMessage,
                                                                    onOpenWebArticle = { rawUrl ->
                                                                        shelfVm.openWebArticleUrl(rawUrl) { bookId ->
                                                                            openingBookId = bookId
                                                                        }
                                                                    }
                                                                )
                                                            }

                                                            LuminaTab.SETTINGS -> SettingsScreen(
                                                                prefState = prefState,
                                                                onShowMessage = showMessage,
                                                                initialCategoryName = savedSettingsCategoryName,
                                                                onCategoryChanged = { savedSettingsCategoryName = it },
                                                                getCategoryScroll = { cat -> settingsScrollMap[cat] ?: (0 to 0) },
                                                                saveCategoryScroll = { cat, i, o -> settingsScrollMap[cat] = i to o }
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            val toastSafeTop = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
                            val toastSafeBottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
                            LuminaToastOverlay(
                                toastState = toastState,
                                modifier = if (openingBookId != null) {
                                    Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = toastSafeTop + 58.dp)
                                } else {
                                    Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = toastSafeBottom + if (layout.isCompact) 92.dp else 36.dp)
                                }
                            )

                            val releaseToPrompt = availableRelease
                            if (showUpdateDialog && releaseToPrompt != null) {
                                val cachedApk = remember(releaseToPrompt, updateDownloadPct) {
                                    services.appUpdateManager.findCachedApk(releaseToPrompt)
                                }
                                LuminaAlertDialog(
                                    onDismissRequest = { if (updateDownloadPct == null) showUpdateDialog = false },
                                    title = { Text("发现新版本 v${releaseToPrompt.versionName}") },
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            if (releaseToPrompt.apkSizeBytes > 0L) {
                                                val mb = String.format(java.util.Locale.US, "%.1f MB", releaseToPrompt.apkSizeBytes / (1024f * 1024f))
                                                Text(
                                                    text = "安装包大小：$mb${if (releaseToPrompt.publishedAt.isNotBlank()) " · ${releaseToPrompt.publishedAt}" else ""}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.textSecondary
                                                )
                                            }
                                            if (releaseToPrompt.releaseNotes.isNotBlank()) {
                                                Text(
                                                    text = releaseToPrompt.releaseNotes.take(400),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = palette.textPrimary
                                                )
                                            }
                                            updateDownloadPct?.let { pct ->
                                                LinearProgressIndicator(
                                                    progress = { pct / 100f },
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                                Text("正在下载安装包… $pct%", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                                            }
                                        }
                                    },
                                    confirmButton = {
                                        Button(
                                            enabled = updateDownloadPct == null && releaseToPrompt.apkDownloadUrl.isNotBlank(),
                                            onClick = {
                                                val readyApk = services.appUpdateManager.findCachedApk(releaseToPrompt)
                                                if (readyApk != null) {
                                                    showUpdateDialog = false
                                                    if (!services.appUpdateManager.canRequestPackageInstalls()) {
                                                        pendingInstallApk = readyApk
                                                        showMessage("请允许「安装未知应用」，返回后将自动安装")
                                                        startActivity(services.appUpdateManager.buildInstallPermissionIntent())
                                                    } else {
                                                        startActivity(services.appUpdateManager.buildInstallApkIntent(readyApk))
                                                    }
                                                    return@Button
                                                }
                                                scope.launch {
                                                    updateDownloadPct = 0
                                                    val dl = services.appUpdateManager.downloadAndPrepareApk(
                                                        release = releaseToPrompt,
                                                        useMirrorFallback = effectiveConfig.updateUseMirrorFallback
                                                    ) { downloaded, total ->
                                                        if (total > 0L) {
                                                            updateDownloadPct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                                        }
                                                    }
                                                    updateDownloadPct = null
                                                    dl.fold(
                                                        onSuccess = { apk ->
                                                            showUpdateDialog = false
                                                            if (!services.appUpdateManager.canRequestPackageInstalls()) {
                                                                pendingInstallApk = apk
                                                                showMessage("请允许「安装未知应用」，返回后将自动安装")
                                                                startActivity(services.appUpdateManager.buildInstallPermissionIntent())
                                                            } else {
                                                                startActivity(services.appUpdateManager.buildInstallApkIntent(apk))
                                                            }
                                                        },
                                                        onFailure = { showMessage("下载失败：${it.message}") }
                                                    )
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
                                        ) {
                                            Text(
                                                when {
                                                    updateDownloadPct != null -> "下载中"
                                                    cachedApk != null -> "已下载 · 立即安装"
                                                    else -> "立即更新"
                                                },
                                                color = ReaderThemes.contrastTextOn(palette.accent)
                                            )
                                        }
                                    },
                                    dismissButton = {
                                        Row {
                                            TextButton(
                                                enabled = updateDownloadPct == null,
                                                onClick = {
                                                    showUpdateDialog = false
                                                    scope.launch {
                                                        app.container.readerPreferences.updateGlobalConfig {
                                                            it.copy(updateIgnoredVersion = releaseToPrompt.versionName)
                                                        }
                                                    }
                                                }
                                            ) { Text("忽略此版", color = palette.textSecondary) }
                                            TextButton(
                                                enabled = updateDownloadPct == null,
                                                onClick = { showUpdateDialog = false }
                                            ) { Text("稍后", color = palette.textSecondary) }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyPreferredHighRefreshRate(lastHighRefreshEnabled)
            applySystemBars(
                statusBarMode = lastStatusBarMode,
                isInReader = lastIsInReader,
                showReaderOverlay = lastShowReaderOverlay,
                isDarkPalette = lastIsDarkPalette,
                extendIntoCutout = lastExtendIntoCutout,
                forceSyncVisibility = true
            )
        }
    }

    /**
     * 稳健协商高刷新率（上限 120Hz）：
     * - 绝不强锁排他性 `preferredDisplayModeId` 申请 144Hz，避免 HyperOS 3.0 对非白名单应用
     *   产生 VSync 排斥回退 60Hz（`failed to waitNextVsync`）导致动效跳频卡顿；
     * - 仅设置柔和的 `preferredRefreshRate`（挑选同分辨率下 <= 121Hz 的最高档，如 120Hz / 90Hz）。
     */
    private fun applyPreferredHighRefreshRate(enableHighRefresh: Boolean) {
        lastHighRefreshEnabled = enableHighRefresh
        runCatching {
            val lp = window.attributes
            if (!enableHighRefresh) {
                if (lp.preferredDisplayModeId != 0 || lp.preferredRefreshRate != 0f) {
                    lp.preferredDisplayModeId = 0
                    lp.preferredRefreshRate = 0f
                    window.attributes = lp
                }
                return
            }
            @Suppress("DEPRECATION")
            val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display ?: windowManager.defaultDisplay
            } else {
                windowManager.defaultDisplay
            } ?: return

            val activeMode = activeDisplay.mode ?: return
            val sameResModes = activeDisplay.supportedModes.filter {
                it.physicalWidth == activeMode.physicalWidth &&
                    it.physicalHeight == activeMode.physicalHeight
            }
            // 优先匹配 <= 121Hz 的最高高刷档（兼容 120Hz/90Hz 屏并规避 144Hz ROM 策略冲突）
            val targetRate = sameResModes
                .filter { it.refreshRate <= 121f }
                .maxByOrNull { it.refreshRate }
                ?.refreshRate
                ?: sameResModes.minByOrNull { it.refreshRate }?.refreshRate
                ?: activeMode.refreshRate

            if (lp.preferredDisplayModeId != 0 || kotlin.math.abs(lp.preferredRefreshRate - targetRate) > 0.5f) {
                lp.preferredDisplayModeId = 0
                lp.preferredRefreshRate = targetRate
                window.attributes = lp
            }
        }
    }

    fun applySystemBars(
        statusBarMode: StatusBarMode,
        isInReader: Boolean,
        showReaderOverlay: Boolean,
        isDarkPalette: Boolean,
        extendIntoCutout: Boolean,
        forceSyncVisibility: Boolean = false
    ) {
        lastStatusBarMode = statusBarMode
        lastIsInReader = isInReader
        lastShowReaderOverlay = showReaderOverlay
        lastIsDarkPalette = isDarkPalette
        lastExtendIntoCutout = extendIntoCutout

        val shouldHide = when (statusBarMode) {
            StatusBarMode.ALWAYS_HIDE -> !(isInReader && showReaderOverlay)
            StatusBarMode.HIDE_IN_READER -> isInReader && !showReaderOverlay
            StatusBarMode.ALWAYS_SHOW -> false
        }

        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (!appliedSystemBarsInitialized) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            appliedSystemBarsInitialized = true
        }

        // 仅刘海屏策略真正变化时才重写 WindowManager.LayoutParams，避免焦点切换或菜单开合触发多余全局布局重排
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && appliedExtendIntoCutout != extendIntoCutout) {
            val targetCutout = if (extendIntoCutout) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
            }
            val lp = window.attributes
            if (lp.layoutInDisplayCutoutMode != targetCutout) {
                lp.layoutInDisplayCutoutMode = targetCutout
                window.attributes = lp
            }
            appliedExtendIntoCutout = extendIntoCutout
        }

        if (appliedIsDarkPalette != isDarkPalette) {
            controller.isAppearanceLightStatusBars = !isDarkPalette
            controller.isAppearanceLightNavigationBars = !isDarkPalette
            appliedIsDarkPalette = isDarkPalette
        }

        // 状态栏显隐严格去重：未翻转时不重复发起 InsetsController 动画，减少 HyperOS 3.0 QueueBuffer 掉帧
        if (appliedShouldHideStatusBar != shouldHide || (forceSyncVisibility && shouldHide)) {
            if (shouldHide) {
                controller.hide(WindowInsetsCompat.Type.statusBars())
                if (appliedShouldHideStatusBar == null) {
                    controller.show(WindowInsetsCompat.Type.navigationBars())
                }
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
            appliedShouldHideStatusBar = shouldHide
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let { uri ->
                    when (uri.scheme?.lowercase()) {
                        "luminaread" -> if (uri.host == "oauth") pendingOAuthDone.value = true
                        "yuedu", "legado" -> pendingSourceImportUrl.value = uri.toString()
                        else -> pendingOpenUri.value = uri
                    }
                }
            }
            Intent.ACTION_SEND -> {
                if (intent.type?.startsWith("text/") == true) {
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                    val extracted = com.luminaread.app.core.source.WebArticlePurifier.extractFirstHttpUrl(sharedText)
                    if (!extracted.isNullOrBlank()) {
                        pendingWebArticleUrl.value = extracted
                    }
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (interceptVolumeKeys) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    _volumeKeyEvents.tryEmit(VolumeKeyDirection.NEXT)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    _volumeKeyEvents.tryEmit(VolumeKeyDirection.PREV)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}

@Composable
private fun MainAdaptiveGlassShell(
    isCompact: Boolean,
    activeTab: LuminaTab,
    onSelectTab: (LuminaTab) -> Unit,
    hasAppUpdate: Boolean = false,
    content: @Composable () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val useAgslBackdrop = !config.eInkFastMode &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        config.glassMode == com.luminaread.app.data.prefs.GlassMode.LIQUID_BLUR
    val useHazeFallback = !config.eInkFastMode &&
        !useAgslBackdrop &&
        config.glassMode == com.luminaread.app.data.prefs.GlassMode.LIQUID_BLUR
    val hazeState = rememberHazeState()
    val bgBackdrop = rememberLayerBackdrop()
    val mainBackdrop = rememberLayerBackdrop()
    val safePadding = WindowInsets.safeDrawing.asPaddingValues()

    Scaffold(
        containerColor = Color.Transparent
    ) { _ ->
        // 单轨互斥离屏捕获：API 33+ 仅挂载 AGSL Backdrop（绝不双开 Haze 浪费全屏显存）；纯纸面/墨水屏 0 离屏层
        Box(modifier = Modifier.fillMaxSize()) {
            // (a) 内容采样容器（bgBackdrop 纯背景叶节点 + 页面内容节点，内容绝不可访问 mainBackdrop / hazeState）
            val contentCaptureMod = when {
                useAgslBackdrop -> Modifier.layerBackdrop(mainBackdrop)
                useHazeFallback -> Modifier.hazeSource(state = hazeState)
                else -> Modifier
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(contentCaptureMod)
            ) {
                LuminaBackdrop(
                    config = config,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (useAgslBackdrop) Modifier.layerBackdrop(bgBackdrop) else Modifier)
                )

                CompositionLocalProvider(
                    LocalLuminaBackdrop provides if (useAgslBackdrop) bgBackdrop else null,
                    LocalLuminaHazeState provides null
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                top = safePadding.calculateTopPadding(),
                                bottom = if (isCompact) 0.dp else safePadding.calculateBottomPadding()
                            )
                    ) {
                        content()
                    }
                }
            }

            // (b) 悬浮导航栏兄弟节点（专享 mainBackdrop / hazeState 折射下方滚动内容）
            CompositionLocalProvider(
                LocalLuminaBackdrop provides if (useAgslBackdrop) mainBackdrop else null,
                LocalLuminaHazeState provides if (useHazeFallback) hazeState else null
            ) {
                if (isCompact) {
                    val bottomNavInset = 6.dp
                    val bottomSliderShape = RoundedCornerShape(
                        (glassCornerRadius(GlassTier.CHROME, config.cornerRadiusStyle) - bottomNavInset).coerceAtLeast(6.dp)
                    )
                    GlassSurface(
                        tier = GlassTier.CHROME,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(
                                start = 16.dp,
                                end = 16.dp,
                                bottom = safePadding.calculateBottomPadding() + 10.dp
                            )
                            .fillMaxWidth()
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottomNavInset)
                        ) {
                            val tabCount = LuminaTab.entries.size
                            val itemW = maxWidth / tabCount
                            val activeIdx = LuminaTab.entries.indexOf(activeTab).coerceAtLeast(0)
                            val indicatorXState = animateDpAsState(
                                targetValue = itemW * activeIdx,
                                animationSpec = LuminaMotion.detentSpring(config),
                                label = "bottom_nav_slide_x"
                            )
                            val navSheen = remember(palette.isDark) {
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = if (palette.isDark) 0.14f else 0.34f),
                                    0.55f to Color.Transparent
                                )
                            }
                            // Q 弹横向滑块指示器（纯 Box + lambda offset，120Hz 零重组）
                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(indicatorXState.value.roundToPx(), 0) }
                                    .width(itemW)
                                    .height(50.dp)
                                    .clip(bottomSliderShape)
                                    .background(palette.accent.copy(alpha = 0.16f))
                                    .background(navSheen)
                                    .border(0.6.dp, Color.White.copy(alpha = 0.30f), bottomSliderShape)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LuminaTab.entries.forEach { tab ->
                                    val selected = tab == activeTab
                                    val navTint by animateColorAsState(
                                        targetValue = if (selected) palette.accent else palette.textSecondary,
                                        animationSpec = tween(LuminaMotion.durationMs(140, config), easing = LuminaMotion.StandardEasing),
                                        label = "bottom_nav_tint"
                                    )
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(50.dp)
                                            .clip(bottomSliderShape)
                                            .luminaPressable { onSelectTab(tab) }
                                    ) {
                                        Box {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.icon,
                                                contentDescription = tab.label,
                                                tint = navTint,
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .luminaSelectionPop(selected)
                                            )
                                            if (hasAppUpdate && tab == LuminaTab.SETTINGS) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .offset(x = 3.dp, y = (-2).dp)
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(Color(0xFFD9534F))
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = navTint
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val railSliderShape = RoundedCornerShape(
                        (glassCornerRadius(GlassTier.CHROME, config.cornerRadiusStyle) - 7.dp).coerceAtLeast(6.dp)
                    )
                    GlassSurface(
                        tier = GlassTier.CHROME,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(
                                start = safePadding.calculateLeftPadding(LayoutDirection.Ltr) + 12.dp,
                                top = safePadding.calculateTopPadding() + 14.dp,
                                bottom = safePadding.calculateBottomPadding() + 14.dp
                            )
                            .width(66.dp)
                            .fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            LuminaGeometricLogoBadge(
                                accentColor = palette.accent,
                                modifier = Modifier.size(36.dp)
                            )

                            val railItemH = 56.dp
                            val railGap = 10.dp
                            val activeIdx = LuminaTab.entries.indexOf(activeTab).coerceAtLeast(0)
                            val indicatorYState = animateDpAsState(
                                targetValue = (railItemH + railGap) * activeIdx,
                                animationSpec = LuminaMotion.detentSpring(config),
                                label = "rail_nav_slide_y"
                            )
                            val railSheen = remember(palette.isDark) {
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = if (palette.isDark) 0.14f else 0.34f),
                                    0.55f to Color.Transparent
                                )
                            }
                            Box(modifier = Modifier.width(52.dp)) {
                                // Q 弹纵向滑块指示器（纯 Box + lambda offset，120Hz 零重组）
                                Box(
                                    modifier = Modifier
                                        .offset { IntOffset(0, indicatorYState.value.roundToPx()) }
                                        .width(52.dp)
                                        .height(railItemH)
                                        .clip(railSliderShape)
                                        .background(palette.accent.copy(alpha = 0.16f))
                                        .background(railSheen)
                                        .border(0.6.dp, Color.White.copy(alpha = 0.30f), railSliderShape)
                                )
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(railGap)
                                ) {
                                    LuminaTab.entries.forEach { tab ->
                                        val selected = tab == activeTab
                                        val railTint by animateColorAsState(
                                            targetValue = if (selected) palette.accent else palette.textSecondary,
                                            animationSpec = tween(LuminaMotion.durationMs(140, config), easing = LuminaMotion.StandardEasing),
                                            label = "rail_nav_tint"
                                        )
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                            modifier = Modifier
                                                .width(52.dp)
                                                .height(railItemH)
                                                .clip(railSliderShape)
                                                .luminaPressable { onSelectTab(tab) }
                                        ) {
                                            Box {
                                                Icon(
                                                    imageVector = if (selected) tab.selectedIcon else tab.icon,
                                                    contentDescription = tab.label,
                                                    tint = railTint,
                                                    modifier = Modifier
                                                        .size(21.dp)
                                                        .luminaSelectionPop(selected)
                                                )
                                                if (hasAppUpdate && tab == LuminaTab.SETTINGS) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .offset(x = 3.dp, y = (-2).dp)
                                                            .size(7.dp)
                                                            .clip(CircleShape)
                                                            .background(Color(0xFFD9534F))
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(3.dp))
                                            Text(
                                                text = tab.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = railTint
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LuminaGeometricLogoBadge(
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(accentColor.copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(20.dp)) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(w * 0.12f, h * 0.14f),
                size = Size(w * 0.36f, h * 0.72f),
                cornerRadius = CornerRadius(3f, 3f),
                style = Stroke(width = 2.2f)
            )
            drawRoundRect(
                color = accentColor.copy(alpha = 0.65f),
                topLeft = Offset(w * 0.52f, h * 0.14f),
                size = Size(w * 0.36f, h * 0.72f),
                cornerRadius = CornerRadius(3f, 3f),
                style = Stroke(width = 2.2f)
            )
            val path = Path().apply {
                moveTo(w * 0.64f, h * 0.14f)
                lineTo(w * 0.64f, h * 0.44f)
                lineTo(w * 0.70f, h * 0.37f)
                lineTo(w * 0.76f, h * 0.44f)
                lineTo(w * 0.76f, h * 0.14f)
            }
            drawPath(path, color = accentColor, style = Stroke(width = 1.8f, cap = StrokeCap.Round))
        }
    }
}
