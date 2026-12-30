package com.luminaread.app.ui.reader

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RemoveRedEye
import androidx.compose.material.icons.outlined.Stop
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.core.ai.OpenAiCompatibleClient
import com.luminaread.app.core.ai.AiProfileCodec
import com.luminaread.app.core.audio.AmbientSoundEngine
import com.luminaread.app.core.model.TextSelectionRange
import com.luminaread.app.core.source.OfflineCacheScope
import com.luminaread.app.core.stats.FocusPhase
import com.luminaread.app.core.stats.ReadingFocusTimer
import com.luminaread.app.core.sync.SyncEngine
import com.luminaread.app.core.tts.TtsPlaybackManager
import com.luminaread.app.data.db.BookEntity
import com.luminaread.app.data.prefs.BookReaderOverrides
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaProgressBar
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.components.LuminaSwitch
import com.luminaread.app.ui.components.LuminaTextField
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaDialogCard
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.luminaTierShape
import com.luminaread.app.ui.settings.AiProfileEditorDialog
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.rememberSemanticColors
import com.luminaread.app.viewmodel.AppServices
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * 双指捏合实时字号气泡 HUD（平滑缩放淡入淡出）。
 */
@Composable
internal fun ReaderPinchFontHud(
    pinchHudFontSizeSp: Float?,
    config: ReaderConfig,
    onAutoDismiss: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    var lastPinchHudSp by remember { mutableFloatStateOf(config.fontSizeSp) }
    pinchHudFontSizeSp?.let { fs ->
        lastPinchHudSp = fs
        LaunchedEffect(fs) {
            delay(900L)
            onAutoDismiss(fs)
        }
    }
    AnimatedVisibility(
        visible = pinchHudFontSizeSp != null,
        enter = LuminaMotion.pillEnter(config),
        exit = LuminaMotion.pillExit(config),
        modifier = modifier
    ) {
        GlassSurface(tier = GlassTier.CHROME) {
            Text(
                text = "${String.format(Locale.US, "%.1f", lastPinchHudSp)} sp",
                style = MaterialTheme.typography.titleLarge,
                color = palette.accent,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp)
            )
        }
    }
}

/**
 * 听书「点文选句」引导胶囊。
 */
@Composable
internal fun ReaderTtsPickSentenceBanner(
    visible: Boolean,
    config: ReaderConfig,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    AnimatedVisibility(
        visible = visible,
        enter = LuminaMotion.chromeBarEnter(fromTop = true, config = config),
        exit = LuminaMotion.chromeBarExit(toTop = true, config = config),
        modifier = modifier
    ) {
        GlassSurface(tier = GlassTier.CHROME) {
            Row(
                modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Headphones, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "点击正文任意一句话开始听书",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textPrimary
                )
                TextButton(
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("取消", color = palette.accent, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/**
 * 听书迷你控制胶囊（完整 `ttsManager.state` 流收集已下沉至此子 Composable，杜绝顶层 ReaderScreen 每秒重组）。
 */
@Composable
internal fun ReaderTtsMiniCapsule(
    ttsManager: TtsPlaybackManager,
    canShow: Boolean,
    config: ReaderConfig,
    onOpenTtsSheet: () -> Unit,
    onToggleTapToJump: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val ttsState by ttsManager.state.collectAsStateWithLifecycle()

    AnimatedVisibility(
        visible = (ttsState.isPlaying || ttsState.isSynthesizing || ttsState.bookId != null) && canShow,
        enter = LuminaMotion.pillEnter(config),
        exit = LuminaMotion.pillExit(config),
        modifier = modifier
    ) {
        GlassSurface(
            tier = GlassTier.CHROME,
            modifier = Modifier.luminaPressable(onClick = onOpenTtsSheet)
        ) {
            Row(
                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Headphones, null, tint = palette.accent, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = when {
                        ttsState.isPlaying && config.ttsMultiRoleEnabled -> ttsState.currentRole.label
                        ttsState.isPlaying -> "听书中"
                        ttsState.isSynthesizing -> "缓冲中"
                        else -> "已暂停"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.textPrimary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(luminaShape(8.dp))
                        .background(
                            if (config.ttsTapToJumpEnabled) palette.accent.copy(alpha = 0.16f)
                            else palette.surfaceVariant.copy(alpha = 0.42f)
                        )
                        .luminaPressable(pressedScale = 0.94f) {
                            onToggleTapToJump(!config.ttsTapToJumpEnabled)
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "点句",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (config.ttsTapToJumpEnabled) palette.accent else palette.textSecondary
                    )
                }
                Spacer(modifier = Modifier.width(2.dp))
                IconButton(
                    onClick = {
                        if (ttsState.isPlaying) ttsManager.pause() else ttsManager.resume()
                    },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = if (ttsState.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = "播放/暂停",
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .luminaPressable(pressedScale = 0.90f) { ttsManager.stop() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "停止听书",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}

/**
 * 自动阅读浮空调速/暂停小胶囊。
 */
@Composable
internal fun ReaderAutoReadFloatingCapsule(
    visible: Boolean,
    config: ReaderConfig,
    onAdjustSpeed: (Int) -> Unit,
    onStopAutoRead: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val canDecrease = config.autoReadSpeedWpm > 150
    val canIncrease = config.autoReadSpeedWpm < 1200
    AnimatedVisibility(
        visible = visible,
        enter = LuminaMotion.pillEnter(config),
        exit = LuminaMotion.pillExit(config),
        modifier = modifier
    ) {
        GlassSurface(tier = GlassTier.PILL) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(
                            palette.surfaceVariant.copy(
                                alpha = if (canDecrease) (if (palette.isDark) 0.56f else 0.72f) else 0.25f
                            )
                        )
                        .luminaPressable(enabled = canDecrease, pressedScale = 0.90f) { onAdjustSpeed(-60) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "－",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (canDecrease) palette.textPrimary else palette.textSecondary.copy(alpha = 0.4f)
                    )
                }
                Text(
                    text = "${config.autoReadSpeedWpm} 字/分",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent
                )
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(
                            palette.surfaceVariant.copy(
                                alpha = if (canIncrease) (if (palette.isDark) 0.56f else 0.72f) else 0.25f
                            )
                        )
                        .luminaPressable(enabled = canIncrease, pressedScale = 0.90f) { onAdjustSpeed(60) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "＋",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (canIncrease) palette.textPrimary else palette.textSecondary.copy(alpha = 0.4f)
                    )
                }
                IconButton(onClick = onStopAutoRead, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.PauseCircle, "暂停自动阅读", tint = palette.accent, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/**
 * 跳转后「回到原位」增强毛玻璃胶囊（保留末帧缓存 `cachedUndoTargetForExit` 防止退场文案跳变）。
 */
@Composable
internal fun ReaderJumpBackCapsule(
    undoTarget: JumpBackAnchor?,
    canShow: Boolean,
    config: ReaderConfig,
    onJumpBack: (JumpBackAnchor) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    var cachedUndoTargetForExit by remember { mutableStateOf(undoTarget) }
    if (undoTarget != null) cachedUndoTargetForExit = undoTarget

    AnimatedVisibility(
        visible = undoTarget != null && canShow,
        enter = LuminaMotion.pillEnter(config),
        exit = LuminaMotion.pillExit(config),
        modifier = modifier
    ) {
        val displayUndoTarget = undoTarget ?: cachedUndoTargetForExit
        if (displayUndoTarget != null) {
            val undoLabel = remember(displayUndoTarget) {
                val title = displayUndoTarget.chapterTitle.trim()
                if (title.isNotEmpty() && title.length <= 10) "回到·$title"
                else "回到第 ${displayUndoTarget.chapterIndex + 1} 章原位"
            }
            GlassSurface(
                tier = GlassTier.PILL,
                modifier = Modifier.luminaPressable(pressedScale = 0.97f) {
                    onJumpBack(undoTarget ?: displayUndoTarget)
                }
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, null, tint = palette.accent, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(undoLabel, style = MaterialTheme.typography.labelLarge, color = palette.accent, maxLines = 1)
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .luminaPressable(pressedScale = 0.88f, onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "关闭",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 跨设备自动同步跳转后的底部液态玻璃撤销弹条：
 * 自动跳转至最新设备进度后，清晰告知来自哪台设备及章节位置，提供一键「返回原章节」防误跳（8 秒自动收起）。
 */
@Composable
internal fun ReaderSyncAutoJumpUndoBanner(
    hint: com.luminaread.app.core.sync.SyncConflict?,
    canShow: Boolean,
    config: ReaderConfig,
    onUndo: (com.luminaread.app.core.sync.SyncConflict) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    var cachedHint by remember { mutableStateOf(hint) }
    if (hint != null) cachedHint = hint

    AnimatedVisibility(
        visible = hint != null && canShow,
        enter = LuminaMotion.pillEnter(config),
        exit = LuminaMotion.pillExit(config),
        modifier = modifier
    ) {
        val display = hint ?: cachedHint
        display?.let { info ->
            val devicePrefix = info.remoteDeviceName.trim().takeIf { it.isNotEmpty() }?.let { dev ->
                val shortDev = if (dev.length > 12) dev.take(12) + "…" else dev
                "「$shortDev」"
            } ?: "另一设备"
            val targetLabel = when {
                info.isSameChapter && info.isComic ->
                    "已同步至${devicePrefix}本话第 ${info.remoteCharOffset + 1} 页"
                info.isSameChapter ->
                    "已同步至${devicePrefix}本章最新位置"
                else -> info.remoteChapterTitle.trim().takeIf { it.isNotEmpty() }?.let { title ->
                    val short = if (title.length > 14) title.take(14) + "…" else title
                    "已同步至${devicePrefix} $short"
                } ?: if (info.isComic) {
                    "已同步至${devicePrefix}第 ${info.remoteChapterIndex + 1} 话"
                } else {
                    "已同步至${devicePrefix}第 ${info.remoteChapterIndex + 1} 章"
                }
            }
            val canUndo = info.previousChapterIndex >= 0
            GlassSurface(
                tier = GlassTier.PILL,
                minTintAlpha = if (palette.isDark) 0.84f else 0.88f
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = targetLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (canUndo) {
                        Text(
                            text = "返回原章节",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                            modifier = Modifier
                                .clip(luminaShape(8.dp))
                                .luminaPressable(pressedScale = 0.95f) { onUndo(info) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = "知道了",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary,
                        modifier = Modifier
                            .clip(luminaShape(8.dp))
                            .luminaPressable(pressedScale = 0.95f) { onDismiss() }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

/**
 * 云同步进度冲突温和提示（完整 `syncEngine.state` 流收集下沉至此，并保留末帧缓存 `cachedConflictForExit` 防退场闪空）。
 */
@Composable
internal fun ReaderSyncConflictBanner(
    bookId: String,
    syncEngine: SyncEngine,
    canShow: Boolean,
    config: ReaderConfig,
    onAcceptRemote: (chapterIndex: Int, charOffset: Int, chapterTitle: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val syncState by syncEngine.state.collectAsStateWithLifecycle()
    val activeConflict = syncState.activeConflict?.takeIf { it.bookId == bookId }

    var cachedConflictForExit by remember { mutableStateOf(activeConflict) }
    if (activeConflict != null) cachedConflictForExit = activeConflict

    AnimatedVisibility(
        visible = activeConflict != null && canShow,
        enter = LuminaMotion.pillEnter(config),
        exit = LuminaMotion.pillExit(config),
        modifier = modifier
    ) {
        val displayConflict = activeConflict ?: cachedConflictForExit
        displayConflict?.let { conflict ->
            val conflictHint = when {
                conflict.isSameChapter && conflict.isComic ->
                    "另一设备看至本话第 ${conflict.remoteCharOffset + 1} 页"
                conflict.isSameChapter ->
                    "另一设备读至本章不同位置"
                else -> conflict.remoteChapterTitle.trim().takeIf { it.isNotEmpty() }?.let { title ->
                    val short = if (title.length > 14) title.take(14) + "…" else title
                    "另一设备读至「$short」"
                } ?: if (conflict.isComic) {
                    "另一设备看至第 ${conflict.remoteChapterIndex + 1} 话"
                } else {
                    "另一设备读至第 ${conflict.remoteChapterIndex + 1} 章"
                }
            }
            GlassSurface(tier = GlassTier.PILL) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = conflictHint,
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = "同步过去",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                        modifier = Modifier
                            .clip(luminaShape(8.dp))
                            .luminaPressable(pressedScale = 0.95f) {
                                onAcceptRemote(conflict.remoteChapterIndex, conflict.remoteCharOffset, conflict.remoteChapterTitle)
                                syncEngine.clearActiveConflict()
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                    Text(
                        text = "留在当前",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.textSecondary,
                        modifier = Modifier
                            .clip(luminaShape(8.dp))
                            .luminaPressable(pressedScale = 0.95f) { syncEngine.clearActiveConflict() }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

/**
 * 阅读专注番茄钟角落微胶囊：
 * - 完整 `focusTimer.state` 每秒倒计时收集严格下沉至此子 Composable，保证 ReaderScreen 正文 0 重组；
 * - 点按可在「极小呼吸点」与「展开倒计时 + 暂停/结束」之间切换，完整遵循 MotionStyle.OFF、eInkFastMode 与圆角风格。
 */
@Composable
internal fun ReaderFocusTimerPill(
    focusTimer: ReadingFocusTimer,
    canShow: Boolean,
    config: ReaderConfig,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val focusState by focusTimer.state.collectAsStateWithLifecycle()
    var isCollapsedDot by remember { mutableStateOf(false) }

    val visible = canShow && focusState.isFocusRunningOrPaused
    val motionDisabled = LuminaMotion.isMotionDisabled(config)
    val pillShape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
    }

    AnimatedVisibility(
        visible = visible,
        enter = LuminaMotion.pillEnter(config),
        exit = LuminaMotion.pillExit(config),
        modifier = modifier
    ) {
        val isFocusing = focusState.phase == FocusPhase.FOCUSING
        val dotAlpha = if (isFocusing && !motionDisabled) {
            val infinite = rememberInfiniteTransition(label = "focus_dot_breath")
            val anim by infinite.animateFloat(
                initialValue = 0.42f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1500, easing = LuminaMotion.StandardEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "focus_dot_alpha"
            )
            anim
        } else {
            if (isFocusing) 0.92f else 0.45f
        }

        GlassSurface(
            tier = GlassTier.PILL,
            shape = pillShape
        ) {
            AnimatedContent(
                targetState = isCollapsedDot,
                transitionSpec = {
                    val ms = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, config)
                    if (ms <= 0) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn(tween(ms, easing = LuminaMotion.StandardEasing)) togetherWith
                            fadeOut(tween(ms, easing = LuminaMotion.StandardEasing))
                    }
                },
                label = "focus_pill_collapse"
            ) { collapsed ->
                if (collapsed) {
                    Box(
                        modifier = Modifier
                            .luminaPressable(pressedScale = 0.90f) { isCollapsedDot = false }
                            .padding(horizontal = 9.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .graphicsLayer { alpha = dotAlpha }
                                .clip(CircleShape)
                                .background(if (isFocusing) palette.accent else palette.textSecondary)
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(pillShape)
                                .luminaPressable(pressedScale = 0.94f) { isCollapsedDot = true }
                                .padding(horizontal = 2.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .graphicsLayer { alpha = dotAlpha }
                                    .clip(CircleShape)
                                    .background(if (isFocusing) palette.accent else palette.textSecondary)
                            )
                            Text(
                                text = ReadingFocusTimer.formatCountdown(focusState.remainingSeconds),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (isFocusing) palette.textPrimary else palette.textSecondary
                            )
                        }
                        IconButton(
                            onClick = { focusTimer.togglePause() },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = if (isFocusing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                contentDescription = if (isFocusing) "暂停专注" else "继续专注",
                                tint = palette.accent,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                focusTimer.stop()
                                onShowMessage("已结束本次专注")
                            },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Stop,
                                contentDescription = "结束专注",
                                tint = palette.textSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 20-20-20 护眼休息液态玻璃弹窗（使用 [LuminaDialogCard]，内部独立收集 20 秒护眼实时倒计时）。
 */
@Composable
internal fun ReaderFocusEyeBreakOverlay(
    focusTimer: ReadingFocusTimer,
    config: ReaderConfig,
    onShowMessage: (String) -> Unit
) {
    val palette = LocalReaderPalette.current
    val focusState by focusTimer.state.collectAsStateWithLifecycle()
    val visible = focusState.isEyeBreakVisible

    var wasEyeResting by remember { mutableStateOf(false) }
    LaunchedEffect(focusState.phase) {
        if (wasEyeResting && focusState.phase == FocusPhase.IDLE && focusState.eyeRestRemainingSeconds == 0) {
            onShowMessage("20 秒护眼远眺完成，眼睛放松啦")
        }
        wasEyeResting = focusState.phase == FocusPhase.EYE_RESTING_20S
    }

    val activeGlaze = remember(palette.accent, palette.isDark, config.glassMode, config.eInkFastMode) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }
    val pillShape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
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
                    .background(Color.Black.copy(alpha = 0.36f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = LuminaMotion.pillEnter(config),
            exit = LuminaMotion.pillExit(config),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp)
        ) {
            val isResting = focusState.phase == FocusPhase.EYE_RESTING_20S
            val restSec = focusState.eyeRestRemainingSeconds.coerceIn(0, ReadingFocusTimer.DEFAULT_EYE_REST_SECONDS)
            val restProgress = (1f - restSec.toFloat() / ReadingFocusTimer.DEFAULT_EYE_REST_SECONDS.toFloat()).coerceIn(0f, 1f)

            LuminaDialogCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 380.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = if (palette.isDark) 0.24f else 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.RemoveRedEye,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Text(
                        text = if (isResting) "正在远眺放松双眼" else "专注已达标 · 20-20-20 护眼休息",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textPrimary,
                        textAlign = TextAlign.Center
                    )

                    Text(
                        text = if (isResting) {
                            "请将视线移向 6 米外远处，让睫状肌舒缓放松"
                        } else {
                            "专注已达标 · 建议远眺 6 米外 20 秒放松睫状肌"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center
                    )

                    if (isResting) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${restSec}s",
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = palette.accent
                            )
                            LuminaProgressBar(
                                progress = { restProgress },
                                color = palette.accent,
                                trackColor = palette.divider.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    // 主按钮：开始 20 秒护眼远眺（实时倒计时）
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (!isResting && activeGlaze.shadowElevation > 0.dp) {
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
                                if (!isResting) {
                                    Modifier
                                        .background(activeGlaze.fillBrush, pillShape)
                                        .background(activeGlaze.specularBrush, pillShape)
                                        .border(0.85.dp, activeGlaze.borderBrush, pillShape)
                                } else {
                                    Modifier
                                        .background(palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.12f), pillShape)
                                        .border(0.75.dp, palette.accent.copy(alpha = 0.36f), pillShape)
                                }
                            )
                            .luminaPressable(enabled = !isResting, pressedScale = 0.96f) {
                                focusTimer.startEyeRest20s()
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isResting) "护眼远眺倒计时 · ${restSec}s" else "开始 20 秒护眼远眺",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            color = if (isResting) palette.accent else activeGlaze.contentColor
                        )
                    }

                    // 次按钮组：再续 15 分钟 / 结束专注
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(pillShape)
                                .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.52f else 0.72f), pillShape)
                                .border(0.6.dp, palette.divider.copy(alpha = 0.7f), pillShape)
                                .luminaPressable(pressedScale = 0.95f) {
                                    focusTimer.extendFocus(15)
                                    onShowMessage("已再续 15 分钟专注阅读")
                                }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "再续 15 分钟",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.textPrimary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(pillShape)
                                .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.36f else 0.48f), pillShape)
                                .border(0.6.dp, palette.divider.copy(alpha = 0.6f), pillShape)
                                .luminaPressable(pressedScale = 0.95f) {
                                    focusTimer.stop()
                                }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "结束专注",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 护眼暖光与沉浸声景滑出面板包装器（将高频 `ambientEngine.state` 睡眠倒计时流收集下沉至此，彻底解除顶层 ReaderScreen 每秒重组）。
 */
@Composable
internal fun ReaderAmbientSoundOverlay(
    visible: Boolean,
    config: ReaderConfig,
    ambientEngine: AmbientSoundEngine,
    focusTimer: ReadingFocusTimer,
    onUpdateBookAndGlobalConfig: ((ReaderConfig) -> ReaderConfig, (BookReaderOverrides) -> BookReaderOverrides) -> Unit,
    onUpdateGlobalConfig: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val ambientState by ambientEngine.state.collectAsStateWithLifecycle()
    AmbientAndEyeCareDialog(
        visible = visible,
        config = config,
        ambientState = ambientState,
        focusTimer = focusTimer,
        onEyeCareWarmthChange = { v ->
            onUpdateBookAndGlobalConfig({ it.copy(eyeCareWarmth = v) }, { it.copy(eyeCareWarmth = v) })
        },
        onEyeCareNightOnlyChange = { nightOnly ->
            onUpdateGlobalConfig { it.copy(eyeCareNightOnly = nightOnly) }
        },
        onAmbientDuckWithTtsChange = { duck ->
            onUpdateGlobalConfig { it.copy(ambientDuckWithTts = duck) }
        },
        onTogglePlayPause = { ambientEngine.togglePlayPause() },
        onApplyPreset = { preset ->
            ambientEngine.applyPreset(preset)
            val encoded = ambientEngine.encodeCurrentMixJson()
            onUpdateGlobalConfig { it.copy(ambientSoundVolumesJson = encoded) }
        },
        onSceneVolumeChange = { scene, vol ->
            ambientEngine.setSceneVolume(scene, vol)
            val encoded = ambientEngine.encodeCurrentMixJson()
            onUpdateGlobalConfig { it.copy(ambientSoundVolumesJson = encoded) }
        },
        onToggleScene = { scene ->
            ambientEngine.toggleScene(scene)
            val encoded = ambientEngine.encodeCurrentMixJson()
            onUpdateGlobalConfig { it.copy(ambientSoundVolumesJson = encoded) }
        },
        onMasterVolumeChange = { ambientEngine.setMasterVolume(it) },
        onSetSleepTimer = { mins ->
            ambientEngine.setSleepTimer(mins)
            onShowMessage(if (mins == null) "已关闭声景定时" else "声景将在 $mins 分钟后渐弱停止")
        },
        onShowMessage = onShowMessage,
        onDismiss = onDismiss
    )
}

/**
 * 在线试读退出加入书架提示对话框。
 */
@Composable
internal fun ReaderPreviewExitDialog(
    bookTitle: String,
    onPromoteAndExit: () -> Unit,
    onExitDirectly: () -> Unit,
    onDismiss: () -> Unit
) {
    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("加入书架吗？") },
        text = { Text("当前《$bookTitle》处于试读模式，尚未加入书架。下次还想接着看的话可以一键放入书架。") },
        confirmButton = {
            LuminaPrimaryButton(onClick = onPromoteAndExit) {
                Text("加入书架并退出")
            }
        },
        dismissButton = {
            LuminaSecondaryButton(onClick = onExitDirectly) {
                Text("不加入直接退出")
            }
        }
    )
}

/**
 * 在线书离线缓存范围与导出 EPUB 弹窗。
 */
@Composable
internal fun ReaderDownloadScopeDialog(
    book: BookEntity,
    cachedChapterCount: Int,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    var forceOverwrite by remember(book.bookId) { mutableStateOf(false) }

    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("离线下载《${book.title}》") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "离线缓存保存在原书中（当前已缓存 $cachedChapterCount 章），下载后自动加入书架并出现在「本地·离线」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("强制重新下载（覆盖旧缓存）", style = MaterialTheme.typography.bodySmall, color = palette.textPrimary)
                    LuminaSwitch(
                        checked = forceOverwrite,
                        onCheckedChange = { forceOverwrite = it }
                    )
                }
                OfflineCacheScope.entries.forEach { sc ->
                    if (sc == OfflineCacheScope.NEXT_50) {
                        LuminaPrimaryButton(
                            onClick = {
                                onDismiss()
                                AppServices.get(context).globalDownloadManager.startOfflineCacheForBook(
                                    book = book,
                                    cacheScope = sc,
                                    forceOverwrite = forceOverwrite,
                                    onMessage = onShowMessage
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("离线缓存 · ${sc.label}（推荐）")
                        }
                    } else {
                        LuminaSecondaryButton(
                            onClick = {
                                onDismiss()
                                AppServices.get(context).globalDownloadManager.startOfflineCacheForBook(
                                    book = book,
                                    cacheScope = sc,
                                    forceOverwrite = forceOverwrite,
                                    onMessage = onShowMessage
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("离线缓存 · ${sc.label}")
                        }
                    }
                }
                LuminaSecondaryButton(
                    onClick = {
                        onDismiss()
                        AppServices.get(context).globalDownloadManager.startEpubDownloadForShelfBook(
                            book = book,
                            onMessage = onShowMessage
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("打包导出为本地 EPUB（继承进度）", color = palette.accent)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            LuminaSecondaryButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * 阅读器内快速配置 AI 伴读方案弹窗。
 */
@Composable
internal fun ReaderQuickAiConfigDialog(
    config: ReaderConfig,
    aiClient: OpenAiCompatibleClient,
    onSaveProfile: (encodedProfilesJson: String, activeProfileId: String, profileName: String) -> Unit,
    onDismiss: () -> Unit
) {
    val aiProfiles = remember(config.aiProfilesJson) {
        AiProfileCodec.decodeProfiles(config.aiProfilesJson)
    }
    val currentActive = remember(aiProfiles, config.aiActiveProfileId) {
        AiProfileCodec.resolveActiveProfile(aiProfiles, config.aiActiveProfileId)
    }
    AiProfileEditorDialog(
        initialProfile = currentActive,
        aiClient = aiClient,
        onSave = { saved ->
            val updated = aiProfiles.toMutableList().apply {
                val idx = indexOfFirst { it.id == saved.id }
                if (idx >= 0) set(idx, saved) else add(saved)
            }
            onSaveProfile(AiProfileCodec.encodeProfiles(updated), saved.id, saved.name)
        },
        onDismiss = onDismiss
    )
}

/**
 * 写批注与高亮选色对话框（6 枚语义色点 + 荧光/直线/波浪三态切换 + LuminaTextField）。
 */
@Composable
internal fun ReaderNoteEditorDialog(
    selection: TextSelectionRange,
    onSave: (colorHex: String, noteText: String) -> Unit,
    onDismiss: () -> Unit,
    initialStyle: String = "HIGHLIGHT",
    initialColorHex: String = ReaderThemes.HighlightColors.first().second,
    initialNote: String = "",
    isEditingExisting: Boolean = initialNote.isNotBlank(),
    onSaveWithStyle: ((colorHex: String, noteText: String, style: String) -> Unit)? = null
) {
    val palette = LocalReaderPalette.current
    val semantic = rememberSemanticColors(palette)
    val config = LocalLuminaConfig.current
    var noteText by remember(selection, initialNote) { mutableStateOf(initialNote) }
    var selectedColor by remember(selection, initialColorHex) {
        mutableStateOf(initialColorHex.ifBlank { ReaderThemes.HighlightColors.first().second })
    }
    var selectedStyle by remember(selection, initialStyle) { mutableStateOf(initialStyle.ifBlank { "HIGHLIGHT" }) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    val capsuleShape = remember { luminaCapsuleShape() }
    val requestClose = {
        if (noteText.trim() != initialNote.trim()) {
            showDiscardConfirm = true
        } else {
            onDismiss()
        }
    }

    if (showDiscardConfirm) {
        LuminaAlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text("放弃未保存的批注？", color = palette.textPrimary) },
            text = { Text("当前输入的阅读感想尚未保存，离开后内容将不会保留。", color = palette.textSecondary) },
            confirmButton = {
                LuminaPrimaryButton(
                    containerColor = semantic.danger,
                    onClick = {
                        showDiscardConfirm = false
                        onDismiss()
                    }
                ) { Text("放弃") }
            },
            dismissButton = {
                LuminaSecondaryButton(onClick = { showDiscardConfirm = false }) { Text("继续编辑") }
            }
        )
    }

    LuminaAlertDialog(
        onDismissRequest = requestClose,
        title = { Text(if (isEditingExisting) "编辑高亮与批注" else "添加高亮与批注", color = palette.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val activeFill = remember(selectedColor, palette.isDark) {
                    ReaderThemes.highlightFillFor(selectedColor, palette.isDark)
                }
                val activeStroke = remember(selectedColor, palette.isDark) {
                    ReaderThemes.highlightStrokeFor(selectedColor, palette.isDark)
                }
                LuminaSubCard(
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = activeFill.copy(alpha = if (palette.isDark) 0.22f else 0.18f),
                    borderColor = activeStroke.copy(alpha = 0.42f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = "“${selection.selectedText.take(72)}”",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // 6 枚语义色点
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReaderThemes.HighlightColors.forEach { (label, hex) ->
                        val c = ReaderThemes.parseHexColor(hex) ?: Color(0xFFF5D76E)
                        val isSelected = selectedColor == hex
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.luminaPressable(pressedScale = 0.92f) { selectedColor = hex }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(
                                        if (isSelected) 2.2.dp else 1.dp,
                                        if (isSelected) palette.textPrimary else palette.divider,
                                        CircleShape
                                    )
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) palette.textPrimary else palette.textSecondary,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }

                // 荧光 / 直线 / 波浪 三态样式切换
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(capsuleShape)
                        .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.42f else 0.54f), capsuleShape)
                        .border(0.5.dp, palette.divider.copy(alpha = 0.7f), capsuleShape)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HIGHLIGHT_STYLE_OPTIONS.forEach { (styleCode, label) ->
                        val active = selectedStyle.equals(styleCode, ignoreCase = true)
                        val glaze = if (active) {
                            AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
                        } else null
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(capsuleShape)
                                .then(
                                    if (glaze != null) {
                                        Modifier
                                            .background(glaze.fillBrush, capsuleShape)
                                            .border(0.7.dp, glaze.borderBrush, capsuleShape)
                                    } else Modifier
                                )
                                .luminaPressable(pressedScale = 0.96f) { selectedStyle = styleCode }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = glaze?.contentColor ?: palette.textSecondary
                            )
                        }
                    }
                }

                LuminaTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    placeholder = "写下此刻的阅读感想...",
                    singleLine = false,
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            LuminaPrimaryButton(
                onClick = {
                    if (onSaveWithStyle != null) {
                        onSaveWithStyle(selectedColor, noteText, selectedStyle)
                    } else {
                        onSave(selectedColor, noteText)
                    }
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            LuminaSecondaryButton(onClick = requestClose) { Text("取消") }
        }
    )
}
