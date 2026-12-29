package com.luminaread.app.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SelfImprovement
import androidx.compose.material.icons.outlined.Stop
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.luminaread.app.core.audio.AmbientMixPreset
import com.luminaread.app.core.audio.AmbientPresets
import com.luminaread.app.core.audio.AmbientScene
import com.luminaread.app.core.audio.AmbientSoundState
import com.luminaread.app.core.stats.FocusPhase
import com.luminaread.app.core.stats.ReadingFocusTimer
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.adaptive.LocalWindowLayoutState
import com.luminaread.app.ui.components.LuminaPrimaryButton
import com.luminaread.app.ui.components.LuminaSecondaryButton
import com.luminaread.app.ui.components.LuminaSwitch
import com.luminaread.app.ui.components.LuminaThinSlider
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassDockedEdge
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.glass.luminaTierShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.rememberSemanticColors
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
    focusTimer: ReadingFocusTimer? = null,
    onEyeCareWarmthChange: (Float) -> Unit,
    onEyeCareNightOnlyChange: (Boolean) -> Unit,
    onAmbientDuckWithTtsChange: (Boolean) -> Unit,
    onTogglePlayPause: () -> Unit,
    onApplyPreset: (AmbientMixPreset) -> Unit,
    onSceneVolumeChange: (AmbientScene, Float) -> Unit,
    onToggleScene: (AmbientScene) -> Unit,
    onMasterVolumeChange: (Float) -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    onShowMessage: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val semanticColors = rememberSemanticColors(palette)
    val layout = LocalWindowLayoutState.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val warmthPct = (config.eyeCareWarmth * 100f).roundToInt()
    val activeGlaze = remember(palette.accent, palette.isDark, config.glassMode, config.eInkFastMode) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }
    val sheetCorner = glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle)
    val cardCorner = glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle)
    val sectionCardShape = remember(config.cornerRadiusStyle) { luminaTierShape(GlassTier.CARD, config.cornerRadiusStyle) }
    val sceneRowShape = remember(cardCorner) { luminaShape(cardCorner.coerceAtMost(14.dp)) }
    val sceneIconShape = remember(cardCorner) { luminaShape((cardCorner - 4.dp).coerceIn(6.dp, 12.dp)) }
    val dismissThresholdPx = with(density) { 88.dp.toPx() }

    val rawTopInset = com.luminaread.app.ui.glass.resolveReaderOverlayTopInsetDp(
        statusBarMode = config.statusBarMode,
        extendIntoCutout = config.extendIntoCutout,
        statusBarTopDp = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
        cutoutTopDp = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding()
    )
    val bottomInset = WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding()
    val safeEndInset = if (layout.isExpanded) {
        maxOf(
            WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr),
            WindowInsets.displayCutout.asPaddingValues().calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)
        )
    } else 0.dp

    val sheetDragY = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) sheetDragY.snapTo(0f)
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
            enter = LuminaMotion.sheetSlideEnter(fromEnd = layout.isExpanded, config = config),
            exit = LuminaMotion.sheetSlideExit(toEnd = layout.isExpanded, config = config),
            modifier = Modifier.align(if (layout.isExpanded) Alignment.CenterEnd else Alignment.BottomCenter)
        ) {
            GlassSurface(
                tier = GlassTier.SHEET,
                dockedEdge = if (layout.isExpanded) null else GlassDockedEdge.BOTTOM,
                modifier = (if (layout.isExpanded) {
                    Modifier
                        .padding(
                            top = rawTopInset + 12.dp,
                            end = safeEndInset + 14.dp,
                            bottom = bottomInset + 12.dp
                        )
                        .width(396.dp)
                        .fillMaxHeight()
                } else {
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .fillMaxHeight(0.80f)
                        .offset { IntOffset(0, sheetDragY.value.coerceAtLeast(0f).roundToInt()) }
                        .pointerInput(dismissThresholdPx, config) {
                            detectVerticalDragGestures(
                                onDragCancel = {
                                    scope.launch {
                                        sheetDragY.animateTo(0f, LuminaMotion.spatialSpring(config))
                                    }
                                },
                                onDragEnd = {
                                    if (sheetDragY.value > dismissThresholdPx) {
                                        onDismiss()
                                    } else {
                                        scope.launch {
                                            sheetDragY.animateTo(0f, LuminaMotion.spatialSpring(config))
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
                            top = if (layout.isExpanded) 16.dp else 10.dp,
                            bottom = if (layout.isExpanded) 14.dp else bottomInset + 12.dp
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
                                .then(
                                    if (ambientState.isPlaying && activeGlaze.shadowElevation > 0.dp) {
                                        Modifier.shadow(
                                            elevation = activeGlaze.shadowElevation,
                                            shape = CircleShape,
                                            clip = false,
                                            ambientColor = activeGlaze.ambientShadowColor,
                                            spotColor = activeGlaze.spotShadowColor
                                        )
                                    } else Modifier
                                )
                                .clip(CircleShape)
                                .then(
                                    if (ambientState.isPlaying) {
                                        Modifier
                                            .background(activeGlaze.fillBrush)
                                            .background(activeGlaze.specularBrush)
                                            .border(0.85.dp, activeGlaze.borderBrush, CircleShape)
                                    } else {
                                        Modifier
                                            .background(palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.56f else 0.72f))
                                            .border(0.6.dp, palette.divider.copy(alpha = 0.75f), CircleShape)
                                    }
                                )
                                .luminaPressable(pressedScale = 0.94f, onClick = onTogglePlayPause)
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                        ) {
                            val playPillColor = if (ambientState.isPlaying) activeGlaze.contentColor else palette.textPrimary
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (ambientState.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                    contentDescription = null,
                                    tint = playPillColor,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = if (ambientState.isPlaying) "播放中" else "开启声景",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (ambientState.isPlaying) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    color = playPillColor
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
                        // 0. 阅读专注番茄钟 + 20-20-20 护眼闭环（独立收集 focusTimer.state，不引起其他区域重组）
                        if (focusTimer != null) {
                            ReadingFocusPomodoroSection(
                                focusTimer = focusTimer,
                                config = config,
                                subtleTileBg = subtleTileBg,
                                subtleBorder = subtleBorder,
                                onShowMessage = onShowMessage,
                                onRequestCloseSheet = onDismiss
                            )
                        }

                        // 1. 无损护眼暖光（半透玻璃微卡 + 暖色渐变细滑块）
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(sectionCardShape)
                                .background(subtleTileBg)
                                .border(0.6.dp, subtleBorder, sectionCardShape)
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
                                        .background(semanticColors.warning.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Outlined.WbSunny, null, tint = semanticColors.warning, modifier = Modifier.size(15.dp))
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
                                    color = if (warmthPct > 0) semanticColors.warning else palette.textSecondary
                                )
                            }

                            LuminaThinSlider(
                                value = config.eyeCareWarmth.coerceIn(0f, 0.60f),
                                onValueChange = onEyeCareWarmthChange,
                                valueRange = 0f..0.60f,
                                accentColor = semanticColors.warning,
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

                            LuminaAnimatedExpand(visible = config.eyeCareNightOnly && !palette.isDark && warmthPct > 0) {
                                Text(
                                    text = "当前为浅色纸面，切换深色/夜间主题后暖光将自动生效",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semanticColors.warning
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
                                    val isPresetActive = preset.mix.all { (s, v) ->
                                        kotlin.math.abs((ambientState.volumes[s] ?: 0f) - v) < 0.04f
                                    } && ambientState.volumes.all { (s, v) ->
                                        v < 0.04f || preset.mix.containsKey(s)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .then(
                                                if (isPresetActive && activeGlaze.shadowElevation > 0.dp) {
                                                    Modifier.shadow(
                                                        elevation = activeGlaze.shadowElevation,
                                                        shape = CircleShape,
                                                        clip = false,
                                                        ambientColor = activeGlaze.ambientShadowColor,
                                                        spotColor = activeGlaze.spotShadowColor
                                                    )
                                                } else Modifier
                                            )
                                            .clip(CircleShape)
                                            .then(
                                                if (isPresetActive) {
                                                    Modifier
                                                        .background(activeGlaze.fillBrush)
                                                        .background(activeGlaze.specularBrush)
                                                        .border(0.85.dp, activeGlaze.borderBrush, CircleShape)
                                                } else {
                                                    Modifier
                                                        .background(subtleTileBg)
                                                        .border(0.6.dp, subtleBorder, CircleShape)
                                                }
                                            )
                                            .luminaPressable(pressedScale = 0.94f) { onApplyPreset(preset) }
                                            .padding(horizontal = 13.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = if (isPresetActive) FontWeight.SemiBold else FontWeight.Medium
                                            ),
                                            color = if (isPresetActive) activeGlaze.contentColor else palette.textPrimary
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
                                        .clip(sceneRowShape)
                                        .background(
                                            if (active) palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.10f)
                                            else subtleTileBg
                                        )
                                        .border(
                                            0.6.dp,
                                            if (active) palette.accent.copy(alpha = 0.44f) else subtleBorder,
                                            sceneRowShape
                                        )
                                        .luminaPressable(pressedScale = 0.98f) { onToggleScene(scene) }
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
                                                .clip(sceneIconShape)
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
                                .clip(sectionCardShape)
                                .background(subtleTileBg)
                                .border(0.6.dp, subtleBorder, sectionCardShape)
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
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("定时渐弱", style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
                                    ambientState.sleepTimerMinutesRemaining?.let { rem ->
                                        Text(
                                            text = "剩余 $rem 分钟",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.accent
                                        )
                                    }
                                }
                                val rem = ambientState.sleepTimerMinutesRemaining
                                listOf<Int?>(null, 15, 30, 60).forEach { mins ->
                                    val sel = when (mins) {
                                        null -> rem == null
                                        15 -> rem != null && rem in 1..15
                                        30 -> rem != null && rem in 16..30
                                        else -> rem != null && rem > 30
                                    }
                                    Box(
                                        modifier = Modifier
                                            .then(
                                                if (sel && activeGlaze.shadowElevation > 0.dp) {
                                                    Modifier.shadow(
                                                        elevation = activeGlaze.shadowElevation,
                                                        shape = CircleShape,
                                                        clip = false,
                                                        ambientColor = activeGlaze.ambientShadowColor,
                                                        spotColor = activeGlaze.spotShadowColor
                                                    )
                                                } else Modifier
                                            )
                                            .clip(CircleShape)
                                            .then(
                                                if (sel) {
                                                    Modifier
                                                        .background(activeGlaze.fillBrush)
                                                        .background(activeGlaze.specularBrush)
                                                        .border(0.85.dp, activeGlaze.borderBrush, CircleShape)
                                                } else {
                                                    Modifier
                                                        .background(palette.surface.copy(alpha = if (palette.isDark) 0.35f else 0.60f))
                                                        .border(0.6.dp, palette.divider.copy(alpha = 0.6f), CircleShape)
                                                }
                                            )
                                            .luminaPressable(pressedScale = 0.92f) { onSetSleepTimer(mins) }
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = if (mins == null) "关闭" else "${mins}分",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (sel) activeGlaze.contentColor else palette.textSecondary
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

@Composable
private fun ReadingFocusPomodoroSection(
    focusTimer: ReadingFocusTimer,
    config: ReaderConfig,
    subtleTileBg: Color,
    subtleBorder: Color,
    onShowMessage: (String) -> Unit,
    onRequestCloseSheet: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val focusState by focusTimer.state.collectAsStateWithLifecycle()
    val activeGlaze = remember(palette.accent, palette.isDark, config.glassMode, config.eInkFastMode) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }
    val cardShape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.CARD, config.cornerRadiusStyle)
    }
    val pillShape = remember(config.cornerRadiusStyle) {
        luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
    }
    var selectedMinutes by remember { mutableIntStateOf(25) }
    var pendingResetMinutes by remember { mutableStateOf<Int?>(null) }

    pendingResetMinutes?.let { nextMins ->
        LuminaAlertDialog(
            onDismissRequest = { pendingResetMinutes = null },
            title = { Text("切换为 $nextMins 分钟专注？", color = palette.textPrimary) },
            text = { Text("当前专注倒计时将被重置并重新开始。", color = palette.textSecondary) },
            confirmButton = {
                LuminaPrimaryButton(
                    onClick = {
                        selectedMinutes = nextMins
                        focusTimer.startFocus(nextMins, focusState.linkAmbientAudio)
                        onShowMessage("已重新开启 $nextMins 分钟专注阅读")
                        pendingResetMinutes = null
                    }
                ) { Text("重新开始") }
            },
            dismissButton = {
                LuminaSecondaryButton(onClick = { pendingResetMinutes = null }) { Text("保持当前") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(subtleTileBg)
            .border(0.6.dp, subtleBorder, cardShape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(palette.accent.copy(alpha = if (palette.isDark) 0.24f else 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.SelfImprovement,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(16.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "阅读专注番茄钟",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary
                )
                val statusHint = when (focusState.phase) {
                    FocusPhase.IDLE -> if (focusState.completedSessions > 0) {
                        "已完成 ${focusState.completedSessions} 轮专注 · 20-20-20 护眼闭环"
                    } else {
                        "到点柔和淡出声景 · 自动提醒远眺 20 秒"
                    }
                    FocusPhase.FOCUSING -> "专注进行中 · 剩余 ${ReadingFocusTimer.formatCountdown(focusState.remainingSeconds)}"
                    FocusPhase.PAUSED -> "专注已暂停 · 剩余 ${ReadingFocusTimer.formatCountdown(focusState.remainingSeconds)}"
                    FocusPhase.EYE_BREAK_PROMPT -> "本轮专注已达标 · 建议远眺放松 20 秒"
                    FocusPhase.EYE_RESTING_20S -> "护眼远眺中 · 剩余 ${focusState.eyeRestRemainingSeconds} 秒"
                }
                Text(
                    text = statusHint,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = if (focusState.isActive) palette.accent else palette.textSecondary
                )
            }
            if (focusState.isFocusRunningOrPaused) {
                Text(
                    text = ReadingFocusTimer.formatCountdown(focusState.remainingSeconds),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = palette.accent
                )
            }
        }

        // 25分 / 45分 / 60分 琉璃预设胶囊
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ReadingFocusTimer.PRESET_MINUTES.forEach { mins ->
                val isSelected = if (focusState.isFocusRunningOrPaused) {
                    focusState.totalSeconds == mins * 60
                } else {
                    selectedMinutes == mins
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (isSelected && activeGlaze.shadowElevation > 0.dp) {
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
                            if (isSelected) {
                                Modifier
                                    .background(activeGlaze.fillBrush, pillShape)
                                    .background(activeGlaze.specularBrush, pillShape)
                                    .border(0.85.dp, activeGlaze.borderBrush, pillShape)
                            } else {
                                Modifier
                                    .background(palette.surface.copy(alpha = if (palette.isDark) 0.36f else 0.62f), pillShape)
                                    .border(0.6.dp, palette.divider.copy(alpha = 0.65f), pillShape)
                            }
                        )
                        .luminaPressable(pressedScale = 0.94f) {
                            if (focusState.isFocusRunningOrPaused) {
                                if (focusState.totalSeconds != mins * 60) {
                                    pendingResetMinutes = mins
                                }
                            } else {
                                selectedMinutes = mins
                            }
                        }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "${mins}分",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (isSelected) activeGlaze.contentColor else palette.textPrimary
                    )
                }
            }
        }

        // 联动沉浸声景开关
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "联动沉浸声景",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = "开启专注自动播放声景，到点柔和淡出",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
            }
            LuminaSwitch(
                checked = focusState.linkAmbientAudio,
                onCheckedChange = { focusTimer.setLinkAmbientAudio(it) }
            )
        }

        // 一键开启 / 暂停 / 结束操作区
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!focusState.isActive) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (activeGlaze.shadowElevation > 0.dp) {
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
                        .background(activeGlaze.fillBrush, pillShape)
                        .background(activeGlaze.specularBrush, pillShape)
                        .border(0.85.dp, activeGlaze.borderBrush, pillShape)
                        .luminaPressable(pressedScale = 0.96f) {
                            focusTimer.startFocus(selectedMinutes, focusState.linkAmbientAudio)
                            onShowMessage("已开启 ${selectedMinutes} 分钟专注阅读")
                            onRequestCloseSheet()
                        }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = activeGlaze.contentColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "开始 ${selectedMinutes} 分钟专注",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = activeGlaze.contentColor
                        )
                    }
                }
            } else {
                val isPaused = focusState.phase == FocusPhase.PAUSED
                val primaryLabel = when (focusState.phase) {
                    FocusPhase.FOCUSING -> "暂停专注"
                    FocusPhase.PAUSED -> "继续专注"
                    FocusPhase.EYE_BREAK_PROMPT,
                    FocusPhase.EYE_RESTING_20S -> "再续 15 分钟"
                    FocusPhase.IDLE -> "开始专注"
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (activeGlaze.shadowElevation > 0.dp) {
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
                        .background(activeGlaze.fillBrush, pillShape)
                        .background(activeGlaze.specularBrush, pillShape)
                        .border(0.85.dp, activeGlaze.borderBrush, pillShape)
                        .luminaPressable(pressedScale = 0.96f) {
                            when (focusState.phase) {
                                FocusPhase.FOCUSING, FocusPhase.PAUSED -> focusTimer.togglePause()
                                FocusPhase.EYE_BREAK_PROMPT, FocusPhase.EYE_RESTING_20S -> {
                                    focusTimer.extendFocus(15)
                                    onShowMessage("已续时 15 分钟专注")
                                    onRequestCloseSheet()
                                }
                                FocusPhase.IDLE -> Unit
                            }
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (focusState.phase == FocusPhase.FOCUSING) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = activeGlaze.contentColor,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = primaryLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = activeGlaze.contentColor
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(pillShape)
                        .background(palette.surface.copy(alpha = if (palette.isDark) 0.42f else 0.70f), pillShape)
                        .border(0.6.dp, palette.divider.copy(alpha = 0.72f), pillShape)
                        .luminaPressable(pressedScale = 0.94f) {
                            focusTimer.stop()
                            onShowMessage(if (isPaused) "已结束专注" else "已结束本次专注")
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Stop,
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "结束",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textPrimary
                        )
                    }
                }
            }
        }
    }
}
