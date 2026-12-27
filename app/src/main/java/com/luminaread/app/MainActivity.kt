package com.luminaread.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.luminaread.app.ui.glass.LocalFloatingHeaderScrollOverlap
import com.luminaread.app.ui.glass.LocalIsActiveTab
import com.luminaread.app.ui.glass.luminaSelectionPop
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.TextButton
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.sync.SyncProviderType
import com.luminaread.app.core.update.AppReleaseInfo
import com.luminaread.app.core.update.AppUpdateManager
import com.luminaread.app.core.update.UpdateCheckResult
import com.luminaread.app.core.update.UpdateDownloadState
import com.luminaread.app.ui.comic.ComicReaderScreen
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaProgressBar
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.viewmodel.AppServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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
import com.luminaread.app.data.prefs.ReaderPreferencesState
import com.luminaread.app.data.prefs.StatusBarMode
import com.luminaread.app.ui.adaptive.LocalAdaptiveContentInsets
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.adaptive.ProvideWindowLayoutState
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.DampedDragAnimation
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.InteractiveHighlight
import com.luminaread.app.ui.glass.LocalGlassBreathShift
import com.luminaread.app.ui.glass.LocalGlassHighlightFrozen
import com.luminaread.app.ui.glass.LocalGlassLightAngle
import com.luminaread.app.ui.glass.LocalGlassSwipeShift
import com.luminaread.app.ui.glass.LocalMainTopChromeHost
import com.luminaread.app.ui.glass.LocalTabToken
import com.luminaread.app.ui.glass.rememberLiquidGlassBreathShiftProvider
import com.luminaread.app.ui.glass.warmupSharedGlassShaders
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import com.luminaread.app.ui.glass.MainTopChromeHost
import com.luminaread.app.ui.glass.rememberLiquidGlassTiltAngleProvider
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.LocalBottomBarClearance
import com.luminaread.app.ui.glass.LocalLuminaBackdrop
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LocalLuminaHazeState
import com.luminaread.app.ui.glass.LuminaBackdrop
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.notes.NotesHubSheet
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
import kotlinx.coroutines.coroutineScope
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
    private val pendingOpenUpdateDialog = mutableStateOf(false)

    private var lastStatusBarMode: StatusBarMode = StatusBarMode.HIDE_IN_READER
    private var lastIsInReader: Boolean = false
    private var lastShowReaderOverlay: Boolean = false
    private var lastIsDarkPalette: Boolean = false
    private var lastForceDarkSurface: Boolean = false
    private var lastExtendIntoCutout: Boolean = true
    private var lastHighRefreshEnabled: Boolean = true
    private var appliedSystemBarsInitialized: Boolean = false
    private var appliedExtendIntoCutout: Boolean? = null
    private var appliedEffectiveDarkSurface: Boolean? = null
    private var appliedShouldHideStatusBar: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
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
            var pendingProgrammaticTarget by remember { mutableStateOf<Int?>(null) }
            val visitedTabs = remember { androidx.compose.runtime.mutableStateListOf(LuminaTab.SHELF) }
            var savedSettingsCategoryName by rememberSaveable { mutableStateOf("APPEARANCE") }
            val settingsScrollMap = remember { mutableMapOf<String, Pair<Int, Int>>() }
            val navigateToTab: (LuminaTab) -> Unit = { target ->
                if (target !in visitedTabs) visitedTabs.add(target)
                pendingProgrammaticTarget = target.ordinal
                if (target != activeTab) {
                    activeTab = target
                }
            }
            val navigateToTabClearingStack: (LuminaTab) -> Unit = { target ->
                if (target !in visitedTabs) visitedTabs.add(target)
                pendingProgrammaticTarget = target.ordinal
                activeTab = target
            }
            var openingBookId by rememberSaveable { mutableStateOf<String?>(null) }
            var showNotesHub by rememberSaveable { mutableStateOf(false) }
            var pendingNoteJump by remember { mutableStateOf<Triple<String, Int, Int>?>(null) }
            var readerOverlayVisible by remember { mutableStateOf(false) }
            var forceDarkSurface by remember { mutableStateOf(false) }
            val incomingUri by pendingOpenUri
            val oauthDone by pendingOAuthDone
            val incomingSourceUrl by pendingSourceImportUrl
            val incomingWebArticleUrl by pendingWebArticleUrl
            val openUpdateRequested by pendingOpenUpdateDialog
            val services = remember { AppServices.get(this) }
            val latestReleaseFromManager by services.appUpdateManager.latestAvailableRelease.collectAsStateWithLifecycle()
            val updateDownloadState by services.appUpdateManager.downloadState.collectAsStateWithLifecycle()
            var availableRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }
            var showUpdateDialog by remember { mutableStateOf(false) }
            var pendingInstallApk by remember { mutableStateOf<java.io.File?>(null) }
            LaunchedEffect(latestReleaseFromManager) {
                if (latestReleaseFromManager != null) {
                    availableRelease = latestReleaseFromManager
                }
            }
            LaunchedEffect(openUpdateRequested, availableRelease) {
                if (openUpdateRequested) {
                    pendingOpenUpdateDialog.value = false
                    if (availableRelease != null) {
                        showUpdateDialog = true
                    } else {
                        navigateToTab(LuminaTab.SETTINGS)
                        savedSettingsCategoryName = "SYSTEM"
                    }
                }
            }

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

            // 行业标准平级主 Tab 返回：任意非书架 Tab 按返回一步直回首页书架，在书架再按返回直接退出桌面
            BackHandler(enabled = openingBookId == null && !showNotesHub && activeTab != LuminaTab.SHELF) {
                navigateToTab(LuminaTab.SHELF)
            }

            // 书架首帧稳定后静默预热共享 AGSL 着色器与本地 Tab，零额外联网请求，消除首次打开设置子页编译掉帧
            LaunchedEffect(prefState.globalConfig.eInkFastMode) {
                if (prefState.globalConfig.eInkFastMode) return@LaunchedEffect
                delay(180L)
                withFrameNanos {}
                warmupSharedGlassShaders()
                delay(300L)
                withFrameNanos {}
                if (openingBookId == null && LuminaTab.STATS !in visitedTabs) {
                    visitedTabs.add(LuminaTab.STATS)
                }
                delay(220L)
                withFrameNanos {}
                if (openingBookId == null && LuminaTab.SETTINGS !in visitedTabs) {
                    visitedTabs.add(LuminaTab.SETTINGS)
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

            LaunchedEffect(openingBookId) {
                if (openingBookId == null) {
                    forceDarkSurface = false
                }
            }

            LaunchedEffect(
                effectiveConfig.statusBarMode,
                effectiveConfig.extendIntoCutout,
                openingBookId,
                readerOverlayVisible,
                palette.isDark,
                forceDarkSurface
            ) {
                applySystemBars(
                    statusBarMode = effectiveConfig.statusBarMode,
                    isInReader = openingBookId != null,
                    showReaderOverlay = readerOverlayVisible,
                    isDarkPalette = palette.isDark,
                    extendIntoCutout = effectiveConfig.extendIntoCutout,
                    forceDarkSurface = forceDarkSurface
                )
            }

            val tiltHighlightActive = !effectiveConfig.eInkFastMode &&
                effectiveConfig.glassMode == com.luminaread.app.data.prefs.GlassMode.LIQUID_BLUR &&
                effectiveConfig.glassLensEnabled &&
                effectiveConfig.glassTiltHighlightEnabled &&
                !LuminaMotion.isMotionDisabled(effectiveConfig) &&
                (openingBookId == null || readerOverlayVisible)
            val tiltLightAngleProvider = rememberLiquidGlassTiltAngleProvider(enabled = tiltHighlightActive)
            val breathShiftActive = !effectiveConfig.eInkFastMode &&
                effectiveConfig.glassMode == com.luminaread.app.data.prefs.GlassMode.LIQUID_BLUR &&
                !LuminaMotion.isMotionDisabled(effectiveConfig) &&
                (openingBookId == null || readerOverlayVisible)
            val breathShiftProvider = rememberLiquidGlassBreathShiftProvider(enabled = breathShiftActive)

            LuminaTheme(palette = palette) {
                CompositionLocalProvider(
                    LocalLuminaConfig provides effectiveConfig,
                    LocalGlassLightAngle provides tiltLightAngleProvider,
                    LocalGlassBreathShift provides breathShiftProvider
                ) {
                    ProvideWindowLayoutState { layout ->
                        val toastState = remember { LuminaToastState() }
                        val scope = rememberCoroutineScope()
                        val showMessage: (String) -> Unit = remember(toastState) {
                            { msg -> toastState.show(msg) }
                        }

                        val shelfVm: BookshelfViewModel = viewModel(factory = factory)
                        val statsVm: StatsViewModel = viewModel(factory = factory)
                        // 书架首帧稳定后静默在 IO 预热统计数据，消除首次切入统计页的加载等待与卡顿
                        LaunchedEffect(statsVm) {
                            delay(420L)
                            if (!statsVm.uiState.value.hasLoadedOnce) {
                                statsVm.refresh()
                            }
                        }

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
                            navigateToTabClearingStack(LuminaTab.SOURCE)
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
                                navigateToTabClearingStack(LuminaTab.SETTINGS)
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
                                if (cfg.updatePushNotificationEnabled) {
                                    services.appUpdateManager.notifyUpdateAvailable(
                                        release = res.release,
                                        useMirrorFallback = cfg.updateUseMirrorFallback
                                    )
                                }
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
                            // 进书 / 退书 景深空间缩放转场（对齐 Apple Books 柔和景深 + 已知书籍零白屏同步命中）
                            AnimatedContent(
                                targetState = openingBookId,
                                transitionSpec = {
                                    if (LuminaMotion.isMotionDisabled(effectiveConfig)) {
                                        EnterTransition.None togetherWith ExitTransition.None
                                    } else if (targetState != null) {
                                        (scaleIn(
                                            initialScale = 0.93f,
                                            animationSpec = tween(motionMs, easing = LuminaMotion.EmphasizedEasing)
                                        ) + fadeIn(LuminaMotion.alphaSpec(LuminaMotion.STANDARD_MS, effectiveConfig)))
                                            .togetherWith(
                                                scaleOut(
                                                    targetScale = 0.965f,
                                                    animationSpec = tween(quickMs, easing = LuminaMotion.StandardEasing)
                                                ) + fadeOut(LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, effectiveConfig))
                                            )
                                    } else {
                                        (scaleIn(
                                            initialScale = 0.965f,
                                            animationSpec = tween(motionMs, easing = LuminaMotion.EmphasizedEasing)
                                        ) + fadeIn(LuminaMotion.alphaSpec(LuminaMotion.STANDARD_MS, effectiveConfig)))
                                            .togetherWith(
                                                scaleOut(
                                                    targetScale = 0.95f,
                                                    animationSpec = tween(quickMs, easing = LuminaMotion.StandardEasing)
                                                ) + fadeOut(LuminaMotion.alphaSpec(LuminaMotion.QUICK_MS, effectiveConfig))
                                            )
                                    }.using(SizeTransform(clip = false))
                                },
                                label = "book_open_transition"
                            ) { bookId ->
                                if (bookId != null) {
                                    var isComicBook by remember(bookId) {
                                        val knownOrigin = shelfVm.uiState.value.allBooks
                                            .firstOrNull { it.bookId == bookId }
                                            ?.originType
                                        mutableStateOf(resolveIsComicBookSync(bookId, knownOrigin))
                                    }
                                    LaunchedEffect(bookId) {
                                        if (isComicBook == null) {
                                            val origin = withContext(Dispatchers.IO) {
                                                app.container.database.bookDao().getById(bookId)?.originType
                                            }
                                            isComicBook = resolveIsComicBookSync(bookId, origin) ?: false
                                        }
                                    }
                                    // 堵死进书异步查库空窗期按返回直接退回桌面的漏洞
                                    BackHandler(enabled = openingBookId != null && isComicBook == null) {
                                        interceptVolumeKeys = false
                                        readerOverlayVisible = false
                                        openingBookId = null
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
                                            },
                                            onForceDarkSurfaceChanged = { dark ->
                                                forceDarkSurface = dark
                                            }
                                        )
                                    } else if (isComicBook == false) {
                                        val readerVm: ReaderViewModel = viewModel(key = "reader_$bookId", factory = factory)
                                        LaunchedEffect(bookId, pendingNoteJump) {
                                            val target = pendingNoteJump ?: return@LaunchedEffect
                                            if (target.first != bookId) return@LaunchedEffect
                                            val cur = readerVm.uiState.value
                                            if (cur.bookId == bookId && cur.parsedBook != null && !cur.isLoading) {
                                                if (cur.currentChapterIndex != target.second || cur.currentCharOffset != target.third) {
                                                    readerVm.loadChapter(
                                                        chapterIndex = target.second,
                                                        targetCharOffset = target.third,
                                                        isInitial = false
                                                    )
                                                }
                                            }
                                            pendingNoteJump = null
                                        }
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
                                    var shelfSheetOpen by remember { mutableStateOf(false) }
                                    var sourceSheetOpen by remember { mutableStateOf(false) }
                                    val hideBottomBar = (activeTab == LuminaTab.SHELF && shelfSheetOpen) ||
                                        (activeTab == LuminaTab.SOURCE && sourceSheetOpen) ||
                                        showNotesHub
                                    var previousTab by remember { mutableStateOf(activeTab) }
                                    var tabDirection by remember { mutableIntStateOf(1) }
                                    if (activeTab != previousTab) {
                                        tabDirection = if (activeTab.ordinal >= previousTab.ordinal) 1 else -1
                                        previousTab = activeTab
                                    }
                                    val tabMotionDisabled = LuminaMotion.isMotionDisabled(effectiveConfig)
                                    val tabPagerState = rememberPagerState(
                                        initialPage = activeTab.ordinal,
                                        pageCount = { LuminaTab.entries.size }
                                    )
                                    // 两段式预热：首帧保持 beyondViewportPageCount = 1 确保冷启动秒开，稳定 520ms 后全常驻 4 页彻底消灭切页冷组合卡顿
                                    var pagerKeepAliveCount by remember { mutableIntStateOf(1) }
                                    LaunchedEffect(Unit) {
                                        delay(520L)
                                        withFrameNanos {}
                                        pagerKeepAliveCount = LuminaTab.entries.lastIndex
                                    }
                                    val scrubPosition = remember { androidx.compose.runtime.mutableFloatStateOf(-1f) }
                                    val jumpRevealAnim = remember { Animatable(1f) }
                                    var jumpRevealDir by remember { mutableIntStateOf(1) }
                                    var isJumpFadingOut by remember { mutableStateOf(false) }
                                    val currentPendingTarget by androidx.compose.runtime.rememberUpdatedState(pendingProgrammaticTarget)
                                    val currentActiveTabRef by androidx.compose.runtime.rememberUpdatedState(activeTab)

                                    // 底栏水滴拖动期间 1:1 安全预览主页面（严格归一化偏移至 [-0.495, 0.495]，彻底根治拖过半格 IllegalArgumentException 闪退）
                                    LaunchedEffect(tabPagerState) {
                                        snapshotFlow { scrubPosition.floatValue }
                                            .collectLatest { pos ->
                                                if (pos >= 0f) {
                                                    if (isJumpFadingOut || jumpRevealAnim.value < 0.999f) {
                                                        isJumpFadingOut = false
                                                        jumpRevealAnim.snapTo(1f)
                                                    }
                                                    val (nearestPage, safeFraction) = computeSafePagerScrollTarget(
                                                        pos = pos,
                                                        maxPage = LuminaTab.entries.lastIndex
                                                    )
                                                    runCatching {
                                                        tabPagerState.scrollToPage(nearestPage, safeFraction)
                                                    }
                                                }
                                            }
                                    }

                                    // 单一权威状态同步：仅在非程序驱动、非底栏拖动且滑屏静止落定后同步回 activeTab（彻底消除过中线引爆整树大重组掉帧 & 旧页反杀竞态）
                                    LaunchedEffect(tabPagerState) {
                                        snapshotFlow {
                                            tabPagerState.isScrollInProgress to tabPagerState.settledPage
                                        }
                                            .distinctUntilChanged()
                                            .collect { (scrolling, settled) ->
                                                if (scrolling && (isJumpFadingOut || jumpRevealAnim.value < 0.999f)) {
                                                    isJumpFadingOut = false
                                                    jumpRevealAnim.snapTo(1f)
                                                }
                                                if (scrolling || currentPendingTarget != null) return@collect
                                                val targetTab = LuminaTab.entries.getOrNull(settled) ?: return@collect
                                                if (targetTab != currentActiveTabRef) {
                                                    if (targetTab !in visitedTabs) visitedTabs.add(targetTab)
                                                    activeTab = targetTab
                                                }
                                            }
                                    }

                                    // 点击底栏 / 侧栏 / 返回键 / 外部深链改变 activeTab 时单向平滑过渡（方案 A：跨 ≥2 格原子两段式微缩交错显影，绝不先落位 1 帧再倒抽）
                                    LaunchedEffect(activeTab, pendingProgrammaticTarget, tabMotionDisabled) {
                                        val pending = pendingProgrammaticTarget
                                        if (pending == null || pending == -1) return@LaunchedEffect
                                        val targetPage = activeTab.ordinal
                                        val needsMove = tabPagerState.currentPage != targetPage ||
                                            kotlin.math.abs(tabPagerState.currentPageOffsetFraction) > 0.002f
                                        if (!needsMove) {
                                            if (isJumpFadingOut || jumpRevealAnim.value < 0.999f) {
                                                isJumpFadingOut = false
                                                jumpRevealAnim.snapTo(1f)
                                            }
                                            if (pending == targetPage) {
                                                pendingProgrammaticTarget = null
                                            }
                                            return@LaunchedEffect
                                        }
                                        try {
                                            if (tabMotionDisabled) {
                                                isJumpFadingOut = false
                                                jumpRevealAnim.snapTo(1f)
                                                tabPagerState.scrollToPage(targetPage)
                                            } else {
                                                val fromPos = tabPagerState.currentPage + tabPagerState.currentPageOffsetFraction
                                                val distance = kotlin.math.abs(targetPage - fromPos)
                                                if (distance > 1.25f) {
                                                    // 方案 A：原位 45ms 柔和淡出微缩 -> 同帧 0ms 锁定新页起点并切页 -> 145ms 顶栏与主体严格同距 6dp 丝滑浮现
                                                    jumpRevealDir = if (targetPage >= fromPos) 1 else -1
                                                    val fadeOutMs = LuminaMotion.durationMs(45, effectiveConfig)
                                                    val revealMs = LuminaMotion.durationMs(145, effectiveConfig)
                                                    if (fadeOutMs > 0) {
                                                        isJumpFadingOut = true
                                                        jumpRevealAnim.animateTo(
                                                            targetValue = 0.28f,
                                                            animationSpec = tween(
                                                                durationMillis = fadeOutMs,
                                                                easing = androidx.compose.animation.core.FastOutLinearInEasing
                                                            )
                                                        )
                                                    }
                                                    // 关键原子顺序：先置 0f 起点再 scrollToPage，目标页诞生第 0 帧即在起点，100% 消除先闪落位态再倒抽
                                                    isJumpFadingOut = false
                                                    jumpRevealAnim.snapTo(0f)
                                                    tabPagerState.scrollToPage(targetPage)
                                                    if (revealMs > 0) {
                                                        jumpRevealAnim.animateTo(
                                                            targetValue = 1f,
                                                            animationSpec = tween(
                                                                durationMillis = revealMs,
                                                                easing = LuminaMotion.StandardEasing
                                                            )
                                                        )
                                                    } else {
                                                        jumpRevealAnim.snapTo(1f)
                                                    }
                                                } else {
                                                    if (isJumpFadingOut || jumpRevealAnim.value < 0.999f) {
                                                        isJumpFadingOut = false
                                                        jumpRevealAnim.snapTo(1f)
                                                    }
                                                    val pageAnimSpec = spring<Float>(
                                                        dampingRatio = 0.96f,
                                                        stiffness = 680f * effectiveConfig.motionSpeedScale.coerceIn(0.6f, 1.4f)
                                                    )
                                                    tabPagerState.animateScrollToPage(
                                                        page = targetPage,
                                                        animationSpec = pageAnimSpec
                                                    )
                                                }
                                            }
                                        } finally {
                                            withContext(NonCancellable) {
                                                isJumpFadingOut = false
                                                if (jumpRevealAnim.value < 0.999f) {
                                                    jumpRevealAnim.snapTo(1f)
                                                }
                                            }
                                            if (pendingProgrammaticTarget == targetPage) {
                                                pendingProgrammaticTarget = null
                                            }
                                        }
                                    }
                                    val maxTabIdx = (LuminaTab.entries.size - 1).toFloat()
                                    val pagerProgressProvider: () -> Float = remember(tabPagerState) {
                                        { (tabPagerState.currentPage + tabPagerState.currentPageOffsetFraction).coerceIn(0f, maxTabIdx) }
                                    }
                                    val jumpRevealProgressProvider: () -> Float = remember(jumpRevealAnim) {
                                        { jumpRevealAnim.value }
                                    }
                                    val jumpRevealDirProvider: () -> Int = { jumpRevealDir }
                                    val jumpFadingOutProvider: () -> Boolean = { isJumpFadingOut }
                                    val isPagerScrollingProvider: () -> Boolean = remember(tabPagerState, jumpRevealAnim) {
                                        { tabPagerState.isScrollInProgress || scrubPosition.floatValue >= 0f || isJumpFadingOut || jumpRevealAnim.value < 0.999f }
                                    }
                                    val swipeShiftProvider: () -> Float = remember(tabPagerState, tabMotionDisabled) {
                                        {
                                            if (tabMotionDisabled) 0f
                                            else (tabPagerState.currentPageOffsetFraction * 0.42f).coerceIn(-0.30f, 0.30f)
                                        }
                                    }
                                    CompositionLocalProvider(LocalGlassSwipeShift provides swipeShiftProvider) {
                                    MainAdaptiveGlassShell(
                                        isCompact = layout.isCompact,
                                        activeTab = activeTab,
                                        tabDirection = tabDirection,
                                        pagerProgressProvider = pagerProgressProvider,
                                        jumpRevealProgressProvider = jumpRevealProgressProvider,
                                        jumpRevealDirProvider = jumpRevealDirProvider,
                                        jumpFadingOutProvider = jumpFadingOutProvider,
                                        isPagerScrollingProvider = isPagerScrollingProvider,
                                        onSelectTab = navigateToTab,
                                        onScrubStart = {
                                            pendingProgrammaticTarget = -1
                                        },
                                        onScrubFraction = { pos ->
                                            scrubPosition.floatValue = pos.coerceIn(0f, maxTabIdx)
                                        },
                                        onScrubEnd = { target ->
                                            scrubPosition.floatValue = -1f
                                            if (target !in visitedTabs) visitedTabs.add(target)
                                            pendingProgrammaticTarget = target.ordinal
                                            activeTab = target
                                        },
                                        hasAppUpdate = availableRelease != null,
                                        hideBottomBar = hideBottomBar,
                                        overlay = {
                                            NotesHubSheet(
                                                visible = showNotesHub,
                                                customFonts = prefState.customFonts,
                                                onJumpToNote = { entry ->
                                                    showNotesHub = false
                                                    scope.launch {
                                                        val targetChapter = entry.highlight.chapterIndex.coerceAtLeast(0)
                                                        val targetOffset = entry.highlight.startOffset.coerceAtLeast(0)
                                                        val book = withContext(Dispatchers.IO) {
                                                            val dao = app.container.database.bookDao()
                                                            val existing = dao.getById(entry.highlight.bookId) ?: return@withContext null
                                                            val computedProgress = if (existing.chapterCount > 0) {
                                                                (targetChapter.toFloat() / existing.chapterCount.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                                                            } else {
                                                                existing.overallProgress
                                                            }
                                                            dao.updateProgress(
                                                                bookId = existing.bookId,
                                                                chapterIndex = targetChapter,
                                                                charOffset = targetOffset,
                                                                overallProgress = computedProgress,
                                                                readAt = System.currentTimeMillis()
                                                            )
                                                            existing
                                                        }
                                                        if (book == null) {
                                                            showMessage("该书摘对应的书籍已不存在")
                                                        } else {
                                                            pendingNoteJump = Triple(book.bookId, targetChapter, targetOffset)
                                                            openingBookId = book.bookId
                                                        }
                                                    }
                                                },
                                                onShowMessage = showMessage,
                                                onDismiss = { showNotesHub = false }
                                            )
                                        }
                                    ) {
                                        // 真·横滑跟手视差主 Tab 容器（HorizontalPager）：
                                        // 1. 4 个主 Tab 支持手指左右跟手切换与点击底栏/侧栏平滑横推；
                                        // 2. 静息态 zero overdraw / zero FBO，滑动途中施加克制 1.5% 景深缩放；
                                        // 3. beyondViewportPageCount = 1 保活邻页，同时联动顶栏与底栏水滴胶囊 1:1 跟手过渡。
                                        val motionDisabled = LuminaMotion.isMotionDisabled(effectiveConfig)
                                        val pagerFling = PagerDefaults.flingBehavior(
                                            state = tabPagerState,
                                            snapPositionalThreshold = 0.32f,
                                            snapAnimationSpec = spring(
                                                dampingRatio = 0.96f,
                                                stiffness = 520f * effectiveConfig.motionSpeedScale.coerceIn(0.6f, 1.4f)
                                            )
                                        )
                                        HorizontalPager(
                                            state = tabPagerState,
                                            beyondViewportPageCount = pagerKeepAliveCount,
                                            flingBehavior = pagerFling,
                                            userScrollEnabled = !hideBottomBar && openingBookId == null,
                                            key = { LuminaTab.entries[it].name },
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    val p = jumpRevealAnim.value
                                                    if (!motionDisabled && (isJumpFadingOut || p < 0.999f)) {
                                                        if (isJumpFadingOut) {
                                                            val t = ((p - 0.28f) / 0.72f).coerceIn(0f, 1f)
                                                            val s = 0.990f + 0.010f * t
                                                            scaleX = s
                                                            scaleY = s
                                                            alpha = p.coerceIn(0.28f, 1f)
                                                        } else {
                                                            val s = 0.988f + 0.012f * p
                                                            translationX = (1f - p) * jumpRevealDir * 6.dp.toPx()
                                                            scaleX = s
                                                            scaleY = s
                                                            alpha = 0.28f + 0.72f * p
                                                        }
                                                    }
                                                }
                                        ) { pageIndex ->
                                            val tab = LuminaTab.entries[pageIndex]
                                            val isSelected = tab == activeTab
                                            Box(modifier = Modifier.fillMaxSize()) {
                                                CompositionLocalProvider(
                                                    LocalIsActiveTab provides isSelected,
                                                    LocalTabToken provides tab
                                                ) {
                                                    when (tab) {
                                                        LuminaTab.SHELF -> BookshelfScreen(
                                                            viewModel = shelfVm,
                                                            onOpenBook = { openingBookId = it },
                                                            onShowMessage = showMessage,
                                                            onGoToSource = { navigateToTab(LuminaTab.SOURCE) },
                                                            onGoToSettings = { navigateToTab(LuminaTab.SETTINGS) },
                                                            onOpenNotesHub = { showNotesHub = true },
                                                            onModalSheetVisibleChanged = { shelfSheetOpen = it }
                                                        )

                                                        LuminaTab.STATS -> ReadingStatsScreen(
                                                            viewModel = statsVm,
                                                            onOpenBook = { openingBookId = it },
                                                            onOpenNotesHub = { showNotesHub = true }
                                                        )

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
                                                                },
                                                                onModalSheetVisibleChanged = { sourceSheetOpen = it }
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

                            MainToastOverlayHost(
                                toastState = toastState,
                                isInReader = openingBookId != null,
                                isCompact = layout.isCompact,
                                modifier = Modifier.align(
                                    if (openingBookId != null) Alignment.TopCenter else Alignment.BottomCenter
                                )
                            )

                            val releaseToPrompt = availableRelease
                            if (showUpdateDialog && releaseToPrompt != null) {
                                val dlState = updateDownloadState
                                val isDownloadingThis = dlState is UpdateDownloadState.Downloading &&
                                    dlState.release.tagName == releaseToPrompt.tagName
                                val readyApkFromState = (dlState as? UpdateDownloadState.Ready)
                                    ?.takeIf { it.release.tagName == releaseToPrompt.tagName }
                                    ?.apkFile
                                val failedMsg = (dlState as? UpdateDownloadState.Failed)
                                    ?.takeIf { it.release.tagName == releaseToPrompt.tagName }
                                    ?.message
                                val cachedApk = remember(releaseToPrompt, dlState) {
                                    readyApkFromState ?: services.appUpdateManager.findCachedApk(releaseToPrompt)
                                }
                                LuminaAlertDialog(
                                    onDismissRequest = { showUpdateDialog = false },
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
                                            if (isDownloadingThis) {
                                                LuminaProgressBar(
                                                    progress = { dlState.percent / 100f },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(4.dp)
                                                )
                                                Text(
                                                    text = "${AppUpdateManager.formatDownloadProgress(dlState.downloadedBytes, dlState.totalBytes, dlState.percent)} · 可切后台继续阅读",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.accent
                                                )
                                            } else if (failedMsg != null) {
                                                val semanticDanger = com.luminaread.app.ui.theme.rememberSemanticColors(palette).danger
                                                Text(
                                                    text = "下载失败：$failedMsg",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = semanticDanger
                                                )
                                            }
                                        }
                                    },
                                    confirmButton = {
                                        LuminaPrimaryButton(
                                            enabled = releaseToPrompt.apkDownloadUrl.isNotBlank(),
                                            onClick = {
                                                if (isDownloadingThis) {
                                                    showUpdateDialog = false
                                                    showMessage("正在后台下载 v${releaseToPrompt.versionName}，完成后将通知提醒")
                                                    return@LuminaPrimaryButton
                                                }
                                                val readyApk = readyApkFromState ?: services.appUpdateManager.findCachedApk(releaseToPrompt)
                                                if (readyApk != null) {
                                                    showUpdateDialog = false
                                                    if (!services.appUpdateManager.canRequestPackageInstalls()) {
                                                        pendingInstallApk = readyApk
                                                        showMessage("请允许「安装未知应用」，返回后将自动安装")
                                                        startActivity(services.appUpdateManager.buildInstallPermissionIntent())
                                                    } else {
                                                        startActivity(services.appUpdateManager.buildInstallApkIntent(readyApk))
                                                    }
                                                    return@LuminaPrimaryButton
                                                }
                                                services.appUpdateManager.startBackgroundDownload(
                                                    release = releaseToPrompt,
                                                    useMirrorFallback = effectiveConfig.updateUseMirrorFallback
                                                )
                                                showMessage("已转入后台下载，通知栏可查看进度")
                                            }
                                        ) {
                                            Text(
                                                when {
                                                    isDownloadingThis -> "后台继续"
                                                    cachedApk != null -> "已下载 · 立即安装"
                                                    else -> "后台下载更新"
                                                }
                                            )
                                        }
                                    },
                                    dismissButton = {
                                        Row {
                                            if (isDownloadingThis) {
                                                TextButton(
                                                    onClick = {
                                                        services.appUpdateManager.cancelBackgroundDownload()
                                                        showMessage("已取消更新下载")
                                                    }
                                                ) { Text("取消下载", color = palette.textSecondary) }
                                            } else {
                                                TextButton(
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
                                                    onClick = { showUpdateDialog = false }
                                                ) { Text("稍后", color = palette.textSecondary) }
                                            }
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
                forceDarkSurface = lastForceDarkSurface,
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
        forceDarkSurface: Boolean = false,
        forceSyncVisibility: Boolean = false
    ) {
        lastStatusBarMode = statusBarMode
        lastIsInReader = isInReader
        lastShowReaderOverlay = showReaderOverlay
        lastIsDarkPalette = isDarkPalette
        lastForceDarkSurface = forceDarkSurface
        lastExtendIntoCutout = extendIntoCutout

        val shouldHide = when (statusBarMode) {
            StatusBarMode.ALWAYS_HIDE -> !(isInReader && showReaderOverlay)
            StatusBarMode.HIDE_IN_READER -> isInReader && !showReaderOverlay
            StatusBarMode.ALWAYS_SHOW -> false
        }

        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (!appliedSystemBarsInitialized) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            @Suppress("DEPRECATION")
            run {
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            // navigationBars 仅首帧初始化一次，避免后续菜单开合反复打断 InsetsAnimationCtrlImpl
            controller.show(WindowInsetsCompat.Type.navigationBars())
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

        val effectiveDarkSurface = isDarkPalette || forceDarkSurface
        if (appliedEffectiveDarkSurface != effectiveDarkSurface) {
            controller.isAppearanceLightStatusBars = !effectiveDarkSurface
            controller.isAppearanceLightNavigationBars = !effectiveDarkSurface
            appliedEffectiveDarkSurface = effectiveDarkSurface
        }

        // 仅对 statusBars() 做显隐切换并严格去重（含当前真实 Insets 一致性校验，彻底消除 290ms 刷屏 190 条 InsetsSource 告警）
        if (appliedShouldHideStatusBar != shouldHide || forceSyncVisibility) {
            val rootInsets = window.decorView.rootWindowInsets
            if (rootInsets == null) {
                if (appliedShouldHideStatusBar == null) {
                    if (shouldHide) {
                        controller.hide(WindowInsetsCompat.Type.statusBars())
                    } else {
                        controller.show(WindowInsetsCompat.Type.statusBars())
                    }
                    appliedShouldHideStatusBar = shouldHide
                }
                return
            }
            val currentVisible = WindowInsetsCompat.toWindowInsetsCompat(rootInsets)
                .isVisible(WindowInsetsCompat.Type.statusBars())
            val needsChange = (shouldHide && currentVisible) || (!shouldHide && !currentVisible)
            if (needsChange) {
                if (shouldHide) {
                    controller.hide(WindowInsetsCompat.Type.statusBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.statusBars())
                }
            }
            appliedShouldHideStatusBar = shouldHide
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(AppUpdateManager.EXTRA_OPEN_UPDATE_DIALOG, false) == true) {
            pendingOpenUpdateDialog.value = true
        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MainToastOverlayHost(
    toastState: LuminaToastState,
    isInReader: Boolean,
    isCompact: Boolean,
    modifier: Modifier = Modifier
) {
    // 使用稳定的 IgnoringVisibility + displayCutout，彻底隔离状态栏动画不触发根作用域重组雪崩
    val stableInsets = WindowInsets.statusBarsIgnoringVisibility
        .union(WindowInsets.navigationBarsIgnoringVisibility)
        .union(WindowInsets.displayCutout)
        .asPaddingValues()
    val paddingMod = if (isInReader) {
        modifier.padding(top = stableInsets.calculateTopPadding() + 58.dp)
    } else {
        modifier.padding(bottom = stableInsets.calculateBottomPadding() + if (isCompact) 92.dp else 36.dp)
    }
    LuminaToastOverlay(
        toastState = toastState,
        slideFromBottom = !isInReader,
        modifier = paddingMod
    )
}

internal fun resolveIsComicBookSync(bookId: String, knownOriginType: String?): Boolean? {
    if (bookId.startsWith("comic_")) return true
    if (knownOriginType.isNullOrBlank()) return null
    return knownOriginType == BookOriginType.LOCAL_COMIC.name ||
        knownOriginType == BookOriginType.ONLINE_COMIC.name
}

/**
 * 将底栏水滴连续拖拽进度 `[0..maxPage]` 安全映射为 Compose `PagerState.scrollToPage(page, pageOffsetFraction)`
 * 严格要求的 `pageOffsetFraction ∈ [-0.5f, 0.5f]` 区间，彻底杜绝拖过半格触发 `IllegalArgumentException` 闪退。
 */
internal fun computeSafePagerScrollTarget(pos: Float, maxPage: Int): Pair<Int, Float> {
    val safeMax = maxPage.coerceAtLeast(0)
    val clamped = pos.coerceIn(0f, safeMax.toFloat())
    val nearestPage = kotlin.math.round(clamped).toInt().coerceIn(0, safeMax)
    val safeFraction = (clamped - nearestPage).coerceIn(-0.495f, 0.495f)
    return nearestPage to safeFraction
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MainAdaptiveGlassShell(
    isCompact: Boolean,
    activeTab: LuminaTab,
    tabDirection: Int,
    pagerProgressProvider: () -> Float = { activeTab.ordinal.toFloat() },
    jumpRevealProgressProvider: () -> Float = { 1f },
    jumpRevealDirProvider: () -> Int = { 1 },
    jumpFadingOutProvider: () -> Boolean = { false },
    isPagerScrollingProvider: () -> Boolean = { false },
    onSelectTab: (LuminaTab) -> Unit,
    onScrubStart: () -> Unit = {},
    onScrubFraction: (Float) -> Unit = {},
    onScrubEnd: (LuminaTab) -> Unit = onSelectTab,
    hasAppUpdate: Boolean = false,
    hideBottomBar: Boolean = false,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val layout = LocalWindowLayoutState.current
    // 稳定保持 API 33+ 非墨水屏下的单张 mainBackdrop 挂载结构，切换清透水晶/轻磨砂/纯纸面时绝不拆装全屏 4 个保活 Tab（根治 150~250ms 重建卡顿）
    val keepStableAgslHost = !config.eInkFastMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val useAgslBackdrop = keepStableAgslHost &&
        config.glassMode == com.luminaread.app.data.prefs.GlassMode.LIQUID_BLUR
    val useHazeFallback = !config.eInkFastMode &&
        !keepStableAgslHost &&
        config.glassMode == com.luminaread.app.data.prefs.GlassMode.LIQUID_BLUR
    val hazeState = rememberHazeState()
    val mainBackdrop = rememberLayerBackdrop()
    val topChromeHost = remember { MainTopChromeHost() }
    val safePadding = WindowInsets.statusBarsIgnoringVisibility
        .union(WindowInsets.navigationBarsIgnoringVisibility)
        .union(WindowInsets.displayCutout)
        .asPaddingValues()
    val adaptiveInsets = remember(
        layout,
        safePadding.calculateLeftPadding(LayoutDirection.Ltr),
        safePadding.calculateRightPadding(LayoutDirection.Ltr),
        safePadding.calculateTopPadding(),
        safePadding.calculateBottomPadding()
    ) {
        layout.computeAdaptiveInsets(
            leftInsetDp = safePadding.calculateLeftPadding(LayoutDirection.Ltr),
            rightInsetDp = safePadding.calculateRightPadding(LayoutDirection.Ltr),
            topInsetDp = safePadding.calculateTopPadding(),
            bottomInsetDp = safePadding.calculateBottomPadding()
        )
    }

    Scaffold(
        containerColor = Color.Transparent
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            // (a) 内容采样容器（API 33+ 非墨水屏稳定挂载 layerBackdrop，避免切换模式触发整树重建；非 LIQUID_BLUR 时底栏零消费、无模糊耗时）
            val contentCaptureMod = when {
                keepStableAgslHost -> Modifier.layerBackdrop(mainBackdrop)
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
                    modifier = Modifier.fillMaxSize()
                )

                val bottomBarClearance = if (isCompact) {
                    116.dp + safePadding.calculateBottomPadding()
                } else {
                    24.dp
                }

                val staticZeroBreathProvider: () -> Float = remember { { 0f } }
                CompositionLocalProvider(
                    LocalLuminaBackdrop provides null,
                    LocalLuminaHazeState provides null,
                    // 关键 120Hz 脏染隔离：mainBackdrop 子树内的卡片绝不消费 48ms 周期 breathShift，彻底消灭 20Hz 全分辨率重模糊
                    LocalGlassBreathShift provides staticZeroBreathProvider,
                    LocalGlassHighlightFrozen provides isPagerScrollingProvider,
                    LocalBottomBarClearance provides bottomBarClearance,
                    LocalAdaptiveContentInsets provides adaptiveInsets,
                    LocalMainTopChromeHost provides topChromeHost
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                bottom = if (isCompact) 0.dp else safePadding.calculateBottomPadding()
                            )
                    ) {
                        content()
                    }
                }
            }

            // (b) 悬浮顶栏 + 悬浮导航栏兄弟节点（位于 mainBackdrop 之外，独享 48ms 活水呼吸；滑屏期间让路冻结 highlight 稳锁 120Hz）
            val outerBreathProvider = LocalGlassBreathShift.current
            val gatedBreathProvider: () -> Float = remember(outerBreathProvider, isPagerScrollingProvider) {
                { if (isPagerScrollingProvider()) 0f else outerBreathProvider() }
            }
            CompositionLocalProvider(
                LocalLuminaBackdrop provides if (useAgslBackdrop) mainBackdrop else null,
                LocalLuminaHazeState provides if (useHazeFallback) hazeState else null,
                LocalGlassBreathShift provides gatedBreathProvider,
                LocalGlassHighlightFrozen provides isPagerScrollingProvider,
                LocalAdaptiveContentInsets provides adaptiveInsets
            ) {
                val motionDisabled = LuminaMotion.isMotionDisabled(config)
                val navVisibleProgress by animateFloatAsState(
                    targetValue = if (hideBottomBar) 0f else 1f,
                    animationSpec = if (motionDisabled) {
                        androidx.compose.animation.core.snap()
                    } else if (hideBottomBar) {
                        tween(LuminaMotion.durationMs(215, config), easing = LuminaMotion.ExitEasing)
                    } else {
                        tween(LuminaMotion.durationMs(220, config), easing = LuminaMotion.StandardEasing)
                    },
                    label = "nav_chrome_modal_avoidance"
                )
                val activeTopSlot = topChromeHost.slotsByTab[activeTab] ?: topChromeHost.activeSlot
                val topScrimInset = activeTopSlot?.statusBarTopInset ?: safePadding.calculateTopPadding()
                if (!config.eInkFastMode && topScrimInset > 0.dp && navVisibleProgress > 0.01f) {
                    val scrimBg = palette.background
                    val scrimHeight = topScrimInset + 22.dp
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(scrimHeight)
                            .drawBehind {
                                val p = pagerProgressProvider()
                                val leftIdx = p.toInt().coerceIn(0, LuminaTab.entries.lastIndex)
                                val rightIdx = (leftIdx + 1).coerceIn(0, LuminaTab.entries.lastIndex)
                                val frac = (p - leftIdx).coerceIn(0f, 1f)
                                val leftSlot = topChromeHost.slotsByTab[LuminaTab.entries[leftIdx]] ?: topChromeHost.activeSlot
                                val rightSlot = topChromeHost.slotsByTab[LuminaTab.entries[rightIdx]] ?: leftSlot
                                val leftOv = if (leftSlot != null && leftSlot.enableStatusBarScrim) leftSlot.scrollOverlapProvider() else 0f
                                val rightOv = if (rightSlot != null && rightSlot.enableStatusBarScrim) rightSlot.scrollOverlapProvider() else 0f
                                val overlap = ((leftOv + (rightOv - leftOv) * frac) * navVisibleProgress).coerceIn(0f, 1f)
                                if (overlap > 0.005f) {
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0.00f to scrimBg.copy(alpha = 0.98f * overlap),
                                            0.72f to scrimBg.copy(alpha = 0.94f * overlap),
                                            0.88f to scrimBg.copy(alpha = 0.54f * overlap),
                                            1.00f to Color.Transparent
                                        )
                                    )
                                }
                            }
                    )
                }
                // 各 Tab 顶栏随 HorizontalPager 实时连续横滑视差过渡（静息态仅绘制当前页零重叠，滑动途中双页 1:1 跟手交接）
                if (navVisibleProgress > 0.01f) {
                    val pagerSpanState by remember(pagerProgressProvider) {
                        derivedStateOf {
                            val p = pagerProgressProvider()
                            val leftIdx = p.toInt().coerceIn(0, LuminaTab.entries.lastIndex)
                            val frac = (p - leftIdx).coerceIn(0f, 1f)
                            when {
                                frac < 0.005f -> leftIdx to leftIdx
                                frac > 0.995f -> {
                                    val nextIdx = (leftIdx + 1).coerceIn(0, LuminaTab.entries.lastIndex)
                                    nextIdx to nextIdx
                                }
                                else -> leftIdx to (leftIdx + 1).coerceIn(0, LuminaTab.entries.lastIndex)
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .then(
                                if (navVisibleProgress < 0.999f) {
                                    Modifier.graphicsLayer { alpha = navVisibleProgress }
                                } else {
                                    Modifier
                                }
                            )
                    ) {
                        val (firstIdx, secondIdx) = pagerSpanState
                        val renderIndices = if (firstIdx == secondIdx) listOf(firstIdx) else listOf(firstIdx, secondIdx)
                        renderIndices.forEach { tabIdx ->
                            val tab = LuminaTab.entries[tabIdx]
                            val slot = topChromeHost.slotsByTab[tab] ?: if (tab == activeTab) topChromeHost.activeSlot else null
                            if (slot != null) {
                                androidx.compose.runtime.key(slot.ownerToken) {
                                    CompositionLocalProvider(LocalFloatingHeaderScrollOverlap provides slot.scrollOverlapProvider) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .graphicsLayer {
                                                    if (!motionDisabled) {
                                                        val delta = tabIdx.toFloat() - pagerProgressProvider()
                                                        val absD = kotlin.math.abs(delta).coerceIn(0f, 1f)
                                                        val jp = jumpRevealProgressProvider()
                                                        val fadingOut = jumpFadingOutProvider()
                                                        if (absD > 0.002f) {
                                                            translationX = delta * size.width * 0.42f
                                                            alpha = (1f - absD * 1.18f).coerceIn(0f, 1f)
                                                        } else if (fadingOut || jp < 0.999f) {
                                                            if (fadingOut) {
                                                                val t = ((jp - 0.28f) / 0.72f).coerceIn(0f, 1f)
                                                                val s = 0.990f + 0.010f * t
                                                                scaleX = s
                                                                scaleY = s
                                                                alpha = jp.coerceIn(0.28f, 1f)
                                                            } else {
                                                                val s = 0.988f + 0.012f * jp
                                                                translationX = (1f - jp) * jumpRevealDirProvider() * 6.dp.toPx()
                                                                scaleX = s
                                                                scaleY = s
                                                                alpha = 0.28f + 0.72f * jp
                                                            }
                                                        }
                                                    }
                                                }
                                                .padding(
                                                    start = slot.headerHorizontalStart,
                                                    end = slot.headerHorizontalEnd,
                                                    top = slot.effectiveHeaderTop
                                                )
                                                .onSizeChanged { sz ->
                                                    if (sz.height > 0) {
                                                        slot.onMeasuredHeightPx(sz.height)
                                                    }
                                                }
                                        ) {
                                            val renderHeader = slot.headerContent
                                            renderHeader(if (useAgslBackdrop) mainBackdrop else null)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (isCompact) {
                    val bottomNavInset = 6.dp
                    val bottomSliderShape = remember(config.cornerRadiusStyle) {
                        luminaShape((glassCornerRadius(GlassTier.CHROME, config.cornerRadiusStyle) - bottomNavInset).coerceAtLeast(8.dp))
                    }
                    val lightNavWellAlpha = if (!palette.isDark && config.controlSurfaceStyle == com.luminaread.app.data.prefs.ControlSurfaceStyle.FLOATING_WHITE) {
                        if (config.glassOpacity <= 0.24f) 0.048f else 0.062f
                    } else {
                        0f
                    }
                    if (navVisibleProgress > 0.01f) {
                        val navScope = rememberCoroutineScope()
                        val density = LocalDensity.current
                        val haptic = LocalHapticFeedback.current
                        val tabCount = LuminaTab.entries.size
                        val activeIdx = LuminaTab.entries.indexOf(activeTab).coerceAtLeast(0)
                        var navInnerWidthPx by remember { mutableIntStateOf(0) }
                        val tabWidthPx = if (navInnerWidthPx > 0) navInnerWidthPx.toFloat() / tabCount else 0f
                        val tabWidthDp = if (tabWidthPx > 0f) with(density) { tabWidthPx.toDp() } else 0.dp
                        val dragSlopPx = with(density) { 4.dp.toPx() }
                        val currentActiveTab by androidx.compose.runtime.rememberUpdatedState(activeTab)
                        val currentOnSelectTab by androidx.compose.runtime.rememberUpdatedState(onSelectTab)
                        val currentOnScrubStart by androidx.compose.runtime.rememberUpdatedState(onScrubStart)
                        val currentOnScrubFraction by androidx.compose.runtime.rememberUpdatedState(onScrubFraction)
                        val currentOnScrubEnd by androidx.compose.runtime.rememberUpdatedState(onScrubEnd)
                        val currentTabWidthPx by androidx.compose.runtime.rememberUpdatedState(tabWidthPx)
                        val currentHideBottomBar by androidx.compose.runtime.rememberUpdatedState(hideBottomBar)
                        // 响应式拖拽掌控状态：消除松手瞬间 @Volatile isUserDragging 变 false 导致水滴瞬移回旧 Tab 的 Bug
                        var navHoldingThumb by remember { mutableStateOf(false) }
                        var navSettlingTarget by remember { mutableStateOf<Int?>(null) }
                        val navDragState = remember {
                            object {
                                var startX = 0f
                                var currentX = 0f
                                var downSlot = 0
                                var liveSlot = 0
                                var didDragMove = false
                            }
                        }
                        val dragAnim = remember(navScope, tabCount) {
                            DampedDragAnimation(
                                animationScope = navScope,
                                initialValue = activeIdx.toFloat(),
                                valueRange = 0f..(tabCount - 1).toFloat(),
                                visibilityThreshold = 0.002f,
                                initialScale = 1f,
                                pressedScale = 1.10f,
                                onDragStarted = { downPos ->
                                    navDragState.startX = downPos.x
                                    navDragState.currentX = downPos.x
                                    navDragState.didDragMove = false
                                    navHoldingThumb = true
                                    navSettlingTarget = null
                                    val tw = currentTabWidthPx
                                    val hitSlot = if (tw > 1f) {
                                        (downPos.x / tw).toInt().coerceIn(0, tabCount - 1)
                                    } else {
                                        LuminaTab.entries.indexOf(currentActiveTab).coerceAtLeast(0)
                                    }
                                    navDragState.downSlot = hitSlot
                                    navDragState.liveSlot = hitSlot
                                    // v3.2.23 修复跨格跳动脱节：手指按下瞬间绝不抢跑拉动水滴，仅在横向拖动超阈值或松手确认点击时再与主页面同频出发
                                },
                                onDragStopped = {
                                    navHoldingThumb = false
                                    val wasDrag = navDragState.didDragMove
                                    navDragState.didDragMove = false
                                    if (currentHideBottomBar) {
                                        val curIdx = LuminaTab.entries.indexOf(currentActiveTab).coerceAtLeast(0)
                                        navSettlingTarget = curIdx
                                        animateToValue(curIdx.toFloat(), animatePressBloom = false)
                                    } else {
                                        val tw = currentTabWidthPx
                                        val snapped = if (wasDrag) {
                                            if (tw > 1f) {
                                                (navDragState.currentX / tw).toInt().coerceIn(0, tabCount - 1)
                                            } else {
                                                navDragState.liveSlot.coerceIn(0, tabCount - 1)
                                            }
                                        } else {
                                            navDragState.downSlot.coerceIn(0, tabCount - 1)
                                        }
                                        val snappedTab = LuminaTab.entries[snapped]
                                        navSettlingTarget = snapped
                                        if (snappedTab != currentActiveTab && config.hapticsEnabled) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        val fromIdx = LuminaTab.entries.indexOf(currentActiveTab).coerceAtLeast(0)
                                        val isMultiJump = !wasDrag && kotlin.math.abs(snapped - fromIdx) >= 2
                                        if (wasDrag) {
                                            currentOnScrubEnd(snappedTab)
                                        } else {
                                            currentOnSelectTab(snappedTab)
                                        }
                                        animateToValue(
                                            newValue = snapped.toFloat(),
                                            animatePressBloom = false,
                                            customValueSpec = spring(
                                                dampingRatio = if (isMultiJump) 0.92f else 0.96f,
                                                stiffness = (if (isMultiJump) 980f else 700f) * config.motionSpeedScale.coerceIn(0.6f, 1.4f)
                                            )
                                        )
                                    }
                                },
                                onDrag = { _, dragAmount ->
                                    val tw = currentTabWidthPx
                                    if (tw > 1f) {
                                        navDragState.currentX += dragAmount.x
                                        if (!navDragState.didDragMove &&
                                            (kotlin.math.abs(navDragState.currentX - navDragState.startX) >= dragSlopPx ||
                                                kotlin.math.abs(dragAmount.x) >= dragSlopPx * 0.65f)
                                        ) {
                                            navDragState.didDragMove = true
                                            currentOnScrubStart()
                                        }
                                        if (navDragState.didDragMove) {
                                            val fingerPos = ((navDragState.currentX / tw) - 0.5f).coerceIn(0f, (tabCount - 1).toFloat())
                                            val nextSlot = (navDragState.currentX / tw).toInt().coerceIn(0, tabCount - 1)
                                            if (nextSlot != navDragState.liveSlot) {
                                                navDragState.liveSlot = nextSlot
                                                if (config.hapticsEnabled) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                            }
                                            updateValue(fingerPos)
                                            currentOnScrubFraction(fingerPos)
                                        }
                                    }
                                }
                            )
                        }
                        // 松手后等 HorizontalPager 抵达目标槽位再平稳交还坐标控制权（含 220ms 超时兜底，永不卡死永不回弹）
                        LaunchedEffect(navSettlingTarget) {
                            val target = navSettlingTarget ?: return@LaunchedEffect
                            kotlinx.coroutines.withTimeoutOrNull(220L) {
                                snapshotFlow {
                                    kotlin.math.abs(pagerProgressProvider() - target.toFloat())
                                }.collect { diff ->
                                    if (diff < 0.025f && kotlin.math.abs(dragAnim.value - target.toFloat()) < 0.04f) {
                                        navSettlingTarget = null
                                        return@collect
                                    }
                                }
                            }
                            if (navSettlingTarget == target) {
                                navSettlingTarget = null
                            }
                        }
                        LaunchedEffect(activeIdx, motionDisabled) {
                            if (navHoldingThumb || navSettlingTarget != null || dragAnim.isUserDragging) return@LaunchedEffect
                            if (motionDisabled) {
                                dragAnim.snapToValue(activeIdx.toFloat())
                            } else {
                                dragAnim.animateToValue(
                                    newValue = activeIdx.toFloat(),
                                    animatePressBloom = false,
                                    customValueSpec = spring(
                                        dampingRatio = 0.96f,
                                        stiffness = 680f * config.motionSpeedScale.coerceIn(0.6f, 1.4f)
                                    )
                                )
                            }
                        }
                        // 仅底栏图标/文字读实时高亮索引：手指滑动过中线即 0ms 变色跟手，且绝不引爆主页面整树重组
                        val liveHighlightIdx by remember(pagerProgressProvider, navHoldingThumb, navSettlingTarget, activeIdx) {
                            derivedStateOf {
                                when {
                                    navHoldingThumb || navSettlingTarget != null -> kotlin.math.round(dragAnim.value).toInt().coerceIn(0, tabCount - 1)
                                    else -> kotlin.math.round(pagerProgressProvider()).toInt().coerceIn(0, tabCount - 1)
                                }
                            }
                        }
                        // 局部自包含 tabsBackdrop（完全对齐 GlassSegmentedControl：直接录制可见滑块与图标行，绝不用 alpha(0f) 幽灵层或嵌套 mainBackdrop，彻底根治黑框水滴与首帧卡顿）
                        val tabsBackdrop = rememberLayerBackdrop()
                        val navGlaze = remember(
                            palette.accent,
                            palette.textPrimary,
                            palette.isDark,
                            palette.surface,
                            config.glassMode,
                            config.activeGlassPresetId,
                            config.glassOpacity,
                            config.eInkFastMode,
                            config.controlSurfaceStyle
                        ) {
                            AccentGlazeTokens.navigation(
                                accent = palette.accent,
                                textPrimary = palette.textPrimary,
                                isDark = palette.isDark,
                                config = config,
                                surfaceColor = palette.surface
                            )
                        }
                        val navColorSpec = LuminaMotion.colorSpec(140, config)
                        val enableDropletLens = useAgslBackdrop && !motionDisabled && config.glassLensEnabled
                        // 关键 120Hz 优化：仅在按压/拖拽水滴期间（pressProgress > 0.005f）按需挂载 Layer 2 与 Layer 4 组合透镜，静息态 0 额外 FBO 与 0 drawBackdrop
                        val isDropletLensActive by remember(dragAnim, enableDropletLens) {
                            derivedStateOf { enableDropletLens && dragAnim.pressProgress > 0.005f }
                        }
                        val idleTabContentColor = remember(palette.isDark, palette.textPrimary, palette.textSecondary) {
                            if (palette.isDark) palette.textSecondary else palette.textPrimary.copy(alpha = 0.72f)
                        }
                        // 拖拽到边界时外框随手轻柔微偏移（iOS 26 橡胶阻尼感）
                        val panelShiftPx: () -> Float = {
                            if (motionDisabled || tabWidthPx <= 1f) {
                                0f
                            } else {
                                val normalized = (dragAnim.progress - 0.5f) * 2f
                                val damp = (dragAnim.velocity / 14f).coerceIn(-0.6f, 0.6f)
                                (normalized * 2.5f + damp * 5f) * dragAnim.pressProgress * density.density
                            }
                        }

                        GlassSurface(
                            tier = GlassTier.CHROME,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(
                                    start = adaptiveInsets.leftInset + 16.dp,
                                    end = adaptiveInsets.rightInset + 16.dp,
                                    bottom = safePadding.calculateBottomPadding() + 10.dp
                                )
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = navVisibleProgress
                                    translationY = (1f - navVisibleProgress) * 110.dp.toPx()
                                    translationX = panelShiftPx()
                                }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (lightNavWellAlpha > 0f) {
                                            Modifier.background(Color(0xFF0F172A).copy(alpha = lightNavWellAlpha))
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .padding(bottomNavInset)
                                    .onSizeChanged { sz ->
                                        if (sz.width > 0 && sz.width != navInnerWidthPx) {
                                            navInnerWidthPx = sz.width
                                        }
                                    }
                            ) {
                                // Layer 1+3 容器：按压拖拽期间直接以可见层作为局部 tabsBackdrop 折射源（静息 0 FBO，绝无 alpha(0f) 幽灵黑块）
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(if (isDropletLensActive) Modifier.layerBackdrop(tabsBackdrop) else Modifier)
                                ) {
                                    // Layer 1（静息态清透晶面 / 沁彩琉璃滑块；拖拽及松手吸附期由 dragAnim 权威掌控，零瞬移回弹）
                                    if (tabWidthDp > 0.dp) {
                                        Box(
                                            modifier = Modifier
                                                .graphicsLayer {
                                                    val livePos = if (navHoldingThumb || navSettlingTarget != null || dragAnim.isUserDragging) {
                                                        dragAnim.value
                                                    } else {
                                                        pagerProgressProvider()
                                                    }
                                                    translationX = livePos * tabWidthPx
                                                    if (!motionDisabled) {
                                                        alpha = if (enableDropletLens) (1f - dragAnim.pressProgress).coerceIn(0f, 1f) else 1f
                                                        scaleX = dragAnim.scaleX
                                                        scaleY = dragAnim.scaleY
                                                        val v = (dragAnim.velocity / 10f).coerceIn(-0.18f, 0.18f)
                                                        scaleX /= 1f - (v * 0.65f).coerceIn(-0.14f, 0.14f)
                                                        scaleY *= 1f - (v * 0.22f).coerceIn(-0.08f, 0.08f)
                                                    }
                                                }
                                                .width(tabWidthDp)
                                                .height(50.dp)
                                                .then(
                                                    if (navGlaze.shadowElevation > 0.dp) {
                                                        Modifier.shadow(
                                                            elevation = navGlaze.shadowElevation,
                                                            shape = bottomSliderShape,
                                                            clip = false,
                                                            ambientColor = navGlaze.ambientShadowColor,
                                                            spotColor = navGlaze.spotShadowColor
                                                        )
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .clip(bottomSliderShape)
                                                .background(navGlaze.fillBrush, bottomSliderShape)
                                                .background(navGlaze.specularBrush, bottomSliderShape)
                                                .border(0.75.dp, navGlaze.borderBrush, bottomSliderShape)
                                        )
                                    }

                                    // Layer 3（主交互 Tab 行：图标与文字锐利清晰浮于静息滑块之上；按压态直接被 Layer 4 局部折射水滴透镜放大）
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        LuminaTab.entries.forEachIndexed { tabIdx, tab ->
                                            val selected = tabIdx == liveHighlightIdx
                                            val navTint by animateColorAsState(
                                                targetValue = if (selected) navGlaze.contentColor else idleTabContentColor,
                                                animationSpec = navColorSpec,
                                                label = "bottom_nav_tint"
                                            )
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(50.dp)
                                                    .clip(bottomSliderShape)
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

                                // Layer 4（iOS 26 按压/拖拽按需局部自包含水滴透镜：只采 tabsBackdrop 零嵌套 FBO、零黑块）
                                if (tabWidthDp > 0.dp && !motionDisabled) {
                                    val lensOverlayMod = if (isDropletLensActive) {
                                        Modifier.drawBackdrop(
                                            backdrop = tabsBackdrop,
                                            shape = { bottomSliderShape },
                                            effects = {
                                                val p = dragAnim.pressProgress
                                                if (p > 0.015f) {
                                                    lens(
                                                        10f.dp.toPx() * p,
                                                        14f.dp.toPx() * p,
                                                        chromaticAberration = true
                                                    )
                                                }
                                            },
                                            highlight = {
                                                val p = dragAnim.pressProgress
                                                if (p > 0.015f) Highlight.Default.copy(alpha = p) else null
                                            },
                                            shadow = {
                                                val p = dragAnim.pressProgress
                                                if (p > 0.015f) {
                                                    // 恒定阴影半径 + 仅动画 alpha，复用单一离屏阴影 RT，杜绝按压期暴涨 Scratch RenderTarget
                                                    Shadow(
                                                        radius = 8.dp,
                                                        color = if (palette.isDark) Color.Black.copy(alpha = 0.30f * p) else Color(0xFF0F172A).copy(alpha = 0.14f * p)
                                                    )
                                                } else {
                                                    null
                                                }
                                            },
                                            innerShadow = {
                                                val p = dragAnim.pressProgress
                                                if (p > 0.015f) {
                                                    InnerShadow(
                                                        radius = 7.dp,
                                                        color = Color.White.copy(alpha = if (palette.isDark) 0.24f else 0.56f),
                                                        alpha = p
                                                    )
                                                } else {
                                                    null
                                                }
                                            },
                                            layerBlock = {
                                                alpha = dragAnim.pressProgress
                                                scaleX = dragAnim.scaleX
                                                scaleY = dragAnim.scaleY
                                                val v = (dragAnim.velocity / 10f).coerceIn(-0.22f, 0.22f)
                                                scaleX /= 1f - (v * 0.72f).coerceIn(-0.18f, 0.18f)
                                                scaleY *= 1f - (v * 0.26f).coerceIn(-0.10f, 0.10f)
                                            },
                                            onDrawSurface = {
                                                val p = dragAnim.pressProgress
                                                if (p > 0.015f) {
                                                    drawRect(
                                                        color = if (palette.isDark) Color.White.copy(alpha = 0.06f * p) else Color.White.copy(alpha = 0.14f * p)
                                                    )
                                                }
                                            }
                                        )
                                    } else {
                                        Modifier
                                    }

                                    Box(
                                        modifier = Modifier
                                            .graphicsLayer {
                                                val livePos = if (navHoldingThumb || navSettlingTarget != null || dragAnim.isUserDragging) {
                                                    dragAnim.value
                                                } else {
                                                    pagerProgressProvider()
                                                }
                                                translationX = livePos * tabWidthPx
                                            }
                                            .width(tabWidthDp)
                                            .height(50.dp)
                                            .then(lensOverlayMod)
                                    )
                                }

                                // Layer 5：固定全宽统一手势采集层（永不随滑块移动漂移，点击与按住拖动任意 Tab 100% 精准切换）
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .then(
                                            dragAnim.dragModifier(
                                                consumeHorizontalDrag = true,
                                                allowVerticalPassThrough = false,
                                                onGestureCancel = {
                                                    navHoldingThumb = false
                                                    val wasDrag = navDragState.didDragMove
                                                    navDragState.didDragMove = false
                                                    val targetSlot = if (wasDrag && currentTabWidthPx > 1f) {
                                                        (navDragState.currentX / currentTabWidthPx).toInt().coerceIn(0, tabCount - 1)
                                                    } else {
                                                        LuminaTab.entries.indexOf(currentActiveTab).coerceAtLeast(0)
                                                    }
                                                    val targetTab = LuminaTab.entries[targetSlot]
                                                    navSettlingTarget = targetSlot
                                                    currentOnScrubEnd(targetTab)
                                                    dragAnim.animateToValue(targetSlot.toFloat(), animatePressBloom = false)
                                                }
                                            )
                                        )
                                )
                            }
                        }
                    }
                } else if (navVisibleProgress > 0.01f) {
                    val railSliderShape = remember(config.cornerRadiusStyle) {
                        luminaShape((glassCornerRadius(GlassTier.CHROME, config.cornerRadiusStyle) - 7.dp).coerceAtLeast(6.dp))
                    }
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
                            .graphicsLayer {
                                alpha = navVisibleProgress
                                translationX = -(1f - navVisibleProgress) * 96.dp.toPx()
                            }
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
                                isDark = palette.isDark,
                                modifier = Modifier.size(36.dp)
                            )

                            val railItemH = 56.dp
                            val railGap = 10.dp
                            val activeIdx = LuminaTab.entries.indexOf(activeTab).coerceAtLeast(0)
                            val targetY = (railItemH + railGap) * activeIdx
                            val railGlaze = remember(palette.accent, palette.textPrimary, palette.isDark, palette.surface, config) {
                                AccentGlazeTokens.navigation(
                                    accent = palette.accent,
                                    textPrimary = palette.textPrimary,
                                    isDark = palette.isDark,
                                    config = config,
                                    surfaceColor = palette.surface
                                )
                            }
                            val railColorSpec = LuminaMotion.colorSpec(140, config)
                            Box(modifier = Modifier.width(52.dp)) {
                                // Q 弹纵向滑块指示器（实时联动 HorizontalPager 连续进度 + 0 重组 offset）
                                Box(
                                    modifier = Modifier
                                        .graphicsLayer {
                                            val stepPx = (railItemH + railGap).toPx()
                                            val livePos = pagerProgressProvider()
                                            translationY = livePos * stepPx
                                            if (!motionDisabled && size.height > 1f) {
                                                val deltaPx = kotlin.math.abs(livePos * stepPx - targetY.toPx())
                                                if (deltaPx > 0.5f) {
                                                    val stretch = (deltaPx / (size.height * 1.4f)).coerceIn(0f, 1f)
                                                    scaleY = 1f + 0.08f * stretch
                                                    scaleX = 1f - 0.04f * stretch
                                                }
                                            }
                                        }
                                        .width(52.dp)
                                        .height(railItemH)
                                        .then(
                                            if (railGlaze.shadowElevation > 0.dp) {
                                                Modifier.shadow(
                                                    elevation = railGlaze.shadowElevation,
                                                    shape = railSliderShape,
                                                    clip = false,
                                                    ambientColor = railGlaze.ambientShadowColor,
                                                    spotColor = railGlaze.spotShadowColor
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clip(railSliderShape)
                                        .background(railGlaze.fillBrush, railSliderShape)
                                        .background(railGlaze.specularBrush, railSliderShape)
                                        .border(0.65.dp, railGlaze.borderBrush, railSliderShape)
                                )
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(railGap)
                                ) {
                                    LuminaTab.entries.forEach { tab ->
                                        val selected = tab == activeTab
                                        val railTint by animateColorAsState(
                                            targetValue = if (selected) railGlaze.contentColor else palette.textSecondary,
                                            animationSpec = railColorSpec,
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
                overlay()
            }
        }
    }
}

@Composable
private fun LuminaGeometricLogoBadge(
    accentColor: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val badgeShape = remember { luminaShape(11.dp) }
    val topHighlightBrush = remember(isDark) {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (isDark) 0.22f else 0.56f),
            0.55f to Color.Transparent
        )
    }
    val rimBorderBrush = remember(accentColor, isDark) {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (isDark) 0.42f else 0.88f),
            1f to accentColor.copy(alpha = if (isDark) 0.34f else 0.22f)
        )
    }
    Box(
        modifier = modifier
            .clip(badgeShape)
            .background(accentColor.copy(alpha = if (isDark) 0.20f else 0.14f))
            .background(topHighlightBrush)
            .border(0.75.dp, rimBorderBrush, badgeShape),
        contentAlignment = Alignment.Center
    ) {
        Spacer(
            modifier = Modifier
                .size(20.dp)
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val corner = CornerRadius(3f, 3f)
                    val rectStroke = Stroke(width = 2.2f)
                    val ribbonStroke = Stroke(width = 1.8f, cap = StrokeCap.Round)
                    val leftTopLeft = Offset(w * 0.12f, h * 0.14f)
                    val rightTopLeft = Offset(w * 0.52f, h * 0.14f)
                    val pageSize = Size(w * 0.36f, h * 0.72f)
                    val ribbonPath = Path().apply {
                        moveTo(w * 0.64f, h * 0.14f)
                        lineTo(w * 0.64f, h * 0.44f)
                        lineTo(w * 0.70f, h * 0.37f)
                        lineTo(w * 0.76f, h * 0.44f)
                        lineTo(w * 0.76f, h * 0.14f)
                    }
                    onDrawBehind {
                        drawRoundRect(
                            color = accentColor,
                            topLeft = leftTopLeft,
                            size = pageSize,
                            cornerRadius = corner,
                            style = rectStroke
                        )
                        drawRoundRect(
                            color = accentColor.copy(alpha = 0.65f),
                            topLeft = rightTopLeft,
                            size = pageSize,
                            cornerRadius = corner,
                            style = rectStroke
                        )
                        drawPath(ribbonPath, color = accentColor, style = ribbonStroke)
                    }
                }
        )
    }
}
