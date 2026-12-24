package com.luminaread.app.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Waves
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminaread.app.core.audio.AmbientMixPreset
import com.luminaread.app.core.audio.AmbientPresets
import com.luminaread.app.core.audio.AmbientScene
import com.luminaread.app.core.audio.AmbientSoundState
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.LuminaSwitch
import com.luminaread.app.ui.components.LuminaThinSlider
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private fun ambientSceneIcon(scene: AmbientScene): ImageVector = when (scene) {
    AmbientScene.RAIN -> Icons.Outlined.WaterDrop
    AmbientScene.FIREPLACE -> Icons.Outlined.LocalFireDepartment
    AmbientScene.FOREST_WIND -> Icons.Outlined.Air
    AmbientScene.OCEAN_WAVES -> Icons.Outlined.Waves
    AmbientScene.STUDY_BROWN -> Icons.Outlined.GraphicEq
}

/**
 * 沉浸感官控制台（同窗口液态玻璃滑出面板，与听书/美化面板完全统一家族语言）：
 * - 手机端：底部 26dp 圆角真·AGSL 液态玻璃抽屉 + 抓手条 + 下拉顺滑关闭；
 * - 平板宽屏：右侧 380dp 悬浮液态玻璃抽屉；
 * - 上半区：无损护眼暖色温渐变细滑块；下半区：纯本地 0 体积 DSP 5 声景实时混音 + 定时渐弱 + 听书自动压低。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AmbientAndEyeCareDialog(
    visible: Boolean = true,
    config: ReaderConfig,
    ambientState: AmbientSoundState,
    onEyeCareWarmthChange: (Float) -> Unit,
    onEyeCareNightOnlyChange: (Boolean) -> Unit,
    onAmbientDuckWithTtsChange: (Boolean) -> Unit,
    onTogglePlayPause: () -> Unit,
    onApplyPreset: (AmbientMixPreset) -> Unit,
    onSceneVolumeChange: (AmbientScene, Float) -> Unit,
    onToggleScene: (AmbientScene) -> Unit,
    onMasterVolumeChange: (Float) -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val layout = LocalWindowLayoutState.current
    val scope = rememberCoroutineScope()
    val warmthPct = (config.eyeCareWarmth * 100f).roundToInt()
    val onAccent = ReaderThemes.contrastTextOn(palette.accent)
    val sheetFadeMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, config)

    val topBarInset = if (layout.isExpanded) {
        maxOf(
            WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
            WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
        )
    } else 0.dp
    val bottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()

    val sheetDragY = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) sheetDragY.snapTo(0f)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(
                if (sheetFadeMs <= 0) snap()
                else tween(sheetFadeMs, easing = LuminaMotion.StandardEasing)
            ),
            exit = fadeOut(
                if (sheetFadeMs <= 0) snap()
                else tween(sheetFadeMs, easing = LuminaMotion.StandardEasing)
            )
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
            enter = if (layout.isExpanded) {
                slideInHorizontally(LuminaMotion.intOffsetSpring(config)) { it }
            } else {
                slideInVertically(LuminaMotion.intOffsetSpring(config)) { it }
            },
            exit = if (layout.isExpanded) {
                slideOutHorizontally(
                    if (sheetFadeMs <= 0) snap()
                    else tween(sheetFadeMs, easing = LuminaMotion.StandardEasing)
                ) { it }
            } else {
                slideOutVertically(
                    if (sheetFadeMs <= 0) snap()
                    else tween(sheetFadeMs, easing = LuminaMotion.StandardEasing)
                ) { it }
            },
            modifier = Modifier.align(if (layout.isExpanded) Alignment.CenterEnd else Alignment.BottomCenter)
        ) {
            GlassSurface(
                tier = GlassTier.SHEET,
                shape = if (layout.isExpanded) {
                    RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp)
                } else {
                    RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
                },
                modifier = (if (layout.isExpanded) {
                    Modifier
                        .width(380.dp)
                        .fillMaxHeight()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .fillMaxHeight(0.80f)
                        .offset { IntOffset(0, sheetDragY.value.coerceAtLeast(0f).roundToInt()) }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragCancel = {
                                    scope.launch {
                                        sheetDragY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
                                    }
                                },
                                onDragEnd = {
                                    if (sheetDragY.value > 180f) {
                                        onDismiss()
                                    } else {
                                        scope.launch {
                                            sheetDragY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
                                        }
                                    }
                                },
                                onVerticalDrag = { _, dragAmount ->
                                    val next = (sheetDragY.value + dragAmount).coerceAtLeast(0f)
                                    scope.launch { sheetDragY.snapTo(next) }
                                }
                            )
                        }
                }).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            start = 18.dp,
                            end = 18.dp,
                            top = if (layout.isExpanded) topBarInset + 14.dp else 10.dp,
                            bottom = bottomInset + 12.dp
                        )
                ) {
                    if (!layout.isExpanded) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(bottom = 10.dp)
                                .width(38.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(palette.textSecondary.copy(alpha = 0.28f))
                        )
                    }

                    // 标题栏 + 主控开关胶囊 + 关闭按钮
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.MusicNote,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "护眼暖光与沉浸声景",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (ambientState.isPlaying) palette.accent
                                    else palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.56f else 0.72f)
                                )
                                .border(
                                    0.6.dp,
                                    if (ambientState.isPlaying) Color.White.copy(alpha = 0.28f) else palette.divider.copy(alpha = 0.75f),
                                    CircleShape
                                )
                                .luminaPressable(pressedScale = 0.94f, onClick = onTogglePlayPause)
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (ambientState.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                    tint = if (ambientState.isPlaying) onAccent else palette.textPrimary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (ambientState.isPlaying) "播放中" else "开启声景",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = if (ambientState.isPlaying) onAccent else palette.textPrimary
                                )
                            }
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = "关闭", tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val subtleTileBg = palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.36f else 0.44f)
                    val subtleBorder = if (palette.isDark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.55f)

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // 1. 无损护眼暖光（半透玻璃微卡 + 暖色渐变细滑块）
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(subtleTileBg)
                                .border(0.6.dp, subtleBorder, RoundedCornerShape(16.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFD9953B).copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Outlined.WbSunny, null, tint = Color(0xFFD9953B), modifier = Modifier.size(15.dp))
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "无损护眼暖光",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = if (warmthPct <= 0) "关闭" else "${warmthPct}%",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                    color = if (warmthPct > 0) Color(0xFFD9953B) else palette.textSecondary
                                )
                            }

                            LuminaThinSlider(
                                value = config.eyeCareWarmth.coerceIn(0f, 0.60f),
                                onValueChange = onEyeCareWarmthChange,
                                valueRange = 0f..0.60f,
                                accentColor = Color(0xFFD9953B),
                                trackGradient = listOf(
                                    palette.divider.copy(alpha = 0.65f),
                                    Color(0xFFFFE5B4),
                                    Color(0xFFFFB74D)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "仅在深色夜间主题生效",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary,
                                    modifier = Modifier.weight(1f)
                                )
                                LuminaSwitch(
                                    checked = config.eyeCareNightOnly,
                                    onCheckedChange = onEyeCareNightOnlyChange
                                )
                            }
                        }

                        // 2. 精选一键混音预设（玻璃胶囊行）
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "精选混音组合 · 0 体积纯本地实时合成",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AmbientPresets.all.forEach { preset ->
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(palette.accent.copy(alpha = if (palette.isDark) 0.18f else 0.11f))
                                            .border(0.6.dp, palette.accent.copy(alpha = 0.34f), CircleShape)
                                            .luminaPressable(pressedScale = 0.94f) { onApplyPreset(preset) }
                                            .padding(horizontal = 13.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                            color = palette.accent
                                        )
                                    }
                                }
                            }
                        }

                        // 3. 5 声景独立多轨混音（统一线性图标 + 纤细滑块 + 平滑展开）
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AmbientScene.entries.forEach { scene ->
                                val vol = ambientState.volumes[scene] ?: 0f
                                val active = vol > 0.01f
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (active) palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.10f)
                                            else subtleTileBg
                                        )
                                        .border(
                                            0.6.dp,
                                            if (active) palette.accent.copy(alpha = 0.44f) else subtleBorder,
                                            RoundedCornerShape(14.dp)
                                        )
                                        .clickable { onToggleScene(scene) }
                                        .padding(horizontal = 12.dp, vertical = 9.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    if (active) palette.accent.copy(alpha = if (palette.isDark) 0.28f else 0.16f)
                                                    else palette.surface.copy(alpha = if (palette.isDark) 0.35f else 0.65f)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = ambientSceneIcon(scene),
                                                contentDescription = null,
                                                tint = if (active) palette.accent else palette.textSecondary,
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = scene.label,
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                                ),
                                                color = if (active) palette.accent else palette.textPrimary
                                            )
                                            Text(
                                                text = scene.subtitle,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                                color = palette.textSecondary
                                            )
                                        }
                                        Text(
                                            text = if (active) "${(vol * 100f).roundToInt()}%" else "关",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (active) palette.accent else palette.textSecondary
                                        )
                                    }
                                    LuminaAnimatedExpand(visible = active) {
                                        LuminaThinSlider(
                                            value = vol,
                                            onValueChange = { onSceneVolumeChange(scene, it) },
                                            valueRange = 0f..1f,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 4.dp)
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = palette.divider.copy(alpha = 0.5f))

                        // 4. 总音量 + 定时渐弱 + 听书压低垫底
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(subtleTileBg)
                                .border(0.6.dp, subtleBorder, RoundedCornerShape(16.dp))
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "声景总音量",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                    color = palette.textPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${(ambientState.masterVolume * 100f).roundToInt()}%" +
                                        if (ambientState.isDuckedByTts) " · 听书压低中" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent
                                )
                            }
                            LuminaThinSlider(
                                value = ambientState.masterVolume,
                                onValueChange = onMasterVolumeChange,
                                valueRange = 0.05f..1f,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Outlined.Timer, null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                                Text("定时渐弱", style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
                                Spacer(modifier = Modifier.weight(1f))
                                listOf<Int?>(null, 15, 30, 60).forEach { mins ->
                                    val sel = if (mins == null) {
                                        ambientState.sleepTimerMinutesRemaining == null
                                    } else {
                                        ambientState.sleepTimerMinutesRemaining != null &&
                                            ambientState.sleepTimerMinutesRemaining in (mins - 14)..mins
                                    }
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(
                                                if (sel) palette.accent.copy(alpha = if (palette.isDark) 0.24f else 0.15f)
                                                else palette.surface.copy(alpha = if (palette.isDark) 0.35f else 0.60f)
                                            )
                                            .border(
                                                0.6.dp,
                                                if (sel) palette.accent.copy(alpha = 0.55f) else palette.divider.copy(alpha = 0.6f),
                                                CircleShape
                                            )
                                            .luminaPressable(pressedScale = 0.92f) { onSetSleepTimer(mins) }
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = if (mins == null) "关闭" else "${mins}分",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (sel) palette.accent else palette.textSecondary
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("听书时自动压低音量垫底", style = MaterialTheme.typography.labelLarge, color = palette.textPrimary)
                                    Text("朗读开启时声景柔和降至 28%，不抢人声", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                                }
                                LuminaSwitch(
                                    checked = config.ambientDuckWithTts,
                                    onCheckedChange = onAmbientDuckWithTtsChange
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            }
        }
    }
}
