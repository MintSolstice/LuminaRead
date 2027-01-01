package com.luminaread.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import kotlinx.coroutines.flow.first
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import com.luminaread.app.ui.glass.luminaPressable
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
import androidx.compose.ui.layout.onPlaced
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
import com.luminaread.app.ui.glass.LocalTabRootCoordinates
import com.luminaread.app.ui.glass.LocalTabToken
import com.luminaread.app.ui.glass.TabRootCoordinatesHolder
import com.luminaread.app.ui.glass.rememberLiquidGlassBreathShiftProvider
import com.luminaread.app.ui.glass.warmupSharedGlassShaders
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.snapshotFlow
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
    @Volatile
    private var interceptStylusPageKeys: Boolean = false

    private val pendingOpenUri = mutableStateOf<Uri?>(null)
    private val pendingOAuthDone = mutableStateOf(false)
    private val pendingSourceImportUrl = mutableStateOf<String?>(null)
    private val pendingWebArticleUrl = mutableStateOf<String?>(null)
    private val pendingOpenUpdateDialog = mutableStateOf(false)
    private val pendingTtsBookId = mutableStateOf<String?>(null)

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
    private var lastStatusBarToggleMs: Long = 0L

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

            val activeTabState = rememberSaveable { mutableStateOf(LuminaTab.SHELF) }
            val activeTabProvider: () -> LuminaTab = remember(activeTabState) { { activeTabState.value } }
            // v3.3.0 单时钟同步切页触发器（点击底栏/返回键/外部跳转同一帧原子锁定起终点，0 帧延迟、0 闪屏）
            var externalTabNavHandler by remember { mutableStateOf<((LuminaTab) -> Unit)?>(null) }
            val visitedTabs = remember { androidx.compose.runtime.mutableStateListOf(LuminaTab.SHELF) }
            var prewarmTab by remember { mutableStateOf<LuminaTab?>(null) }
            var savedSettingsCategoryName by rememberSaveable { mutableStateOf("APPEARANCE") }
            val settingsScrollMap = remember { mutableMapOf<String, Pair<Int, Int>>() }
            val navigateToTab: (LuminaTab) -> Unit = { target ->
                if (target !in visitedTabs) visitedTabs.add(target)
                val handler = externalTabNavHandler
                if (handler != null) {
                    handler(target)
                } else if (target != activeTabState.value) {
                    activeTabState.value = target
                }
            }
            val navigateToTabClearingStack: (LuminaTab) -> Unit = { target ->
                if (target !in visitedTabs) visitedTabs.add(target)
                val handler = externalTabNavHandler
                if (handler != null) {
                    handler(target)
                } else {
                    activeTabState.value = target
                }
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
            val ttsNotifBookId by pendingTtsBookId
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
            LaunchedEffect(ttsNotifBookId) {
                val targetId = ttsNotifBookId ?: return@LaunchedEffect
                pendingTtsBookId.value = null
                openingBookId = targetId
            }
            LaunchedEffect(openUpdateRequested, availableRelease) {
                if (openUpdateRequested) {
                    if (availableRelease != null) {
                        pendingOpenUpdateDialog.value = false
                        showUpdateDialog = true
                    } else {
                        // 冷启动通知栏拉起时先主动检测一次，避免 availableRelease 尚未就绪就吞掉弹窗意图
                        val cfg = app.container.readerPreferences.getSnapshot().globalConfig
                        val res = services.appUpdateManager.checkLatestRelease(
                            lastCheckedAt = cfg.updateLastCheckedAt,
                            ignoredVersion = "",
                            useMirrorFallback = cfg.updateUseMirrorFallback,
                            force = true,
                            respectCooldown = false
                        )
                        pendingOpenUpdateDialog.value = false
                        if (res is UpdateCheckResult.UpdateAvailable) {
                            availableRelease = res.release
                            showUpdateDialog = true
                        } else {
                            navigateToTab(LuminaTab.SETTINGS)
                            savedSettingsCategoryName = "SYSTEM"
                        }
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

            // 行业标准平级主 Tab 返回：任意非书架 Tab 按返回一步直回首页书架，在书架再按返回直接退出桌面（隔离独立作用域，切 Tab 不触发根树重组）
            MainTabBackHandler(
                enabledProvider = { openingBookId == null && !showNotesHub && activeTabState.value != LuminaTab.SHELF },
                onBack = { navigateToTab(LuminaTab.SHELF) }
            )

            // 书架首帧稳定后静默预热共享 AGSL 着色器、本地 Tab 与首帧 DisplayList/卡片基准锚点，零额外联网请求，消除首次切入冷卡顿与光束退化
            LaunchedEffect(prefState.globalConfig.eInkFastMode) {
                if (prefState.globalConfig.eInkFastMode) return@LaunchedEffect
                delay(180L)
                withFrameNanos {}
                warmupSharedGlassShaders()
                // 仅静默预热纯本地轻量 Tab（STATS / SETTINGS），严格保持 SOURCE 按首次切入懒加载，守住冷启动零 OnlineBookService / 零网络请求防线
                val tabsToPrewarm = listOf(
                    LuminaTab.STATS to 300L,
                    LuminaTab.SETTINGS to 220L
                )
                for ((tab, waitMs) in tabsToPrewarm) {
                    delay(waitMs)
                    withFrameNanos {}
                    if (openingBookId == null) {
                        if (tab !in visitedTabs) visitedTabs.add(tab)
                        if (activeTabState.value != tab) {
                            prewarmTab = tab
                            withFrameNanos {}
                            withFrameNanos {}
                            prewarmTab = null
                        }
                    }
                }
                // v3.3.0 启动尾帧静默预热当前选中阅读字体与纸纹 Shader，点书秒开 0 首帧解码卡顿
                delay(240L)
                val warmCfg = prefState.globalConfig
                val warmDark = ReaderThemes.resolve(warmCfg).isDark
                com.luminaread.app.ui.theme.FontCatalog.warmUpSelectedFontAsync(
                    context = this@MainActivity,
                    selectedFontId = warmCfg.fontId,
                    customFonts = prefState.customFonts,
                    fontWeight = warmCfg.fontWeight
                )
                withContext(Dispatchers.IO) {
                    com.luminaread.app.core.reader.PaperTextureHelper.warmUpPaperTexture(
                        textureType = warmCfg.paperTexture,
                        isDark = warmDark
                    )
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
            val breathPauseBridge = remember {
                object {
                    var provider: () -> Boolean = { false }
                }
            }
            val breathShiftProvider = rememberLiquidGlassBreathShiftProvider(
                enabled = breathShiftActive,
                pausedProvider = { breathPauseBridge.provider() }
            )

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

                        // 启动静默清理超 7 天且无书签/高亮/AI记录的临时试读书（同步清理磁盘与封面防孤儿堆积），检查新版与自动同步
                        var lastAutoSyncUptimeMs by remember { mutableStateOf(0L) }
                        LaunchedEffect(Unit) {
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000L
                                    val staleIds = app.container.database.bookDao().getStalePreviewBookIds(cutoff)
                                    val coversDir = java.io.File(filesDir, "covers")
                                    staleIds.forEach { staleId ->
                                        runCatching { services.epubParser.deleteBookFiles(staleId) }
                                        runCatching { java.io.File(cacheDir, "comic_pages/$staleId").deleteRecursively() }
                                        if (coversDir.isDirectory) {
                                            coversDir.listFiles()?.filter { it.name.startsWith("${staleId}_") }?.forEach { it.delete() }
                                        }
                                    }
                                    app.container.database.bookDao().deleteStalePreviewBooks(cutoff)
                                }
                            }
                            val cfg = app.container.readerPreferences.getSnapshot().globalConfig
                            if (cfg.syncAutoEnabled && SyncProviderType.parse(cfg.syncProvider) != SyncProviderType.NONE) {
                                lastAutoSyncUptimeMs = android.os.SystemClock.uptimeMillis()
                                scope.launch {
                                    services.syncEngine.syncNow(activeBookId = null, silent = true)
                                }
                            }
                            if (cfg.updateAutoCheckOnLaunch) {
                                val res = services.appUpdateManager.checkLatestRelease(
                                    lastCheckedAt = cfg.updateLastCheckedAt,
                                    ignoredVersion = cfg.updateIgnoredVersion,
                                    useMirrorFallback = cfg.updateUseMirrorFallback,
                                    force = false,
                                    respectCooldown = false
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
                        }

                        // 切回前台 (ON_RESUME) 12 秒冷却自动拉取云端最新进度（阅读中走轻量进度快车道，书架走全量差分）
                        val mainLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                        val latestOpeningBookId by androidx.compose.runtime.rememberUpdatedState(openingBookId)
                        androidx.compose.runtime.DisposableEffect(mainLifecycleOwner) {
                            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                                    val nowUp = android.os.SystemClock.uptimeMillis()
                                    if (nowUp - lastAutoSyncUptimeMs < 12_000L) return@LifecycleEventObserver
                                    scope.launch {
                                        val cfg = app.container.readerPreferences.getSnapshot().globalConfig
                                        if (cfg.syncAutoEnabled && SyncProviderType.parse(cfg.syncProvider) != SyncProviderType.NONE) {
                                            lastAutoSyncUptimeMs = android.os.SystemClock.uptimeMillis()
                                            if (latestOpeningBookId != null) {
                                                services.syncEngine.syncProgressFast(activeBookId = latestOpeningBookId, silent = true)
                                            } else {
                                                services.syncEngine.syncNow(activeBookId = null, silent = true)
                                            }
                                        }
                                    }
                                }
                            }
                            mainLifecycleOwner.lifecycle.addObserver(observer)
                            onDispose { mainLifecycleOwner.lifecycle.removeObserver(observer) }
                        }

                        // 进书阅读时立即走轻量快速进度通道（仅 2~4 请求、绝不被书架启动 10 秒冷却拦住）；回书架维持 10 秒冷却防频刷
                        LaunchedEffect(openingBookId) {
                            val nowUp = android.os.SystemClock.uptimeMillis()
                            val cfg = app.container.readerPreferences.getSnapshot().globalConfig
                            if (!cfg.syncAutoEnabled || SyncProviderType.parse(cfg.syncProvider) == SyncProviderType.NONE) {
                                return@LaunchedEffect
                            }
                            if (openingBookId != null) {
                                lastAutoSyncUptimeMs = nowUp
                                services.syncEngine.syncProgressFast(activeBookId = openingBookId, silent = true)
                            } else if (nowUp - lastAutoSyncUptimeMs >= 10_000L) {
                                lastAutoSyncUptimeMs = nowUp
                                services.syncEngine.syncNow(activeBookId = null, silent = true)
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
                                        interceptStylusPageKeys = false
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
                                                interceptStylusPageKeys = false
                                                readerOverlayVisible = false
                                                openingBookId = null
                                            },
                                            onShowMessage = showMessage,
                                            onVolumeTurnEnabledChanged = { enabled ->
                                                interceptVolumeKeys = enabled
                                                interceptStylusPageKeys = effectiveConfig.stylusSideKeyTurnPage && openingBookId != null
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
                                        ReaderScreen(
                                            bookId = bookId,
                                            viewModel = readerVm,
                                            volumeKeyEvents = volumeKeyEvents,
                                            onBack = {
                                                interceptVolumeKeys = false
                                                interceptStylusPageKeys = false
                                                readerOverlayVisible = false
                                                openingBookId = null
                                            },
                                            onShowMessage = showMessage,
                                            onVolumeTurnEnabledChanged = { enabled ->
                                                interceptVolumeKeys = enabled
                                            },
                                            onStylusKeyTurnEnabledChanged = { enabled ->
                                                interceptStylusPageKeys = enabled
                                            },
                                            onOverlayVisibilityChanged = { visible ->
                                                readerOverlayVisible = visible
                                            },
                                            onSwitchBook = { targetId ->
                                                if (targetId != bookId) {
                                                    readerOverlayVisible = false
                                                    openingBookId = targetId
                                                }
                                            },
                                            externalJumpTarget = pendingNoteJump,
                                            onExternalJumpConsumed = { pendingNoteJump = null }
                                        )
                                    } else {
                                        Box(modifier = Modifier.fillMaxSize().background(palette.background))
                                    }
                                } else {
                                    var shelfSheetOpen by remember { mutableStateOf(false) }
                                    var sourceSheetOpen by remember { mutableStateOf(false) }
                                    val hideBottomBar by remember {
                                        derivedStateOf {
                                            val curTab = activeTabState.value
                                            // 平板宽屏右侧打开书源找源/全书笔记侧卡时，毫不遮挡左侧主 Rail，保持左侧 Rail 稳定不闪隐
                                            if (!layout.isCompact) {
                                                curTab == LuminaTab.SHELF && shelfSheetOpen
                                            } else {
                                                (curTab == LuminaTab.SHELF && shelfSheetOpen) ||
                                                    (curTab == LuminaTab.SOURCE && sourceSheetOpen) ||
                                                    showNotesHub
                                            }
                                        }
                                    }
                                    val tabMotionDisabled = LuminaMotion.isMotionDisabled(effectiveConfig)
                                    val maxTabIdx = LuminaTab.entries.lastIndex
                                    // v3.4.1 单一权威零重组同步状态机：
                                    // 1. activeTabState 脱离顶层直接读取，点击底栏第 0 帧 0 主壳重组；
                                    // 2. settledActiveTab 在滑屏落定后更新 LocalIsActiveTab，滑屏全程 0 页面重组；
                                    // 3. 底栏滑块、悬浮顶栏与正文 100% 绑定同一时钟源，且底栏单击水滴放大折射完整保留。
                                    val initialTabSnapshot = remember { activeTabState.value }
                                    var settledActiveTab by remember { mutableStateOf(initialTabSnapshot) }
                                    val scrubPosition = remember { androidx.compose.runtime.mutableFloatStateOf(-1f) }
                                    val directSlideAnim = remember { Animatable(1f) }
                                    var slideFromIdx by remember { mutableIntStateOf(initialTabSnapshot.ordinal) }
                                    var slideToIdx by remember { mutableIntStateOf(initialTabSnapshot.ordinal) }
                                    var slideDir by remember { mutableIntStateOf(1) }
                                    var pendingStartProgress by remember { mutableStateOf<Float?>(null) }
                                    var activeSlideJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
                                    var isFingerDragging by remember { mutableStateOf(false) }
                                    var fingerBaseIdx by remember { mutableIntStateOf(initialTabSnapshot.ordinal) }
                                    var fingerDragFraction by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
                                    val currentConfigRef by androidx.compose.runtime.rememberUpdatedState(effectiveConfig)
                                    val currentMotionDisabledRef by androidx.compose.runtime.rememberUpdatedState(tabMotionDisabled)

                                    fun launchDirectSlideSync(
                                        from: Int,
                                        to: Int,
                                        dir: Int,
                                        startProgress: Float,
                                        initialVelocity: Float = 0f,
                                        targetTab: LuminaTab
                                    ) {
                                        activeSlideJob?.cancel()
                                        if (targetTab !in visitedTabs) visitedTabs.add(targetTab)
                                        val clampedStart = startProgress.coerceIn(0f, 1f)
                                        isFingerDragging = false
                                        fingerDragFraction = 0f
                                        scrubPosition.floatValue = -1f
                                        activeTabState.value = targetTab

                                        if (currentMotionDisabledRef || from == to || clampedStart >= 0.999f) {
                                            slideFromIdx = to
                                            slideToIdx = to
                                            slideDir = if (dir >= 0) 1 else -1
                                            pendingStartProgress = null
                                            settledActiveTab = targetTab
                                            activeSlideJob = scope.launch {
                                                directSlideAnim.snapTo(1f)
                                            }
                                            return
                                        }

                                        // 同步原子锁定起终点与起始进度，第 0 帧即旧页稳在 x=0、新页紧贴侧边待命，0 帧闪屏
                                        slideFromIdx = from
                                        slideToIdx = to
                                        slideDir = if (dir >= 0) 1 else -1
                                        pendingStartProgress = clampedStart
                                        activeSlideJob = scope.launch {
                                            try {
                                                directSlideAnim.snapTo(clampedStart)
                                                pendingStartProgress = null
                                                directSlideAnim.animateTo(
                                                    targetValue = 1f,
                                                    initialVelocity = initialVelocity,
                                                    animationSpec = LuminaMotion.fluidPageSpring(
                                                        config = currentConfigRef,
                                                        stiffnessBase = LuminaMotion.MAIN_TAB_SLIDE_STIFFNESS,
                                                        dampingRatio = LuminaMotion.MAIN_TAB_SLIDE_DAMPING,
                                                        visibilityThreshold = LuminaMotion.MAIN_TAB_VISIBILITY_THRESHOLD
                                                    )
                                                )
                                                slideFromIdx = to
                                                slideToIdx = to
                                                directSlideAnim.snapTo(1f)
                                                settledActiveTab = targetTab
                                            } catch (_: kotlinx.coroutines.CancellationException) {
                                                // 被新一轮连点或手势平稳接管，保持现状零闪烁
                                            }
                                        }
                                    }

                                    val startProgrammaticTabSlide: (LuminaTab) -> Unit = { target ->
                                        val targetIdx = target.ordinal
                                        val curVisual = computeDirectTabTransitionVisual(
                                            scrubPos = scrubPosition.floatValue,
                                            isFingerDragging = isFingerDragging,
                                            fingerBaseIdx = fingerBaseIdx,
                                            fingerDragFraction = fingerDragFraction,
                                            slideFromIdx = slideFromIdx,
                                            slideToIdx = slideToIdx,
                                            slideProgress = pendingStartProgress ?: directSlideAnim.value,
                                            slideDir = slideDir,
                                            maxPage = maxTabIdx
                                        )
                                        if (curVisual.isTransitioning && curVisual.fromIdx != curVisual.toIdx) {
                                            when {
                                                targetIdx == curVisual.toIdx -> {
                                                    // 正在滑向同一目标页：不重来，顺势继续滑完
                                                    activeTabState.value = target
                                                }
                                                targetIdx == curVisual.fromIdx -> {
                                                    // 连点反向退回原页：从当前进度 1-p 无缝倒回，绝不闪跳
                                                    launchDirectSlideSync(
                                                        from = curVisual.toIdx,
                                                        to = curVisual.fromIdx,
                                                        dir = -curVisual.direction,
                                                        startProgress = 1f - curVisual.progress,
                                                        targetTab = target
                                                    )
                                                }
                                                else -> {
                                                    val dominant = if (curVisual.progress >= 0.5f) curVisual.toIdx else curVisual.fromIdx
                                                    launchDirectSlideSync(
                                                        from = dominant,
                                                        to = targetIdx,
                                                        dir = if (targetIdx >= dominant) 1 else -1,
                                                        startProgress = 0f,
                                                        targetTab = target
                                                    )
                                                }
                                            }
                                        } else {
                                            val fromIdx = curVisual.toIdx.coerceIn(0, maxTabIdx)
                                            if (fromIdx != targetIdx) {
                                                launchDirectSlideSync(
                                                    from = fromIdx,
                                                    to = targetIdx,
                                                    dir = if (targetIdx >= fromIdx) 1 else -1,
                                                    startProgress = 0f,
                                                    targetTab = target
                                                )
                                            } else {
                                                activeTabState.value = target
                                                settledActiveTab = target
                                            }
                                        }
                                    }

                                    androidx.compose.runtime.DisposableEffect(startProgrammaticTabSlide) {
                                        externalTabNavHandler = startProgrammaticTabSlide
                                        onDispose {
                                            if (externalTabNavHandler === startProgrammaticTabSlide) {
                                                externalTabNavHandler = null
                                            }
                                        }
                                    }

                                    // 仅在阅读器返回主页或外部状态同步导致 settledActiveTab 落后且当前无动画时自愈对齐（用 snapshotFlow 避免外层重组）
                                    LaunchedEffect(activeTabState) {
                                        snapshotFlow { activeTabState.value }
                                            .distinctUntilChanged()
                                            .collect { curTab ->
                                                if (activeSlideJob?.isActive != true && !isFingerDragging && scrubPosition.floatValue < 0f) {
                                                    slideFromIdx = curTab.ordinal
                                                    slideToIdx = curTab.ordinal
                                                    pendingStartProgress = null
                                                    directSlideAnim.snapTo(1f)
                                                    settledActiveTab = curTab
                                                }
                                            }
                                    }

                                    val transitionVisualProvider: () -> MainTabTransitionVisual = remember {
                                        {
                                            computeDirectTabTransitionVisual(
                                                scrubPos = scrubPosition.floatValue,
                                                isFingerDragging = isFingerDragging,
                                                fingerBaseIdx = fingerBaseIdx,
                                                fingerDragFraction = fingerDragFraction,
                                                slideFromIdx = slideFromIdx,
                                                slideToIdx = slideToIdx,
                                                slideProgress = pendingStartProgress ?: directSlideAnim.value,
                                                slideDir = slideDir,
                                                maxPage = maxTabIdx
                                            )
                                        }
                                    }
                                    val pagerProgressProvider: () -> Float = remember {
                                        {
                                            val v = transitionVisualProvider()
                                            if (v.isTransitioning) {
                                                (v.fromIdx + (v.toIdx - v.fromIdx) * v.progress).coerceIn(0f, maxTabIdx.toFloat())
                                            } else {
                                                v.toIdx.toFloat().coerceIn(0f, maxTabIdx.toFloat())
                                            }
                                        }
                                    }
                                    val isPagerScrollingProvider: () -> Boolean = remember {
                                        {
                                            isFingerDragging || scrubPosition.floatValue >= 0f || transitionVisualProvider().isTransitioning
                                        }
                                    }
                                    androidx.compose.runtime.DisposableEffect(isPagerScrollingProvider) {
                                        breathPauseBridge.provider = isPagerScrollingProvider
                                        onDispose {
                                            breathPauseBridge.provider = { false }
                                        }
                                    }
                                    val swipeShiftProvider: () -> Float = remember(tabMotionDisabled) {
                                        {
                                            if (tabMotionDisabled) {
                                                0f
                                            } else {
                                                val v = transitionVisualProvider()
                                                if (v.isTransitioning) {
                                                    (v.direction * kotlin.math.sin(v.progress * kotlin.math.PI).toFloat() * 0.12f)
                                                        .coerceIn(-0.15f, 0.15f)
                                                } else {
                                                    0f
                                                }
                                            }
                                        }
                                    }
                                    CompositionLocalProvider(LocalGlassSwipeShift provides swipeShiftProvider) {
                                    MainAdaptiveGlassShell(
                                        isCompact = layout.isCompact,
                                        activeTabProvider = activeTabProvider,
                                        pagerProgressProvider = pagerProgressProvider,
                                        transitionVisualProvider = transitionVisualProvider,
                                        isPagerScrollingProvider = isPagerScrollingProvider,
                                        onSelectTab = startProgrammaticTabSlide,
                                        onScrubStart = {
                                            activeSlideJob?.cancel()
                                            pendingStartProgress = null
                                        },
                                        onScrubFraction = { pos ->
                                            val clamped = pos.coerceIn(0f, maxTabIdx.toFloat())
                                            val l = kotlin.math.floor(clamped).toInt().coerceIn(0, maxTabIdx)
                                            val r = kotlin.math.ceil(clamped).toInt().coerceIn(0, maxTabIdx)
                                            val leftTab = LuminaTab.entries[l]
                                            val rightTab = LuminaTab.entries[r]
                                            if (leftTab !in visitedTabs) visitedTabs.add(leftTab)
                                            if (rightTab !in visitedTabs) visitedTabs.add(rightTab)
                                            scrubPosition.floatValue = clamped
                                        },
                                        onScrubEnd = { target ->
                                            val lastScrub = scrubPosition.floatValue
                                            scrubPosition.floatValue = -1f
                                            if (lastScrub >= 0f && !tabMotionDisabled) {
                                                val l = kotlin.math.floor(lastScrub).toInt().coerceIn(0, maxTabIdx)
                                                val r = kotlin.math.ceil(lastScrub).toInt().coerceIn(0, maxTabIdx)
                                                val frac = (lastScrub - l).coerceIn(0f, 1f)
                                                when {
                                                    target.ordinal == r && l != r -> {
                                                        launchDirectSlideSync(
                                                            from = l,
                                                            to = r,
                                                            dir = 1,
                                                            startProgress = frac,
                                                            targetTab = target
                                                        )
                                                    }
                                                    target.ordinal == l && l != r -> {
                                                        launchDirectSlideSync(
                                                            from = r,
                                                            to = l,
                                                            dir = -1,
                                                            startProgress = 1f - frac,
                                                            targetTab = target
                                                        )
                                                    }
                                                    else -> {
                                                        launchDirectSlideSync(
                                                            from = target.ordinal,
                                                            to = target.ordinal,
                                                            dir = 1,
                                                            startProgress = 1f,
                                                            targetTab = target
                                                        )
                                                    }
                                                }
                                            } else {
                                                startProgrammaticTabSlide(target)
                                            }
                                        },
                                        hasAppUpdate = availableRelease != null,
                                        hideBottomBar = hideBottomBar,
                                        overlay = {
                                            // 全局后台迷你听书液态玻璃浮条（退回书架/书城/统计仍可随时控制播放与一键直跳回正在听的书）
                                            GlobalMiniTtsBar(
                                                ttsManager = services.ttsManager,
                                                config = effectiveConfig,
                                                isCompact = layout.isCompact,
                                                hideBottomBar = hideBottomBar,
                                                onOpenBook = { targetId -> openingBookId = targetId },
                                                modifier = Modifier.align(Alignment.BottomCenter)
                                            )
                                            NotesHubSheet(
                                                visible = showNotesHub,
                                                customFonts = prefState.customFonts,
                                                onJumpToNote = { entry ->
                                                    showNotesHub = false
                                                    scope.launch {
                                                        val targetChapter = entry.highlight.chapterIndex.coerceAtLeast(0)
                                                        val targetOffset = entry.highlight.startOffset.coerceAtLeast(0)
                                                        val book = withContext(Dispatchers.IO) {
                                                            app.container.database.bookDao().getById(entry.highlight.bookId)
                                                        }
                                                        if (book == null) {
                                                            showMessage("该书摘对应的书籍已不存在")
                                                        } else {
                                                            // 绝不在进书前覆写原进度：把原进度留给阅读器自动生成「跳回原进度」胶囊
                                                            pendingNoteJump = Triple(book.bookId, targetChapter, targetOffset)
                                                            openingBookId = book.bookId
                                                        }
                                                    }
                                                },
                                                onJumpToBookmark = { bookIdTarget, chIdx, charOff ->
                                                    showNotesHub = false
                                                    scope.launch {
                                                        val book = withContext(Dispatchers.IO) {
                                                            app.container.database.bookDao().getById(bookIdTarget)
                                                        }
                                                        if (book == null) {
                                                            showMessage("该书签对应的书籍已不存在")
                                                        } else {
                                                            pendingNoteJump = Triple(book.bookId, chIdx.coerceAtLeast(0), charOff.coerceAtLeast(0))
                                                            openingBookId = book.bookId
                                                        }
                                                    }
                                                },
                                                onShowMessage = showMessage,
                                                onDismiss = { showNotesHub = false }
                                            )
                                        }
                                    ) {
                                        // 方案 A：零中转直连 1 格同款滑动容器（LuminaDirectSlideTabHost）
                                        // 1. 4 个主 Tab 预热常驻保活，静息态仅绘制当前页（0 离屏层、0 非可见页 GPU 绘制）；
                                        // 2. 手机端水平推拉 + 正文横滑切页；平板宽屏与左侧纵栏 1:1 同向纵向推拉，关闭正文横滑防误切；
                                        // 3. 完整支持手机底栏与平板侧栏按住水滴跟手预览切换。
                                        val userSwipeEnabled = layout.isCompact && !hideBottomBar && openingBookId == null
                                        val swipeDensity = LocalDensity.current
                                        val flingVelThresholdPx = remember(swipeDensity) { with(swipeDensity) { 360.dp.toPx() } }
                                        var hostWidthPx by remember { mutableIntStateOf(1) }

                                        LuminaDirectSlideTabHost(
                                            visitedTabs = visitedTabs,
                                            activeTabProvider = activeTabProvider,
                                            transitionVisualProvider = transitionVisualProvider,
                                            prewarmTab = prewarmTab,
                                            verticalAxis = !layout.isCompact,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .onSizeChanged { sz ->
                                                    if (sz.width > 0) hostWidthPx = sz.width
                                                }
                                                .pointerInput(userSwipeEnabled, tabMotionDisabled) {
                                                    if (!userSwipeEnabled) return@pointerInput
                                                    val slop = viewConfiguration.touchSlop
                                                    awaitEachGesture {
                                                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
                                                        var totalDx = 0f
                                                        var totalDy = 0f
                                                        var lockedHorizontal = false
                                                        var yieldedToVertical = false
                                                        var velocityTracker: VelocityTracker? = null
                                                        var baseIdx = activeTabState.value.ordinal

                                                        while (true) {
                                                            val event = awaitPointerEvent(PointerEventPass.Main)
                                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                            if (!change.pressed) {
                                                                break
                                                            }
                                                            if (change.isConsumed && !lockedHorizontal) {
                                                                // 尊重子级横滑组件（续读卡 HorizontalPager、滑块、横向筛选胶囊）
                                                                yieldedToVertical = true
                                                                break
                                                            }
                                                            val delta = change.positionChange()
                                                            totalDx += delta.x
                                                            totalDy += delta.y

                                                            if (!lockedHorizontal) {
                                                                if (kotlin.math.abs(totalDy) > slop && kotlin.math.abs(totalDy) >= kotlin.math.abs(totalDx)) {
                                                                    yieldedToVertical = true
                                                                    break
                                                                }
                                                                if (kotlin.math.abs(totalDx) > slop * 1.15f && kotlin.math.abs(totalDx) > kotlin.math.abs(totalDy) * 1.25f) {
                                                                    lockedHorizontal = true
                                                                    velocityTracker = VelocityTracker()
                                                                    activeSlideJob?.cancel()
                                                                    pendingStartProgress = null
                                                                    baseIdx = activeTabState.value.ordinal
                                                                    fingerBaseIdx = baseIdx
                                                                    fingerDragFraction = 0f
                                                                    isFingerDragging = true
                                                                    // 提前挂载邻页确保第 0 帧即就绪
                                                                    val leftNeighbor = (baseIdx - 1).coerceAtLeast(0)
                                                                    val rightNeighbor = (baseIdx + 1).coerceAtMost(maxTabIdx)
                                                                    if (LuminaTab.entries[leftNeighbor] !in visitedTabs) visitedTabs.add(LuminaTab.entries[leftNeighbor])
                                                                    if (LuminaTab.entries[rightNeighbor] !in visitedTabs) visitedTabs.add(LuminaTab.entries[rightNeighbor])
                                                                }
                                                            }

                                                            if (lockedHorizontal) {
                                                                change.consume()
                                                                velocityTracker?.addPosition(change.uptimeMillis, change.position)
                                                                val w = hostWidthPx.toFloat().coerceAtLeast(1f)
                                                                val rawFrac = (totalDx / w).coerceIn(-1f, 1f)
                                                                // 到达首尾边界施加优雅 0.16x 橡皮筋阻尼
                                                                fingerDragFraction = when {
                                                                    baseIdx == 0 && rawFrac > 0f -> rawFrac * 0.16f
                                                                    baseIdx == maxTabIdx && rawFrac < 0f -> rawFrac * 0.16f
                                                                    else -> rawFrac
                                                                }
                                                            }
                                                        }

                                                        if (lockedHorizontal && !yieldedToVertical) {
                                                            val velX = velocityTracker?.calculateVelocity()?.x ?: 0f
                                                            val frac = fingerDragFraction
                                                            val goingNext = frac < 0f
                                                            val targetNeighbor = if (goingNext) {
                                                                (baseIdx + 1).coerceAtMost(maxTabIdx)
                                                            } else {
                                                                (baseIdx - 1).coerceAtLeast(0)
                                                            }
                                                            val canAdvance = targetNeighbor != baseIdx
                                                            val progressAbs = kotlin.math.abs(frac).coerceIn(0f, 1f)
                                                            val shouldCommit = canAdvance && (
                                                                progressAbs >= 0.25f ||
                                                                    (goingNext && velX <= -flingVelThresholdPx) ||
                                                                    (!goingNext && velX >= flingVelThresholdPx)
                                                                )
                                                            val commitDir = if (goingNext) 1 else -1
                                                            val w = hostWidthPx.toFloat().coerceAtLeast(1f)
                                                            val normVel = (kotlin.math.abs(velX) / w).coerceIn(0f, 6f)

                                                            if (shouldCommit) {
                                                                val targetTab = LuminaTab.entries[targetNeighbor]
                                                                launchDirectSlideSync(
                                                                    from = baseIdx,
                                                                    to = targetNeighbor,
                                                                    dir = commitDir,
                                                                    startProgress = progressAbs,
                                                                    initialVelocity = normVel,
                                                                    targetTab = targetTab
                                                                )
                                                            } else if (canAdvance && progressAbs > 0.002f) {
                                                                // 丝滑回弹至当前页（同帧锁定 1-progressAbs，绝无 1 帧闪跳）
                                                                launchDirectSlideSync(
                                                                    from = targetNeighbor,
                                                                    to = baseIdx,
                                                                    dir = -commitDir,
                                                                    startProgress = 1f - progressAbs,
                                                                    targetTab = LuminaTab.entries[baseIdx]
                                                                )
                                                            } else {
                                                                launchDirectSlideSync(
                                                                    from = baseIdx,
                                                                    to = baseIdx,
                                                                    dir = 1,
                                                                    startProgress = 1f,
                                                                    targetTab = LuminaTab.entries[baseIdx]
                                                                )
                                                            }
                                                        } else if (isFingerDragging) {
                                                            isFingerDragging = false
                                                            fingerDragFraction = 0f
                                                        }
                                                    }
                                                }
                                        ) { tab ->
                                            // 仅在滑屏完全落定后切换 LocalIsActiveTab：滑屏 250ms 期间 0 页面重组、0 副作用抢主线程
                                            val isSettledSelected = tab == settledActiveTab
                                            Box(modifier = Modifier.fillMaxSize()) {
                                                CompositionLocalProvider(
                                                    LocalIsActiveTab provides isSettledSelected,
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
                                val failedState = (dlState as? UpdateDownloadState.Failed)
                                    ?.takeIf { it.release.tagName == releaseToPrompt.tagName }
                                val failedMsg = failedState?.message
                                val partialBytes = remember(releaseToPrompt, dlState) {
                                    failedState?.partialBytes?.takeIf { it > 0L }
                                        ?: services.appUpdateManager.findPartialBytes(releaseToPrompt)
                                }
                                val cachedApk = remember(releaseToPrompt, dlState) {
                                    readyApkFromState ?: services.appUpdateManager.findCachedApk(releaseToPrompt)
                                }
                                val fallbackDownloadUrl = remember(releaseToPrompt, effectiveConfig.updateUseMirrorFallback) {
                                    AppUpdateManager.buildPreferredBrowserDownloadUrl(
                                        release = releaseToPrompt,
                                        useMirrorFallback = effectiveConfig.updateUseMirrorFallback
                                    )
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
                                                    text = "${
                                                        AppUpdateManager.formatDetailedDownloadProgress(
                                                            downloadedBytes = dlState.downloadedBytes,
                                                            totalBytes = dlState.totalBytes,
                                                            percent = dlState.percent,
                                                            speedBytesPerSec = dlState.speedBytesPerSec,
                                                            resumedFromBytes = dlState.resumedFromBytes,
                                                            routeLabel = dlState.activeRouteLabel
                                                        )
                                                    } · 可切后台继续阅读",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.accent
                                                )
                                            } else if (cachedApk != null) {
                                                Text(
                                                    text = "安装包已下载并校验完整，点击即可直接安装",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.accent
                                                )
                                            } else if (failedMsg != null) {
                                                val semanticDanger = com.luminaread.app.ui.theme.rememberSemanticColors(palette).danger
                                                val partialHint = if (partialBytes >= 1024L * 1024L) {
                                                    String.format(
                                                        java.util.Locale.US,
                                                        "（已保留 %.1f MB 断点，点下方按钮直接续传）",
                                                        partialBytes / (1024f * 1024f)
                                                    )
                                                } else ""
                                                Text(
                                                    text = "下载暂停：$failedMsg$partialHint",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = semanticDanger
                                                )
                                            } else if (partialBytes >= 1024L * 1024L) {
                                                Text(
                                                    text = String.format(
                                                        java.util.Locale.US,
                                                        "检测到上次已下载 %.1f MB，将自动断点续传",
                                                        partialBytes / (1024f * 1024f)
                                                    ),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.accent
                                                )
                                            }
                                            if (cachedApk == null && fallbackDownloadUrl.isNotBlank()) {
                                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                    TextButton(
                                                        onClick = {
                                                            val cm = getSystemService(android.content.ClipboardManager::class.java)
                                                            cm?.setPrimaryClip(
                                                                android.content.ClipData.newPlainText(
                                                                    "LuminaRead APK",
                                                                    fallbackDownloadUrl
                                                                )
                                                            )
                                                            showMessage("已复制国内加速下载链接")
                                                        }
                                                    ) {
                                                        Text("复制加速链接", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                                    }
                                                    TextButton(
                                                        onClick = {
                                                            runCatching {
                                                                startActivity(
                                                                    Intent(Intent.ACTION_VIEW, Uri.parse(fallbackDownloadUrl))
                                                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                                )
                                                            }.onFailure {
                                                                showMessage("无法打开浏览器，请点击复制加速链接")
                                                            }
                                                        }
                                                    ) {
                                                        Text("浏览器下载", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                                    }
                                                }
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
                                                showMessage(
                                                    if (partialBytes >= 1024L * 1024L) "已从断点继续后台下载，通知栏可查看进度"
                                                    else "已转入后台下载，通知栏可查看进度"
                                                )
                                            }
                                        ) {
                                            Text(
                                                when {
                                                    isDownloadingThis -> "后台继续"
                                                    cachedApk != null -> "已下载 · 立即安装"
                                                    partialBytes >= 1024L * 1024L -> "继续断点续传"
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

        val shouldHide = com.luminaread.app.ui.glass.shouldHideSystemStatusBar(
            statusBarMode = statusBarMode,
            isInReader = isInReader,
            showReaderOverlay = showReaderOverlay
        )

        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (!appliedSystemBarsInitialized) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            @Suppress("DEPRECATION")
            run {
                window.statusBarColor = android.graphics.Color.TRANSPARENT
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isStatusBarContrastEnforced = false
                    window.isNavigationBarContrastEnforced = false
                }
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

        // 仅对 statusBars() 做显隐切换并严格去重（含当前真实 Insets 一致性校验 + 120ms 防抖，彻底消除 InsetsSource 刷屏与动画打断）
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
            val nowMs = android.os.SystemClock.uptimeMillis()
            if (needsChange && (appliedShouldHideStatusBar != shouldHide || nowMs - lastStatusBarToggleMs >= 120L)) {
                lastStatusBarToggleMs = nowMs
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
        intent?.getStringExtra(com.luminaread.app.core.tts.TtsPlaybackService.EXTRA_OPEN_TTS_BOOK_ID)
            ?.takeIf { it.isNotBlank() }
            ?.let { pendingTtsBookId.value = it }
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
        if (interceptStylusPageKeys) {
            when (keyCode) {
                KeyEvent.KEYCODE_PAGE_DOWN,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_STYLUS_BUTTON_PRIMARY -> {
                    _volumeKeyEvents.tryEmit(VolumeKeyDirection.NEXT)
                    return true
                }
                KeyEvent.KEYCODE_PAGE_UP,
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_STYLUS_BUTTON_SECONDARY -> {
                    _volumeKeyEvents.tryEmit(VolumeKeyDirection.PREV)
                    return true
                }
            }
        }
        if (interceptVolumeKeys &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP)
        ) {
            // v3.3.0 全场景音量键冲突治理：后台有音乐/播客/白噪音/听书正在播音时，自动归还音量键给系统调节媒体音量
            val audioMgr = getSystemService(android.content.Context.AUDIO_SERVICE) as? android.media.AudioManager
            val mediaActive = runCatching { audioMgr?.isMusicActive == true }.getOrDefault(false)
            if (mediaActive) {
                return super.onKeyDown(keyCode, event)
            }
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
    val config = LocalLuminaConfig.current
    // 使用稳定的 IgnoringVisibility + displayCutout，彻底隔离状态栏动画不触发根作用域重组雪崩，
    // 并在 ALWAYS_HIDE 模式下同步收拢顶部留白
    val statusTop = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    val cutoutTop = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    val effectiveTop = com.luminaread.app.ui.glass.resolveEffectiveMainTopInsetDp(
        statusBarMode = config.statusBarMode,
        extendIntoCutout = config.extendIntoCutout,
        statusBarTopDp = statusTop,
        cutoutTopDp = cutoutTop
    )
    val navBottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val paddingMod = if (isInReader) {
        modifier.padding(top = effectiveTop + if (effectiveTop <= 1.dp) 22.dp else 58.dp)
    } else {
        modifier.padding(bottom = navBottom + if (isCompact) 92.dp else 36.dp)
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

/**
 * 方案 A 零中转主 Tab 滑动可视化快照：
 * 任意时刻屏幕内仅同时活跃 1 页（静息）或紧贴滑动的 2 页（`fromIdx` 与 `toIdx`），
 * 无论相邻 1 格还是跨 2/3 格，全部复用同一套 1:1 紧邻水平滑动物理模型。
 */
@Immutable
internal data class MainTabTransitionVisual(
    val fromIdx: Int,
    val toIdx: Int,
    val progress: Float,
    val direction: Int,
    val edgeOverscrollFraction: Float = 0f
) {
    // 根治第 0 帧闪目标页：只要 fromIdx != toIdx 且尚未到达终点 (< 0.999f)，包含 progress == 0f 均严格处于过渡态！
    val isTransitioning: Boolean
        get() = (fromIdx != toIdx && progress < 0.999f) || kotlin.math.abs(edgeOverscrollFraction) > 0.001f
}

internal fun computeDirectTabTransitionVisual(
    scrubPos: Float,
    isFingerDragging: Boolean,
    fingerBaseIdx: Int,
    fingerDragFraction: Float,
    slideFromIdx: Int,
    slideToIdx: Int,
    slideProgress: Float,
    slideDir: Int,
    maxPage: Int
): MainTabTransitionVisual {
    val safeMax = maxPage.coerceAtLeast(0)
    if (scrubPos >= 0f) {
        val clamped = scrubPos.coerceIn(0f, safeMax.toFloat())
        val left = kotlin.math.floor(clamped).toInt().coerceIn(0, safeMax)
        val right = kotlin.math.ceil(clamped).toInt().coerceIn(0, safeMax)
        val frac = (clamped - left).coerceIn(0f, 1f)
        return if (left == right || frac <= 0.001f) {
            MainTabTransitionVisual(left, left, 1f, 1)
        } else if (frac >= 0.999f) {
            MainTabTransitionVisual(right, right, 1f, 1)
        } else {
            MainTabTransitionVisual(left, right, frac, 1)
        }
    }
    if (isFingerDragging) {
        val base = fingerBaseIdx.coerceIn(0, safeMax)
        val frac = fingerDragFraction
        return when {
            frac < -0.001f && base < safeMax -> MainTabTransitionVisual(
                fromIdx = base,
                toIdx = (base + 1).coerceAtMost(safeMax),
                progress = (-frac).coerceIn(0f, 1f),
                direction = 1
            )
            frac > 0.001f && base > 0 -> MainTabTransitionVisual(
                fromIdx = base,
                toIdx = (base - 1).coerceAtLeast(0),
                progress = frac.coerceIn(0f, 1f),
                direction = -1
            )
            else -> MainTabTransitionVisual(
                fromIdx = base,
                toIdx = base,
                progress = 1f,
                direction = if (frac < 0f) 1 else -1,
                edgeOverscrollFraction = frac.coerceIn(-0.18f, 0.18f)
            )
        }
    }
    val f = slideFromIdx.coerceIn(0, safeMax)
    val t = slideToIdx.coerceIn(0, safeMax)
    val p = slideProgress.coerceIn(0f, 1f)
    return if (f == t || p >= 0.999f) {
        MainTabTransitionVisual(t, t, 1f, if (slideDir >= 0) 1 else -1)
    } else {
        MainTabTransitionVisual(f, t, p, if (slideDir >= 0) 1 else -1)
    }
}

/**
 * 零中转 4 页保活直连滑动容器：
 * - 所有已预热 Tab 保持组合常驻（滚动位置/ViewModel/顶栏 0 销毁重建）；
 * - 静息态仅 `placeRelative` 当前页（0 离屏层、0 非可见页 GPU 绘制）；
 * - 滑动中仅 `placeWithLayer` 正在交接的 2 页，纯 GPU `translationX` 矩阵位移，滑动全程 0 重组、0 布局重测！
 */
@Composable
private fun MainTabBackHandler(
    enabledProvider: () -> Boolean,
    onBack: () -> Unit
) {
    val enabled by remember(enabledProvider) { derivedStateOf { enabledProvider() } }
    BackHandler(enabled = enabled, onBack = onBack)
}

@Composable
private fun LuminaDirectSlideTabHost(
    visitedTabs: List<LuminaTab>,
    activeTabProvider: () -> LuminaTab,
    transitionVisualProvider: () -> MainTabTransitionVisual,
    prewarmTab: LuminaTab? = null,
    verticalAxis: Boolean = false,
    modifier: Modifier = Modifier,
    pageContent: @Composable (LuminaTab) -> Unit
) {
    // 仅依赖 visitedTabs 决定挂载列表（launchDirectSlideSync 与预热均保证目标页已在 visitedTabs 内），
    // 避免点击导航切 Tab 第 0 帧因 activeTab 变化导致 4 页容器整树重组卡顿；
    // 每页根容器挂载 TabRootCoordinatesHolder，让全站卡片始终获取归位基准坐标（0 退化白光、0 落停跳光）。
    val mountedTabs = LuminaTab.entries.filter { it in visitedTabs || it == LuminaTab.SHELF }
    Layout(
        content = {
            mountedTabs.forEach { tab ->
                androidx.compose.runtime.key(tab.name) {
                    val tabRootHolder = remember(tab) { TabRootCoordinatesHolder() }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .onPlaced { coords ->
                                tabRootHolder.coordinates = coords
                            }
                    ) {
                        CompositionLocalProvider(LocalTabRootCoordinates provides tabRootHolder) {
                            pageContent(tab)
                        }
                    }
                }
            }
        },
        modifier = modifier
    ) { measurables, constraints ->
        val width = constraints.maxWidth.coerceAtLeast(1)
        val height = constraints.maxHeight.coerceAtLeast(1)
        val childConstraints = Constraints.fixed(width, height)
        val placeables = measurables.map { it.measure(childConstraints) }
        layout(width, height) {
            val visual = transitionVisualProvider()
            val wf = width.toFloat()
            val hf = height.toFloat()
            val fallbackTab = activeTabProvider()
            if (!visual.isTransitioning) {
                val targetTab = LuminaTab.entries.getOrNull(visual.toIdx) ?: fallbackTab
                val idxInMounted = mountedTabs.indexOf(targetTab)
                if (idxInMounted >= 0) {
                    // 保持稳定轻量硬件平移层（alpha = 1f 零额外 Offscreen SaveLayer），杜绝起手切层重录顿挫与全屏卡片泛白
                    placeables[idxInMounted].placeWithLayer(0, 0) {
                        translationX = 0f
                        translationY = 0f
                        alpha = 1f
                    }
                }
                // 静默预热首帧 DisplayList 与卡片归位基准坐标（仅 2 帧置于屏外，肉眼 100% 不可见、GPU 视锥剔除零像素填充）
                if (prewarmTab != null && prewarmTab != targetTab) {
                    val prewarmIdx = mountedTabs.indexOf(prewarmTab)
                    if (prewarmIdx >= 0) {
                        placeables[prewarmIdx].placeWithLayer(0, 0) {
                            if (verticalAxis) {
                                translationX = 0f
                                translationY = hf
                            } else {
                                translationX = wf
                                translationY = 0f
                            }
                            alpha = 1f
                        }
                    }
                }
            } else if (visual.fromIdx == visual.toIdx) {
                val targetTab = LuminaTab.entries.getOrNull(visual.toIdx) ?: fallbackTab
                val idxInMounted = mountedTabs.indexOf(targetTab)
                if (idxInMounted >= 0) {
                    placeables[idxInMounted].placeWithLayer(0, 0) {
                        if (verticalAxis) {
                            translationX = 0f
                            translationY = visual.edgeOverscrollFraction * hf
                        } else {
                            translationX = visual.edgeOverscrollFraction * wf
                            translationY = 0f
                        }
                        alpha = 1f
                    }
                }
            } else {
                val fromTab = LuminaTab.entries.getOrNull(visual.fromIdx)
                val toTab = LuminaTab.entries.getOrNull(visual.toIdx)
                val fromMountedIdx = if (fromTab != null) mountedTabs.indexOf(fromTab) else -1
                val toMountedIdx = if (toTab != null) mountedTabs.indexOf(toTab) else -1
                val p = visual.progress.coerceIn(0f, 1f)
                val dir = visual.direction
                // 全程 alpha = 1f 纯硬件矩阵平移（0 离屏 SaveLayer、彻底根治全站卡片切页泛白；平板沿纵轴与左侧 Rail 同向联动）
                if (fromMountedIdx >= 0) {
                    placeables[fromMountedIdx].placeWithLayer(0, 0) {
                        if (verticalAxis) {
                            translationX = 0f
                            translationY = -dir * p * hf
                        } else {
                            translationX = -dir * p * wf
                            translationY = 0f
                        }
                        alpha = 1f
                    }
                }
                if (toMountedIdx >= 0 && toMountedIdx != fromMountedIdx) {
                    placeables[toMountedIdx].placeWithLayer(0, 0) {
                        if (verticalAxis) {
                            translationX = 0f
                            translationY = dir * (1f - p) * hf
                        } else {
                            translationX = dir * (1f - p) * wf
                            translationY = 0f
                        }
                        alpha = 1f
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MainAdaptiveGlassShell(
    isCompact: Boolean,
    activeTabProvider: () -> LuminaTab,
    pagerProgressProvider: () -> Float = { activeTabProvider().ordinal.toFloat() },
    transitionVisualProvider: () -> MainTabTransitionVisual = {
        val idx = activeTabProvider().ordinal
        MainTabTransitionVisual(idx, idx, 1f, 1)
    },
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
    val statusBarTopDp = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    val cutoutTopDp = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    val effectiveTopInset = com.luminaread.app.ui.glass.resolveEffectiveMainTopInsetDp(
        statusBarMode = config.statusBarMode,
        extendIntoCutout = config.extendIntoCutout,
        statusBarTopDp = statusBarTopDp,
        cutoutTopDp = cutoutTopDp
    )
    val safePadding = WindowInsets.navigationBarsIgnoringVisibility
        .union(WindowInsets.displayCutout)
        .asPaddingValues()
    val adaptiveInsets = remember(
        layout,
        safePadding.calculateLeftPadding(LayoutDirection.Ltr),
        safePadding.calculateRightPadding(LayoutDirection.Ltr),
        effectiveTopInset,
        safePadding.calculateBottomPadding()
    ) {
        layout.computeAdaptiveInsets(
            leftInsetDp = safePadding.calculateLeftPadding(LayoutDirection.Ltr),
            rightInsetDp = safePadding.calculateRightPadding(LayoutDirection.Ltr),
            topInsetDp = effectiveTopInset,
            bottomInsetDp = safePadding.calculateBottomPadding()
        )
    }

    // 书架开启「封面动态氛围」时，顶部强调色天光温和退让至 0.64x（非线性快补曲线，切离刚过 30% 即回满 82%+，彻底消灭切页半途白底断层）
    val shelfAmbientEnabled = config.ambientShelfCanvas && !config.eInkFastMode
    val topAccentDampProvider: () -> Float = remember(shelfAmbientEnabled, transitionVisualProvider) {
        {
            if (!shelfAmbientEnabled) {
                1f
            } else {
                val v = transitionVisualProvider()
                val fromShelf = if (v.fromIdx == LuminaTab.SHELF.ordinal) 1f else 0f
                val toShelf = if (v.toIdx == LuminaTab.SHELF.ordinal) 1f else 0f
                val shelfWeight = if (v.isTransitioning) {
                    fromShelf + (toShelf - fromShelf) * v.progress.coerceIn(0f, 1f)
                } else {
                    toShelf
                }
                (1f - shelfWeight * shelfWeight * 0.36f).coerceIn(0.64f, 1f)
            }
        }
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
                    topAccentDampProvider = topAccentDampProvider,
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

            // (b) 悬浮顶栏 + 悬浮导航栏兄弟节点（位于 mainBackdrop 之外，独享 120Hz 原地冻帧无缝续接活水呼吸，滑屏期绝不断崖归零跳光）
            val outerBreathProvider = LocalGlassBreathShift.current
            CompositionLocalProvider(
                LocalLuminaBackdrop provides if (useAgslBackdrop) mainBackdrop else null,
                LocalLuminaHazeState provides if (useHazeFallback) hazeState else null,
                LocalGlassBreathShift provides outerBreathProvider,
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
                val topScrimInset = effectiveTopInset
                if (!config.eInkFastMode && topScrimInset > 0.dp && navVisibleProgress > 0.01f) {
                    val scrimBg = palette.background
                    val scrimHeight = topScrimInset + 22.dp
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(scrimHeight)
                            .drawBehind {
                                val v = transitionVisualProvider()
                                val fromSlot = topChromeHost.slotsByTab[LuminaTab.entries[v.fromIdx]] ?: topChromeHost.activeSlot
                                val toSlot = topChromeHost.slotsByTab[LuminaTab.entries[v.toIdx]] ?: fromSlot
                                val fromOv = if (fromSlot != null && fromSlot.enableStatusBarScrim) fromSlot.scrollOverlapProvider() else 0f
                                val toOv = if (toSlot != null && toSlot.enableStatusBarScrim) toSlot.scrollOverlapProvider() else 0f
                                val blendP = if (v.isTransitioning) v.progress else 1f
                                val overlap = ((fromOv + (toOv - fromOv) * blendP) * navVisibleProgress).coerceIn(0f, 1f)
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
                // 各 Tab 顶栏 4 槽预挂保活 + 与正文 1:1 同向同速整块推拉（全程 alpha = 1f 零泛白、Tab 基准坐标零跳光、≥98% 出屏省模糊）
                if (navVisibleProgress > 0.01f) {
                    val registeredEntries = LuminaTab.entries.mapNotNull { tab ->
                        val slot = topChromeHost.slotsByTab[tab]
                        if (slot != null) tab to slot else null
                    }
                    if (registeredEntries.isNotEmpty()) {
                        Layout(
                                content = {
                                    registeredEntries.forEach { (tab, slot) ->
                                        androidx.compose.runtime.key(tab.name) {
                                            val chromeRootHolder = remember(tab) { TabRootCoordinatesHolder() }
                                            CompositionLocalProvider(
                                                LocalFloatingHeaderScrollOverlap provides slot.scrollOverlapProvider,
                                                LocalTabRootCoordinates provides chromeRootHolder
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .onPlaced { coords ->
                                                            chromeRootHolder.coordinates = coords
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
                                },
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
                            ) { measurables, constraints ->
                                val childConstraints = constraints.copy(minWidth = constraints.maxWidth, minHeight = 0)
                                val placeables = measurables.map { it.measure(childConstraints) }
                                // 容器高度仅依赖静态测量结果，绝不在 Measure 阶段读 transitionVisualProvider() 或 activeTabProvider()！
                                val layoutH = placeables.maxOfOrNull { it.height } ?: 0
                                val wf = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                                val verticalChromeSlide = !isCompact
                                val chromeVertTravelPx = (layoutH.toFloat() * 1.15f).coerceAtLeast(140f)
                                layout(constraints.maxWidth, layoutH) {
                                    val fallbackTab = activeTabProvider()
                                    val visual = transitionVisualProvider()
                                    val fromTab = LuminaTab.entries.getOrNull(visual.fromIdx) ?: fallbackTab
                                    val toTab = LuminaTab.entries.getOrNull(visual.toIdx) ?: fallbackTab
                                    val fromIdx = registeredEntries.indexOfFirst { it.first == fromTab }
                                    val toIdx = registeredEntries.indexOfFirst { it.first == toTab }
                                    if (motionDisabled || !visual.isTransitioning) {
                                        val showIdx = if (toIdx >= 0) toIdx else fromIdx
                                        if (showIdx >= 0) {
                                            placeables[showIdx].placeWithLayer(0, 0) {
                                                translationX = 0f
                                                translationY = 0f
                                                alpha = 1f
                                            }
                                        }
                                    } else if (visual.fromIdx == visual.toIdx) {
                                        val showIdx = if (toIdx >= 0) toIdx else fromIdx
                                        if (showIdx >= 0) {
                                            placeables[showIdx].placeWithLayer(0, 0) {
                                                if (verticalChromeSlide) {
                                                    translationX = 0f
                                                    translationY = visual.edgeOverscrollFraction * chromeVertTravelPx
                                                } else {
                                                    translationX = visual.edgeOverscrollFraction * wf
                                                    translationY = 0f
                                                }
                                                alpha = 1f
                                            }
                                        }
                                    } else {
                                        val p = visual.progress.coerceIn(0f, 1f)
                                        val dir = visual.direction
                                        // 顶栏滑至屏幕边缘外（>=92%，含 16dp 外边距与大圆角已仅剩极窄边角）即停止绘制屏外顶栏，
                                        // 避免首尾极窄条触发零碎 Scratch RenderTarget 分配与双模糊重叠；全程 alpha = 1f 零曝光跳变
                                        if (fromIdx >= 0 && p < 0.92f) {
                                            placeables[fromIdx].placeWithLayer(0, 0) {
                                                if (verticalChromeSlide) {
                                                    translationX = 0f
                                                    translationY = -dir * p * chromeVertTravelPx
                                                } else {
                                                    translationX = -dir * p * wf
                                                    translationY = 0f
                                                }
                                                alpha = 1f
                                            }
                                        }
                                        if (toIdx >= 0 && toIdx != fromIdx && p > 0.08f) {
                                            placeables[toIdx].placeWithLayer(0, 0) {
                                                if (verticalChromeSlide) {
                                                    translationX = 0f
                                                    translationY = dir * (1f - p) * chromeVertTravelPx
                                                } else {
                                                    translationX = dir * (1f - p) * wf
                                                    translationY = 0f
                                                }
                                                alpha = 1f
                                            }
                                        }
                                    }
                                }
                            }
                    }
                }
                if (isCompact) {
                    val bottomNavInset = 6.dp
                    val bottomChromeShape = remember(config.cornerRadiusStyle) {
                        com.luminaread.app.ui.glass.luminaTierShape(GlassTier.CHROME, config.cornerRadiusStyle)
                    }
                    val bottomSliderShape = remember(config.cornerRadiusStyle) {
                        luminaShape((glassCornerRadius(GlassTier.CHROME, config.cornerRadiusStyle) - bottomNavInset).coerceAtLeast(8.dp))
                    }
                    val lightNavWellAlpha = when {
                        palette.isDark || config.eInkFastMode -> 0f
                        config.glassMode == com.luminaread.app.data.prefs.GlassMode.PURE_PAPER -> 0f
                        config.controlSurfaceStyle != com.luminaread.app.data.prefs.ControlSurfaceStyle.FLOATING_WHITE -> 0f
                        config.glassMode == com.luminaread.app.data.prefs.GlassMode.FROSTED_LITE -> 0.025f
                        config.glassOpacity <= 0.24f -> 0.048f
                        else -> 0.062f
                    }
                    if (navVisibleProgress > 0.01f) {
                        val navScope = rememberCoroutineScope()
                        val density = LocalDensity.current
                        val haptic = LocalHapticFeedback.current
                        val tabCount = LuminaTab.entries.size
                        val initialActiveIdx = remember { LuminaTab.entries.indexOf(activeTabProvider()).coerceAtLeast(0) }
                        var navInnerWidthPx by remember { mutableIntStateOf(0) }
                        val tabWidthPx = if (navInnerWidthPx > 0) navInnerWidthPx.toFloat() / tabCount else 0f
                        val tabWidthDp = if (tabWidthPx > 0f) with(density) { tabWidthPx.toDp() } else 0.dp
                        val dragSlopPx = with(density) { 4.dp.toPx() }
                        val currentOnSelectTab by androidx.compose.runtime.rememberUpdatedState(onSelectTab)
                        val currentOnScrubStart by androidx.compose.runtime.rememberUpdatedState(onScrubStart)
                        val currentOnScrubFraction by androidx.compose.runtime.rememberUpdatedState(onScrubFraction)
                        val currentOnScrubEnd by androidx.compose.runtime.rememberUpdatedState(onScrubEnd)
                        val currentTabWidthPx by androidx.compose.runtime.rememberUpdatedState(tabWidthPx)
                        val currentHideBottomBar by androidx.compose.runtime.rememberUpdatedState(hideBottomBar)
                        // 响应式拖拽掌控状态（完整保留单击与按住拖动水滴放大折射；点击切页与正文横滑 100% 走单一 pagerProgressProvider 时钟源）
                        var navHoldingThumb by remember { mutableStateOf(false) }
                        var navScrubbingThumb by remember { mutableStateOf(false) }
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
                                initialValue = initialActiveIdx.toFloat(),
                                valueRange = 0f..(tabCount - 1).toFloat(),
                                visibilityThreshold = 0.002f,
                                initialScale = 1f,
                                pressedScale = 1.10f,
                                onDragStarted = { downPos ->
                                    navDragState.startX = downPos.x
                                    navDragState.currentX = downPos.x
                                    navDragState.didDragMove = false
                                    navHoldingThumb = true
                                    navScrubbingThumb = false
                                    val tw = currentTabWidthPx
                                    val hitSlot = if (tw > 1f) {
                                        (downPos.x / tw).toInt().coerceIn(0, tabCount - 1)
                                    } else {
                                        LuminaTab.entries.indexOf(activeTabProvider()).coerceAtLeast(0)
                                    }
                                    navDragState.downSlot = hitSlot
                                    navDragState.liveSlot = hitSlot
                                    // 按下瞬间先对齐当前实时进度，绝不抢跑跳槽
                                    updateValue(pagerProgressProvider())
                                },
                                onDragStopped = {
                                    navHoldingThumb = false
                                    val wasDrag = navDragState.didDragMove
                                    navDragState.didDragMove = false
                                    navScrubbingThumb = false
                                    val curActiveTab = activeTabProvider()
                                    if (currentHideBottomBar) {
                                        val curIdx = LuminaTab.entries.indexOf(curActiveTab).coerceAtLeast(0)
                                        snapToValue(curIdx.toFloat())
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
                                        if (snappedTab != curActiveTab && config.hapticsEnabled) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        // 同步单时钟启动页面滑动，底栏滑块直接跟随同一 pagerProgressProvider 曲线（0 双弹簧打架）
                                        if (wasDrag) {
                                            currentOnScrubEnd(snappedTab)
                                        } else {
                                            currentOnSelectTab(snappedTab)
                                        }
                                        animateToValue(
                                            newValue = snapped.toFloat(),
                                            animatePressBloom = false,
                                            customValueSpec = LuminaMotion.fluidPageSpring(
                                                config = config,
                                                stiffnessBase = LuminaMotion.MAIN_TAB_SLIDE_STIFFNESS,
                                                dampingRatio = LuminaMotion.MAIN_TAB_SLIDE_DAMPING,
                                                visibilityThreshold = LuminaMotion.MAIN_TAB_VISIBILITY_THRESHOLD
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
                                            navScrubbingThumb = true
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
                        // 非拖拽期静默对齐 dragAnim 基准槽位（用 snapshotFlow 彻底不触发底栏外层重组）
                        LaunchedEffect(activeTabProvider, dragAnim) {
                            snapshotFlow { LuminaTab.entries.indexOf(activeTabProvider()).coerceAtLeast(0) }
                                .distinctUntilChanged()
                                .collect { idx ->
                                    if (!navHoldingThumb && !navScrubbingThumb && !dragAnim.isUserDragging) {
                                        dragAnim.snapToValue(idx.toFloat())
                                    }
                                }
                        }
                        val liveHighlightIdxProvider: () -> Int = remember(pagerProgressProvider, dragAnim) {
                            {
                                if (navScrubbingThumb) {
                                    kotlin.math.round(dragAnim.value).toInt().coerceIn(0, tabCount - 1)
                                } else {
                                    kotlin.math.round(pagerProgressProvider()).toInt().coerceIn(0, tabCount - 1)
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
                            preferDepthEffect = true,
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
                                            Modifier.background(Color(0xFF0F172A).copy(alpha = lightNavWellAlpha), bottomChromeShape)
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
                                                    val livePos = if (navScrubbingThumb) {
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

                                    // Layer 3（主交互 Tab 行：每个 Tab 拆成独立最小重组作用域，变色帧绝不触发底栏整行与水滴透镜重组）
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        LuminaTab.entries.forEachIndexed { tabIdx, tab ->
                                            BottomNavTabItem(
                                                tab = tab,
                                                tabIdx = tabIdx,
                                                liveHighlightIdxProvider = liveHighlightIdxProvider,
                                                selectedColor = navGlaze.contentColor,
                                                idleColor = idleTabContentColor,
                                                colorSpec = navColorSpec,
                                                showUpdateDot = hasAppUpdate && tab == LuminaTab.SETTINGS,
                                                shape = bottomSliderShape,
                                                modifier = Modifier.weight(1f)
                                            )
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
                                            shadow = { null },
                                            innerShadow = { null },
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
                                                        color = if (palette.isDark) Color.White.copy(alpha = 0.09f * p) else Color.White.copy(alpha = 0.20f * p)
                                                    )
                                                    // 零离屏 RT 双层矢量水滴内壁高光环（顶部承天光 + 底部微冷折射收边）
                                                    val r = (size.height * 0.5f).coerceAtMost(28.dp.toPx())
                                                    val strokePx = 1.15.dp.toPx()
                                                    val half = strokePx * 0.5f
                                                    drawRoundRect(
                                                        brush = Brush.verticalGradient(
                                                            0.0f to Color.White.copy(alpha = (if (palette.isDark) 0.36f else 0.72f) * p),
                                                            0.48f to Color.Transparent,
                                                            1.0f to (if (palette.isDark) Color.White.copy(alpha = 0.14f * p) else Color(0xFF0F172A).copy(alpha = 0.14f * p))
                                                        ),
                                                        topLeft = Offset(half, half),
                                                        size = androidx.compose.ui.geometry.Size(
                                                            (size.width - strokePx).coerceAtLeast(1f),
                                                            (size.height - strokePx).coerceAtLeast(1f)
                                                        ),
                                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                                                            (r - half).coerceAtLeast(0f),
                                                            (r - half).coerceAtLeast(0f)
                                                        ),
                                                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokePx)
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
                                                val livePos = if (navScrubbingThumb) {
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
                                                    navScrubbingThumb = false
                                                    val targetSlot = if (wasDrag && currentTabWidthPx > 1f) {
                                                        (navDragState.currentX / currentTabWidthPx).toInt().coerceIn(0, tabCount - 1)
                                                    } else {
                                                        LuminaTab.entries.indexOf(activeTabProvider()).coerceAtLeast(0)
                                                    }
                                                    val targetTab = LuminaTab.entries[targetSlot]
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
                    // 平板左侧主 Rail 位于 contentStart 避让区之外，下方恒为纯净背景无滚动重叠内容：
                    // 显式传入 backdrop = null 消除 1400px 竖条冗余全屏重模糊（彻底砍掉 {128x1536}/{256x1536} 巨型 RT），
                    // 同时 100% 保留清透液态玻璃渐变质感、水滴按住纵拖与顶栏/手机底栏的完整真 AGSL 折射。
                    GlassSurface(
                        tier = GlassTier.CARD,
                        backdrop = null,
                        useSoftOuterShadow = true,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(
                                start = safePadding.calculateLeftPadding(LayoutDirection.Ltr) + 12.dp,
                                top = effectiveTopInset + 14.dp,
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
                            val railDensity = LocalDensity.current
                            val railHaptic = LocalHapticFeedback.current
                            val railTabCount = LuminaTab.entries.size
                            val railStepPx = with(railDensity) { (railItemH + railGap).toPx() }
                            val railDragSlopPx = with(railDensity) { 6.dp.toPx() }
                            val railCurrentOnSelect by androidx.compose.runtime.rememberUpdatedState(onSelectTab)
                            val railCurrentOnScrubStart by androidx.compose.runtime.rememberUpdatedState(onScrubStart)
                            val railCurrentOnScrubFraction by androidx.compose.runtime.rememberUpdatedState(onScrubFraction)
                            val railCurrentOnScrubEnd by androidx.compose.runtime.rememberUpdatedState(onScrubEnd)
                            var railHoldingThumb by remember { mutableStateOf(false) }
                            val railThumbScale by animateFloatAsState(
                                targetValue = if (railHoldingThumb && !motionDisabled) 1.07f else 1f,
                                animationSpec = LuminaMotion.detentSpring(config, dampingFluid = 0.72f, stiffnessBase = 520f),
                                label = "rail_thumb_press_scale"
                            )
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
                            Box(
                                modifier = Modifier
                                    .width(52.dp)
                                    .pointerInput(railStepPx, railTabCount, config.hapticsEnabled) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            val startY = down.position.y
                                            val downSlot = (startY / railStepPx).toInt().coerceIn(0, railTabCount - 1)
                                            var didDrag = false
                                            var liveSlot = downSlot
                                            railHoldingThumb = true
                                            var cancelled = false
                                            try {
                                                while (true) {
                                                    val event = awaitPointerEvent()
                                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                    if (!change.pressed) break
                                                    val curY = change.position.y
                                                    if (!didDrag && kotlin.math.abs(curY - startY) > railDragSlopPx) {
                                                        didDrag = true
                                                        railCurrentOnScrubStart()
                                                    }
                                                    if (didDrag) {
                                                        change.consume()
                                                        val rawFrac = ((curY - railStepPx * 0.45f) / railStepPx)
                                                            .coerceIn(0f, (railTabCount - 1).toFloat())
                                                        railCurrentOnScrubFraction(rawFrac)
                                                        val nearest = kotlin.math.round(rawFrac).toInt().coerceIn(0, railTabCount - 1)
                                                        if (nearest != liveSlot) {
                                                            liveSlot = nearest
                                                            if (config.hapticsEnabled) {
                                                                railHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            }
                                                        }
                                                    }
                                                }
                                            } catch (_: Throwable) {
                                                cancelled = true
                                            } finally {
                                                railHoldingThumb = false
                                            }
                                            if (!cancelled) {
                                                if (didDrag) {
                                                    railCurrentOnScrubEnd(LuminaTab.entries[liveSlot])
                                                } else {
                                                    if (config.hapticsEnabled) {
                                                        railHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                    railCurrentOnSelect(LuminaTab.entries[downSlot])
                                                }
                                            } else if (didDrag) {
                                                railCurrentOnScrubEnd(LuminaTab.entries[liveSlot])
                                            }
                                        }
                                    }
                            ) {
                                // Q 弹纵向水滴滑块指示器（实时联动单击与按住纵拖连续进度 + 0 重组 offset）
                                Box(
                                    modifier = Modifier
                                        .graphicsLayer {
                                            val stepPx = (railItemH + railGap).toPx()
                                            val livePos = pagerProgressProvider()
                                            val targetIdx = LuminaTab.entries.indexOf(activeTabProvider()).coerceAtLeast(0)
                                            translationY = livePos * stepPx
                                            var sx = railThumbScale
                                            var sy = railThumbScale
                                            if (!motionDisabled && size.height > 1f) {
                                                val deltaPx = kotlin.math.abs(livePos - targetIdx) * stepPx
                                                if (deltaPx > 0.5f) {
                                                    val stretch = (deltaPx / (size.height * 1.4f)).coerceIn(0f, 1f)
                                                    sy *= 1f + 0.08f * stretch
                                                    sx *= 1f - 0.04f * stretch
                                                }
                                            }
                                            scaleX = sx
                                            scaleY = sy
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
                                        RailNavTabItem(
                                            tab = tab,
                                            activeTabProvider = activeTabProvider,
                                            selectedColor = railGlaze.contentColor,
                                            idleColor = palette.textSecondary,
                                            colorSpec = railColorSpec,
                                            showUpdateDot = hasAppUpdate && tab == LuminaTab.SETTINGS,
                                            itemHeight = railItemH,
                                            shape = railSliderShape
                                        )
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
private fun BottomNavTabItem(
    tab: LuminaTab,
    tabIdx: Int,
    liveHighlightIdxProvider: () -> Int,
    selectedColor: Color,
    idleColor: Color,
    colorSpec: androidx.compose.animation.core.FiniteAnimationSpec<Color>,
    showUpdateDot: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
    modifier: Modifier = Modifier
) {
    val selected by remember(tabIdx, liveHighlightIdxProvider) {
        derivedStateOf { liveHighlightIdxProvider() == tabIdx }
    }
    val navTint by animateColorAsState(
        targetValue = if (selected) selectedColor else idleColor,
        animationSpec = colorSpec,
        label = "bottom_nav_tint"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .height(50.dp)
            .clip(shape)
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
            if (showUpdateDot) {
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

@Composable
private fun RailNavTabItem(
    tab: LuminaTab,
    activeTabProvider: () -> LuminaTab,
    selectedColor: Color,
    idleColor: Color,
    colorSpec: androidx.compose.animation.core.FiniteAnimationSpec<Color>,
    showUpdateDot: Boolean,
    itemHeight: androidx.compose.ui.unit.Dp,
    shape: androidx.compose.ui.graphics.Shape
) {
    val selected by remember(tab, activeTabProvider) {
        derivedStateOf { activeTabProvider() == tab }
    }
    val railTint by animateColorAsState(
        targetValue = if (selected) selectedColor else idleColor,
        animationSpec = colorSpec,
        label = "rail_nav_tint"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .width(52.dp)
            .height(itemHeight)
            .clip(shape)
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
            if (showUpdateDot) {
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

/**
 * 全局后台迷你听书液态玻璃浮条（退回书架/书城/统计仍可实时查看正在朗读的书籍与章节、暂停/继续、关闭或一键跳回该书）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GlobalMiniTtsBar(
    ttsManager: com.luminaread.app.core.tts.TtsPlaybackManager,
    config: com.luminaread.app.data.prefs.ReaderConfig,
    isCompact: Boolean,
    hideBottomBar: Boolean,
    onOpenBook: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val ttsState by ttsManager.state.collectAsStateWithLifecycle()
    val activeBookId = ttsState.bookId?.takeIf { it.isNotBlank() }
    val visible = activeBookId != null && (ttsState.isPlaying || ttsState.isSynthesizing || ttsState.totalSentences > 0)
    val navBottom = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val bottomPadding = when {
        !isCompact -> navBottom + 16.dp
        hideBottomBar -> navBottom + 14.dp
        else -> navBottom + 78.dp
    }

    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = com.luminaread.app.ui.glass.LuminaMotion.pillEnter(config),
        exit = com.luminaread.app.ui.glass.LuminaMotion.pillExit(config),
        modifier = modifier
            .padding(horizontal = 16.dp)
            .padding(bottom = bottomPadding)
    ) {
        com.luminaread.app.ui.glass.GlassSurface(
            tier = com.luminaread.app.ui.glass.GlassTier.PILL,
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .luminaPressable(pressedScale = 0.99f) {
                        if (activeBookId != null) onOpenBook(activeBookId)
                    }
                    .padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (ttsState.isPlaying) palette.accent else palette.textSecondary.copy(alpha = 0.45f))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = ttsState.bookTitle.ifBlank { "正在后台听书" },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    val chLabel = ttsState.chapterTitle.ifBlank { "第 ${ttsState.chapterIndex + 1} 章" }
                    Text(
                        text = if (ttsState.isPlaying) "朗读中 · $chLabel" else "已暂停 · $chLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
                androidx.compose.material3.IconButton(
                    onClick = {
                        if (ttsState.isPlaying) ttsManager.pause() else ttsManager.resume()
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (ttsState.isPlaying) {
                            androidx.compose.material.icons.Icons.Outlined.Pause
                        } else {
                            androidx.compose.material.icons.Icons.Outlined.PlayArrow
                        },
                        contentDescription = if (ttsState.isPlaying) "暂停听书" else "继续听书",
                        tint = palette.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                androidx.compose.material3.IconButton(
                    onClick = { ttsManager.stop() },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = androidx.compose.material.icons.Icons.Outlined.Close,
                        contentDescription = "结束听书",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
