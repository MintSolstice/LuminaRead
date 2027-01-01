package com.luminaread.app.ui.reader

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.luminaread.app.core.model.BookOriginType
import com.luminaread.app.core.reader.NotesMarkdownExporter
import com.luminaread.app.core.reader.PageCanvasRenderer
import com.luminaread.app.core.reader.PageHighlightOverlay
import com.luminaread.app.core.reader.PageTurnCanvas
import com.luminaread.app.core.reader.QuotePosterInput
import com.luminaread.app.core.reader.ReadingEtaCalculator
import com.luminaread.app.data.prefs.AutoReadMode
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.ReadingMode
import com.luminaread.app.data.prefs.TapZoneAction
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.LuminaToastState
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalGlassPureFrostMode
import com.luminaread.app.ui.glass.LocalLuminaBackdrop
import com.luminaread.app.ui.glass.LocalLuminaHazeState
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.PageSnapshotBackdrop
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.source.SourceSwitchDialog
import com.luminaread.app.ui.theme.AccentPresets
import com.luminaread.app.ui.theme.CoverPaletteExtractor
import com.luminaread.app.ui.theme.FontCatalog
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.LuminaTheme
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.viewmodel.AppServices
import com.luminaread.app.viewmodel.ReaderViewModel
import com.luminaread.app.viewmodel.ReaderViewport
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 音量键事件方向：+1 下一页（音量减），-1 上一页（音量加）。
 */
enum class VolumeKeyDirection {
    PREV,
    NEXT
}

internal data class JumpBackAnchor(
    val chapterIndex: Int,
    val charOffset: Int,
    val chapterTitle: String
)

private class PageBmpRef(
    var bmp: Bitmap? = null,
    var ver: Int = 0,
    var origin: Offset = Offset.Zero
)

private val PaginatingHintShape = com.luminaread.app.ui.glass.luminaShape(12.dp)

internal fun copyPlainText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm?.setPrimaryClip(ClipData.newPlainText(label, text))
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReaderScreen(
    bookId: String,
    viewModel: ReaderViewModel,
    volumeKeyEvents: SharedFlow<VolumeKeyDirection>,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit,
    onVolumeTurnEnabledChanged: (Boolean) -> Unit,
    onStylusKeyTurnEnabledChanged: (Boolean) -> Unit = {},
    onOverlayVisibilityChanged: (Boolean) -> Unit = {},
    onSwitchBook: (String) -> Unit = {},
    externalJumpTarget: Triple<String, Int, Int>? = null,
    onExternalJumpConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val layout = LocalWindowLayoutState.current
    val basePalette = LocalReaderPalette.current
    val density = LocalDensity.current

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val config = state.effectiveConfig

    // 「随书流光」动态取色：当生效强调色为 cover_dynamic 时异步提取当前书封面主色并覆写阅读器色板（不卡主线程）
    val activeAccentPresetId = remember(
        config.separateDayNightAccent,
        config.accentPresetId,
        config.lightAccentPresetId,
        config.darkAccentPresetId,
        basePalette.isDark
    ) {
        if (config.separateDayNightAccent) {
            if (basePalette.isDark) config.darkAccentPresetId else config.lightAccentPresetId
        } else {
            config.accentPresetId
        }
    }
    val isCoverDynamic = config.customAccentColorHex == null &&
        activeAccentPresetId == AccentPresets.COVER_DYNAMIC_ID
    var dynamicCoverAccent by remember(bookId) { mutableStateOf<Color?>(null) }
    LaunchedEffect(isCoverDynamic, state.bookEntity?.coverPath) {
        if (!isCoverDynamic) {
            dynamicCoverAccent = null
            viewModel.updateDynamicCoverAccent(null)
            return@LaunchedEffect
        }
        val extracted = CoverPaletteExtractor.extractAccentFromCover(
            context = context,
            coverPath = state.bookEntity?.coverPath
        )
        dynamicCoverAccent = extracted
        viewModel.updateDynamicCoverAccent(extracted)
    }
    val palette = remember(basePalette, config, dynamicCoverAccent, isCoverDynamic) {
        if (isCoverDynamic && dynamicCoverAccent != null) {
            ReaderThemes.resolve(config, dynamicCoverAccent = dynamicCoverAccent)
        } else {
            basePalette
        }
    }

    var showControls by remember { mutableStateOf(false) }
    var showSettingsPanel by remember { mutableStateOf(false) }
    var showDrawer by remember { mutableStateOf(false) }
    var showPreviewExitDialog by remember { mutableStateOf(false) }
    var showDownloadScopeDialog by remember { mutableStateOf(false) }
    var drawerInitialTab by remember { mutableIntStateOf(0) } // 0=目录, 1=书签, 2=批注, 3=搜索
    var showNoteDialog by remember { mutableStateOf(false) }
    var showBrightnessBar by remember { mutableStateOf(false) }
    var showTtsSheet by remember { mutableStateOf(false) }
    var ttsPickSentenceMode by remember(bookId) { mutableStateOf(false) }
    var aiPanelMode by remember(bookId) { mutableStateOf(AiPanelMode.CLOSED) }
    var aiLastOpenMode by remember(bookId) { mutableStateOf(AiPanelMode.DOCKED_SPLIT) }
    var aiWideTabletPane by remember(bookId) { mutableStateOf(false) }
    var aiTabletDragging by remember(bookId) { mutableStateOf(false) }
    var aiHasUnreadWhileMinimized by remember(bookId) { mutableStateOf(false) }
    var showQuickAiConfigDialog by remember { mutableStateOf(false) }
    var showSwitchSourceDialog by remember(bookId) { mutableStateOf(false) }
    var quickPurifySeedText by remember(bookId) { mutableStateOf<String?>(null) }
    var showAmbientDialog by remember { mutableStateOf(false) }
    var lightboxImageFile by remember(bookId) { mutableStateOf<File?>(null) }
    var activeFootnotes by remember(bookId) { mutableStateOf<List<com.luminaread.app.core.model.FootnotePreview>?>(null) }
    var quoteCardText by remember { mutableStateOf<String?>(null) }

    val phoneAiDetent = remember(config.aiPhoneDetent) {
        PhoneAiDetent.parse(config.aiPhoneDetent)
    }

    LaunchedEffect(state.aiMessages.size) {
        if (aiPanelMode == AiPanelMode.MINIMIZED && state.aiMessages.lastOrNull()?.role == "assistant") {
            aiHasUnreadWhileMinimized = true
        }
    }

    // 懒加载三轨听书、沉浸声景、阅读专注番茄钟、AI 与云同步引擎；顶层仅收集细粒度投影，完整高频流全部下沉至各自子 Composable
    val services = remember(context) { AppServices.get(context) }
    val ttsManager = remember(context) { services.ttsManager }
    val ambientEngine = remember(context) { AppServices.get(context).ambientSoundEngine }
    val focusTimer = remember(context) { AppServices.get(context).readingFocusTimer }
    val aiClient = remember(context) { AppServices.get(context).aiClient }
    val syncEngine = remember(context) { AppServices.get(context).syncEngine }

    val isFocusPillRunning by remember(focusTimer) {
        focusTimer.state.map { it.isFocusRunningOrPaused }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = focusTimer.state.value.isFocusRunningOrPaused)

    val isFocusEyeBreakVisible by remember(focusTimer) {
        focusTimer.state.map { it.isEyeBreakVisible }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = focusTimer.state.value.isEyeBreakVisible)

    // 读取用户历史真实平均文字读速（异步轻查一次，无统计时由 ReadingEtaCalculator 默认 420 字/分）
    var userReadingSpeedCpm by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(bookId) {
        val cpm = withContext(Dispatchers.IO) {
            runCatching {
                val dao = AppServices.get(context).container.database.readingSessionDao()
                val textSecs = dao.getTotalTextReadSecondsAll()
                val totalChars = dao.getTotalCharsAll()
                if (textSecs >= 30L && totalChars > 0L) {
                    ((totalChars * 60L) / textSecs).toInt()
                } else null
            }.getOrNull()
        }
        userReadingSpeedCpm = cpm
    }

    val isTtsPlaying by remember(ttsManager) {
        ttsManager.state.map { it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = ttsManager.state.value.isPlaying)

    val isTtsActive by remember(ttsManager) {
        ttsManager.state.map { it.isPlaying || it.isSynthesizing }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = ttsManager.state.value.isPlaying || ttsManager.state.value.isSynthesizing
    )

    val isTtsActiveForBook by remember(ttsManager, bookId) {
        ttsManager.state.map { it.bookId == bookId && (it.isPlaying || it.isSynthesizing) }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = ttsManager.state.value.bookId == bookId &&
            (ttsManager.state.value.isPlaying || ttsManager.state.value.isSynthesizing)
    )

    val activeTtsRange by remember(ttsManager, bookId, state.currentChapterIndex) {
        ttsManager.state.map { s ->
            if (
                s.isPlaying &&
                s.bookId == bookId &&
                s.chapterIndex == state.currentChapterIndex &&
                s.sentenceEndOffset > s.sentenceStartOffset
            ) {
                s.sentenceStartOffset until s.sentenceEndOffset
            } else {
                null
            }
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)

    val isAmbientRunning by remember(ambientEngine) {
        ambientEngine.state.map { it.isPlaying }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = ambientEngine.state.value.isPlaying)

    val hasActiveConflict by remember(syncEngine, bookId) {
        syncEngine.state.map { it.activeConflict?.bookId == bookId }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = syncEngine.state.value.activeConflict?.bookId == bookId)

    // 恢复上次混音配比（绝不自动播放出声），并联动听书自动压低垫底
    LaunchedEffect(Unit) {
        ambientEngine.restoreSavedMix(config.ambientSoundVolumesJson)
    }
    LaunchedEffect(isTtsPlaying, config.ambientDuckWithTts) {
        ambientEngine.setTtsDucking(isTtsPlaying && config.ambientDuckWithTts)
    }
    DisposableEffect(Unit) {
        onDispose {
            ambientEngine.stop()
            if (focusTimer.state.value.phase == com.luminaread.app.core.stats.FocusPhase.FOCUSING) {
                focusTimer.togglePause()
            }
        }
    }

    LaunchedEffect(showTtsSheet, config.ttsEngineType, config.ttsEdgeHighQuality) {
        if (showTtsSheet) {
            ttsManager.prewarmIfNeeded(config)
        }
    }

    // 双指捏合实时字号气泡
    var pinchHudFontSizeSp by remember { mutableStateOf<Float?>(null) }

    // 自动阅读（Auto-Read）状态：mutableFloatStateOf 仅在 Canvas DrawScope 内读取，实现 0 重组 + 120Hz 推进
    var isAutoReading by remember(bookId) { mutableStateOf(false) }
    val autoReadProgressState = remember(bookId) { mutableFloatStateOf(0f) }
    var isDraggingSelection by remember(bookId) { mutableStateOf(false) }
    val layoutEngine = remember(context) { AppServices.get(context).pageLayoutEngine }
    LaunchedEffect(isTtsPlaying) {
        if (isTtsPlaying && isAutoReading) {
            isAutoReading = false
            autoReadProgressState.floatValue = 0f
        }
    }

    // 进度预览气泡与「返回原位」撤销状态
    var isScrubbingProgress by remember { mutableStateOf(false) }
    var scrubbingProgress by remember { mutableFloatStateOf(0f) }
    var jumpBackTarget by remember(bookId) { mutableStateOf<JumpBackAnchor?>(null) }

    val uiScope = rememberCoroutineScope()
    val buildNotesMarkdown: () -> String = {
        NotesMarkdownExporter.exportBookNotesToMarkdown(
            bookTitle = state.bookEntity?.title.orEmpty(),
            author = state.bookEntity?.author.orEmpty(),
            highlights = state.highlights,
            bookmarks = state.bookmarks
        )
    }
    val exportNotesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri != null) {
            uiScope.launch {
                val md = withContext(Dispatchers.Default) { buildNotesMarkdown() }
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(md.toByteArray(Charsets.UTF_8))
                        } ?: error("无法打开输出文件")
                    }
                }
                res.onSuccess { onShowMessage("已导出 Markdown 读书笔记") }
                    .onFailure { onShowMessage("导出失败：${it.message}") }
            }
        }
    }

    val pageRenderer = remember(bookId) {
        PageCanvasRenderer(
            bookId = bookId,
            imageFileResolver = { href -> viewModel.resolveImageFile(href) }
        )
    }
    DisposableEffect(bookId) {
        onDispose { pageRenderer.clearImageCache() }
    }

    // 电量监听
    val batteryPercent = rememberBatteryPercent(context)

    // 打开书籍
    LaunchedEffect(bookId) {
        viewModel.openBook(bookId)
    }

    // v3.3.0 全场景音量键拦截治理：听书、白噪音播放/面板打开、或任何阅读器浮层弹窗显示期间全部自动归还系统调音量
    val shouldInterceptVolume = config.volumeKeyTurnPage &&
        !isTtsActive &&
        !showTtsSheet &&
        !isAmbientRunning &&
        !showAmbientDialog &&
        !showControls &&
        !showSettingsPanel &&
        !showDrawer &&
        !showSwitchSourceDialog &&
        !showNoteDialog &&
        quoteCardText == null &&
        !showDownloadScopeDialog &&
        !showPreviewExitDialog &&
        quickPurifySeedText == null &&
        !state.showDictPopup &&
        !isFocusEyeBreakVisible &&
        aiPanelMode != AiPanelMode.EXPANDED_CHAT
    LaunchedEffect(shouldInterceptVolume) {
        onVolumeTurnEnabledChanged(shouldInterceptVolume)
    }
    val shouldInterceptStylusKeys = config.stylusSideKeyTurnPage &&
        !showNoteDialog &&
        !showControls &&
        !showSettingsPanel &&
        !showDrawer &&
        !showSwitchSourceDialog &&
        quickPurifySeedText == null &&
        !state.showDictPopup &&
        !isFocusEyeBreakVisible &&
        aiPanelMode != AiPanelMode.EXPANDED_CHAT
    LaunchedEffect(shouldInterceptStylusKeys) {
        onStylusKeyTurnEnabledChanged(shouldInterceptStylusKeys)
    }
    DisposableEffect(Unit) {
        onDispose {
            onVolumeTurnEnabledChanged(false)
            onStylusKeyTurnEnabledChanged(false)
        }
    }

    var externalTurnSeq by remember { mutableStateOf(0L) }
    var externalTurnRequest by remember { mutableStateOf<Pair<Long, Boolean>?>(null) }
    var scrollPageRequest by remember { mutableStateOf<Pair<Long, Boolean>?>(null) }
    var isActivityResumed by remember { mutableStateOf(true) }
    val requestAnimatedTurn: (Boolean) -> Unit = { forward ->
        if (config.readingMode == ReadingMode.SCROLLED) {
            externalTurnSeq += 1L
            scrollPageRequest = externalTurnSeq to forward
        } else if (config.readingMode == ReadingMode.PAGINATED &&
            !config.eInkFastMode &&
            config.pageTurnEffect != com.luminaread.app.data.prefs.PageTurnEffect.NONE
        ) {
            externalTurnSeq += 1L
            externalTurnRequest = externalTurnSeq to forward
        } else {
            if (forward) {
                viewModel.goToNextPage(isTtsPlaying = ttsManager.state.value.isPlaying)
            } else {
                viewModel.goToPrevPage()
            }
        }
    }

    // 监听音量键与触控笔侧键/键盘翻页事件（分页模式接通 PageTurnCanvas 完整翻页动画）
    val currentInterceptState = rememberUpdatedState(shouldInterceptVolume || shouldInterceptStylusKeys)
    LaunchedEffect(volumeKeyEvents) {
        volumeKeyEvents.collect { dir ->
            if (!currentInterceptState.value) return@collect
            when (dir) {
                VolumeKeyDirection.NEXT -> requestAnimatedTurn(true)
                VolumeKeyDirection.PREV -> requestAnimatedTurn(false)
            }
        }
    }

    // 加载自定义背景图给离屏 Canvas 渲染器
    LaunchedEffect(config.customBackgroundUri) {
        val uriStr = config.customBackgroundUri
        if (uriStr.isNullOrBlank()) {
            pageRenderer.setCustomBackgroundBitmap(null, null)
        } else {
            val bmp = withContext(Dispatchers.IO) {
                decodeSampledBackground(context, uriStr)
            }
            pageRenderer.setCustomBackgroundBitmap(uriStr, bmp)
        }
    }

    // 绑定活跃阅读计时器与进度刷盘
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isActivityResumed = true
                    viewModel.onForegroundChanged(true)
                    focusTimer.syncNow()
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isActivityResumed = false
                    viewModel.onForegroundChanged(false)
                    syncEngine.pushImmediateOnExit()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        viewModel.onForegroundChanged(true)
        onDispose {
            viewModel.onForegroundChanged(false)
            syncEngine.pushImmediateOnExit()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // 自动同步跨设备新进度后的底部撤销弹条状态（支持 8 秒自动收起与一键「返回原章节」）
    var autoSyncUndoHint by remember(bookId) {
        mutableStateOf(syncEngine.consumePendingAutoJumpHint(bookId))
    }

    LaunchedEffect(autoSyncUndoHint) {
        if (autoSyncUndoHint != null) {
            kotlinx.coroutines.delay(8_000L)
            autoSyncUndoHint = null
        }
    }

    // 另一设备有更新进度时自动无感跳转，并弹出「已同步至某设备第 X 章 · 返回原章节」液态玻璃撤销弹条
    LaunchedEffect(syncEngine, bookId) {
        syncEngine.autoAppliedSync.collect { applied ->
            if (applied != null && applied.bookId == bookId) {
                viewModel.acceptRemoteSyncProgress(
                    applied.remoteChapterIndex,
                    applied.remoteCharOffset,
                    applied.remoteChapterTitle
                )
                syncEngine.clearAutoAppliedSync()
                autoSyncUndoHint = applied
            }
        }
    }

    // 监听 TTS 朗读句位置变化自动翻页跟随当前句（不触发顶层组合）
    LaunchedEffect(ttsManager, bookId) {
        ttsManager.state
            .map { s -> Triple(s.isPlaying && s.bookId == bookId, s.chapterIndex, s.sentenceStartOffset) }
            .distinctUntilChanged()
            .collect { (playingThisBook, chIdx, startOffset) ->
                if (playingThisBook && chIdx == viewModel.uiState.value.currentChapterIndex) {
                    viewModel.jumpToPageForCharOffset(startOffset)
                }
            }
    }

    // 从外部「全书笔记/书签」跳转进旧章时：先保全原本最新阅读进度至跳回胶囊，再精准跳转，绝不丢失最新进度
    LaunchedEffect(bookId, externalJumpTarget, state.parsedBook, state.isLoading) {
        val target = externalJumpTarget ?: return@LaunchedEffect
        if (target.first != bookId || state.parsedBook == null || state.isLoading) return@LaunchedEffect
        val targetCh = target.second.coerceAtLeast(0)
        val targetOff = target.third.coerceAtLeast(0)
        if (targetCh != state.currentChapterIndex || abs(targetOff - state.currentCharOffset) > 120) {
            if (jumpBackTarget == null) {
                jumpBackTarget = JumpBackAnchor(
                    chapterIndex = state.currentChapterIndex,
                    charOffset = state.currentCharOffset,
                    chapterTitle = state.currentChapterContent?.title
                        ?: state.parsedBook?.spine?.firstOrNull { it.index == state.currentChapterIndex }?.title.orEmpty()
                )
            }
            viewModel.loadChapter(chapterIndex = targetCh, targetCharOffset = targetOff, isInitial = false)
        }
        onExternalJumpConsumed()
    }

    // 使用应用级持久跨章听书引擎：即使退回书架或锁屏，后台依然自动跨章无缝续播并实时同步当前阅读页
    val startTtsFrom: (Int, Int?) -> Unit = { charOffset, sentenceIndex ->
        val ch = state.currentChapterContent
        if (ch != null) {
            services.startTtsWithAppContinuation(
                bookId = bookId,
                bookTitle = state.bookEntity?.title.orEmpty(),
                chapterIndex = ch.chapterIndex,
                chapterTitle = ch.title,
                plainText = ch.plainText,
                startCharOffset = charOffset,
                config = config,
                startSentenceIndex = sentenceIndex,
                onChapterAdvancedInReader = { nextIdx ->
                    if (viewModel.uiState.value.bookId == bookId) {
                        viewModel.loadChapter(nextIdx, 0)
                    }
                },
                onMessage = { msg -> onShowMessage(msg) }
            )
        }
    }
    val startTtsPlayback: () -> Unit = {
        startTtsFrom(state.currentCharOffset, null)
    }

    // 屏幕常亮 + 独立亮度控制 + 同步浮层显隐状态给 MainActivity 统一管理系统栏策略
    // 动态跟随顶底栏进出场动画时长 + 25ms 缓冲错峰，确保系统栏严格在控制栏完整滑出后切换，0 文字抖动、0 QueueBuffer 超时
    val activity = remember(context) { context.findActivity() }
    val overlayVisible = showControls || showSettingsPanel || showDrawer || showTtsSheet || showAmbientDialog || isFocusEyeBreakVisible || aiPanelMode == AiPanelMode.EXPANDED_CHAT
    LaunchedEffect(overlayVisible, config.statusBarMode, config.extendIntoCutout, palette.isDark, config.motionStyle, config.motionSpeedScale, config.eInkFastMode) {
        val barMs = LuminaMotion.durationMs(if (overlayVisible) 240 else 235, config).toLong()
        if (barMs > 0L) delay(barMs + 25L)
        onOverlayVisibilityChanged(overlayVisible)
    }
    LaunchedEffect(config.keepScreenOn, isAutoReading, config.brightnessOverride) {
        val window = activity?.window ?: return@LaunchedEffect
        if (config.keepScreenOn || isAutoReading) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        val lp = window.attributes
        lp.screenBrightness = config.brightnessOverride?.coerceIn(0.02f, 1.0f)
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
    }
    DisposableEffect(activity) {
        onDispose {
            onOverlayVisibilityChanged(false)
            val window = activity?.window ?: return@onDispose
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val lp = window.attributes
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = lp
        }
    }

    val autoReadPaused = !isActivityResumed ||
        showControls ||
        showSettingsPanel ||
        showDrawer ||
        showTtsSheet ||
        showAmbientDialog ||
        showNoteDialog ||
        showSwitchSourceDialog ||
        showDownloadScopeDialog ||
        showPreviewExitDialog ||
        quoteCardText != null ||
        state.selectionRange != null ||
        isDraggingSelection ||
        state.showDictPopup ||
        isFocusEyeBreakVisible ||
        aiPanelMode == AiPanelMode.EXPANDED_CHAT
    val latestAutoReadPaused = rememberUpdatedState(autoReadPaused)

    // 120Hz 真帧同步自动阅读循环：增量 dtNanos 累加，切后台/弹浮层/划词自动挂起不误翻，末页自动停止
    LaunchedEffect(
        isAutoReading,
        config.autoReadSpeedWpm,
        state.currentChapterIndex,
        state.currentPageIndex,
        config.readingMode
    ) {
        if (!isAutoReading || config.readingMode != ReadingMode.PAGINATED) {
            autoReadProgressState.floatValue = 0f
            return@LaunchedEffect
        }
        val currPage = state.pages.getOrNull(state.currentPageIndex)
        val hasNextPage = state.currentPageIndex < state.pages.lastIndex ||
            state.nextChapterFirstPage != null ||
            state.currentChapterIndex < ((state.parsedBook?.spine?.size ?: 1) - 1)
        if (!hasNextPage) {
            isAutoReading = false
            autoReadProgressState.floatValue = 0f
            onShowMessage("已自动阅读至全书末尾")
            return@LaunchedEffect
        }
        val charCount = if (currPage != null) {
            (currPage.endCharOffset - currPage.startCharOffset).coerceAtLeast(80)
        } else {
            240
        }
        val wpm = config.autoReadSpeedWpm.coerceIn(150, 1200)
        val durationNanos = ((charCount.toFloat() / wpm) * 60_000f).coerceIn(1800f, 60_000f) * 1_000_000f
        autoReadProgressState.floatValue = 0f
        var elapsedNanos = 0f
        var lastNanos = withFrameNanos { it }
        while (isAutoReading) {
            val nowNanos = withFrameNanos { it }
            val dtNanos = (nowNanos - lastNanos).coerceIn(0L, 100_000_000L).toFloat()
            lastNanos = nowNanos
            if (latestAutoReadPaused.value) {
                continue
            }
            elapsedNanos += dtNanos
            val progress = (elapsedNanos / durationNanos).coerceIn(0f, 1f)
            autoReadProgressState.floatValue = progress
            if (progress >= 1f) break
        }
        if (isAutoReading) {
            autoReadProgressState.floatValue = 0f
            requestAnimatedTurn(true)
        }
    }

    val readerHaptics = LocalHapticFeedback.current
    LaunchedEffect(state.toastMessage) {
        state.toastMessage?.let { msg ->
            if (LuminaToastState.isBoundaryMessage(msg)) {
                readerHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onShowMessage(msg)
            viewModel.consumeToast()
        }
    }

    val requestExitReader: () -> Unit = {
        val cur = state.bookEntity
        if (cur != null && !cur.isInShelf && cur.originType == BookOriginType.ONLINE.name) {
            showPreviewExitDialog = true
        } else {
            onBack()
        }
    }

    LaunchedEffect(showControls) {
        if (!showControls) showBrightnessBar = false
    }

    // 严格返回优先级链：
    // EyeBreakDialog > Dialogs > ModalSheets > Dict/Selection > AiPanel(EXPANDED->DOCKED->MINIMIZED) > BrightnessBar/TtsPick > Controls > AutoRead > Exit
    BackHandler {
        when {
            isFocusEyeBreakVisible -> focusTimer.stop()
            showPreviewExitDialog -> showPreviewExitDialog = false
            showDownloadScopeDialog -> showDownloadScopeDialog = false
            showSwitchSourceDialog -> showSwitchSourceDialog = false
            showNoteDialog -> showNoteDialog = false
            showQuickAiConfigDialog -> showQuickAiConfigDialog = false
            quoteCardText != null -> quoteCardText = null
            showAmbientDialog -> showAmbientDialog = false
            showTtsSheet -> showTtsSheet = false
            showSettingsPanel -> showSettingsPanel = false
            showDrawer -> showDrawer = false
            state.showDictPopup || state.selectionRange != null -> viewModel.clearSelection()
            aiPanelMode == AiPanelMode.EXPANDED_CHAT -> aiPanelMode = AiPanelMode.DOCKED_SPLIT
            aiPanelMode == AiPanelMode.DOCKED_SPLIT -> {
                aiLastOpenMode = AiPanelMode.DOCKED_SPLIT
                aiPanelMode = AiPanelMode.MINIMIZED
            }
            showControls && showBrightnessBar -> showBrightnessBar = false
            ttsPickSentenceMode -> ttsPickSentenceMode = false
            showControls -> showControls = false
            isAutoReading -> {
                isAutoReading = false
                autoReadProgressState.floatValue = 0f
            }
            else -> requestExitReader()
        }
    }

    val currentPageHighlights = remember(state.highlights, state.currentChapterIndex, palette.isDark) {
        state.highlights
            .filter { it.chapterIndex == state.currentChapterIndex }
            .map { hl ->
                val hlColor = if (
                    hl.style.equals("UNDERLINE", ignoreCase = true) ||
                    hl.style.equals("WAVY", ignoreCase = true)
                ) {
                    ReaderThemes.highlightStrokeFor(hl.colorHex, palette.isDark)
                } else {
                    ReaderThemes.highlightFillFor(hl.colorHex, palette.isDark)
                }
                PageHighlightOverlay(
                    startOffset = hl.startOffset,
                    endOffset = hl.endOffset,
                    colorInt = hlColor.toArgb(),
                    style = hl.style
                )
            }
    }

    val isCurrentBookmarked = remember(state.bookmarks, state.currentChapterIndex, state.currentCharOffset) {
        state.bookmarks.any {
            it.chapterIndex == state.currentChapterIndex &&
                abs(it.charOffset - state.currentCharOffset) < 60
        }
    }

    val autoReadProgressProvider = remember(isAutoReading, config.autoReadMode, autoReadProgressState) {
        if (isAutoReading && config.autoReadMode != AutoReadMode.TIMED_FLIP) {
            { autoReadProgressState.floatValue }
        } else {
            null
        }
    }

    // 零抖动真·AGSL 液态玻璃架构：
    // - 翻页模式（PAGINATED）：通过 PageSnapshotBackdrop 直接复用 PageTurnCanvas 当前页 Bitmap 精确对齐屏幕坐标，
    //   底层正文画布永远无需挂载/卸载 Modifier.layerBackdrop，彻底根治拉起/收起菜单时的 1px 亚像素抖动与 FBO 切换闪烁，
    //   同时 100% 保留真·AGSL 实时高斯模糊与镜面高光的液态玻璃质感！
    // - 滚动模式（SCROLLED）：无单页 Bitmap，稳定常驻 layerBackdrop（不动态拆装），同样零热切换抖动。
    val chromeCorner = glassCornerRadius(GlassTier.CHROME, config.cornerRadiusStyle)
    // 绝不在外层 BoxWithConstraints 读取 bottomBarHeightPxState.intValue，仅延后传入 ReaderScrubPreviewCard 内部读取
    val bottomBarHeightPxState = remember { mutableIntStateOf(0) }

    val hasVisibleGlassOverlay = showControls ||
        showSettingsPanel ||
        showDrawer ||
        showTtsSheet ||
        showAmbientDialog ||
        showBrightnessBar ||
        state.selectionRange != null ||
        state.showDictPopup ||
        aiPanelMode != AiPanelMode.CLOSED ||
        isTtsActive ||
        isFocusPillRunning ||
        isFocusEyeBreakVisible ||
        pinchHudFontSizeSp != null ||
        isAutoReading ||
        jumpBackTarget != null ||
        hasActiveConflict ||
        ttsPickSentenceMode
    val latestHasVisibleGlassOverlay = rememberUpdatedState(hasVisibleGlassOverlay)
    val pageBmpRef = remember { PageBmpRef() }
    // 仅在 PageSnapshotBackdrop.drawBackdrop（DrawScope）内读取，绝不在 ReaderScreen 组合体读取
    val backdropSnapshotVersion = remember { mutableIntStateOf(0) }
    var keepReaderBackdropAlive by remember { mutableStateOf(hasVisibleGlassOverlay) }
    LaunchedEffect(hasVisibleGlassOverlay, config.motionStyle, config.motionSpeedScale, config.eInkFastMode) {
        if (hasVisibleGlassOverlay) {
            keepReaderBackdropAlive = true
            backdropSnapshotVersion.intValue += 1
        } else {
            val keepMs = LuminaMotion.durationMs(280, config).toLong()
            if (keepMs > 0L) delay(keepMs + 60L)
            keepReaderBackdropAlive = false
        }
    }
    val effectiveGlassOverlayActive = hasVisibleGlassOverlay || keepReaderBackdropAlive
    val isScrolledMode = config.readingMode == ReadingMode.SCROLLED
    val agslCapable = !config.eInkFastMode &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        config.glassMode == GlassMode.LIQUID_BLUR
    val enableScrolledAgslBackdrop = effectiveGlassOverlayActive && isScrolledMode && agslCapable
    val enableHazeReaderFallback = effectiveGlassOverlayActive &&
        !config.eInkFastMode &&
        !agslCapable &&
        config.glassMode == GlassMode.LIQUID_BLUR

    val latestPaletteBg by rememberUpdatedState(palette.background)
    val effectiveWarmthAlpha = if (config.eyeCareWarmth > 0.01f && (!config.eyeCareNightOnly || palette.isDark)) {
        config.eyeCareWarmth.coerceIn(0f, 0.60f) * 0.28f
    } else 0f
    val latestWarmthColor by rememberUpdatedState(
        if (effectiveWarmthAlpha > 0.001f) Color(0xFFFFB74D).copy(alpha = effectiveWarmthAlpha) else Color.Transparent
    )

    val readerHazeState = rememberHazeState()
    val scrolledLayerBackdrop = rememberLayerBackdrop()
    val pageSnapshotBackdrop = remember {
        PageSnapshotBackdrop(
            bitmapProvider = { pageBmpRef.bmp },
            versionProvider = { backdropSnapshotVersion.intValue },
            originProvider = { pageBmpRef.origin },
            fallbackColorProvider = { latestPaletteBg },
            warmthOverlayProvider = { latestWarmthColor }
        )
    }
    val activeReaderBackdrop = when {
        !agslCapable -> null
        isScrolledMode -> scrolledLayerBackdrop
        else -> pageSnapshotBackdrop
    }

    LuminaTheme(palette = palette) {
        CompositionLocalProvider(
            LocalLuminaBackdrop provides activeReaderBackdrop,
            LocalLuminaHazeState provides if (enableHazeReaderFallback) readerHazeState else null,
            LocalGlassPureFrostMode provides true
        ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background)
        ) {
            val isWideAiHost = !layout.isCompact && maxWidth >= 600.dp
            val isAiPanelVisible = aiPanelMode == AiPanelMode.DOCKED_SPLIT || aiPanelMode == AiPanelMode.EXPANDED_CHAT
            val preferredTabletWidthDp = config.aiTabletWidthDp.coerceIn(310f, (maxWidth.value * 0.56f).coerceAtLeast(380f)).dp
            val tabletAiWidthDp = if (isWideAiHost && isAiPanelVisible) preferredTabletWidthDp else 0.dp
            // 手机端：分屏与沉浸互切及拖拽预览期间，锁定底层阅读视口高度避免整本重排卡顿
            val phoneDockedFraction = if (phoneAiDetent == PhoneAiDetent.EXPANDED) {
                PhoneAiDetent.HALF.fraction
            } else {
                phoneAiDetent.fraction
            }
            val phoneDockedAiHeightDp = if (!isWideAiHost) {
                (maxHeight * phoneDockedFraction).coerceAtLeast(240.dp)
            } else {
                0.dp
            }
            val phoneActiveSplitHeightDp = if (!isWideAiHost && isAiPanelVisible) phoneDockedAiHeightDp else 0.dp
            val readerWidthDp = (maxWidth - tabletAiWidthDp).coerceAtLeast(220.dp)
            val readerHeightDp = (maxHeight - phoneActiveSplitHeightDp).coerceAtLeast(220.dp)
            val widthPx = with(density) { readerWidthDp.toPx().roundToInt() }
            val heightPx = with(density) { readerHeightDp.toPx().roundToInt() }
            val fullWidthPx = with(density) { maxWidth.toPx() }
            val fullHeightPx = with(density) { maxHeight.toPx() }
            val effectiveMarginH = if (readerWidthDp < 520.dp) {
                minOf(layout.effectiveHorizontalMarginDp(config), 22f)
            } else {
                layout.effectiveHorizontalMarginDp(config)
            }
            val useDoubleColumn = readerWidthDp >= 580.dp && layout.shouldUseDoubleColumn(config)

            LaunchedEffect(widthPx, heightPx, effectiveMarginH, useDoubleColumn, aiTabletDragging) {
                if (aiTabletDragging) return@LaunchedEffect
                viewModel.onViewportChanged(
                    ReaderViewport(
                        widthPx = widthPx,
                        heightPx = heightPx,
                        density = density.density,
                        scaledDensity = density.fontScale * density.density,
                        effectiveMarginHorizontalDp = effectiveMarginH,
                        useDoubleColumn = useDoubleColumn
                    )
                )
            }

            // 阅读正文主画布：翻页模式全程 0 layerBackdrop 侵入（120Hz 原生直出、绝对零抖动）；仅滚动模式常驻 layerBackdrop
            val readerCaptureModifier = when {
                enableScrolledAgslBackdrop -> Modifier.layerBackdrop(scrolledLayerBackdrop)
                enableHazeReaderFallback -> Modifier.hazeSource(state = readerHazeState)
                else -> Modifier
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(readerCaptureModifier)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .width(readerWidthDp)
                        .height(readerHeightDp)
                        .onGloballyPositioned { coords ->
                            if (coords.isAttached) {
                                val p = coords.positionInWindow()
                                if (p != pageBmpRef.origin) {
                                    pageBmpRef.origin = p
                                    if (latestHasVisibleGlassOverlay.value) {
                                        backdropSnapshotVersion.intValue += 1
                                    }
                                }
                            }
                        }
                ) {
                    val tapTextForTtsActive = ttsPickSentenceMode || (isTtsActiveForBook && config.ttsTapToJumpEnabled)
                    when {
                        state.isLoading -> {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = palette.accent, strokeWidth = 2.5.dp)
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Text("正在排印书页...", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }

                        state.errorMessage != null -> {
                            val errMsg = state.errorMessage.orEmpty()
                            val canSwitchOnline = state.bookEntity?.originType == com.luminaread.app.core.model.BookOriginType.ONLINE.name
                            Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(errMsg, color = palette.textPrimary, textAlign = TextAlign.Center)
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        if (canSwitchOnline) {
                                            com.luminaread.app.ui.components.LuminaPrimaryButton(
                                                onClick = { showSwitchSourceDialog = true }
                                            ) { Text("一键换源继续读") }
                                            com.luminaread.app.ui.components.LuminaSecondaryButton(
                                                onClick = {
                                                    if (state.parsedBook == null) {
                                                        viewModel.openBook(bookId)
                                                    } else {
                                                        viewModel.loadChapter(
                                                            chapterIndex = state.currentChapterIndex,
                                                            targetCharOffset = state.currentCharOffset,
                                                            isInitial = false
                                                        )
                                                    }
                                                }
                                            ) { Text(if (state.parsedBook == null) "重试加载" else "重试本章") }
                                        } else {
                                            com.luminaread.app.ui.components.LuminaPrimaryButton(onClick = onBack) {
                                                Text("返回书架")
                                            }
                                        }
                                    }
                                    if (canSwitchOnline) {
                                        TextButton(onClick = onBack) {
                                            Text("返回书架", color = palette.textSecondary)
                                        }
                                    }
                                }
                            }
                        }

                        config.readingMode == ReadingMode.SCROLLED -> {
                            ScrolledReaderContent(
                                chapters = state.loadedScrollChapters.ifEmpty { listOfNotNull(state.currentChapterContent) },
                                currentChapterIndex = state.currentChapterIndex,
                                currentCharOffset = state.currentCharOffset,
                                scrollJumpNonce = state.scrollJumpNonce,
                                scrollPageRequest = scrollPageRequest,
                                config = config,
                                customFonts = state.prefsState.customFonts,
                                highlights = state.highlights,
                                selection = state.selectionRange,
                                ttsHighlightRange = activeTtsRange,
                                ttsTapToJumpEnabled = tapTextForTtsActive,
                                isAutoReading = isAutoReading,
                                autoReadPaused = autoReadPaused,
                                onTapCharOffsetForTts = { charOffset ->
                                    startTtsFrom(charOffset, null)
                                    ttsPickSentenceMode = false
                                },
                                marginHorizontalDp = effectiveMarginH,
                                onResolveImage = viewModel::resolveImageFile,
                                onImageClick = { imgFile -> lightboxImageFile = imgFile },
                                onCenterTap = {
                                    viewModel.onUserInteraction()
                                    if (state.selectionRange != null) viewModel.clearSelection()
                                    else showControls = !showControls
                                },
                                onLongPressText = { range, x, y, bounds ->
                                    viewModel.selectTextManually(range, x, y, bounds)
                                },
                                onStylusCommitText = { range, x, y, bounds ->
                                    viewModel.commitStylusDirectHighlight(range, x, y, bounds)
                                },
                                onTapExistingHighlight = { hl, x, y, bounds ->
                                    viewModel.selectExistingHighlight(hl, x, y, bounds)
                                },
                                onStylusEraseHighlightAtOffset = { chIdx, offset ->
                                    viewModel.eraseHighlightAtOffset(chIdx, offset)
                                },
                                onSelectionDraggingChanged = { dragging -> isDraggingSelection = dragging },
                                onReachEnd = { viewModel.appendNextScrollChapter() },
                                onScrollChapterChanged = { chIdx, offset ->
                                    viewModel.onScrollPositionChanged(
                                        chIdx,
                                        offset,
                                        isTtsPlaying = ttsManager.state.value.isPlaying
                                    )
                                }
                            )
                        }

                        else -> {
                            val curr = state.pages.getOrNull(state.currentPageIndex)
                            val atomicSpec = state.activeLayoutSpec
                            // 始终保持 PageTurnCanvas 挂载不卸载：分屏开合/调宽/收起气泡期间保留旧帧不闪白、不拉伸
                            if (curr != null && atomicSpec != null) {
                                val prev = if (state.currentPageIndex > 0) {
                                    state.pages.getOrNull(state.currentPageIndex - 1)
                                } else {
                                    state.prevChapterLastPage
                                }
                                val next = if (state.currentPageIndex < state.pages.lastIndex) {
                                    state.pages.getOrNull(state.currentPageIndex + 1)
                                } else {
                                    state.nextChapterFirstPage
                                }

                                PageTurnCanvas(
                                    currentPage = curr,
                                    prevPage = prev,
                                    nextPage = next,
                                    spec = atomicSpec,
                                    renderer = pageRenderer,
                                    effect = config.pageTurnEffect,
                                    bookId = bookId,
                                    tapZoneScheme = config.tapZoneScheme,
                                    bookTitle = state.bookEntity?.title.orEmpty(),
                                    batteryPercent = batteryPercent,
                                    overallProgress = state.overallProgress,
                                    totalPagesInChapter = state.pages.size.coerceAtLeast(1),
                                    highlights = currentPageHighlights,
                                    selection = state.selectionRange,
                                    focusGuideEnabled = config.focusGuideEnabled,
                                    isAutoReading = isAutoReading,
                                    autoReadProgressProvider = autoReadProgressProvider,
                                    ttsHighlightRange = activeTtsRange,
                                    onPinchFontScale = { scale ->
                                        val newSize = (config.fontSizeSp * scale).coerceIn(12f, 32f)
                                        pinchHudFontSizeSp = newSize
                                        viewModel.updateConfig(
                                            { it.copy(fontSizeSp = newSize) },
                                            { it.copy(fontSizeSp = newSize) }
                                        )
                                    },
                                    onNextPage = {
                                        if (isAutoReading) autoReadProgressState.floatValue = 0f
                                        viewModel.goToNextPage(isTtsPlaying = ttsManager.state.value.isPlaying)
                                    },
                                    onPrevPage = {
                                        if (isAutoReading) autoReadProgressState.floatValue = 0f
                                        viewModel.goToPrevPage()
                                    },
                                    onCenterTap = {
                                        viewModel.onUserInteraction()
                                        if (state.selectionRange != null || state.showDictPopup) {
                                            viewModel.clearSelection()
                                        } else {
                                            showControls = !showControls
                                        }
                                    },
                                    onTapZoneAction = { action ->
                                        viewModel.onUserInteraction()
                                        when (action) {
                                            TapZoneAction.TOGGLE_BOOKMARK -> viewModel.toggleBookmarkAtCurrentPage()
                                            TapZoneAction.TOGGLE_DARK -> viewModel.toggleDarkQuickly()
                                            TapZoneAction.TOGGLE_AUTO_READ -> {
                                                isAutoReading = !isAutoReading
                                                onShowMessage(if (isAutoReading) "已开启自动阅读" else "已暂停自动阅读")
                                            }
                                            TapZoneAction.TOGGLE_TTS -> {
                                                val curTts = ttsManager.state.value
                                                if (curTts.isPlaying && curTts.bookId == bookId) {
                                                    ttsManager.pause()
                                                } else {
                                                    showTtsSheet = true
                                                }
                                            }
                                            else -> showControls = !showControls
                                        }
                                    },
                                    onAutoReadSpeedDelta = { delta ->
                                        val nextSpeed = (config.autoReadSpeedWpm + delta).coerceIn(150, 1200)
                                        viewModel.updateGlobalConfig { it.copy(autoReadSpeedWpm = nextSpeed) }
                                    },
                                    onLongPressWord = { x, y, page ->
                                        viewModel.onLongPressWordOnPage(x, y, page)
                                    },
                                    layoutEngine = layoutEngine,
                                    onSelectionRangeChanged = { s, e, ax, ay ->
                                        viewModel.updateSelectionOffsets(s, e, ax, ay, preserveEditingHighlight = false)
                                    },
                                    onSelectionHandleAdjusted = { s, e, ax, ay ->
                                        viewModel.updateSelectionOffsets(s, e, ax, ay, preserveEditingHighlight = true)
                                    },
                                    onSelectionDraggingChanged = { dragging ->
                                        isDraggingSelection = dragging
                                        if (!dragging) {
                                            viewModel.commitEditingHighlightRangeIfNeeded()
                                        }
                                    },
                                    onClearSelection = { viewModel.clearSelection() },
                                    onStylusCommitHighlight = { s, e, ax, ay ->
                                        val ch = state.currentChapterContent
                                        if (ch != null) {
                                            val range = com.luminaread.app.core.reader.PageLayoutEngine.buildSelectionRange(
                                                ch.chapterIndex, ch.plainText, s, e
                                            )
                                            if (range != null) {
                                                viewModel.commitStylusDirectHighlight(range, ax, ay)
                                            }
                                        }
                                    },
                                    onStylusEraseAtOffset = { chIdx, charOff ->
                                        viewModel.eraseHighlightAtOffset(chIdx, charOff)
                                    },
                                    onTapExistingHighlightAtOffset = { chIdx, charOff, x, y ->
                                        val hit = com.luminaread.app.core.reader.SelectionAndStylusPolicy.findHighlightAtOffset(
                                            highlights = state.highlights.filter { it.chapterIndex == chIdx },
                                            charOffset = charOff,
                                            startOf = { it.startOffset },
                                            endOf = { it.endOffset }
                                        )
                                        if (hit != null) {
                                            viewModel.selectExistingHighlight(hit, x, y)
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                    onTapImage = { path ->
                                        viewModel.resolveImageFile(path)?.let { lightboxImageFile = it }
                                    },
                                    onTapFootnotes = { list ->
                                        activeFootnotes = list
                                    },
                                    stylusPreviewColorInt = remember(
                                        config.lastHighlightColorHex,
                                        config.lastHighlightStyle,
                                        palette.isDark
                                    ) {
                                        val isLine = config.lastHighlightStyle.equals("UNDERLINE", ignoreCase = true) ||
                                            config.lastHighlightStyle.equals("WAVY", ignoreCase = true)
                                        val c = if (isLine) {
                                            ReaderThemes.highlightStrokeFor(config.lastHighlightColorHex, palette.isDark)
                                        } else {
                                            ReaderThemes.highlightFillFor(config.lastHighlightColorHex, palette.isDark)
                                        }
                                        c.toArgb()
                                    },
                                    stylusPreviewStyle = config.lastHighlightStyle,
                                    ttsTapToJumpEnabled = tapTextForTtsActive,
                                    onTapCharOffsetForTts = { charOffset ->
                                        startTtsFrom(charOffset, null)
                                        ttsPickSentenceMode = false
                                    },
                                    onInteraction = { viewModel.onUserInteraction() },
                                    externalTurnRequest = externalTurnRequest,
                                    onCurrentPageBitmapChanged = { bmp, ver ->
                                        pageBmpRef.bmp = bmp
                                        pageBmpRef.ver = ver
                                        if (latestHasVisibleGlassOverlay.value) {
                                            backdropSnapshotVersion.intValue += 1
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                // 旋转屏尺寸变化瞬间安全纯背景过渡，杜绝旧竖屏页错画到横屏！
                                Box(modifier = Modifier.fillMaxSize().background(palette.background))
                            }
                        }
                    }
                } // end reader viewport box
            } // end readerCapture Box

            // 划词与词典浮层限定在阅读视口内，防止与右侧/底部 AI 分栏碰撞
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .width(readerWidthDp)
                    .height(readerHeightDp)
            ) {
                // 重排微提示（分屏拖拽时轻量指示，带柔和淡入淡出）
                AnimatedVisibility(
                    visible = state.isPaginating && !state.isLoading,
                    enter = LuminaMotion.pillEnter(config),
                    exit = LuminaMotion.pillExit(config),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 18.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(PaginatingHintShape)
                            .background(palette.surface.copy(alpha = 0.88f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("正在适配窗口...", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                    }
                }

                // 划词 & 已有高亮直编浮动操作条（按选区真实外接框智能避让，拖动手柄期间自动隐藏，松手即现）
                val selection = state.selectionRange
                var cachedSelectionForExit by remember { mutableStateOf(selection) }
                if (selection != null) cachedSelectionForExit = selection
                val editingHighlight = remember(state.editingHighlightId, state.highlights) {
                    state.editingHighlightId?.let { id -> state.highlights.firstOrNull { it.id == id } }
                }
                AnimatedVisibility(
                    visible = selection != null && !state.showDictPopup && !isDraggingSelection,
                    enter = LuminaMotion.pillEnter(config),
                    exit = LuminaMotion.pillExit(config)
                ) {
                    val activeSelection = selection ?: cachedSelectionForExit
                    if (activeSelection != null) {
                        val effectiveBarStyle = editingHighlight?.style?.ifBlank { "HIGHLIGHT" }
                            ?: config.lastHighlightStyle.ifBlank { "HIGHLIGHT" }
                        val effectiveBarColor = editingHighlight?.colorHex
                            ?: config.lastHighlightColorHex
                        TextSelectionActionBar(
                            anchorXPx = state.selectionAnchorX,
                            anchorYPx = state.selectionAnchorY,
                            selectedText = activeSelection.selectedText,
                            selectionBoundsBox = state.selectionBoundsBox,
                            editingHighlightId = editingHighlight?.id,
                            activeColorHex = effectiveBarColor,
                            initialHighlightStyle = effectiveBarStyle,
                            onCopy = {
                                copyPlainText(context, "LuminaRead", activeSelection.selectedText)
                                onShowMessage("已复制选中文本")
                                viewModel.clearSelection()
                            },
                            onHighlight = { hex ->
                                if (editingHighlight != null) {
                                    viewModel.updateEditingHighlight(editingHighlight.id, hex, effectiveBarStyle)
                                } else {
                                    viewModel.addHighlight(activeSelection, hex, style = effectiveBarStyle)
                                    viewModel.clearSelection()
                                }
                            },
                            onHighlightWithStyle = { hex, style ->
                                if (editingHighlight != null) {
                                    viewModel.updateEditingHighlight(editingHighlight.id, hex, style)
                                } else {
                                    viewModel.addHighlight(activeSelection, hex, style = style)
                                    viewModel.clearSelection()
                                }
                            },
                            onStyleChanged = { newStyle ->
                                if (editingHighlight != null) {
                                    viewModel.updateEditingHighlight(editingHighlight.id, editingHighlight.colorHex, newStyle)
                                } else {
                                    viewModel.updateGlobalConfig { it.copy(lastHighlightStyle = newStyle) }
                                }
                            },
                            onDeleteHighlight = editingHighlight?.let { hl ->
                                {
                                    viewModel.deleteHighlight(hl.id)
                                    viewModel.clearSelection()
                                    onShowMessage("已删除高亮")
                                }
                            },
                            onWriteNote = { showNoteDialog = true },
                            onLookupDict = { viewModel.lookupSelectionInDict() },
                            onCreateQuoteCard = {
                                quoteCardText = activeSelection.selectedText
                                viewModel.clearSelection()
                            },
                            onExpandSentence = { viewModel.expandSelectionToSentence() },
                            onExpandParagraph = { viewModel.expandSelectionToParagraph() },
                            onAskAi = {
                                viewModel.setAiPendingQuote(activeSelection)
                                viewModel.clearSelection()
                                viewModel.refreshAiContextEstimate()
                                aiHasUnreadWhileMinimized = false
                                if (aiPanelMode == AiPanelMode.CLOSED || aiPanelMode == AiPanelMode.MINIMIZED) {
                                    aiPanelMode = AiPanelMode.DOCKED_SPLIT
                                    aiLastOpenMode = AiPanelMode.DOCKED_SPLIT
                                }
                                showControls = false
                            },
                            onStartTtsFromHere = {
                                startTtsFrom(activeSelection.startOffset, null)
                                viewModel.clearSelection()
                                onShowMessage("已从选中位置开始听书")
                            },
                            onPurifySelected = {
                                quickPurifySeedText = activeSelection.selectedText.trim()
                                viewModel.clearSelection()
                            },
                            onDismiss = { viewModel.clearSelection() }
                        )
                    }
                }

                // 离线中英双词典气泡卡片（零位移纯淡入淡出，彻底消除玻璃缩放扫过正文黑字导致的阴影闪烁）
                AnimatedVisibility(
                    visible = state.showDictPopup && selection != null,
                    enter = if (LuminaMotion.isMotionDisabled(config)) EnterTransition.None else fadeIn(tween(120)),
                    exit = if (LuminaMotion.isMotionDisabled(config)) ExitTransition.None else fadeOut(tween(90))
                ) {
                    val activeSelection = selection ?: cachedSelectionForExit
                    if (activeSelection != null) {
                        DictPopupCard(
                            word = activeSelection.selectedText,
                            anchorXPx = state.selectionAnchorX,
                            anchorYPx = state.selectionAnchorY,
                            isLoading = state.isLookingUpDict,
                            result = state.dictResult,
                            errorMessage = state.dictError,
                            onSaveAsNote = {
                                viewModel.saveDictResultAsNote()
                                viewModel.clearSelection()
                            },
                            onCopy = { text ->
                                copyPlainText(context, "LuminaRead Dict", text)
                                onShowMessage("已复制词典释义")
                            },
                            onAskAiFallback = {
                                val sel = activeSelection
                                viewModel.clearSelection()
                                viewModel.setAiPendingQuote(sel)
                                aiPanelMode = AiPanelMode.DOCKED_SPLIT
                                aiLastOpenMode = AiPanelMode.DOCKED_SPLIT
                                viewModel.refreshAiContextEstimate()
                            },
                            onDismiss = { viewModel.clearSelection() }
                        )
                    }
                }
            } // end reader overlays box

            // 点击空白区域退出控制菜单
            if (showControls && !showSettingsPanel && !showDrawer && !showTtsSheet && aiPanelMode != AiPanelMode.EXPANDED_CHAT) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { showControls = false }
                        )
                )
            }

            // 仅读取稳定 IgnoringVisibility Insets 并与系统状态栏显隐策略保持唯一真相源对齐，消除拉起菜单时整页重组与顶部撞车/空留白
            val bottomBarInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
            val topBarInset = com.luminaread.app.ui.glass.resolveReaderOverlayTopInsetDp(
                statusBarMode = config.statusBarMode,
                extendIntoCutout = config.extendIntoCutout,
                statusBarTopDp = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
                cutoutTopDp = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
            )

            // 顶部液态玻璃轻量控制栏 + 独立悬浮「最近阅读」胶囊条（平板 AI 分屏时严格约束在左侧正文宽度内，零重叠）
            ReaderTopControlBar(
                visible = showControls && !showSettingsPanel && !showDrawer && !showTtsSheet && !showAmbientDialog && aiPanelMode != AiPanelMode.EXPANDED_CHAT,
                bookId = bookId,
                bookEntity = state.bookEntity,
                currentChapterTitle = state.currentChapterContent?.title.orEmpty(),
                recentBooks = state.recentBooks,
                config = config,
                topBarInset = topBarInset,
                chromeCorner = chromeCorner,
                isAmbientActive = isAmbientRunning || config.eyeCareWarmth > 0.01f || isFocusPillRunning,
                isCurrentBookmarked = isCurrentBookmarked,
                onRequestExit = requestExitReader,
                onOpenAmbient = {
                    showAmbientDialog = true
                    showControls = false
                },
                onToggleAiPanel = {
                    viewModel.refreshAiContextEstimate()
                    aiHasUnreadWhileMinimized = false
                    aiPanelMode = if (isAiPanelVisible) AiPanelMode.CLOSED else AiPanelMode.DOCKED_SPLIT
                    if (aiPanelMode == AiPanelMode.DOCKED_SPLIT) aiLastOpenMode = AiPanelMode.DOCKED_SPLIT
                    showControls = false
                },
                onOpenDownloadScope = {
                    showDownloadScopeDialog = true
                    showControls = false
                },
                onPromoteToShelf = viewModel::promoteCurrentBookToShelf,
                onOpenSwitchSource = {
                    showSwitchSourceDialog = true
                    showControls = false
                },
                onOpenSearch = {
                    drawerInitialTab = 3
                    showDrawer = true
                    showControls = false
                },
                onToggleBookmark = { viewModel.toggleBookmarkAtCurrentPage() },
                onSwitchBook = { targetId ->
                    viewModel.saveProgressNow(force = true)
                    onSwitchBook(targetId)
                },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .width(readerWidthDp)
            )

            // 底部液态玻璃轻量控制栏（含本章剩余阅读时长 ETA，纯内存零查库）
            val currentChapterTotalChars = state.currentChapterContent?.charCount
                ?: state.currentChapterContent?.plainText?.length
                ?: state.parsedBook?.spine?.getOrNull(state.currentChapterIndex)?.charCount
                ?: 0
            val currentChapterEta = remember(
                currentChapterTotalChars,
                state.currentCharOffset,
                userReadingSpeedCpm,
                state.currentPageIndex,
                state.pages.size
            ) {
                ReadingEtaCalculator.calculateChapterEta(
                    chapterTotalChars = currentChapterTotalChars,
                    currentCharOffset = state.currentCharOffset,
                    charsPerMinute = userReadingSpeedCpm,
                    currentPageIndex = if (state.pages.isNotEmpty()) state.currentPageIndex else null,
                    totalPagesInChapter = if (state.pages.isNotEmpty()) state.pages.size else null
                )
            }
            val bottomBarVisible = showControls && !showSettingsPanel && !showDrawer && !showTtsSheet && !showAmbientDialog
            ReaderBottomControlBar(
                visible = bottomBarVisible,
                config = config,
                currentChapterIndex = state.currentChapterIndex,
                chapterCount = state.parsedBook?.spine?.size ?: 1,
                overallProgress = state.overallProgress,
                chapterEtaText = currentChapterEta.displayText,
                isScrubbingProgress = isScrubbingProgress,
                scrubbingProgress = scrubbingProgress,
                isTtsPlaying = isTtsPlaying,
                isAutoReading = isAutoReading,
                showBrightnessBar = showBrightnessBar,
                bottomBarInset = bottomBarInset,
                chromeCorner = chromeCorner,
                onBottomBarHeightChanged = { bottomBarHeightPxState.intValue = it },
                onBrightnessChange = { v ->
                    viewModel.updateConfig(
                        { it.copy(brightnessOverride = v) },
                        { it.copy(brightnessOverride = v) }
                    )
                },
                onPrevChapter = {
                    if (state.currentChapterIndex > 0) {
                        jumpBackTarget = JumpBackAnchor(
                            state.currentChapterIndex,
                            state.currentCharOffset,
                            state.currentChapterContent?.title.orEmpty()
                        )
                        viewModel.loadChapter(state.currentChapterIndex - 1, 0)
                    }
                },
                onNextChapter = {
                    val last = (state.parsedBook?.spine?.size ?: 1) - 1
                    if (state.currentChapterIndex < last) {
                        jumpBackTarget = JumpBackAnchor(
                            state.currentChapterIndex,
                            state.currentCharOffset,
                            state.currentChapterContent?.title.orEmpty()
                        )
                        viewModel.loadChapter(state.currentChapterIndex + 1, 0)
                    }
                },
                onScrubChange = { v ->
                    if (!isScrubbingProgress) isScrubbingProgress = true
                    scrubbingProgress = v
                },
                onScrubFinished = {
                    if (isScrubbingProgress) {
                        jumpBackTarget = JumpBackAnchor(
                            state.currentChapterIndex,
                            state.currentCharOffset,
                            state.currentChapterContent?.title.orEmpty()
                        )
                        viewModel.seekToOverallProgress(scrubbingProgress)
                        isScrubbingProgress = false
                    }
                },
                onOpenToc = {
                    drawerInitialTab = 0
                    showDrawer = true
                    showControls = false
                },
                onOpenTts = {
                    showTtsSheet = true
                    showControls = false
                },
                onToggleAutoRead = {
                    val nextAuto = !isAutoReading
                    if (nextAuto && ttsManager.state.value.isPlaying) {
                        ttsManager.stop()
                    }
                    isAutoReading = nextAuto
                    if (nextAuto) showControls = false
                },
                onToggleFocusGuide = {
                    val next = !config.focusGuideEnabled
                    viewModel.updateGlobalConfig { it.copy(focusGuideEnabled = next) }
                },
                onToggleBrightnessBar = { showBrightnessBar = !showBrightnessBar },
                onToggleDarkMode = { viewModel.toggleDarkQuickly() },
                onOpenSettings = {
                    showSettingsPanel = true
                    showControls = false
                },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .width(readerWidthDp)
            )

            // 解耦至底栏外层的拖动进度悬浮预览卡（平板 AI 分屏时严格留在左侧正文视口居中）
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .width(readerWidthDp),
                contentAlignment = Alignment.BottomCenter
            ) {
                ReaderScrubPreviewCard(
                    visible = bottomBarVisible && isScrubbingProgress,
                    scrubbingProgress = scrubbingProgress,
                    spine = state.parsedBook?.spine.orEmpty(),
                    totalCharCount = state.parsedBook?.totalCharCount ?: 0L,
                    config = config,
                    bottomBarHeightPxState = bottomBarHeightPxState,
                    currentChapterIndex = state.currentChapterIndex,
                    chapterEtaText = currentChapterEta.displayText,
                    readingSpeedCpm = userReadingSpeedCpm,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            // Readest 美化与排版面板（宽屏/中屏双层滑入滑出，手机原生液态玻璃抽屉）
            ReaderSettingsPanel(
                visible = showSettingsPanel,
                config = config,
                customFonts = state.prefsState.customFonts,
                settingsScope = state.settingsScope,
                hasBookOverride = state.hasBookOverride,
                currentBookId = state.bookId,
                currentBookTitle = state.bookEntity?.title,
                onScopeChange = viewModel::setSettingsScope,
                onUpdateConfig = viewModel::updateConfig,
                onClearBookOverrides = viewModel::clearBookOverrides,
                onImportFont = viewModel::importCustomFont,
                onRemoveFont = viewModel::removeCustomFont,
                onDismiss = { showSettingsPanel = false }
            )

            // 目录 / 书签 / 批注 / 全书搜索 侧边抽屉
            ReaderDrawerPanel(
                visible = showDrawer,
                initialTab = drawerInitialTab,
                state = state,
                onJumpToChapter = { chIdx, offset ->
                    val farJump = chIdx != state.currentChapterIndex || abs(offset - state.currentCharOffset) > 400
                    if (farJump && jumpBackTarget == null) {
                        jumpBackTarget = JumpBackAnchor(
                            chapterIndex = state.currentChapterIndex,
                            charOffset = state.currentCharOffset,
                            chapterTitle = state.currentChapterContent?.title.orEmpty()
                        )
                    }
                    viewModel.loadChapter(chIdx, offset)
                    showDrawer = false
                },
                onJumpToTocItem = { tocItem ->
                    val farJump = tocItem.chapterIndex != state.currentChapterIndex || !tocItem.anchor.isNullOrBlank()
                    if (farJump && jumpBackTarget == null) {
                        jumpBackTarget = JumpBackAnchor(
                            chapterIndex = state.currentChapterIndex,
                            charOffset = state.currentCharOffset,
                            chapterTitle = state.currentChapterContent?.title.orEmpty()
                        )
                    }
                    viewModel.jumpToTocItem(tocItem)
                    showDrawer = false
                },
                onJumpToSearchHit = { chIdx, offset, query ->
                    val farJump = chIdx != state.currentChapterIndex || abs(offset - state.currentCharOffset) > 400
                    if (farJump && jumpBackTarget == null) {
                        jumpBackTarget = JumpBackAnchor(
                            chapterIndex = state.currentChapterIndex,
                            charOffset = state.currentCharOffset,
                            chapterTitle = state.currentChapterContent?.title.orEmpty()
                        )
                    }
                    viewModel.loadChapter(chIdx, offset, searchHighlightQuery = query)
                    showDrawer = false
                },
                onDeleteBookmark = viewModel::deleteBookmark,
                onDeleteHighlight = viewModel::deleteHighlight,
                onSearchInBook = viewModel::searchInBook,
                onExportNotesMarkdown = {
                    val fileName = NotesMarkdownExporter.sanitizeFileName(state.bookEntity?.title.orEmpty())
                    exportNotesLauncher.launch(fileName)
                },
                onShareNotesMarkdown = {
                    uiScope.launch {
                        val md = withContext(Dispatchers.Default) { buildNotesMarkdown() }
                        val file = withContext(Dispatchers.IO) {
                            val dir = File(context.cacheDir, "shared_notes").apply { mkdirs() }
                            val f = File(dir, NotesMarkdownExporter.sanitizeFileName(state.bookEntity?.title.orEmpty()))
                            f.writeText(md, Charsets.UTF_8)
                            f
                        }
                        runCatching {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/markdown"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_SUBJECT, "《${state.bookEntity?.title.orEmpty()}》读书笔记")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "分享读书笔记"))
                        }.onFailure {
                            onShowMessage("分享失败：${it.message}")
                        }
                    }
                },
                onDismiss = { showDrawer = false }
            )

            if (showPreviewExitDialog) {
                ReaderPreviewExitDialog(
                    bookTitle = state.bookEntity?.title.orEmpty(),
                    onPromoteAndExit = {
                        viewModel.promoteCurrentBookToShelf()
                        showPreviewExitDialog = false
                        onBack()
                    },
                    onExitDirectly = {
                        showPreviewExitDialog = false
                        onBack()
                    },
                    onDismiss = { showPreviewExitDialog = false }
                )
            }

            val downloadBook = state.bookEntity
            if (showDownloadScopeDialog && downloadBook != null) {
                ReaderDownloadScopeDialog(
                    book = downloadBook,
                    cachedChapterCount = state.cachedChapterIndices.size,
                    onShowMessage = onShowMessage,
                    onDismiss = { showDownloadScopeDialog = false }
                )
            }

            // 双指捏合实时字号气泡 HUD
            ReaderPinchFontHud(
                pinchHudFontSizeSp = pinchHudFontSizeSp,
                config = config,
                onAutoDismiss = { fs -> if (pinchHudFontSizeSp == fs) pinchHudFontSizeSp = null },
                modifier = Modifier.align(Alignment.Center)
            )

            // 听书「点文选句」引导胶囊（平板分屏居中于正文区）
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .width(readerWidthDp),
                contentAlignment = Alignment.TopCenter
            ) {
                ReaderTtsPickSentenceBanner(
                    visible = ttsPickSentenceMode && !showTtsSheet,
                    config = config,
                    onCancel = { ttsPickSentenceMode = false },
                    modifier = Modifier.padding(top = topBarInset + 14.dp)
                )
            }

            // 听书迷你控制胶囊（内部独立收集 ttsManager.state；平板避让右侧 AI 分屏宽度）
            ReaderTtsMiniCapsule(
                ttsManager = ttsManager,
                canShow = !showTtsSheet && !showControls && !showSettingsPanel && !showDrawer && !isAiPanelVisible && !ttsPickSentenceMode,
                config = config,
                onOpenTtsSheet = { showTtsSheet = true },
                onToggleTapToJump = { next ->
                    viewModel.updateGlobalConfig { it.copy(ttsTapToJumpEnabled = next) }
                    onShowMessage(
                        if (next) "已开启点字跳读：点击任意句子即可从该句听"
                        else "已关闭点字跳读，恢复点击翻页"
                    )
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = tabletAiWidthDp + 18.dp, bottom = bottomBarInset + 74.dp)
            )

            // 三轨有声听书控制面板（内部独立收集 ttsManager.state）
            TtsControlSheet(
                visible = showTtsSheet,
                config = config,
                onUpdateGlobalConfig = { transform -> viewModel.updateGlobalConfig(transform) },
                onStartOrTogglePlayback = startTtsPlayback,
                onShowMessage = onShowMessage,
                onDismiss = { showTtsSheet = false },
                chapterTitle = state.currentChapterContent?.title.orEmpty(),
                chapterPlainText = state.currentChapterContent?.plainText.orEmpty(),
                currentPageCharOffset = state.currentCharOffset,
                onStartFromOffset = { offset -> startTtsFrom(offset, null) },
                onStartFromSentenceIndex = { idx -> startTtsFrom(0, idx) },
                onEnterTapPickMode = {
                    showTtsSheet = false
                    showControls = false
                    ttsPickSentenceMode = true
                }
            )

            // 自适应无打断液态玻璃 AI 伴读分栏（丝滑滑入/滑出 + 独立收集流式吐字 StateFlow）
            val safePanelMode = remember(aiPanelMode) {
                if (aiPanelMode == AiPanelMode.DOCKED_SPLIT || aiPanelMode == AiPanelMode.EXPANDED_CHAT) aiPanelMode
                else aiLastOpenMode.takeIf { it == AiPanelMode.DOCKED_SPLIT || it == AiPanelMode.EXPANDED_CHAT } ?: AiPanelMode.DOCKED_SPLIT
            }
            val safePanelWidthDp = remember(isWideAiHost, preferredTabletWidthDp) {
                if (isWideAiHost) preferredTabletWidthDp else 0.dp
            }
            AnimatedVisibility(
                visible = isAiPanelVisible,
                enter = LuminaMotion.sheetSlideEnter(fromEnd = isWideAiHost, config = config),
                exit = LuminaMotion.sheetSlideExit(toEnd = isWideAiHost, config = config)
            ) {
                AiCompanionPanel(
                    state = state,
                    config = config,
                    isWideMode = isWideAiHost,
                    panelMode = safePanelMode,
                    panelWidthDp = safePanelWidthDp,
                    dockedPhoneHeightDp = phoneDockedAiHeightDp,
                    maxWidthDp = maxWidth,
                    maxHeightDp = maxHeight,
                    phoneDetent = phoneAiDetent,
                    isWideTabletPane = aiWideTabletPane,
                    onPhoneDetentCommit = { detent ->
                        viewModel.updateGlobalConfig { it.copy(aiPhoneDetent = detent.name) }
                    },
                    onTabletWidthCommit = { widthDp ->
                        aiWideTabletPane = widthDp >= 430f
                        viewModel.updateGlobalConfig { it.copy(aiTabletWidthDp = widthDp) }
                    },
                    onTabletDraggingChanged = { dragging -> aiTabletDragging = dragging },
                    onToggleTabletWidth = {
                        aiWideTabletPane = !aiWideTabletPane
                        val nextW = if (aiWideTabletPane) minOf(468f, maxWidth.value * 0.48f) else 384f
                        viewModel.updateGlobalConfig { it.copy(aiTabletWidthDp = nextW) }
                    },
                    onSetPanelMode = { next ->
                        aiPanelMode = next
                        if (next == AiPanelMode.DOCKED_SPLIT || next == AiPanelMode.EXPANDED_CHAT) {
                            aiLastOpenMode = next
                            aiHasUnreadWhileMinimized = false
                        }
                    },
                    onMinimize = {
                        aiLastOpenMode = if (isWideAiHost) AiPanelMode.DOCKED_SPLIT else aiPanelMode
                        aiPanelMode = AiPanelMode.MINIMIZED
                    },
                    onSendMessage = { msg, action -> viewModel.sendAiMessage(msg, action) },
                    onRetryLastMessage = { viewModel.retryLastAiMessage() },
                    onStopStreaming = { viewModel.stopAiStreaming() },
                    onSetContextScope = { scope -> viewModel.setAiContextScope(scope) },
                    onToggleSpoilerTools = { viewModel.toggleAiAllowSpoilerTools() },
                    onSummarizeReadChapters = { viewModel.summarizeReadChapters() },
                    onStopSummarizing = { viewModel.stopAiSummarizing() },
                    onSaveManualMemory = { id, kind, title, content, fromCh, toCh ->
                        viewModel.saveManualBookMemory(id, kind, title, content, fromCh, toCh)
                    },
                    onDeleteMemory = { id -> viewModel.deleteBookMemory(id) },
                    onClearMemories = { viewModel.clearBookMemories() },
                    onClearPendingQuote = { viewModel.clearAiPendingQuote() },
                    onNewTopic = { viewModel.startNewAiTopic() },
                    onClearHistory = { viewModel.clearBookAiHistory() },
                    onSwitchProfile = { profileId ->
                        viewModel.updateGlobalConfig { it.copy(aiActiveProfileId = profileId) }
                    },
                    onSwitchPersona = { persona ->
                        viewModel.updateGlobalConfig { it.copy(aiPersona = persona.name) }
                    },
                    onOpenConfig = { showQuickAiConfigDialog = true },
                    onSaveAsNote = { msg -> viewModel.saveAiReplyAsNote(msg) },
                    onCopyText = { text ->
                        copyPlainText(context, "LuminaRead AI", text)
                        onShowMessage("已复制回复")
                    },
                    onDeleteMessage = { id -> viewModel.deleteAiMessage(id) },
                    onClearError = { viewModel.clearAiError() },
                    onDismiss = { aiPanelMode = AiPanelMode.CLOSED },
                    streamingTextFlow = viewModel.aiStreamingTextFlow,
                    streamingReasoningFlow = viewModel.aiStreamingReasoningFlow,
                    activeToolStatusFlow = viewModel.aiActiveToolStatusFlow
                )
            }

            AnimatedVisibility(
                visible = aiPanelMode == AiPanelMode.MINIMIZED,
                enter = LuminaMotion.pillEnter(config),
                exit = LuminaMotion.pillExit(config)
            ) {
                AiFloatingBubble(
                    companionName = config.aiCompanionName,
                    avatarPath = config.aiCompanionAvatarPath,
                    isStreaming = state.aiIsStreaming,
                    hasUnread = aiHasUnreadWhileMinimized,
                    maxWidthPx = fullWidthPx,
                    maxHeightPx = fullHeightPx,
                    onRestore = {
                        aiHasUnreadWhileMinimized = false
                        aiPanelMode = aiLastOpenMode.takeIf {
                            it == AiPanelMode.DOCKED_SPLIT || it == AiPanelMode.EXPANDED_CHAT
                        } ?: AiPanelMode.DOCKED_SPLIT
                        viewModel.refreshAiContextEstimate()
                    },
                    onDismissAll = {
                        aiHasUnreadWhileMinimized = false
                        aiPanelMode = AiPanelMode.CLOSED
                    }
                )
            }

            if (showQuickAiConfigDialog) {
                ReaderQuickAiConfigDialog(
                    config = config,
                    aiClient = aiClient,
                    onSaveProfile = { encodedJson, activeId, name ->
                        viewModel.updateGlobalConfig {
                            it.copy(
                                aiProfilesJson = encodedJson,
                                aiActiveProfileId = activeId
                            )
                        }
                        viewModel.clearAiError()
                        showQuickAiConfigDialog = false
                        onShowMessage("已保存 AI 方案「$name」")
                    },
                    onDismiss = { showQuickAiConfigDialog = false }
                )
            }

            // 自动阅读浮空调速/暂停小胶囊（平板避让右侧 AI 分屏宽度）
            ReaderAutoReadFloatingCapsule(
                visible = isAutoReading && !showControls && !showSettingsPanel && !showDrawer,
                config = config,
                onAdjustSpeed = { delta ->
                    val next = (config.autoReadSpeedWpm + delta).coerceIn(150, 1200)
                    viewModel.updateGlobalConfig { it.copy(autoReadSpeedWpm = next) }
                },
                onStopAutoRead = {
                    isAutoReading = false
                    autoReadProgressState.floatValue = 0f
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = tabletAiWidthDp + 18.dp, bottom = phoneActiveSplitHeightDp + bottomBarInset + 26.dp)
            )

            // 跳转后「回到原位」增强毛玻璃胶囊（保留末帧缓存）
            ReaderJumpBackCapsule(
                undoTarget = jumpBackTarget,
                canShow = !showControls && !showSettingsPanel && !showDrawer && aiPanelMode != AiPanelMode.EXPANDED_CHAT,
                config = config,
                onJumpBack = { anchor ->
                    viewModel.loadChapter(anchor.chapterIndex, anchor.charOffset)
                    jumpBackTarget = null
                },
                onDismiss = { jumpBackTarget = null },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(
                        start = 16.dp,
                        bottom = phoneActiveSplitHeightDp + bottomBarInset + 20.dp
                    )
            )

            // 云同步跨设备自动跳转撤销弹条 & 冲突提示（平板分屏严格居中于正文 readerWidthDp 区域）
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .width(readerWidthDp),
                contentAlignment = Alignment.BottomCenter
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(
                        start = 16.dp,
                        end = 16.dp,
                        bottom = phoneActiveSplitHeightDp + bottomBarInset + 20.dp
                    )
                ) {
                    ReaderSyncAutoJumpUndoBanner(
                        hint = autoSyncUndoHint,
                        canShow = !showControls && !showSettingsPanel && !showDrawer && aiPanelMode != AiPanelMode.EXPANDED_CHAT,
                        config = config,
                        onUndo = { undoTarget ->
                            viewModel.restoreFromSyncUndo(
                                previousChapterIndex = undoTarget.previousChapterIndex,
                                previousCharOffset = undoTarget.previousCharOffset,
                                previousChapterTitle = undoTarget.previousChapterTitle
                            )
                            autoSyncUndoHint = null
                        },
                        onDismiss = { autoSyncUndoHint = null }
                    )
                    ReaderSyncConflictBanner(
                        bookId = bookId,
                        syncEngine = syncEngine,
                        canShow = autoSyncUndoHint == null && !showControls && !showSettingsPanel && !showDrawer && aiPanelMode != AiPanelMode.EXPANDED_CHAT,
                        config = config,
                        onAcceptRemote = { chIdx, offset, chTitle ->
                            viewModel.acceptRemoteSyncProgress(chIdx, offset, chTitle)
                        }
                    )
                }
            }

            // 阅读专注番茄钟角落悬浮液态玻璃微胶囊（倒计时流收集完全下沉至此，正文 0 重组）
            ReaderFocusTimerPill(
                focusTimer = focusTimer,
                canShow = !showControls && !showSettingsPanel && !showDrawer && !showTtsSheet && !showAmbientDialog && !isFocusEyeBreakVisible && aiPanelMode != AiPanelMode.EXPANDED_CHAT,
                config = config,
                onShowMessage = onShowMessage,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(
                        top = topBarInset + 12.dp,
                        end = tabletAiWidthDp + 14.dp
                    )
            )

            // 护眼暖光与纯本地 5 声景实时 DSP 液态玻璃滑出面板（内部独立收集 ambientEngine.state 与 focusTimer.state）
            ReaderAmbientSoundOverlay(
                visible = showAmbientDialog,
                config = config,
                ambientEngine = ambientEngine,
                focusTimer = focusTimer,
                onUpdateBookAndGlobalConfig = viewModel::updateConfig,
                onUpdateGlobalConfig = viewModel::updateGlobalConfig,
                onShowMessage = onShowMessage,
                onDismiss = { showAmbientDialog = false }
            )

            // 20-20-20 护眼休息液态玻璃弹窗（最高弹窗层，已接入 BackHandler）
            ReaderFocusEyeBreakOverlay(
                focusTimer = focusTimer,
                config = config,
                onShowMessage = onShowMessage
            )

            // 无损护眼暖色温滤镜（纯零开销柔暖琥珀层，完全透传触控，不改变用户主题配色）
            val effectiveWarmth = if (config.eyeCareWarmth > 0.01f && (!config.eyeCareNightOnly || palette.isDark)) {
                config.eyeCareWarmth.coerceIn(0f, 0.60f)
            } else 0f
            if (effectiveWarmth > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFFFFB74D).copy(alpha = effectiveWarmth * 0.28f))
                )
            }
        }
    } // end CompositionLocalProvider

    // 在线小说一键换源弹窗
    val switchBook = state.bookEntity
    val purifySeed = quickPurifySeedText
    if (purifySeed != null) {
        var purifyPattern by remember(purifySeed) { mutableStateOf(purifySeed) }
        var purifyReplacement by remember(purifySeed) { mutableStateOf("") }
        var scopeCurrentBookOnly by remember(purifySeed) { mutableStateOf(true) }
        com.luminaread.app.ui.glass.LuminaAlertDialog(
            onDismissRequest = { quickPurifySeedText = null },
            title = { Text("一键净化正文") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "留空替换内容即可直接抹除广告/水印；填写替换字可批量改错别字或人名。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    com.luminaread.app.ui.components.LuminaTextField(
                        value = purifyPattern,
                        onValueChange = { purifyPattern = it },
                        label = "要屏蔽或替换的原文",
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    com.luminaread.app.ui.components.LuminaTextField(
                        value = purifyReplacement,
                        onValueChange = { purifyReplacement = it },
                        label = "替换为（留空即删除）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    com.luminaread.app.ui.glass.GlassSegmentedControl(
                        options = listOf(true to "仅本书生效", false to "全局生效"),
                        selected = scopeCurrentBookOnly,
                        onSelect = { scopeCurrentBookOnly = it },
                        height = 36.dp
                    )
                }
            },
            confirmButton = {
                com.luminaread.app.ui.components.LuminaPrimaryButton(
                    enabled = purifyPattern.isNotBlank(),
                    onClick = {
                        viewModel.quickAddPurifyRule(
                            pattern = purifyPattern,
                            replacement = purifyReplacement,
                            scopeToCurrentBook = scopeCurrentBookOnly
                        )
                        quickPurifySeedText = null
                        onShowMessage("已加入净化规则并立即重排本章")
                    }
                ) { Text("立即净化") }
            },
            dismissButton = {
                TextButton(onClick = { quickPurifySeedText = null }) {
                    Text("取消", color = palette.textSecondary)
                }
            }
        )
    }

    if (showSwitchSourceDialog && switchBook != null) {
        val curBook = switchBook
        SourceSwitchDialog(
            title = curBook.title,
            author = curBook.author,
            currentSourceUrl = curBook.sourceUrl,
            mediaType = 0,
            allowReselectCurrent = state.errorMessage != null || state.parsedBook == null,
            bookId = curBook.bookId,
            onSelectSource = { candidate ->
                showSwitchSourceDialog = false
                // 必须使用外层持久存活的 uiScope（绝不能在 if 块内创建局部 rememberCoroutineScope，否则关窗即取消协程导致必报换源失败！）
                uiScope.launch {
                    onShowMessage("正在切换至「${candidate.sourceName}」…")
                    val res = viewModel.switchOnlineSource(candidate)
                    res.onFailure { onShowMessage("换源失败：${it.message}") }
                }
            },
            onDismiss = { showSwitchSourceDialog = false }
        )
    }

    // 四套出版级高清金句书摘海报生成与分享弹窗
    val activeQuote = quoteCardText
    if (activeQuote != null) {
        val posterTypeface = remember(config.fontId, state.prefsState.customFonts, config.fontWeight) {
            FontCatalog.resolveTypeface(context, config.fontId, state.prefsState.customFonts, config.fontWeight)
        }
        QuotePosterDialog(
            input = QuotePosterInput(
                quoteText = activeQuote,
                bookTitle = state.bookEntity?.title.orEmpty(),
                author = state.bookEntity?.author.orEmpty(),
                chapterTitle = state.currentChapterContent?.title.orEmpty(),
                coverPathOrUrl = state.bookEntity?.coverPath
            ),
            typeface = posterTypeface,
            onMessage = onShowMessage,
            onDismiss = { quoteCardText = null }
        )
    }

    // 写批注 / 编辑已有高亮批注对话框
    val noteSelection = state.selectionRange
    val editingNoteHighlight = remember(state.editingHighlightId, state.highlights) {
        state.editingHighlightId?.let { id -> state.highlights.firstOrNull { it.id == id } }
    }
    if (showNoteDialog && noteSelection != null) {
        ReaderNoteEditorDialog(
            selection = noteSelection,
            initialStyle = editingNoteHighlight?.style ?: config.lastHighlightStyle,
            initialColorHex = editingNoteHighlight?.colorHex ?: config.lastHighlightColorHex,
            initialNote = editingNoteHighlight?.note.orEmpty(),
            isEditingExisting = editingNoteHighlight != null,
            onSave = { colorHex, noteText ->
                if (editingNoteHighlight != null) {
                    viewModel.updateEditingHighlight(editingNoteHighlight.id, colorHex, editingNoteHighlight.style, noteText)
                } else {
                    viewModel.addHighlight(noteSelection, colorHex, noteText, config.lastHighlightStyle)
                }
                showNoteDialog = false
                viewModel.clearSelection()
            },
            onSaveWithStyle = { colorHex, noteText, style ->
                if (editingNoteHighlight != null) {
                    viewModel.updateEditingHighlight(editingNoteHighlight.id, colorHex, style, noteText)
                } else {
                    viewModel.addHighlight(noteSelection, colorHex, noteText, style)
                }
                showNoteDialog = false
                viewModel.clearSelection()
            },
            onDismiss = { showNoteDialog = false }
        )
    }

    // 完整 EPUB 注脚玻璃弹窗（点击页底注脚区即可完整阅读全部多条注释）
    activeFootnotes?.let { notes ->
        com.luminaread.app.ui.glass.LuminaAlertDialog(
            onDismissRequest = { activeFootnotes = null },
            title = { Text("本页注释（${notes.size} 条）") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    notes.forEach { fn ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "[${fn.label}]",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.accent
                            )
                            Text(
                                text = fn.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.textPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { activeFootnotes = null }) {
                    Text("知道了")
                }
            }
        )
    }

    // 正文插图全屏双指缩放高清灯箱（翻页与滚动模式点击任意插图即可放大赏析）
    lightboxImageFile?.let { imgFile ->
        ReaderImageLightboxOverlay(
            imageFile = imgFile,
            onDismiss = { lightboxImageFile = null }
        )
    }
    } // end LuminaTheme
}

@Composable
private fun ReaderImageLightboxOverlay(
    imageFile: File,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var zoomScale by remember(imageFile) { mutableFloatStateOf(1f) }
    var panX by remember(imageFile) { mutableFloatStateOf(0f) }
    var panY by remember(imageFile) { mutableFloatStateOf(0f) }

    BackHandler(onBack = onDismiss)

    val imgReq = remember(context, imageFile) {
        coil3.request.ImageRequest.Builder(context)
            .data(imageFile)
            .size(2048, 2048)
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.92f))
            .pointerInput(imageFile) {
                detectTapGestures(
                    onTap = { onDismiss() },
                    onDoubleTap = {
                        if (zoomScale > 1.2f) {
                            zoomScale = 1f
                            panX = 0f
                            panY = 0f
                        } else {
                            zoomScale = 2.25f
                        }
                    }
                )
            }
            .pointerInput(imageFile) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size >= 2) {
                            val z = event.calculateZoom()
                            val p = event.calculatePan()
                            val nextScale = (zoomScale * z).coerceIn(1f, 4f)
                            zoomScale = nextScale
                            if (nextScale > 1.05f) {
                                val maxX = size.width * (nextScale - 1f) * 0.55f
                                val maxY = size.height * (nextScale - 1f) * 0.55f
                                panX = (panX + p.x).coerceIn(-maxX, maxX)
                                panY = (panY + p.y).coerceIn(-maxY, maxY)
                            } else {
                                panX = 0f
                                panY = 0f
                            }
                            event.changes.forEach { it.consume() }
                        } else if (event.changes.size == 1 && zoomScale > 1.05f) {
                            val p = event.calculatePan()
                            if (kotlin.math.abs(p.x) > 1.5f || kotlin.math.abs(p.y) > 1.5f) {
                                val maxX = size.width * (zoomScale - 1f) * 0.55f
                                val maxY = size.height * (zoomScale - 1f) * 0.55f
                                panX = (panX + p.x).coerceIn(-maxX, maxX)
                                panY = (panY + p.y).coerceIn(-maxY, maxY)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        coil3.compose.AsyncImage(
            model = imgReq,
            contentDescription = "插图全屏预览",
            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    translationX = panX
                    translationY = panY
                }
        )
        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 40.dp, end = 16.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.52f))
        ) {
            Icon(Icons.Outlined.Close, "关闭预览", tint = Color.White)
        }
    }
}

internal fun extractBatteryPercentFromIntent(intent: Intent?): Int? {
    val lv = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    if (lv < 0 || scale <= 0) return null
    return ((lv * 100) / scale).coerceIn(0, 100)
}

private fun readLiveBatteryPercent(appContext: Context): Int? {
    val sticky = runCatching {
        appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }.getOrNull()
    val fromSticky = extractBatteryPercentFromIntent(sticky)
    if (fromSticky != null) return fromSticky
    val bm = appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    val prop = runCatching {
        bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }.getOrNull()
    return prop?.takeIf { it in 0..100 }
}

@Composable
private fun rememberBatteryPercent(context: Context): Int? {
    val appContext = remember(context) { context.applicationContext }
    var level by remember(appContext) { mutableStateOf(readLiveBatteryPercent(appContext)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(appContext, lifecycleOwner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val pct = extractBatteryPercentFromIntent(intent) ?: readLiveBatteryPercent(appContext)
                if (pct != null && pct != level) {
                    level = pct
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = runCatching {
            ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.getOrNull()
        val initial = extractBatteryPercentFromIntent(sticky) ?: readLiveBatteryPercent(appContext)
        if (initial != null && initial != level) {
            level = initial
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START || event == Lifecycle.Event.ON_RESUME) {
                val fresh = readLiveBatteryPercent(appContext)
                if (fresh != null && fresh != level) {
                    level = fresh
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            runCatching { appContext.unregisterReceiver(receiver) }
        }
    }
    return level
}

private fun decodeSampledBackground(context: Context, uriStr: String): Bitmap? {
    return runCatching {
        val uri = Uri.parse(uriStr)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        var sample = 1
        while (bounds.outWidth / sample > 1280 || bounds.outHeight / sample > 1280) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
    }.getOrNull()
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
