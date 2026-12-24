package com.luminaread.app.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.luminaread.app.core.ai.AiContextScope
import com.luminaread.app.core.ai.AiPersona
import com.luminaread.app.core.ai.AiProfileCodec
import com.luminaread.app.core.ai.AiQuickAction
import com.luminaread.app.core.ai.AiToolTraceCodec
import com.luminaread.app.core.ai.AiToolTraceItem
import com.luminaread.app.core.ai.BookMemoryKind
import com.luminaread.app.data.db.AiChatMessageEntity
import com.luminaread.app.data.db.BookAiMemoryEntity
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaDropdownItem
import com.luminaread.app.ui.glass.LuminaDropdownMenu
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.viewmodel.ReaderUiState
import java.io.File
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
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val profiles = remember(config.aiProfilesJson) { AiProfileCodec.decodeProfiles(config.aiProfilesJson) }
    val activeProfile = remember(profiles, config.aiActiveProfileId) {
        AiProfileCodec.resolveActiveProfile(profiles, config.aiActiveProfileId)
    }
    val activePersona = remember(config.aiPersona) { AiProfileCodec.parsePersona(config.aiPersona) }

    var inputText by remember { mutableStateOf("") }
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
                animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f)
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
                animationSpec = spring(dampingRatio = 0.86f, stiffness = 420f)
            )
        }
    }

    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val listState = rememberLazyListState()
    val messages = state.aiMessages

    LaunchedEffect(
        messages.size,
        state.aiStreamingContent.length,
        state.aiStreamingReasoning.length,
        state.aiStreamingToolTraces.size
    ) {
        val total = messages.size + (if (state.aiIsStreaming) 1 else 0)
        if (total > 0) {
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
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearHistory()
                    }
                ) { Text("清空", color = Color(0xFFC75252)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消", color = palette.textSecondary) }
            }
        )
    }

    val topSafeInset = maxOf(
        WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
        WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    )

    val panelShape = if (isWideMode) {
        RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
    } else {
        RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    }

    val maxHeightPx = with(density) { maxHeightDp.toPx().coerceAtLeast(1f) }
    val effectivePhoneHeightDp = (maxHeightDp * phoneFractionAnim.value)
        .coerceIn(110.dp, (maxHeightDp * 0.90f).coerceAtLeast(360.dp))
    val currentTabletWidthDp = tabletWidthAnim.value.dp
    val handleGlowWidth by animateDpAsState(
        targetValue = if (isDraggingTablet) 4.5.dp else 3.5.dp,
        animationSpec = spring(stiffness = 600f),
        label = "tablet_handle_w"
    )

    // Wide drag gesture modifier shared across phone grabber + header area (excludes action icons)
    val phoneVerticalDragModifier = if (!isWideMode) {
        Modifier.pointerInput(panelMode, phoneDetent, maxHeightPx) {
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
                        phoneFractionAnim.animateTo(fallback, spring(dampingRatio = 0.84f, stiffness = 420f))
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
                                animationSpec = spring(dampingRatio = 0.84f, stiffness = 420f)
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
            enter = fadeIn(tween(110)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = effectivePhoneHeightDp + 12.dp)
        ) {
            val hintText = PhoneAiDetent.nearestLabel(phoneFractionAnim.value)
            val isMinHint = phoneFractionAnim.value < PhoneAiDetent.MINIMIZE_THRESHOLD
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (isMinHint) Color(0xFFD9822B).copy(alpha = 0.90f)
                        else palette.textPrimary.copy(alpha = 0.80f)
                    )
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.background,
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
            shape = panelShape,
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
                    .navigationBarsPadding()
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
                                .clip(RoundedCornerShape(2.dp))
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
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { showCompanionMenu = true }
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
                                contentDescription = "切换口吻与配置",
                                tint = palette.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        LuminaDropdownMenu(
                            expanded = showCompanionMenu,
                            onDismissRequest = { showCompanionMenu = false }
                        ) {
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
                            HorizontalDivider(
                                color = palette.divider.copy(alpha = 0.5f),
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                            LuminaDropdownItem(
                                text = "模型与形象设置",
                                leadingIcon = Icons.Outlined.Tune,
                                onClick = {
                                    showCompanionMenu = false
                                    onOpenConfig()
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))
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
                    IconButton(onClick = onNewTopic, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.AddComment, "新话题", tint = palette.textSecondary, modifier = Modifier.size(17.dp))
                    }
                    if (messages.isNotEmpty()) {
                        IconButton(onClick = { showClearConfirm = true }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Outlined.DeleteOutline, "清空记录", tint = palette.textSecondary, modifier = Modifier.size(17.dp))
                        }
                    }
                    IconButton(onClick = onOpenConfig, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.Settings, "配置", tint = palette.textSecondary, modifier = Modifier.size(17.dp))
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
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (selected) palette.accent.copy(alpha = 0.16f)
                                    else palette.background.copy(alpha = 0.45f)
                                )
                                .border(
                                    width = if (selected) 0.9.dp else 0.5.dp,
                                    color = if (selected) palette.accent else palette.divider,
                                    shape = RoundedCornerShape(8.dp)
                                )
                                .clickable { onSetContextScope(scopeItem) }
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (scopeItem == AiContextScope.AGENT_BOOK) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = null,
                                    tint = if (selected) palette.accent else palette.textSecondary,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                            Text(
                                text = scopeItem.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) palette.accent else palette.textSecondary,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1
                            )
                        }
                    }

                    if (state.aiContextScope == AiContextScope.AGENT_BOOK) {
                        val unlocked = state.aiAllowSpoilerTools
                        val lockColor = if (unlocked) Color(0xFFD9822B) else palette.accent
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(lockColor.copy(alpha = if (unlocked) 0.16f else 0.10f))
                                .border(0.6.dp, lockColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                .clickable { onToggleSpoilerTools() }
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = if (unlocked) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                                contentDescription = null,
                                tint = lockColor,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = if (unlocked) "全书解锁" else "防剧透",
                                style = MaterialTheme.typography.labelSmall,
                                color = lockColor,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }

                    val memCount = state.aiBookMemories.size
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (memCount > 0 || state.aiIsSummarizing) palette.accent.copy(alpha = 0.12f)
                                else palette.background.copy(alpha = 0.45f)
                            )
                            .border(
                                0.6.dp,
                                if (memCount > 0 || state.aiIsSummarizing) palette.accent.copy(alpha = 0.4f)
                                else palette.divider,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { showMemoryDialog = true }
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
                                imageVector = Icons.Outlined.MenuBook,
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
                                key = { _, msg -> msg.id }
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
                                item(key = "streaming_assistant_bubble") {
                                    StreamingAssistantBubble(
                                        content = state.aiStreamingContent,
                                        reasoning = state.aiStreamingReasoning,
                                        phaseText = state.aiStreamingPhase,
                                        toolTraces = state.aiStreamingToolTraces,
                                        companionName = companionName,
                                        avatarFile = avatarFile
                                    )
                                }
                            }
                        }
                    }
                }

                // Error banner
                AnimatedVisibility(visible = !state.aiError.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFFB84C4C).copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = state.aiError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFB84C4C),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onClearError, modifier = Modifier.size(22.dp)) {
                            Icon(Icons.Outlined.Close, "关闭提示", tint = Color(0xFFB84C4C), modifier = Modifier.size(14.dp))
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
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.accent.copy(alpha = 0.1f))
                                .border(0.6.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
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
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(palette.surface.copy(alpha = 0.72f))
                                        .border(0.6.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(9.dp))
                                        .clickable(enabled = !state.aiIsStreaming) {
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
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.background.copy(alpha = if (palette.isDark) 0.55f else 0.78f))
                            .border(0.6.dp, palette.divider, RoundedCornerShape(16.dp))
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
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    val canSend = inputText.isNotBlank() && !state.aiIsStreaming
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    state.aiIsStreaming -> Color(0xFFB84C4C)
                                    canSend -> palette.accent
                                    else -> palette.divider.copy(alpha = 0.5f)
                                }
                            )
                            .clickable(enabled = state.aiIsStreaming || canSend) {
                                if (state.aiIsStreaming) {
                                    onStopStreaming()
                                } else {
                                    val msg = inputText
                                    inputText = ""
                                    onSendMessage(msg, null)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (state.aiIsStreaming) Icons.Outlined.StopCircle else Icons.AutoMirrored.Outlined.Send,
                            contentDescription = if (state.aiIsStreaming) "停止生成" else "发送",
                            tint = if (state.aiIsStreaming || canSend) Color.White else palette.textSecondary,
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
                        .pointerInput(minTabletWidthDp, maxTabletWidthDp) {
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
                                            spring(dampingRatio = 0.86f, stiffness = 420f)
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
                                                spring(dampingRatio = 0.86f, stiffness = 420f)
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
                            .clip(RoundedCornerShape(3.dp))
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
 * Semi-transparent edge-snapping floating bubble shown when AI companion is minimized.
 * Drag vertically along the right margin; tap once to restore previous split pane immediately.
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
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val fallbackWidthPx = with(density) { 88.dp.toPx() }
    var measuredWidthPx by remember { mutableFloatStateOf(0f) }
    val effectiveBubbleWidthPx = if (measuredWidthPx > 0f) measuredWidthPx else fallbackWidthPx
    val minOffsetY = with(density) { 76.dp.toPx() }
    val maxOffsetY = (maxHeightPx - with(density) { 128.dp.toPx() }).coerceAtLeast(minOffsetY)
    val maxOffsetX = (maxWidthPx - effectiveBubbleWidthPx).coerceAtLeast(0f)

    val offsetXAnim = remember { Animatable(maxOffsetX) }
    val offsetYAnim = remember { Animatable((maxHeightPx * 0.62f).coerceIn(minOffsetY, maxOffsetY)) }
    var isDragging by remember { mutableStateOf(false) }
    var isDockedLeft by remember { mutableStateOf(false) }
    var isInCloseZone by remember { mutableStateOf(false) }

    // 真实宽度首次测量完成或屏幕旋转时，0px 严丝合缝紧贴最左/最右边沿
    LaunchedEffect(maxWidthPx, maxHeightPx, measuredWidthPx) {
        if (!isDragging) {
            offsetXAnim.snapTo(if (isDockedLeft) 0f else maxOffsetX)
            offsetYAnim.snapTo(offsetYAnim.value.coerceIn(minOffsetY, maxOffsetY))
        }
    }

    val avatarFile = remember(avatarPath) {
        avatarPath?.let { File(it) }?.takeIf { it.isFile }
    }
    val shortName = remember(companionName) {
        companionName.trim().ifBlank { "Lumina" }.take(6)
    }

    val pulseAlpha = if (isStreaming) {
        val transition = rememberInfiniteTransition(label = "ai_bubble_pulse")
        val a by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
            label = "ai_bubble_pulse_alpha"
        )
        a
    } else {
        1f
    }

    val bubbleShape = if (isDragging) {
        RoundedCornerShape(24.dp)
    } else if (isDockedLeft) {
        RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
    } else {
        RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Bottom drop-to-close target appears only while dragging the bubble
        AnimatedVisibility(
            visible = isDragging,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 36.dp)
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(26.dp))
                    .background(
                        if (isInCloseZone) Color(0xFFC75252).copy(alpha = 0.92f)
                        else Color.Black.copy(alpha = 0.52f)
                    )
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Outlined.Close, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Text(
                    text = if (isInCloseZone) "松手关闭伴读" else "拖至此处关闭",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White
                )
            }
        }

        val bubbleInteraction = remember { MutableInteractionSource() }
        val isBubblePressed by bubbleInteraction.collectIsPressedAsState()
        val bubbleScale by animateFloatAsState(
            targetValue = if (isBubblePressed && !isDragging) 0.94f else 1f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
            label = "ai_bubble_press_scale"
        )

        GlassSurface(
            tier = GlassTier.CHROME,
            shape = bubbleShape,
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset {
                    IntOffset(
                        offsetXAnim.value.coerceIn(0f, maxOffsetX).roundToInt(),
                        offsetYAnim.value.coerceIn(minOffsetY, maxOffsetY).roundToInt()
                    )
                }
                .onSizeChanged { size ->
                    if (size.width > 0) {
                        measuredWidthPx = size.width.toFloat()
                    }
                }
                .graphicsLayer {
                    scaleX = bubbleScale
                    scaleY = bubbleScale
                }
                .clip(bubbleShape)
                .pointerInput(maxWidthPx, maxHeightPx, effectiveBubbleWidthPx) {
                    detectDragGestures(
                        onDragStart = {
                            isDragging = true
                            isInCloseZone = false
                        },
                        onDragCancel = {
                            isDragging = false
                            isInCloseZone = false
                            scope.launch {
                                offsetXAnim.animateTo(
                                    if (isDockedLeft) 0f else maxOffsetX,
                                    spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 380f)
                                )
                            }
                        },
                        onDragEnd = {
                            val shouldClose = isInCloseZone
                            isDragging = false
                            isInCloseZone = false
                            if (shouldClose) {
                                onDismissAll()
                            } else {
                                val dockLeft = (offsetXAnim.value + effectiveBubbleWidthPx * 0.5f) < maxWidthPx * 0.5f
                                isDockedLeft = dockLeft
                                scope.launch {
                                    offsetXAnim.animateTo(
                                        targetValue = if (dockLeft) 0f else maxOffsetX,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = 380f
                                        )
                                    )
                                }
                            }
                        }
                    ) { change, dragAmount ->
                        change.consume()
                        val nx = (offsetXAnim.value + dragAmount.x).coerceIn(0f, maxOffsetX)
                        val ny = (offsetYAnim.value + dragAmount.y).coerceIn(minOffsetY, maxOffsetY)
                        val inBottomCenter = ny > maxHeightPx - with(density) { 170.dp.toPx() } &&
                            nx > maxWidthPx * 0.22f && nx < maxWidthPx * 0.78f
                        isInCloseZone = inBottomCenter
                        scope.launch {
                            offsetXAnim.snapTo(nx)
                            offsetYAnim.snapTo(ny)
                        }
                    }
                }
                .clickable(
                    interactionSource = bubbleInteraction,
                    indication = null,
                    onClick = onRestore
                )
        ) {
            Row(
                modifier = Modifier.padding(
                    start = if (isDockedLeft && !isDragging) 8.dp else 9.dp,
                    end = if (isDockedLeft && !isDragging) 9.dp else 8.dp,
                    top = 7.dp,
                    bottom = 7.dp
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box {
                    CompanionAvatar(
                        avatarFile = avatarFile,
                        size = 26.dp,
                        tintAlpha = pulseAlpha
                    )
                    if (hasUnread || isStreaming) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 2.dp, y = (-1).dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isStreaming) palette.accent else Color(0xFFD9822B))
                        )
                    }
                }
                Text(
                    text = if (isStreaming) "回复中" else shortName,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun CompanionAvatar(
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
            AsyncImage(
                model = avatarFile,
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
private fun CompactMetaChip(
    label: String,
    accented: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (accented) palette.accent.copy(alpha = 0.13f)
                else palette.background.copy(alpha = 0.48f)
            )
            .border(
                0.6.dp,
                if (accented) palette.accent.copy(alpha = 0.45f) else palette.divider,
                RoundedCornerShape(9.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (accented) palette.accent else palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Icon(
            imageVector = Icons.Outlined.KeyboardArrowDown,
            contentDescription = null,
            tint = if (accented) palette.accent else palette.textSecondary,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
private fun AiOnboardingCard(
    onOpenConfig: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(palette.background.copy(alpha = 0.62f))
            .border(0.6.dp, palette.divider, RoundedCornerShape(18.dp))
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
            text = "支持 DeepSeek V4.1 / 硅基流动 / 阿里百炼 / 豆包 Seed / Gemini 与 Ollama。划词只传局部语境，Key 仅存本地。",
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
            color = palette.textSecondary
        )
        Button(
            onClick = onOpenConfig,
            colors = ButtonDefaults.buttonColors(containerColor = palette.accent)
        ) {
            Text("快速添加 API Key")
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
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.background.copy(alpha = 0.56f))
                    .border(0.6.dp, palette.divider, RoundedCornerShape(12.dp))
                    .clickable { onPickPrompt(h) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(h, style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
            }
        }
    }
}

@Composable
private fun TopicDividerRow() {
    val palette = LocalReaderPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = palette.divider.copy(alpha = 0.6f))
        Text("新话题", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
        HorizontalDivider(modifier = Modifier.weight(1f), color = palette.divider.copy(alpha = 0.6f))
    }
}

@Composable
private fun UserMessageBubble(msg: AiChatMessageEntity) {
    val palette = LocalReaderPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 6.dp, bottomStart = 16.dp, bottomEnd = 16.dp))
                .background(palette.accent.copy(alpha = if (palette.isDark) 0.24f else 0.14f))
                .border(0.6.dp, palette.accent.copy(alpha = 0.3f), RoundedCornerShape(topStart = 16.dp, topEnd = 6.dp, bottomStart = 16.dp, bottomEnd = 16.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (msg.quoteText.isNotBlank()) {
                Text(
                    text = "「${msg.quoteText.replace('\n', ' ').trim()}」",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = msg.content,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                color = palette.textPrimary
            )
        }
    }
}

@Composable
private fun AssistantMessageBubble(
    msg: AiChatMessageEntity,
    companionName: String,
    avatarFile: File?,
    onCopy: () -> Unit,
    onSaveAsNote: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = LocalReaderPalette.current
    var showReasoning by remember(msg.id) { mutableStateOf(false) }
    var showTraces by remember(msg.id) { mutableStateOf(false) }
    val traces = remember(msg.id, msg.toolTraceJson) { AiToolTraceCodec.decode(msg.toolTraceJson) }
    val formattedText = remember(msg.id, msg.content, palette.textPrimary) {
        formatLightMarkdown(msg.content, palette.textPrimary)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth(0.95f)
            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp))
            .background(palette.background.copy(alpha = if (palette.isDark) 0.56f else 0.72f))
            .border(0.6.dp, palette.divider, RoundedCornerShape(topStart = 6.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompanionAvatar(avatarFile = avatarFile, size = 18.dp)
            Text(
                text = companionName,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = palette.textSecondary,
                maxLines = 1
            )
        }

        if (traces.isNotEmpty()) {
            ToolTraceBlock(
                traces = traces,
                phaseText = "",
                expanded = showTraces,
                isStreaming = false,
                onToggle = { showTraces = !showTraces }
            )
        }

        if (msg.reasoning.isNotBlank()) {
            ReasoningBlock(
                reasoning = msg.reasoning,
                expanded = showReasoning,
                isStreaming = false,
                onToggle = { showReasoning = !showReasoning }
            )
        }

        SelectionContainer {
            Text(
                text = formattedText,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                color = palette.textPrimary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallBubbleAction(Icons.Outlined.ContentCopy, "复制", onCopy)
            Spacer(modifier = Modifier.width(4.dp))
            SmallBubbleAction(Icons.Outlined.BookmarkAdd, "存笔记", onSaveAsNote)
            Spacer(modifier = Modifier.width(4.dp))
            SmallBubbleAction(Icons.Outlined.DeleteOutline, "删", onDelete)
        }
    }
}

@Composable
private fun StreamingAssistantBubble(
    content: String,
    reasoning: String,
    phaseText: String,
    toolTraces: List<AiToolTraceItem>,
    companionName: String,
    avatarFile: File?
) {
    val palette = LocalReaderPalette.current
    var showReasoning by remember { mutableStateOf(content.isBlank()) }
    var showTraces by remember { mutableStateOf(true) }

    Column(
        modifier = Modifier
            .fillMaxWidth(0.95f)
            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp))
            .background(palette.background.copy(alpha = if (palette.isDark) 0.56f else 0.72f))
            .border(0.6.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(topStart = 6.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CompanionAvatar(avatarFile = avatarFile, size = 18.dp)
            Text(
                text = if (phaseText.isNotBlank()) "$companionName · $phaseText" else "$companionName · 思考回复中",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = palette.accent.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (toolTraces.isNotEmpty() || phaseText.isNotBlank()) {
            ToolTraceBlock(
                traces = toolTraces,
                phaseText = phaseText,
                expanded = showTraces || content.isBlank(),
                isStreaming = content.isBlank(),
                onToggle = { showTraces = !showTraces }
            )
        }
        if (reasoning.isNotBlank()) {
            ReasoningBlock(
                reasoning = reasoning,
                expanded = showReasoning || content.isBlank(),
                isStreaming = content.isBlank(),
                onToggle = { showReasoning = !showReasoning }
            )
        }
        if (content.isNotBlank() || (toolTraces.isEmpty() && phaseText.isBlank())) {
            Text(
                text = if (content.isNotBlank()) "${content}▌" else "思考中...",
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                color = if (content.isNotBlank()) palette.textPrimary else palette.textSecondary
            )
        }
    }
}

@Composable
private fun ToolTraceBlock(
    traces: List<AiToolTraceItem>,
    phaseText: String,
    expanded: Boolean,
    isStreaming: Boolean,
    onToggle: () -> Unit
) {
    val palette = LocalReaderPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.accent.copy(alpha = 0.08f))
            .border(0.5.dp, palette.accent.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (isStreaming && phaseText.isNotBlank()) {
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.6.dp,
                    color = palette.accent
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Search,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(13.dp)
                )
            }
            Text(
                text = when {
                    isStreaming && phaseText.isNotBlank() -> phaseText
                    traces.isNotEmpty() -> "已自主检索 ${traces.size} 步"
                    else -> "全书检索过程"
                },
                style = MaterialTheme.typography.labelSmall,
                color = palette.accent,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(16.dp)
            )
        }
        AnimatedVisibility(
            visible = expanded && traces.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier.padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                traces.forEachIndexed { idx, step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${idx + 1}.",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (step.isError) Color(0xFFC75252) else palette.accent
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = step.summary,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (step.isError) Color(0xFFC75252) else palette.textPrimary
                            )
                            if (step.detail.isNotBlank() || step.durationMs > 0L) {
                                Text(
                                    text = buildString {
                                        if (step.detail.isNotBlank()) append(step.detail)
                                        if (step.durationMs > 0L) {
                                            if (isNotEmpty()) append(" · ")
                                            append("${step.durationMs}ms")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = palette.textSecondary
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
private fun BookAiMemoryDialog(
    state: ReaderUiState,
    onDismiss: () -> Unit,
    onSummarizeReadChapters: () -> Unit,
    onStopSummarizing: () -> Unit,
    onSaveManualMemory: (Long?, String, String, String, Int, Int) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onClearMemories: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val memories = state.aiBookMemories
    val currentCh1 = state.currentChapterIndex + 1
    val isOnline = state.bookEntity?.originType == com.luminaread.app.core.model.BookOriginType.ONLINE.name
    val cachedCount = if (isOnline) state.cachedChapterIndices.size else (state.parsedBook?.spine?.size ?: state.bookEntity?.chapterCount ?: currentCh1)
    val coveredMax = memories.filter { it.kind == BookMemoryKind.SUMMARY }.maxOfOrNull { it.toChapter + 1 } ?: 0

    var editingMemory by remember { mutableStateOf<BookAiMemoryEntity?>(null) }
    var creatingNew by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var expandedId by remember { mutableStateOf<Long?>(memories.firstOrNull { it.kind == BookMemoryKind.ARCHIVE }?.id) }

    if (editingMemory != null || creatingNew) {
        val target = editingMemory
        var title by remember(target?.id) { mutableStateOf(target?.title.orEmpty()) }
        var content by remember(target?.id) { mutableStateOf(target?.content.orEmpty()) }
        var kind by remember(target?.id) { mutableStateOf(target?.kind ?: BookMemoryKind.NOTE) }
        LuminaAlertDialog(
            onDismissRequest = {
                editingMemory = null
                creatingNew = false
            },
            title = { Text(if (target == null) "新增本书档案条目" else "编辑「${target.title}」") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(BookMemoryKind.ARCHIVE, BookMemoryKind.SUMMARY, BookMemoryKind.NOTE).forEach { k ->
                            val sel = kind == k
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) palette.accent.copy(alpha = 0.18f) else palette.background.copy(alpha = 0.5f))
                                    .border(0.7.dp, if (sel) palette.accent else palette.divider, RoundedCornerShape(8.dp))
                                    .clickable { kind = k }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    BookMemoryKind.label(k),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (sel) palette.accent else palette.textSecondary
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("标题") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text("档案内容（人物/设定/剧情梗概）") },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveManualMemory(
                            target?.id,
                            kind,
                            title.ifBlank { BookMemoryKind.label(kind) },
                            content,
                            target?.fromChapter ?: 0,
                            target?.toChapter ?: state.currentChapterIndex
                        )
                        editingMemory = null
                        creatingNew = false
                    },
                    enabled = content.isNotBlank()
                ) { Text("保存", color = palette.accent) }
            },
            dismissButton = {
                TextButton(onClick = { editingMemory = null; creatingNew = false }) {
                    Text("取消", color = palette.textSecondary)
                }
            }
        )
    }

    if (showClearConfirm) {
        LuminaAlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空本书 AI 档案与梗概？") },
            text = { Text("仅清空本地持久化的剧情总结与人物档案，不影响正文与你的划线笔记。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearMemories()
                    }
                ) { Text("清空", color = Color(0xFFC75252)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消", color = palette.textSecondary) }
            }
        )
    }

    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.MenuBook, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                Text(
                    text = "本书档案与前文总结",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f)
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Status summary strip
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accent.copy(alpha = 0.09f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "当前进度：第 $currentCh1 章 · 本地可读 $cachedCount 章 · 记忆 ${memories.size} 条",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.textPrimary
                    )
                    Text(
                        text = if (coveredMax > 0) {
                            "分段梗概已覆盖至第 $coveredMax 章（每次对话自动携带精简总档案，省 Token 又有全局观）"
                        } else {
                            "点击下方按钮手动总结已读前文（每批最多 15 章，绝不后台偷跑额度）"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }

                // Action row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.aiIsSummarizing) {
                        Button(
                            onClick = onStopSummarizing,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB84C4C)),
                            modifier = Modifier.weight(1f)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 1.8.dp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = state.aiSummaryProgressText.ifBlank { "总结中…点此停止" },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    } else {
                        Button(
                            onClick = onSummarizeReadChapters,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (coveredMax > 0) "继续总结前文 (≤15章)" else "一键总结前文 (≤15章)",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { creatingNew = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Outlined.Add, null, modifier = Modifier.size(15.dp))
                    }
                }

                // Memory items list
                if (memories.isEmpty()) {
                    Text(
                        text = "暂无档案。你可以点上方「一键总结前文」建立全书人物/设定/伏笔档案，或在「全书检索」聊天时让 AI 边查边记。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(memories, key = { _, m -> m.id }) { _, mem ->
                            val isExp = expandedId == mem.id
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.background.copy(alpha = 0.65f))
                                    .border(
                                        0.6.dp,
                                        if (mem.kind == BookMemoryKind.ARCHIVE) palette.accent.copy(alpha = 0.45f)
                                        else palette.divider,
                                        RoundedCornerShape(12.dp)
                                    )
                                    .clickable { expandedId = if (isExp) null else mem.id }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(palette.accent.copy(alpha = 0.14f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = BookMemoryKind.label(mem.kind),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = palette.accent,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Text(
                                        text = mem.title,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "第${mem.fromChapter + 1}–${mem.toChapter + 1}章",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = palette.textSecondary
                                    )
                                }
                                Text(
                                    text = mem.content,
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                    color = palette.textSecondary,
                                    maxLines = if (isExp) Int.MAX_VALUE else 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isExp) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        SmallBubbleAction(Icons.Outlined.Edit, "编辑") { editingMemory = mem }
                                        Spacer(modifier = Modifier.width(6.dp))
                                        SmallBubbleAction(Icons.Outlined.DeleteOutline, "删除") { onDeleteMemory(mem.id) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成", color = palette.accent) }
        },
        dismissButton = {
            if (memories.isNotEmpty()) {
                TextButton(onClick = { showClearConfirm = true }) {
                    Text("清空档案", color = Color(0xFFC75252))
                }
            }
        }
    )
}

@Composable
private fun ReasoningBlock(
    reasoning: String,
    expanded: Boolean,
    isStreaming: Boolean,
    onToggle: () -> Unit
) {
    val palette = LocalReaderPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.accent.copy(alpha = 0.08f))
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isStreaming) "深度思考中..." else "深度思考过程",
                style = MaterialTheme.typography.labelSmall,
                color = palette.accent,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(16.dp)
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Text(
                text = reasoning,
                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 17.sp),
                color = palette.textSecondary,
                modifier = Modifier.padding(top = 5.dp)
            )
        }
    }
}

@Composable
private fun SmallBubbleAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(icon, null, tint = palette.textSecondary, modifier = Modifier.size(13.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
    }
}

private fun formatCharEstimate(chars: Int): String =
    if (chars >= 1000) String.format(java.util.Locale.US, "%.1fk", chars / 1000f) else "$chars"

/**
 * Lightweight zero-WebView inline markdown formatter (**bold** and leading bullet markers).
 */
private fun formatLightMarkdown(raw: String, baseColor: Color): AnnotatedString = buildAnnotatedString {
    val lines = raw.lines()
    lines.forEachIndexed { lineIdx, line ->
        val normalized = when {
            line.startsWith("### ") -> "▪ " + line.removePrefix("### ")
            line.startsWith("## ") -> "▪ " + line.removePrefix("## ")
            line.startsWith("# ") -> "▪ " + line.removePrefix("# ")
            line.startsWith("- ") -> "• " + line.removePrefix("- ")
            line.startsWith("* ") -> "• " + line.removePrefix("* ")
            else -> line
        }
        val isHeading = line.startsWith("#")
        var cursor = 0
        while (cursor < normalized.length) {
            val openIdx = normalized.indexOf("**", cursor)
            if (openIdx < 0) {
                val tail = normalized.substring(cursor)
                val start = length
                append(tail)
                if (isHeading) {
                    addStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = baseColor), start, length)
                }
                break
            }
            if (openIdx > cursor) {
                val plain = normalized.substring(cursor, openIdx)
                val start = length
                append(plain)
                if (isHeading) {
                    addStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = baseColor), start, length)
                }
            }
            val closeIdx = normalized.indexOf("**", openIdx + 2)
            if (closeIdx < 0) {
                append(normalized.substring(openIdx))
                break
            }
            val boldText = normalized.substring(openIdx + 2, closeIdx)
            val start = length
            append(boldText)
            addStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = baseColor), start, length)
            cursor = closeIdx + 2
        }
        if (lineIdx < lines.lastIndex) append('\n')
    }
}
