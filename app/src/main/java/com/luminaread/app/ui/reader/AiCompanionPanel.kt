package com.luminaread.app.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.luminaread.app.core.ai.AiContextScope
import com.luminaread.app.core.ai.AiPersona
import com.luminaread.app.core.ai.AiProfileCodec
import com.luminaread.app.core.ai.AiQuickAction
import com.luminaread.app.data.db.AiChatMessageEntity
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassDockedEdge
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaDropdownItem
import com.luminaread.app.ui.glass.LuminaDropdownMenu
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.hypot
import kotlin.math.roundToInt

enum class AiPanelMode {
    CLOSED,
    DOCKED_SPLIT,
    EXPANDED_CHAT,
    MINIMIZED
}

enum class PhoneAiDetent(val fraction: Float, val label: String) {
    COMPACT(0.36f, "紧凑 36%"),
    HALF(0.50f, "半屏 50%"),
    EXPANDED(0.84f, "沉浸 84%");

    companion object {
        const val MINIMIZE_THRESHOLD = 0.22f

        fun parse(raw: String): PhoneAiDetent =
            entries.firstOrNull { it.name == raw } ?: HALF

        fun nearestLabel(fraction: Float): String = when {
            fraction < MINIMIZE_THRESHOLD -> "松手收起为气泡"
            fraction < 0.43f -> COMPACT.label
            fraction < 0.67f -> HALF.label
            else -> EXPANDED.label
        }

        fun resolveTarget(
            currentFraction: Float,
            velocityYPxPerSec: Float,
            startDetent: PhoneAiDetent
        ): PhoneAiDetent? {
            // 下甩：从沉浸降回半屏，从半屏/紧凑直接收起气泡
            if (velocityYPxPerSec > 1050f) {
                return when (startDetent) {
                    EXPANDED -> if (currentFraction < 0.34f) null else HALF
                    HALF, COMPACT -> null
                }
            }
            // 上甩：向上升一档
            if (velocityYPxPerSec < -1050f) {
                return when (startDetent) {
                    COMPACT -> HALF
                    HALF, EXPANDED -> EXPANDED
                }
            }
            // 慢速松手：按区间吸附到三档或小于阈值收起气泡
            return when {
                currentFraction < MINIMIZE_THRESHOLD -> null
                currentFraction < 0.43f -> COMPACT
                currentFraction < 0.67f -> HALF
                else -> EXPANDED
            }
        }
    }
}

/**
 * Non-modal adaptive Liquid-Glass AI Reading Companion Panel:
 * - Tablet landscape / wide split-screen: docked right pane with a modern 16dp edge resize handle
 *   and zero-reflow live preview during dragging.
 * - Phone / narrow split-screen: bottom sheet with 3 spring detents (36% / 50% / 84%), wide 72dp
 *   drag region (handle + header), velocity-aware fling, and <22% auto-minimize to floating bubble.
 * Strict Backdrop DAG: ONLY the outer container is a GlassSurface; all inner cards use plain Boxes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiCompanionPanel(
    state: ReaderUiState,
    config: ReaderConfig,
    isWideMode: Boolean,
    panelMode: AiPanelMode,
    panelWidthDp: Dp,
    dockedPhoneHeightDp: Dp,
    maxWidthDp: Dp,
    maxHeightDp: Dp,
    phoneDetent: PhoneAiDetent,
    isWideTabletPane: Boolean,
    onPhoneDetentCommit: (PhoneAiDetent) -> Unit,
    onTabletWidthCommit: (Float) -> Unit,
    onTabletDraggingChanged: (Boolean) -> Unit,
    onToggleTabletWidth: () -> Unit,
    onSetPanelMode: (AiPanelMode) -> Unit,
    onMinimize: () -> Unit,
    onSendMessage: (String, AiQuickAction?) -> Unit,
    onRetryLastMessage: () -> Unit = {},
    onStopStreaming: () -> Unit,
    onSetContextScope: (AiContextScope) -> Unit,
    onToggleSpoilerTools: () -> Unit,
    onSummarizeReadChapters: () -> Unit,
    onStopSummarizing: () -> Unit,
    onSaveManualMemory: (Long?, String, String, String, Int, Int) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onClearMemories: () -> Unit,
    onClearPendingQuote: () -> Unit,
    onNewTopic: () -> Unit,
    onClearHistory: () -> Unit,
    onSwitchProfile: (String) -> Unit,
    onSwitchPersona: (AiPersona) -> Unit,
    onOpenConfig: () -> Unit,
    onSaveAsNote: (AiChatMessageEntity) -> Unit,
    onCopyText: (String) -> Unit,
    onDeleteMessage: (Long) -> Unit,
    onClearError: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    streamingTextFlow: StateFlow<String>? = null,
    streamingReasoningFlow: StateFlow<String>? = null,
    activeToolStatusFlow: StateFlow<String?>? = null
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
    val chipShape = remember(cardCorner) { luminaShape((cardCorner - 6.dp).coerceIn(6.dp, 10.dp)) }
    val subtleCardShape = remember(cardCorner) { luminaShape((cardCorner - 4.dp).coerceIn(6.dp, 12.dp)) }
    val headerPillShape = remember(cardCorner) { luminaShape(cardCorner.coerceAtMost(14.dp)) }
    val inputBarShape = remember(cardCorner) { luminaShape(cardCorner.coerceAtMost(16.dp)) }
    val hintCapsuleShape = remember(config.cornerRadiusStyle) { luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle) }
    val profiles = remember(config.aiProfilesJson) { AiProfileCodec.decodeProfiles(config.aiProfilesJson) }
    val activeProfile = remember(profiles, config.aiActiveProfileId) {
        AiProfileCodec.resolveActiveProfile(profiles, config.aiActiveProfileId)
    }
    val activePersona = remember(config.aiPersona) { AiProfileCodec.parsePersona(config.aiPersona) }

    // 独立收集 AI 流式文本/思考过程/工具执行状态，彻底消除 AI 吐字触发 ReaderScreen 正文重组
    val fallbackTextFlow = remember { MutableStateFlow("") }
    val fallbackStatusFlow = remember { MutableStateFlow<String?>(null) }
    val liveStreamingText by (streamingTextFlow ?: fallbackTextFlow).collectAsStateWithLifecycle()
    val liveStreamingReasoning by (streamingReasoningFlow ?: fallbackTextFlow).collectAsStateWithLifecycle()
    val liveActiveToolStatus by (activeToolStatusFlow ?: fallbackStatusFlow).collectAsStateWithLifecycle()

    val effectiveStreamingContent = liveStreamingText.ifEmpty { state.aiStreamingContent }
    val effectiveStreamingReasoning = liveStreamingReasoning.ifEmpty { state.aiStreamingReasoning }
    val effectiveStreamingPhase = liveActiveToolStatus?.takeIf { it.isNotBlank() } ?: state.aiStreamingPhase

    var inputText by rememberSaveable(state.bookId) { mutableStateOf("") }
    var showCompanionMenu by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showMemoryDialog by remember { mutableStateOf(false) }
    val companionName = remember(config.aiCompanionName) {
        config.aiCompanionName.trim().ifBlank { "Lumina" }
    }
    val avatarFile = remember(config.aiCompanionAvatarPath) {
        config.aiCompanionAvatarPath?.let { File(it) }?.takeIf { it.isFile }
    }

    // Modern spring physics state for phone height detents (120Hz zero-jank preview)
    val initialPhoneFraction = if (panelMode == AiPanelMode.EXPANDED_CHAT) PhoneAiDetent.EXPANDED.fraction else phoneDetent.fraction
    val phoneFractionAnim = remember { Animatable(initialPhoneFraction) }
    var isDraggingPhone by remember { mutableStateOf(false) }

    LaunchedEffect(panelMode, phoneDetent, isWideMode) {
        if (!isWideMode && !isDraggingPhone) {
            val target = when (panelMode) {
                AiPanelMode.EXPANDED_CHAT -> PhoneAiDetent.EXPANDED.fraction
                else -> phoneDetent.fraction
            }
            phoneFractionAnim.animateTo(
                targetValue = target,
                animationSpec = LuminaMotion.spatialSpring(config, dampingFluid = 0.84f, stiffnessBase = 420f)
            )
        }
    }

    // Modern spring physics state for tablet edge resize preview
    val minTabletWidthDp = 310f
    val maxTabletWidthDp = (maxWidthDp.value * 0.56f).coerceAtLeast(380f)
    val tabletWidthAnim = remember { Animatable(panelWidthDp.value.coerceIn(minTabletWidthDp, maxTabletWidthDp)) }
    var isDraggingTablet by remember { mutableStateOf(false) }

    LaunchedEffect(panelWidthDp, isWideMode) {
        if (isWideMode && !isDraggingTablet) {
            tabletWidthAnim.animateTo(
                targetValue = panelWidthDp.value.coerceIn(minTabletWidthDp, maxTabletWidthDp),
                animationSpec = LuminaMotion.spatialSpring(config, dampingFluid = 0.85f, stiffnessBase = 420f)
            )
        }
    }

    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val listState = rememberLazyListState()
    val messages = state.aiMessages
    val isNearBottom by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            if (total <= 1) return@derivedStateOf true
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= total - 2
        }
    }
    var lastMessageCount by remember { mutableIntStateOf(messages.size) }

    LaunchedEffect(
        messages.size,
        effectiveStreamingContent.length,
        effectiveStreamingReasoning.length,
        effectiveStreamingPhase,
        state.aiStreamingToolTraces.size
    ) {
        val total = messages.size + (if (state.aiIsStreaming) 1 else 0)
        val hasNewMessage = messages.size > lastMessageCount
        lastMessageCount = messages.size
        // 新发消息自动滚底；流式吐字期间仅当用户在底部附近且未手指拖拽时才跟随，自由上滑回看绝不强拽回底
        if (total > 0 && (hasNewMessage || (isNearBottom && !listState.isScrollInProgress))) {
            runCatching { listState.scrollToItem(total - 1) }
        }
    }

    if (showMemoryDialog) {
        BookAiMemoryDialog(
            state = state,
            onDismiss = { showMemoryDialog = false },
            onSummarizeReadChapters = onSummarizeReadChapters,
            onStopSummarizing = onStopSummarizing,
            onSaveManualMemory = onSaveManualMemory,
            onDeleteMemory = onDeleteMemory,
            onClearMemories = onClearMemories
        )
    }

    if (showClearConfirm) {
        LuminaAlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空与「$companionName」的对话？") },
            text = { Text("已转存到本书笔记的内容不受影响，仅清空侧栏聊天记录。") },
            confirmButton = {
                LuminaPrimaryButton(
                    containerColor = semanticColors.danger,
                    onClick = {
                        showClearConfirm = false
                        onClearHistory()
                    }
                ) { Text("清空") }
            },
            dismissButton = {
                LuminaSecondaryButton(onClick = { showClearConfirm = false }) { Text("取消") }
            }
        )
    }

    val topSafeInset = com.luminaread.app.ui.glass.resolveEffectiveMainTopInsetDp(
        statusBarMode = config.statusBarMode,
        extendIntoCutout = config.extendIntoCutout,
        statusBarTopDp = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
        cutoutTopDp = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    )
    val bottomSafeInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val activeGlaze = remember(palette.accent, palette.isDark, config.glassMode, config.eInkFastMode) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }

    val imeBottomDp = with(density) { WindowInsets.ime.getBottom(density).toDp() }
    val maxHeightPx = with(density) { maxHeightDp.toPx().coerceAtLeast(1f) }
    val maxAvailablePhoneHeightDp = if (!isWideMode && imeBottomDp > 0.dp) {
        (maxHeightDp - imeBottomDp - topSafeInset - 12.dp).coerceAtLeast(180.dp)
    } else {
        (maxHeightDp * 0.90f).coerceAtLeast(360.dp)
    }
    val effectivePhoneHeightDp = (maxHeightDp * phoneFractionAnim.value)
        .coerceIn(110.dp, minOf((maxHeightDp * 0.90f).coerceAtLeast(360.dp), maxAvailablePhoneHeightDp))
    val currentTabletWidthDp = tabletWidthAnim.value.dp
    val handleGlowWidth by animateDpAsState(
        targetValue = if (isDraggingTablet) 4.5.dp else 3.5.dp,
        animationSpec = LuminaMotion.spatialSpring(config, dampingFluid = 0.85f, stiffnessBase = 600f),
        label = "tablet_handle_w"
    )

    // Wide drag gesture modifier shared across phone grabber + header area (excludes action icons)
    val phoneVerticalDragModifier = if (!isWideMode) {
        Modifier.pointerInput(panelMode, phoneDetent, maxHeightPx, config) {
            val velocityTracker = VelocityTracker()
            var startDetent = phoneDetent
            detectVerticalDragGestures(
                onDragStart = {
                    velocityTracker.resetTracking()
                    isDraggingPhone = true
                    startDetent = if (panelMode == AiPanelMode.EXPANDED_CHAT) PhoneAiDetent.EXPANDED else phoneDetent
                },
                onDragCancel = {
                    isDraggingPhone = false
                    scope.launch {
                        val fallback = if (panelMode == AiPanelMode.EXPANDED_CHAT) PhoneAiDetent.EXPANDED.fraction else phoneDetent.fraction
                        phoneFractionAnim.animateTo(
                            fallback,
                            LuminaMotion.spatialSpring(config, dampingFluid = 0.84f, stiffnessBase = 420f)
                        )
                    }
                },
                onDragEnd = {
                    val velocityY = velocityTracker.calculateVelocity().y
                    val targetDetent = PhoneAiDetent.resolveTarget(
                        currentFraction = phoneFractionAnim.value,
                        velocityYPxPerSec = velocityY,
                        startDetent = startDetent
                    )
                    isDraggingPhone = false
                    if (targetDetent == null) {
                        onMinimize()
                    } else {
                        scope.launch {
                            phoneFractionAnim.animateTo(
                                targetValue = targetDetent.fraction,
                                animationSpec = LuminaMotion.spatialSpring(config, dampingFluid = 0.84f, stiffnessBase = 420f)
                            )
                        }
                        onPhoneDetentCommit(targetDetent)
                        onSetPanelMode(
                            if (targetDetent == PhoneAiDetent.EXPANDED) AiPanelMode.EXPANDED_CHAT
                            else AiPanelMode.DOCKED_SPLIT
                        )
                    }
                },
                onVerticalDrag = { change, dragAmount ->
                    change.consume()
                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                    val nextFraction = (phoneFractionAnim.value - dragAmount / maxHeightPx).coerceIn(0.14f, 0.90f)
                    scope.launch { phoneFractionAnim.snapTo(nextFraction) }
                }
            )
        }
    } else Modifier

    Box(modifier = modifier.fillMaxSize()) {
        // Subtle dim only when phone is expanded; tapping top exposed reader area smoothly returns to HALF split.
        if (!isWideMode && phoneFractionAnim.value > 0.65f && !isImeVisible) {
            val scrimAlpha = ((phoneFractionAnim.value - 0.65f) / 0.25f).coerceIn(0f, 1f) * 0.24f
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {
                            onPhoneDetentCommit(PhoneAiDetent.HALF)
                            onSetPanelMode(AiPanelMode.DOCKED_SPLIT)
                        }
                    )
            )
        }

        // Live detent preview capsule above the phone sheet while dragging
        AnimatedVisibility(
            visible = !isWideMode && isDraggingPhone,
            enter = LuminaMotion.pillEnter(config),
            exit = LuminaMotion.pillExit(config),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = effectivePhoneHeightDp + 12.dp)
        ) {
            val hintText = PhoneAiDetent.nearestLabel(phoneFractionAnim.value)
            val isMinHint = phoneFractionAnim.value < PhoneAiDetent.MINIMIZE_THRESHOLD
            val hintColor = if (isMinHint) semanticColors.warning else palette.accent
            val hintGlaze = remember(hintColor, palette.isDark, config.glassMode, config.eInkFastMode) {
                AccentGlazeTokens.saturated(hintColor, palette.isDark, config)
            }
            Box(
                modifier = Modifier
                    .then(
                        if (hintGlaze.shadowElevation > 0.dp) {
                            Modifier.shadow(
                                elevation = hintGlaze.shadowElevation,
                                shape = hintCapsuleShape,
                                clip = false,
                                ambientColor = hintGlaze.ambientShadowColor,
                                spotColor = hintGlaze.spotShadowColor
                            )
                        } else Modifier
                    )
                    .clip(hintCapsuleShape)
                    .background(hintGlaze.fillBrush)
                    .background(hintGlaze.specularBrush)
                    .border(0.85.dp, hintGlaze.borderBrush, hintCapsuleShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = hintGlaze.contentColor,
                    maxLines = 1
                )
            }
        }

        val panelModifier = if (isWideMode) {
            Modifier
                .align(Alignment.CenterEnd)
                .width(currentTabletWidthDp)
                .fillMaxHeight()
                .imePadding()
        } else {
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .imePadding()
                .height(effectivePhoneHeightDp)
        }

        GlassSurface(
            tier = GlassTier.SHEET,
            dockedEdge = if (isWideMode) GlassDockedEdge.END else GlassDockedEdge.BOTTOM,
            modifier = panelModifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (isWideMode) Modifier.padding(top = topSafeInset) else Modifier)
                        .padding(bottom = if (isImeVisible) 0.dp else bottomSafeInset)
                ) {
                    // Phone wide drag area: grabber bar + header (no conflicting clickable on grabber)
                    Column(modifier = Modifier.fillMaxWidth().then(phoneVerticalDragModifier)) {
                        if (!isWideMode) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(if (isDraggingPhone) 48.dp else 38.dp)
                                        .height(4.dp)
                                        .clip(luminaCapsuleShape())
                                        .background(
                                            if (isDraggingPhone) palette.accent.copy(alpha = 0.85f)
                                            else palette.textSecondary.copy(alpha = 0.42f)
                                        )
                                )
                            }
                        }

                        // Header: clean custom avatar + companion name (hides raw provider/model labels)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = 14.dp,
                                    end = 6.dp,
                                    top = if (isWideMode) 10.dp else 0.dp,
                                    bottom = 4.dp
                                ),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                Row(
                                    modifier = Modifier
                                        .clip(headerPillShape)
                                        .luminaPressable(pressedScale = 0.96f) { showCompanionMenu = true }
                                        .padding(end = 6.dp, top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CompanionAvatar(avatarFile = avatarFile, size = 28.dp)
                                    Text(
                                        text = companionName,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Icon(
                                        imageVector = Icons.Outlined.KeyboardArrowDown,
                                        contentDescription = "切换口吻与更多操作",
                                        tint = palette.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }

                                // 溢出菜单：收纳新话题、清空记录、配置、口吻与模型方案
                                LuminaDropdownMenu(
                                    expanded = showCompanionMenu,
                                    onDismissRequest = { showCompanionMenu = false }
                                ) {
                                    Text(
                                        text = "对话操作",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                    )
                                    LuminaDropdownItem(
                                        text = "开启新话题",
                                        leadingIcon = Icons.Outlined.AddComment,
                                        onClick = {
                                            showCompanionMenu = false
                                            onNewTopic()
                                        }
                                    )
                                    if (messages.isNotEmpty()) {
                                        LuminaDropdownItem(
                                            text = "清空对话记录",
                                            leadingIcon = Icons.Outlined.DeleteOutline,
                                            destructive = true,
                                            onClick = {
                                                showCompanionMenu = false
                                                showClearConfirm = true
                                            }
                                        )
                                    }
                                    LuminaDropdownItem(
                                        text = "编辑当前模型方案",
                                        leadingIcon = Icons.Outlined.Tune,
                                        onClick = {
                                            showCompanionMenu = false
                                            onOpenConfig()
                                        }
                                    )
                                    HorizontalDivider(
                                        color = palette.divider.copy(alpha = 0.5f),
                                        modifier = Modifier.padding(vertical = 4.dp)
                                    )
                                    Text(
                                        text = "伴读口吻",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.textSecondary,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                    )
                                    AiPersona.entries.forEach { persona ->
                                        LuminaDropdownItem(
                                            text = persona.label,
                                            subtitle = persona.shortDesc,
                                            selected = persona == activePersona,
                                            onClick = {
                                                showCompanionMenu = false
                                                onSwitchPersona(persona)
                                            }
                                        )
                                    }
                                    if (profiles.size > 1) {
                                        HorizontalDivider(
                                            color = palette.divider.copy(alpha = 0.5f),
                                            modifier = Modifier.padding(vertical = 4.dp)
                                        )
                                        Text(
                                            text = "切换方案",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.textSecondary,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                                        )
                                        profiles.forEach { p ->
                                            LuminaDropdownItem(
                                                text = p.name.ifBlank { p.model },
                                                selected = p.id == activeProfile?.id,
                                                onClick = {
                                                    showCompanionMenu = false
                                                    onSwitchProfile(p.id)
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.weight(1f))
                            // 顶栏右侧核心操作：配置 / 展开 / 最小化 / 关闭
                            IconButton(onClick = onOpenConfig, modifier = Modifier.size(32.dp)) {
                                Icon(
                                    imageVector = Icons.Outlined.Tune,
                                    contentDescription = "模型与伴读配置",
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            if (isWideMode) {
                                IconButton(onClick = onToggleTabletWidth, modifier = Modifier.size(32.dp)) {
                                    Icon(
                                        imageVector = if (isWideTabletPane) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull,
                                        contentDescription = if (isWideTabletPane) "收窄侧栏" else "加宽侧栏",
                                        tint = palette.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else {
                                IconButton(
                                    onClick = {
                                        onSetPanelMode(
                                            if (panelMode == AiPanelMode.EXPANDED_CHAT) AiPanelMode.DOCKED_SPLIT
                                            else AiPanelMode.EXPANDED_CHAT
                                        )
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = if (panelMode == AiPanelMode.EXPANDED_CHAT) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull,
                                        contentDescription = if (panelMode == AiPanelMode.EXPANDED_CHAT) "恢复分屏" else "展开对话",
                                        tint = palette.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            IconButton(onClick = onMinimize, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Outlined.Remove, "最小化为悬浮球", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Outlined.Close, "关闭", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    } // end wide drag area (grabber + header)

                    // Token-saving context scope bar + Agentic anti-spoiler & Book Memory pill
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AiContextScope.entries.forEach { scopeItem ->
                            val selected = state.aiContextScope == scopeItem
                            Row(
                                modifier = Modifier
                                    .then(
                                        if (selected && activeGlaze.shadowElevation > 0.dp) {
                                            Modifier.shadow(
                                                elevation = activeGlaze.shadowElevation,
                                                shape = chipShape,
                                                clip = false,
                                                ambientColor = activeGlaze.ambientShadowColor,
                                                spotColor = activeGlaze.spotShadowColor
                                            )
                                        } else Modifier
                                    )
                                    .clip(chipShape)
                                    .then(
                                        if (selected) {
                                            Modifier
                                                .background(activeGlaze.fillBrush)
                                                .background(activeGlaze.specularBrush)
                                                .border(0.85.dp, activeGlaze.borderBrush, chipShape)
                                        } else {
                                            Modifier
                                                .background(palette.background.copy(alpha = 0.45f))
                                                .border(0.5.dp, palette.divider, chipShape)
                                        }
                                    )
                                    .luminaPressable(pressedScale = 0.94f) { onSetContextScope(scopeItem) }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                val chipContentColor = if (selected) activeGlaze.contentColor else palette.textSecondary
                                if (scopeItem == AiContextScope.AGENT_BOOK) {
                                    Icon(
                                        imageVector = Icons.Outlined.Search,
                                        contentDescription = null,
                                        tint = chipContentColor,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                                Text(
                                    text = scopeItem.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = chipContentColor,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1
                                )
                            }
                        }

                        if (state.aiContextScope == AiContextScope.AGENT_BOOK) {
                            val unlocked = state.aiAllowSpoilerTools
                            val lockColor = if (unlocked) semanticColors.warning else palette.accent
                            val lockGlaze = remember(lockColor, palette.isDark, config.glassMode, config.eInkFastMode) {
                                AccentGlazeTokens.saturated(lockColor, palette.isDark, config)
                            }
                            Row(
                                modifier = Modifier
                                    .clip(chipShape)
                                    .background(lockGlaze.fillBrush)
                                    .background(lockGlaze.specularBrush)
                                    .border(0.85.dp, lockGlaze.borderBrush, chipShape)
                                    .luminaPressable(pressedScale = 0.94f) { onToggleSpoilerTools() }
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = if (unlocked) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = lockGlaze.contentColor,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = if (unlocked) "全书解锁" else "防剧透",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = lockGlaze.contentColor,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }

                        val memCount = state.aiBookMemories.size
                        Row(
                            modifier = Modifier
                                .clip(chipShape)
                                .background(
                                    if (memCount > 0 || state.aiIsSummarizing) palette.accent.copy(alpha = 0.12f)
                                    else palette.background.copy(alpha = 0.45f)
                                )
                                .border(
                                    0.6.dp,
                                    if (memCount > 0 || state.aiIsSummarizing) palette.accent.copy(alpha = 0.4f)
                                    else palette.divider,
                                    chipShape
                                )
                                .luminaPressable(pressedScale = 0.95f) { showMemoryDialog = true }
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (state.aiIsSummarizing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(11.dp),
                                    strokeWidth = 1.5.dp,
                                    color = palette.accent
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                                    contentDescription = null,
                                    tint = if (memCount > 0) palette.accent else palette.textSecondary,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            Text(
                                text = if (state.aiIsSummarizing) "总结中" else if (memCount > 0) "档案 $memCount" else "本书档案",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (memCount > 0 || state.aiIsSummarizing) palette.accent else palette.textSecondary,
                                fontWeight = if (memCount > 0) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1
                            )
                        }

                        if (state.aiEstimatedContextChars > 0) {
                            Text(
                                text = buildString {
                                    append("约 ")
                                    append(formatCharEstimate(state.aiEstimatedContextChars))
                                    append(" 字")
                                    if (state.aiLastRecallCount > 0) {
                                        append(" · 回忆+${state.aiLastRecallCount}")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                modifier = Modifier.padding(start = 2.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = palette.divider.copy(alpha = 0.6f))

                    // Message area
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        if (activeProfile == null && messages.isEmpty() && !state.aiIsStreaming) {
                            AiOnboardingCard(
                                onOpenConfig = onOpenConfig,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(16.dp)
                            )
                        } else if (messages.isEmpty() && !state.aiIsStreaming) {
                            AiEmptyPromptHints(
                                bookTitle = state.bookEntity?.title.orEmpty(),
                                hasPendingQuote = state.aiPendingQuote != null,
                                isAgentBookMode = state.aiContextScope == AiContextScope.AGENT_BOOK,
                                onPickPrompt = { prompt -> onSendMessage(prompt, null) },
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(16.dp)
                            )
                        } else {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                itemsIndexed(
                                    items = messages,
                                    key = { _, msg -> msg.id },
                                    contentType = { _, msg -> msg.role }
                                ) { idx, msg ->
                                    if (idx > 0 && messages[idx - 1].topicId != msg.topicId) {
                                        TopicDividerRow()
                                    }
                                    if (msg.role == "user") {
                                        UserMessageBubble(msg = msg)
                                    } else {
                                        AssistantMessageBubble(
                                            msg = msg,
                                            companionName = companionName,
                                            avatarFile = avatarFile,
                                            onCopy = { onCopyText(msg.content) },
                                            onSaveAsNote = { onSaveAsNote(msg) },
                                            onDelete = { onDeleteMessage(msg.id) }
                                        )
                                    }
                                }
                                if (state.aiIsStreaming) {
                                    item(
                                        key = "streaming_assistant_bubble",
                                        contentType = "streaming_assistant"
                                    ) {
                                        StreamingAssistantBubble(
                                            content = effectiveStreamingContent,
                                            reasoning = effectiveStreamingReasoning,
                                            phaseText = effectiveStreamingPhase,
                                            toolTraces = state.aiStreamingToolTraces,
                                            companionName = companionName,
                                            avatarFile = avatarFile
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Error banner (带一键去配置 / 原地重试闭环，不再让用户卡死或重复堆叠提问)
                    LuminaAnimatedExpand(visible = !state.aiError.isNullOrBlank()) {
                        val errText = state.aiError.orEmpty()
                        val isConfigIssue = errText.contains("Key", ignoreCase = true) ||
                            errText.contains("配置") ||
                            errText.contains("401") ||
                            errText.contains("403") ||
                            errText.contains("Base URL", ignoreCase = true) ||
                            errText.contains("模型")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 4.dp)
                                .clip(subtleCardShape)
                                .background(semanticColors.danger.copy(alpha = 0.14f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = errText,
                                style = MaterialTheme.typography.labelSmall,
                                color = semanticColors.danger,
                                modifier = Modifier.weight(1f)
                            )
                            if (isConfigIssue) {
                                Text(
                                    text = "去配置",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.accent,
                                    modifier = Modifier
                                        .clip(luminaShape(6.dp))
                                        .luminaPressable(pressedScale = 0.94f) {
                                            onClearError()
                                            onOpenConfig()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                            if (!state.aiIsStreaming) {
                                Text(
                                    text = "重试",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = semanticColors.danger,
                                    modifier = Modifier
                                        .clip(luminaShape(6.dp))
                                        .luminaPressable(pressedScale = 0.94f) {
                                            onRetryLastMessage()
                                        }
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                            IconButton(onClick = onClearError, modifier = Modifier.size(22.dp)) {
                                Icon(Icons.Outlined.Close, "关闭提示", tint = semanticColors.danger, modifier = Modifier.size(14.dp))
                            }
                        }
                    }

                    HorizontalDivider(color = palette.divider.copy(alpha = 0.6f))

                    // Pending quote + quick action pills
                    val pendingQuote = state.aiPendingQuote
                    if (pendingQuote != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(subtleCardShape)
                                    .background(palette.accent.copy(alpha = 0.1f))
                                    .border(0.6.dp, palette.accent.copy(alpha = 0.35f), subtleCardShape)
                                    .padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "「${pendingQuote.selectedText.replace('\n', ' ').trim()}」",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = onClearPendingQuote, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Outlined.Close, "移除引用", tint = palette.textSecondary, modifier = Modifier.size(14.dp))
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AiQuickAction.entries.forEach { action ->
                                    Box(
                                        modifier = Modifier
                                            .clip(chipShape)
                                            .background(palette.surface.copy(alpha = 0.72f))
                                            .border(0.6.dp, palette.accent.copy(alpha = 0.45f), chipShape)
                                            .luminaPressable(enabled = !state.aiIsStreaming, pressedScale = 0.96f) {
                                                onSendMessage("", action)
                                            }
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = action.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.accent,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Bottom input bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val canSend = inputText.isNotBlank() && !state.aiIsStreaming
                        val submitDraft = {
                            if (canSend) {
                                val msg = inputText
                                val hasKeyOrLocal = activeProfile != null && (
                                    activeProfile.apiKey.isNotBlank() ||
                                        activeProfile.baseUrl.contains("localhost", ignoreCase = true) ||
                                        activeProfile.baseUrl.contains("127.0.0.1")
                                    )
                                if (hasKeyOrLocal) {
                                    inputText = ""
                                }
                                onSendMessage(msg, null)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(inputBarShape)
                                .background(palette.background.copy(alpha = if (palette.isDark) 0.55f else 0.78f))
                                .border(0.6.dp, palette.divider, inputBarShape)
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            if (inputText.isEmpty()) {
                                Text(
                                    text = if (pendingQuote != null) "针对这段原文提问，或点上方快捷解析..." else "聊聊当前剧情、人物或伏笔...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textSecondary.copy(alpha = 0.75f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = palette.textPrimary,
                                    lineHeight = 20.sp
                                ),
                                cursorBrush = SolidColor(palette.accent),
                                maxLines = 4,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { submitDraft() }),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        state.aiIsStreaming -> semanticColors.danger
                                        canSend -> palette.accent
                                        else -> palette.divider.copy(alpha = 0.5f)
                                    }
                                )
                                .luminaPressable(enabled = state.aiIsStreaming || canSend, pressedScale = 0.92f) {
                                    if (state.aiIsStreaming) {
                                        onStopStreaming()
                                    } else {
                                        submitDraft()
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (state.aiIsStreaming) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.Send,
                                contentDescription = if (state.aiIsStreaming) "停止生成" else "发送",
                                tint = when {
                                    state.aiIsStreaming -> ReaderThemes.contrastTextOn(semanticColors.danger)
                                    canSend -> ReaderThemes.contrastTextOn(palette.accent)
                                    else -> palette.textSecondary
                                },
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Modern left-edge resize handle for tablet/wide split pane (16dp touch target)
                if (isWideMode) {
                    val velocityTracker = remember { VelocityTracker() }
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxHeight()
                            .width(16.dp)
                            .pointerInput(minTabletWidthDp, maxTabletWidthDp, config) {
                                detectHorizontalDragGestures(
                                    onDragStart = {
                                        velocityTracker.resetTracking()
                                        isDraggingTablet = true
                                        onTabletDraggingChanged(true)
                                    },
                                    onDragCancel = {
                                        isDraggingTablet = false
                                        onTabletDraggingChanged(false)
                                        scope.launch {
                                            tabletWidthAnim.animateTo(
                                                panelWidthDp.value.coerceIn(minTabletWidthDp, maxTabletWidthDp),
                                                LuminaMotion.spatialSpring(config, dampingFluid = 0.85f, stiffnessBase = 420f)
                                            )
                                        }
                                    },
                                    onDragEnd = {
                                        val vx = velocityTracker.calculateVelocity().x
                                        val currW = tabletWidthAnim.value
                                        isDraggingTablet = false
                                        onTabletDraggingChanged(false)
                                        if (currW < 250f || vx > 1200f) {
                                            onMinimize()
                                        } else {
                                            val clamped = currW.coerceIn(minTabletWidthDp, maxTabletWidthDp)
                                            scope.launch {
                                                tabletWidthAnim.animateTo(
                                                    clamped,
                                                    LuminaMotion.spatialSpring(config, dampingFluid = 0.85f, stiffnessBase = 420f)
                                                )
                                            }
                                            onTabletWidthCommit(clamped)
                                        }
                                    },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                                        val nextW = (tabletWidthAnim.value - with(density) { dragAmount.toDp().value })
                                            .coerceIn(220f, maxTabletWidthDp)
                                        scope.launch { tabletWidthAnim.snapTo(nextW) }
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(handleGlowWidth)
                                .height(if (isDraggingTablet) 52.dp else 38.dp)
                                .clip(luminaCapsuleShape())
                                .background(
                                    if (isDraggingTablet) palette.accent.copy(alpha = 0.85f)
                                    else palette.textSecondary.copy(alpha = 0.32f)
                                )
                        )
                    }
                }
            }
        }
    }
}

/**
 * AI 伴读悬浮灵动球纯坐标物理引擎（脱离本地移动坐标系，杜绝自激抖动并避开系统侧滑返回热区）。
 */
object AiFloatingOrbPhysics {
    const val ORB_SIZE_DP = 40f
    const val EDGE_MARGIN_DP = 8f
    const val IDLE_TUCK_SHIFT_DP = 14f
    const val IDLE_TUCK_ALPHA = 0.52f
    const val IDLE_DELAY_MS = 2500L

    data class OrbStep(
        val x: Float,
        val y: Float,
        val inCloseZone: Boolean
    )

    fun computeDragPosition(
        startX: Float,
        startY: Float,
        rootDx: Float,
        rootDy: Float,
        minX: Float,
        maxX: Float,
        minY: Float,
        maxY: Float,
        maxWidthPx: Float,
        maxHeightPx: Float,
        closeZoneHeightPx: Float
    ): OrbStep {
        val nx = (startX + rootDx).coerceIn(minX, maxX.coerceAtLeast(minX))
        val ny = (startY + rootDy).coerceIn(minY, maxY.coerceAtLeast(minY))
        val inBottomCenter = ny > maxHeightPx - closeZoneHeightPx &&
            nx > maxWidthPx * 0.22f && nx < maxWidthPx * 0.78f
        return OrbStep(x = nx, y = ny, inCloseZone = inBottomCenter)
    }

    fun resolveDockSide(currentX: Float, orbSizePx: Float, maxWidthPx: Float): Boolean =
        (currentX + orbSizePx * 0.5f) < maxWidthPx * 0.5f

    fun dockTargetX(dockLeft: Boolean, minX: Float, maxX: Float): Float =
        if (dockLeft) minX else maxX.coerceAtLeast(minX)
}

/**
 * 40dp 小巧晶莹液态玻璃 AI 伴读悬浮灵动球：
 * - 基于 Root 绝对坐标增量实现 120Hz 全屏自由跟手拖拽，彻底根治本地坐标系自激抵消；
 * - 松手避开系统侧滑返回区（8dp 安全边距），静止 2.5 秒自动半透明侧隐 14dp，绝不挡正文一字；
 * - 轻点瞬间唤醒恢复分屏伴读，拖至底部靶区优雅关闭。
 */
@Composable
fun AiFloatingBubble(
    companionName: String,
    avatarPath: String?,
    isStreaming: Boolean,
    hasUnread: Boolean,
    maxWidthPx: Float,
    maxHeightPx: Float,
    onRestore: () -> Unit,
    onDismissAll: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val orbSizePx = with(density) { AiFloatingOrbPhysics.ORB_SIZE_DP.dp.toPx() }
    val edgeMarginPx = with(density) { AiFloatingOrbPhysics.EDGE_MARGIN_DP.dp.toPx() }
    val tuckShiftPx = with(density) { AiFloatingOrbPhysics.IDLE_TUCK_SHIFT_DP.dp.toPx() }
    val closeZoneHeightPx = with(density) { 168.dp.toPx() }

    val minOffsetX = edgeMarginPx
    val maxOffsetX = (maxWidthPx - orbSizePx - edgeMarginPx).coerceAtLeast(minOffsetX)
    val minOffsetY = with(density) { 76.dp.toPx() }
    val maxOffsetY = (maxHeightPx - with(density) { 124.dp.toPx() }).coerceAtLeast(minOffsetY)

    val offsetXAnim = remember { Animatable(maxOffsetX) }
    val offsetYAnim = remember { Animatable((maxHeightPx * 0.62f).coerceIn(minOffsetY, maxOffsetY)) }
    var liveDragX by remember { mutableFloatStateOf(maxOffsetX) }
    var liveDragY by remember { mutableFloatStateOf((maxHeightPx * 0.62f).coerceIn(minOffsetY, maxOffsetY)) }
    var isDragging by remember { mutableStateOf(false) }
    var isPressed by remember { mutableStateOf(false) }
    var isDockedLeft by remember { mutableStateOf(false) }
    var isInCloseZone by remember { mutableStateOf(false) }
    var isIdleTucked by remember { mutableStateOf(false) }
    var interactNonce by remember { mutableStateOf(0) }
    var orbCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    // 屏幕尺寸或旋转变化时同步校准至安全停靠边距
    LaunchedEffect(maxWidthPx, maxHeightPx) {
        if (!isDragging) {
            val targetX = AiFloatingOrbPhysics.dockTargetX(isDockedLeft, minOffsetX, maxOffsetX)
            val targetY = offsetYAnim.value.coerceIn(minOffsetY, maxOffsetY)
            offsetXAnim.snapTo(targetX)
            offsetYAnim.snapTo(targetY)
            liveDragX = targetX
            liveDragY = targetY
        }
    }

    // 静止 2.5s 自动优雅半透明向边缘半隐退让，阅读正文 0 遮挡
    LaunchedEffect(interactNonce, isDragging, isStreaming, hasUnread) {
        if (isDragging || isStreaming) {
            isIdleTucked = false
        } else {
            isIdleTucked = false
            delay(AiFloatingOrbPhysics.IDLE_DELAY_MS)
            isIdleTucked = true
        }
    }

    val avatarFile = remember(avatarPath) {
        avatarPath?.let { File(it) }?.takeIf { it.isFile }
    }

    val config = LocalLuminaConfig.current
    val pulseAlpha = if (isStreaming && !LuminaMotion.isMotionDisabled(config)) {
        val pulseMs = LuminaMotion.durationMs(650, config).coerceAtLeast(1)
        val transition = rememberInfiniteTransition(label = "ai_bubble_pulse")
        val a by transition.animateFloat(
            initialValue = 0.40f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(pulseMs, easing = LuminaMotion.StandardEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "ai_bubble_pulse_alpha"
        )
        a
    } else {
        1f
    }

    val orbAlpha by animateFloatAsState(
        targetValue = if (isIdleTucked && !isDragging && !isPressed) AiFloatingOrbPhysics.IDLE_TUCK_ALPHA else 1f,
        animationSpec = LuminaMotion.tweenSpec(220, config),
        label = "ai_orb_idle_alpha"
    )
    val idleTuckOffsetX by animateFloatAsState(
        targetValue = if (isIdleTucked && !isDragging && !isPressed) {
            if (isDockedLeft) -tuckShiftPx else tuckShiftPx
        } else {
            0f
        },
        animationSpec = LuminaMotion.tweenSpec(240, config),
        label = "ai_orb_idle_tuck"
    )

    val bubbleTargetScale = if (
        isPressed && !isDragging && config.pressScaleEnabled && !LuminaMotion.isMotionDisabled(config)
    ) 0.92f else if (isDragging) 1.06f else 1f
    val bubbleScaleState = animateFloatAsState(
        targetValue = bubbleTargetScale,
        animationSpec = if (isPressed && !isDragging) {
            LuminaMotion.tweenSpec(65, config)
        } else {
            LuminaMotion.transformSpring(config, dampingFluid = 0.76f, stiffness = 460f)
        },
        label = "ai_bubble_press_scale"
    )

    val currentOnRestore by androidx.compose.runtime.rememberUpdatedState(onRestore)
    val currentOnDismissAll by androidx.compose.runtime.rememberUpdatedState(onDismissAll)

    Box(modifier = modifier.fillMaxSize()) {
        // Bottom drop-to-close target appears only while dragging the orb
        AnimatedVisibility(
            visible = isDragging,
            enter = LuminaMotion.pillEnter(config),
            exit = LuminaMotion.pillExit(config),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 36.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(luminaCapsuleShape())
                    .background(
                        if (isInCloseZone) semanticColors.danger.copy(alpha = 0.92f)
                        else Color.Black.copy(alpha = 0.52f)
                    )
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val closeFg = if (isInCloseZone) ReaderThemes.contrastTextOn(semanticColors.danger) else Color.White
                Icon(Icons.Outlined.Close, null, tint = closeFg, modifier = Modifier.size(16.dp))
                Text(
                    text = if (isInCloseZone) "松手关闭伴读" else "拖至此处关闭",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = closeFg
                )
            }
        }

        val displayX = if (isDragging) liveDragX else offsetXAnim.value + idleTuckOffsetX
        val displayY = if (isDragging) liveDragY else offsetYAnim.value

        GlassSurface(
            tier = GlassTier.CHROME,
            shape = CircleShape,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset {
                    IntOffset(
                        displayX.roundToInt(),
                        displayY.coerceIn(minOffsetY, maxOffsetY).roundToInt()
                    )
                }
                .size(AiFloatingOrbPhysics.ORB_SIZE_DP.dp)
                .onGloballyPositioned { orbCoords = it }
                .graphicsLayer {
                    val s = bubbleScaleState.value
                    scaleX = s
                    scaleY = s
                    alpha = orbAlpha
                }
                .clip(CircleShape)
                .pointerInput(maxWidthPx, maxHeightPx, orbSizePx, minOffsetX, maxOffsetX, minOffsetY, maxOffsetY) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val initialCoords = orbCoords ?: return@awaitEachGesture
                        val startRoot = initialCoords.localToRoot(down.position)
                        val startX = offsetXAnim.value.coerceIn(minOffsetX, maxOffsetX)
                        val startY = offsetYAnim.value.coerceIn(minOffsetY, maxOffsetY)
                        isPressed = true
                        interactNonce++
                        var dragged = false
                        var latestX = startX
                        var latestY = startY
                        var canceled = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                            if (change == null) {
                                canceled = true
                                break
                            }
                            if (!change.pressed) {
                                if (dragged) change.consume()
                                break
                            }
                            val activeCoords = orbCoords ?: initialCoords
                            val curRoot = activeCoords.localToRoot(change.position)
                            val dx = curRoot.x - startRoot.x
                            val dy = curRoot.y - startRoot.y
                            if (!dragged && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                                dragged = true
                                isDragging = true
                                isInCloseZone = false
                            }
                            if (dragged) {
                                change.consume()
                                val step = AiFloatingOrbPhysics.computeDragPosition(
                                    startX = startX,
                                    startY = startY,
                                    rootDx = dx,
                                    rootDy = dy,
                                    minX = minOffsetX,
                                    maxX = maxOffsetX,
                                    minY = minOffsetY,
                                    maxY = maxOffsetY,
                                    maxWidthPx = maxWidthPx,
                                    maxHeightPx = maxHeightPx,
                                    closeZoneHeightPx = closeZoneHeightPx
                                )
                                latestX = step.x
                                latestY = step.y
                                liveDragX = step.x
                                liveDragY = step.y
                                isInCloseZone = step.inCloseZone
                            }
                        }

                        isPressed = false
                        interactNonce++
                        if (dragged) {
                            val shouldClose = !canceled && isInCloseZone
                            isDragging = false
                            isInCloseZone = false
                            if (shouldClose) {
                                currentOnDismissAll()
                            } else {
                                val dockLeft = AiFloatingOrbPhysics.resolveDockSide(latestX, orbSizePx, maxWidthPx)
                                isDockedLeft = dockLeft
                                val targetX = AiFloatingOrbPhysics.dockTargetX(dockLeft, minOffsetX, maxOffsetX)
                                scope.launch {
                                    offsetXAnim.snapTo(latestX)
                                    offsetYAnim.snapTo(latestY)
                                    offsetXAnim.animateTo(
                                        targetValue = targetX,
                                        animationSpec = LuminaMotion.spatialSpring(
                                            config,
                                            dampingFluid = 0.76f,
                                            stiffnessBase = 420f
                                        )
                                    )
                                }
                            }
                        } else if (!canceled) {
                            currentOnRestore()
                        }
                    }
                }
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CompanionAvatar(
                    avatarFile = avatarFile,
                    size = 28.dp,
                    tintAlpha = pulseAlpha
                )
                if (hasUnread || isStreaming) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 5.dp, end = 5.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (isStreaming) palette.accent else semanticColors.warning)
                            .border(1.dp, palette.surface, CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
internal fun CompanionAvatar(
    avatarFile: File?,
    size: Dp,
    tintAlpha: Float = 1f
) {
    val palette = LocalReaderPalette.current
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(palette.accent.copy(alpha = 0.16f))
            .border(0.75.dp, palette.accent.copy(alpha = 0.42f * tintAlpha), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (avatarFile != null) {
            val avatarCtx = androidx.compose.ui.platform.LocalContext.current
            val avatarReq = remember(avatarCtx, avatarFile) {
                coil3.request.ImageRequest.Builder(avatarCtx)
                    .data(avatarFile)
                    .size(256, 256)
                    .build()
            }
            AsyncImage(
                model = avatarReq,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = palette.accent.copy(alpha = tintAlpha),
                modifier = Modifier.size(size * 0.56f)
            )
        }
    }
}

@Composable
private fun AiOnboardingCard(
    onOpenConfig: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val cardShape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.CARD, config.cornerRadiusStyle)
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(palette.background.copy(alpha = 0.62f))
            .border(0.6.dp, palette.divider, cardShape)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.AutoAwesome,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(26.dp)
        )
        Text(
            text = "接入你的 AI 伴读搭子",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = palette.textPrimary
        )
        Text(
            text = "配置模型后即可开始伴读，密钥仅保存在本机。",
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
            color = palette.textSecondary
        )
        LuminaPrimaryButton(
            onClick = onOpenConfig
        ) {
            Text("快速添加 API Key", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun AiEmptyPromptHints(
    bookTitle: String,
    hasPendingQuote: Boolean,
    isAgentBookMode: Boolean,
    onPickPrompt: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val hintShape = remember(config.cornerRadiusStyle) {
        luminaShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(12.dp))
    }
    val hints = when {
        hasPendingQuote -> listOf(
            "帮我分析一下选中这段的情绪与潜台词",
            "查查前文，这段提到的人物或伏笔之前出现过吗？",
            "用大白话给我解释一下这段的来龙去脉"
        )
        isAgentBookMode -> listOf(
            "帮我检索前文，梳理目前出场的核心人物和彼此关系",
            "翻一下前面的章节，帮我总结目前主线脉络和还没回收的伏笔",
            "当前这章的剧情和前面哪些伏笔或事件呼应上了？"
        )
        else -> listOf(
            "帮我理一下目前这章的关键剧情和看点",
            "当前出场人物各自的立场是什么？",
            "有没有容易忽略的细节或伏笔？"
        )
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(
            text = if (bookTitle.isNotBlank()) "边看边聊《$bookTitle》" else "边看边聊当前进度",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = palette.textPrimary
        )
        Text(
            text = if (isAgentBookMode) "AI 可自主翻目录/搜已读正文/记档案 · 默认严格防剧透" else "按需提问才消耗 Token · 温和防剧透",
            style = MaterialTheme.typography.labelSmall,
            color = palette.textSecondary
        )
        hints.forEach { h ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(hintShape)
                    .background(palette.background.copy(alpha = 0.56f))
                    .border(0.6.dp, palette.divider, hintShape)
                    .luminaPressable(pressedScale = 0.98f) { onPickPrompt(h) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(h, style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
            }
        }
    }
}

private fun formatCharEstimate(chars: Int): String =
    if (chars >= 1000) String.format(java.util.Locale.US, "%.1fk", chars / 1000f) else "$chars"
