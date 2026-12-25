package com.luminaread.app.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.luminaread.app.core.reader.PaperTextureHelper
import com.luminaread.app.data.prefs.CornerRadiusStyle
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.PageTurnEffect
import com.luminaread.app.data.prefs.PaperTextureType
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ShelfDensity
import com.luminaread.app.ui.components.LuminaAtelierPresetRow
import com.luminaread.app.ui.components.LuminaCategorizedAccentSelector
import com.luminaread.app.ui.components.LuminaCategorizedThemeGrid
import com.luminaread.app.ui.components.LuminaHslColorPicker
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.components.SafeSettingsSlider
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
import com.luminaread.app.ui.glass.LuminaMotion
import com.luminaread.app.ui.glass.glassCornerRadius
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.AccentPresets
import com.luminaread.app.ui.theme.AtelierStylePreset
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import com.luminaread.app.ui.theme.rememberSemanticColors
import java.util.Locale
import kotlin.math.roundToInt

// ==================== 顶部常驻：一键风格套装 + 双视角实时预览台 ====================

private enum class PreviewStagePerspective {
    PAPER,
    GLASS
}

@Composable
internal fun AppearanceTopShowcase(
    config: ReaderConfig,
    previewConfig: ReaderConfig,
    canInteract: () -> Boolean,
    onApplyAtelierPreset: (AtelierStylePreset) -> Unit,
    modifier: Modifier = Modifier
) {
    var perspective by rememberSaveable { mutableStateOf(PreviewStagePerspective.PAPER) }
    val perspectiveOptions = remember {
        listOf(
            PreviewStagePerspective.PAPER to "书页纸感",
            PreviewStagePerspective.GLASS to "液态玻璃"
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 一键风格套装画廊
        SettingsSectionCard(
            title = "一键风格套装",
            summary = "整套纸张、强调色、纸纹与琉璃质感一键到位"
        ) {
            LuminaAtelierPresetRow(
                config = config,
                onApplyPreset = onApplyAtelierPreset,
                canInteract = canInteract
            )
        }

        // 2. 双视角实时预览台（书页纸感 / 液态玻璃折射）
        SettingsSectionCard(
            title = "实时视觉预览台",
            summary = if (perspective == PreviewStagePerspective.PAPER) {
                "所见即所得 · 书页纸纹、色温与强调色"
            } else {
                "所见即所得 · 玻璃通透、模糊与透镜折射"
            }
        ) {
            GlassSegmentedControl(
                options = perspectiveOptions,
                selected = perspective,
                onSelect = { next -> if (canInteract()) perspective = next },
                height = 36.dp
            )

            val fadeMs = LuminaMotion.durationMs(LuminaMotion.QUICK_MS, config)
            AnimatedContent(
                targetState = perspective,
                transitionSpec = {
                    if (fadeMs <= 0) {
                        EnterTransition.None togetherWith ExitTransition.None
                    } else {
                        fadeIn(tween(fadeMs, easing = LuminaMotion.StandardEasing)) togetherWith
                            fadeOut(tween(fadeMs, easing = LuminaMotion.StandardEasing))
                    }
                },
                label = "appearance_dual_preview_stage"
            ) { mode ->
                when (mode) {
                    PreviewStagePerspective.PAPER -> PaperReadingPreviewCard(config = previewConfig)
                    PreviewStagePerspective.GLASS -> GlassRefractionPreviewCard(config = previewConfig)
                }
            }
        }
    }
}

@Composable
private fun PaperReadingPreviewCard(
    config: ReaderConfig,
    modifier: Modifier = Modifier
) {
    val previewPalette = remember(config) { ReaderThemes.resolve(config) }
    val cardRadius = glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle)
    val cardShape = remember(cardRadius) { luminaShape(cardRadius) }
    val capsuleShape = remember { luminaCapsuleShape() }
    val paperLabel = when (config.paperTexture) {
        PaperTextureType.NONE -> "纯色无纹"
        PaperTextureType.RICE_PAPER -> "宣纸 ${(config.paperTextureIntensity * 100f).roundToInt()}%"
        PaperTextureType.COTTON -> "棉纸 ${(config.paperTextureIntensity * 100f).roundToInt()}%"
        PaperTextureType.NEWSPRINT -> "新闻纸 ${(config.paperTextureIntensity * 100f).roundToInt()}%"
        PaperTextureType.LINEN -> "亚麻 ${(config.paperTextureIntensity * 100f).roundToInt()}%"
    }
    val effectiveWarmth = if (config.eyeCareNightOnly && !previewPalette.isDark) 0f else config.eyeCareWarmth.coerceIn(0f, 0.6f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(172.dp)
            .clip(cardShape)
            .background(previewPalette.background)
            .border(0.75.dp, previewPalette.divider.copy(alpha = 0.85f), cardShape)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawIntoCanvas { canvas ->
                PaperTextureHelper.drawPaperTexture(
                    canvas = canvas.nativeCanvas,
                    width = size.width.toInt(),
                    height = size.height.toInt(),
                    textureType = config.paperTexture,
                    strength = config.paperTextureIntensity,
                    isDark = previewPalette.isDark
                )
            }
            if (effectiveWarmth > 0.01f) {
                drawRect(color = Color(0xFFFFB44C).copy(alpha = effectiveWarmth * 0.28f))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "卷一 · 云海初霁",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp
                    ),
                    color = previewPalette.accent,
                    maxLines = 1
                )
                Box(
                    modifier = Modifier
                        .clip(capsuleShape)
                        .background(previewPalette.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 2.5.dp)
                ) {
                    Text(
                        text = "${previewPalette.name} · $paperLabel",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = previewPalette.accent,
                        maxLines = 1
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = "　　长风卷过青石古阶，檐角铜铃清越微鸣。书页翻动间墨香四溢，云开雾散见青山。",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Serif,
                        lineHeight = 22.sp
                    ),
                    color = previewPalette.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(2.5.dp)
                            .height(14.dp)
                            .clip(capsuleShape)
                            .background(previewPalette.accent)
                    )
                    Text(
                        text = "一卷在手，纸墨肌理与字距呼吸恰如其分。",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Serif),
                        color = previewPalette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "第 12 / 48 页",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = previewPalette.textSecondary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .height(3.dp)
                            .clip(capsuleShape)
                            .background(previewPalette.divider)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.38f)
                                .height(3.dp)
                                .clip(capsuleShape)
                                .background(previewPalette.accent)
                        )
                    }
                    Text(
                        text = "38%",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = previewPalette.accent
                    )
                }
            }
        }
    }
}

// ==================== 固定 AGSL 阅读实景实时预览台 ====================

@Composable
internal fun GlassRefractionPreviewCard(
    config: ReaderConfig,
    modifier: Modifier = Modifier
) {
    val palette = remember(config) { ReaderThemes.resolve(config) }
    val previewBackdrop = rememberLayerBackdrop()
    val usePreviewBackdrop = !config.eInkFastMode &&
        config.glassMode != GlassMode.PURE_PAPER &&
        config.glassMode == GlassMode.LIQUID_BLUR
    val glowS = if (config.ambientGlowEnabled) config.ambientGlowStrength.coerceIn(0f, 1f) else 0f
    val modeShort = when (config.glassMode) {
        GlassMode.LIQUID_BLUR -> "真模糊"
        GlassMode.FROSTED_LITE -> "轻磨砂"
        GlassMode.PURE_PAPER -> "纯纸面"
    }
    val cardRadius = glassCornerRadius(GlassTier.SHEET, config.cornerRadiusStyle)
    val cardShape = remember(cardRadius) { luminaShape(cardRadius) }
    val capsuleShape = remember { luminaCapsuleShape() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(172.dp)
            .clip(cardShape)
            .border(0.75.dp, palette.divider.copy(alpha = 0.85f), cardShape)
    ) {
        val stageBgBrush = remember(palette.background, palette.surfaceVariant, palette.isDark) {
            Brush.linearGradient(
                colors = listOf(
                    palette.background,
                    palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.92f else 0.72f),
                    palette.background
                )
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (usePreviewBackdrop) Modifier.layerBackdrop(previewBackdrop) else Modifier)
                .background(stageBgBrush)
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val orbBase1 = (0.10f + 0.52f * glowS).coerceIn(0f, 0.74f)
                        val orbBase2 = (0.08f + 0.44f * glowS).coerceIn(0f, 0.64f)
                        val orb1Center = Offset(size.width * 0.20f, size.height * 0.22f)
                        val orb1Radius = size.height * 0.95f
                        val orb1Brush = Brush.radialGradient(
                            colors = listOf(
                                palette.accentGlowColor.copy(alpha = orbBase1),
                                palette.accentGlowColor.copy(alpha = orbBase1 * 0.35f),
                                Color.Transparent
                            ),
                            center = orb1Center,
                            radius = orb1Radius
                        )
                        val orb2Center = Offset(size.width * 0.82f, size.height * 0.76f)
                        val orb2Radius = size.height * 0.98f
                        val orb2Brush = Brush.radialGradient(
                            colors = listOf(
                                palette.secondaryGlowColor.copy(alpha = orbBase2),
                                palette.accent.copy(alpha = orbBase2 * 0.32f),
                                Color.Transparent
                            ),
                            center = orb2Center,
                            radius = orb2Radius
                        )
                        val coverW = size.width * 0.30f
                        val coverH = size.height * 0.76f
                        val coverLeft = size.width - coverW - 14.dp.toPx()
                        val coverTop = (size.height - coverH) * 0.5f
                        val coverCorner = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                        val coverBrush = Brush.linearGradient(
                            colors = listOf(
                                palette.accent.copy(alpha = if (palette.isDark) 0.72f else 0.82f),
                                palette.accent.copy(alpha = if (palette.isDark) 0.38f else 0.52f)
                            ),
                            start = Offset(coverLeft, coverTop),
                            end = Offset(coverLeft + coverW, coverTop + coverH)
                        )
                        val sunColor = Color(0xFFFFF3DC).copy(alpha = if (palette.isDark) 0.58f else 0.76f)
                        val barCorner = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                        val barInset = 10.dp.toPx()
                        val bar1H = 3.dp.toPx()
                        val bar2H = 2.5.dp.toPx()
                        onDrawBehind {
                            drawCircle(brush = orb1Brush, radius = orb1Radius, center = orb1Center)
                            drawCircle(brush = orb2Brush, radius = orb2Radius, center = orb2Center)
                            drawRoundRect(
                                brush = coverBrush,
                                topLeft = Offset(coverLeft, coverTop),
                                size = Size(coverW, coverH),
                                cornerRadius = coverCorner
                            )
                            drawCircle(
                                color = sunColor,
                                radius = coverW * 0.22f,
                                center = Offset(coverLeft + coverW * 0.62f, coverTop + coverH * 0.34f)
                            )
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.24f),
                                topLeft = Offset(coverLeft + barInset, coverTop + coverH * 0.64f),
                                size = Size(coverW * 0.58f, bar1H),
                                cornerRadius = barCorner
                            )
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.16f),
                                topLeft = Offset(coverLeft + barInset, coverTop + coverH * 0.74f),
                                size = Size(coverW * 0.40f, bar2H),
                                cornerRadius = barCorner
                            )
                        }
                    }
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth(0.64f)
                    .padding(start = 16.dp, top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "卷一 · 云海初霁",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp
                    ),
                    color = palette.accent.copy(alpha = 0.85f),
                    maxLines = 1
                )
                Text(
                    text = "长风卷过青石古阶，檐角铜铃清越微鸣。书页翻动间墨香四溢，云开雾散见青山。",
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                    color = palette.textPrimary.copy(alpha = 0.78f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Spacer(modifier = Modifier.height(6.dp))

            GlassSurface(
                tier = GlassTier.CHROME,
                backdrop = if (usePreviewBackdrop) previewBackdrop else null,
                config = config,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "液态玻璃 · 实时效果",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary,
                            maxLines = 1
                        )
                        Text(
                            text = when (config.glassMode) {
                                GlassMode.PURE_PAPER -> "纯纸面实底 · 防透字遮罩"
                                GlassMode.FROSTED_LITE -> "轻磨砂 · 透 ${(config.glassOpacity * 100).roundToInt()}% · 光晕 ${(glowS * 100).roundToInt()}%"
                                GlassMode.LIQUID_BLUR -> {
                                    val lensPart = if (config.glassLensEnabled) " · 折射 ${(config.glassLensStrength * 100).roundToInt()}%" else ""
                                    "真模糊 ${config.glassBlurDp.roundToInt()}dp · 透 ${(config.glassOpacity * 100).roundToInt()}%$lensPart"
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(capsuleShape)
                            .background(palette.accent.copy(alpha = 0.13f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = modeShort,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassPill(
                    selected = true,
                    backdrop = if (usePreviewBackdrop) previewBackdrop else null,
                    config = config
                ) {
                    Text(
                        text = "剑来",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = AccentGlazeTokens.saturatedContentColor(palette.accent),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
                GlassPill(
                    selected = false,
                    backdrop = if (usePreviewBackdrop) previewBackdrop else null,
                    config = config
                ) {
                    Text(
                        text = "道诡异仙",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

// ==================== 1. 主题外观 ====================

@Composable
internal fun AppearanceSectionContent(
    config: ReaderConfig,
    previewConfig: ReaderConfig,
    isCompact: Boolean,
    canInteract: () -> Boolean,
    onPreviewChange: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onPickWallpaper: () -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        val effectiveAccentPresetId = if (config.separateDayNightAccent) {
            if (palette.isDark) config.darkAccentPresetId else config.lightAccentPresetId
        } else {
            config.accentPresetId
        }
        val themeName = if (config.themeId == ReaderThemes.CUSTOM_THEME_ID) "自定义" else ReaderThemes.byId(config.themeId).name
        val accentName = when {
            config.customAccentColorHex != null -> "自定义色"
            else -> AccentPresets.findById(effectiveAccentPresetId)?.name ?: "跟随主题"
        }
        val themeCols = if (isCompact) 3 else 4
        val accentCols = if (isCompact) 5 else 7
        val baseThemeAccent = remember(config.themeId) { ReaderThemes.byId(config.themeId).accent }

        SettingsSectionCard(
            title = "主题与强调色",
            summary = "$themeName · $accentName"
        ) {
            // 4 大类 × 16 套纸张主题分类选择器
            LuminaCategorizedThemeGrid(
                selectedThemeId = config.themeId,
                columns = themeCols,
                canInteract = canInteract,
                onSelectTheme = { theme ->
                    val updater: (ReaderConfig) -> ReaderConfig = { current ->
                        val nextAccentId = if (current.separateDayNightAccent) {
                            if (theme.isDark) current.darkAccentPresetId else current.lightAccentPresetId
                        } else {
                            current.accentPresetId
                        }
                        if (theme.isDark) {
                            current.copy(
                                themeId = theme.id,
                                accentPresetId = nextAccentId,
                                customBgColorHex = null,
                                customTextColorHex = null,
                                customAccentColorHex = null,
                                lastDarkThemeId = theme.id,
                                lastDarkCustomBgHex = null,
                                lastDarkCustomTextHex = null,
                                lastDarkCustomAccentHex = null
                            )
                        } else {
                            current.copy(
                                themeId = theme.id,
                                accentPresetId = nextAccentId,
                                customBgColorHex = null,
                                customTextColorHex = null,
                                customAccentColorHex = null,
                                lastLightThemeId = theme.id,
                                lastLightCustomBgHex = null,
                                lastLightCustomTextHex = null,
                                lastLightCustomAccentHex = null
                            )
                        }
                    }
                    onPreviewChange(updater)
                    onUpdateGlobal(updater)
                }
            )

            // 6 大类 × 22 枚双轨强调色选择器（独立轻透次级卡清晰分区）
            LuminaSubCard(
                contentPadding = PaddingValues(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LuminaCategorizedAccentSelector(
                        selectedAccentPresetId = effectiveAccentPresetId,
                        customAccentHex = config.customAccentColorHex,
                        themeBaseAccent = baseThemeAccent,
                        isDarkTheme = palette.isDark,
                        columns = accentCols,
                        canInteract = canInteract,
                        onSelectPreset = { preset ->
                            val updater: (ReaderConfig) -> ReaderConfig = { current ->
                                if (current.separateDayNightAccent) {
                                    if (palette.isDark) {
                                        current.copy(
                                            accentPresetId = preset.id,
                                            darkAccentPresetId = preset.id,
                                            customAccentColorHex = null
                                        )
                                    } else {
                                        current.copy(
                                            accentPresetId = preset.id,
                                            lightAccentPresetId = preset.id,
                                            customAccentColorHex = null
                                        )
                                    }
                                } else {
                                    current.copy(
                                        accentPresetId = preset.id,
                                        customAccentColorHex = null
                                    )
                                }
                            }
                            onPreviewChange(updater)
                            onUpdateGlobal(updater)
                        }
                    )

                    HorizontalDivider(color = palette.divider.copy(alpha = 0.5f))

                    MiniSwitch(
                        title = "日夜独立强调色",
                        checked = config.separateDayNightAccent,
                        canInteract = canInteract
                    ) { enabled ->
                        val updater: (ReaderConfig) -> ReaderConfig = { current ->
                            if (enabled) {
                                if (palette.isDark) {
                                    current.copy(
                                        separateDayNightAccent = true,
                                        darkAccentPresetId = current.accentPresetId
                                    )
                                } else {
                                    current.copy(
                                        separateDayNightAccent = true,
                                        lightAccentPresetId = current.accentPresetId
                                    )
                                }
                            } else {
                                current.copy(
                                    separateDayNightAccent = false,
                                    accentPresetId = if (palette.isDark) current.darkAccentPresetId else current.lightAccentPresetId
                                )
                            }
                        }
                        onPreviewChange(updater)
                        onUpdateGlobal(updater)
                    }

                    val lightAccentLabel = AccentPresets.findById(config.lightAccentPresetId)?.name ?: "跟随主题"
                    val darkAccentLabel = AccentPresets.findById(config.darkAccentPresetId)?.name ?: "跟随主题"
                    Text(
                        text = if (config.separateDayNightAccent) {
                            "已记忆 · 日间：$lightAccentLabel · 夜间：$darkAccentLabel（切换日夜自动恢复）"
                        } else {
                            "开启后可分别为浅色与暗夜主题记忆不同的专属强调色。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                }
            }
        }
    }

    run {
        val palette = LocalReaderPalette.current
        val semantic = rememberSemanticColors(palette)
        val paperLabel = when (config.paperTexture) {
            PaperTextureType.NONE -> "无纹"
            PaperTextureType.RICE_PAPER -> "宣纸"
            PaperTextureType.COTTON -> "棉纸"
            PaperTextureType.NEWSPRINT -> "新闻纸"
            PaperTextureType.LINEN -> "亚麻"
        }
        val wpSummary = if (config.appWallpaperUri.isNullOrBlank()) "无壁纸" else "已设壁纸"
        val previewBoxShape = remember(config.cornerRadiusStyle) {
            luminaShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(12.dp))
        }
        SettingsSectionCard(
            title = "纸感与壁纸",
            summary = "$paperLabel · $wpSummary"
        ) {
            val paperTextureOptions = remember {
                listOf(
                    PaperTextureType.NONE to "无纹",
                    PaperTextureType.RICE_PAPER to "宣纸",
                    PaperTextureType.COTTON to "棉纸",
                    PaperTextureType.NEWSPRINT to "新闻纸",
                    PaperTextureType.LINEN to "亚麻"
                )
            }
            GlassSlidingPillRow(
                options = paperTextureOptions,
                selected = config.paperTexture,
                onSelect = { type ->
                    if (canInteract()) {
                        onPreviewChange { it.copy(paperTexture = type) }
                        onUpdateGlobal { it.copy(paperTexture = type) }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            val paperTraitDesc = when (previewConfig.paperTexture) {
                PaperTextureType.NONE -> "纯净无纹 · 极致清爽"
                PaperTextureType.RICE_PAPER -> "手工宣纸 · 竹帘横韵与长丝纤维"
                PaperTextureType.COTTON -> "进口棉纸 · 厚实柔绒哑光纸齿"
                PaperTextureType.NEWSPRINT -> "复古新闻纸 · 干爽木浆与细微再生点"
                PaperTextureType.LINEN -> "精装亚麻 · 立体经纬交错织纹"
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(previewBoxShape)
                    .background(palette.background)
                    .border(0.75.dp, palette.divider, previewBoxShape)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawIntoCanvas { canvas ->
                        PaperTextureHelper.drawPaperTexture(
                            canvas = canvas.nativeCanvas,
                            width = size.width.toInt(),
                            height = size.height.toInt(),
                            textureType = previewConfig.paperTexture,
                            strength = previewConfig.paperTextureIntensity,
                            isDark = palette.isDark
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = paperTraitDesc,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "清风拂过书页，纸面肌理清晰可辨。",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textPrimary.copy(alpha = 0.84f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (previewConfig.paperTexture == PaperTextureType.NONE) "0%"
                        else "${(previewConfig.paperTextureIntensity * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textSecondary
                    )
                }
            }
            LuminaAnimatedExpand(visible = config.paperTexture != PaperTextureType.NONE) {
                SafeSettingsSlider(
                    label = "纹理强度",
                    value = config.paperTextureIntensity,
                    range = 0.10f..0.85f,
                    step = 0.05f,
                    formatValue = { "${(it * 100f).roundToInt()}%" },
                    canInteract = canInteract,
                    onValuePreview = { v -> onPreviewChange { it.copy(paperTextureIntensity = v) } },
                    onValueCommit = { v -> onUpdateGlobal { it.copy(paperTextureIntensity = v) } }
                )
            }
            HorizontalDivider(color = palette.divider.copy(alpha = 0.55f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val wpShape = remember(config.cornerRadiusStyle) {
                    luminaShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(11.dp))
                }
                val isPlainWallpaperBtn = config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER
                val wpSheen = remember(palette.isDark, isPlainWallpaperBtn) {
                    if (isPlainWallpaperBtn) null
                    else Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (palette.isDark) 0.16f else 0.46f),
                        0.55f to Color.Transparent
                    )
                }
                val wpBorderColor = if (isPlainWallpaperBtn) {
                    palette.divider
                } else {
                    Color.White.copy(alpha = if (palette.isDark) 0.22f else 0.72f)
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(wpShape)
                        .background(
                            palette.surfaceVariant.copy(
                                alpha = if (isPlainWallpaperBtn) 1f else if (palette.isDark) 0.72f else 0.86f
                            ),
                            wpShape
                        )
                        .then(if (wpSheen != null) Modifier.background(wpSheen, wpShape) else Modifier)
                        .border(0.75.dp, wpBorderColor, wpShape)
                        .luminaPressable { if (canInteract()) onPickWallpaper() }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Outlined.Image, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (config.appWallpaperUri.isNullOrBlank()) "选择壁纸" else "更换壁纸",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.textPrimary
                    )
                }
                if (!config.appWallpaperUri.isNullOrBlank()) {
                    TextButton(onClick = { if (canInteract()) onUpdateGlobal { it.copy(appWallpaperUri = null) } }) {
                        Text("清除", color = semantic.danger)
                    }
                }
            }
            LuminaAnimatedExpand(visible = !config.appWallpaperUri.isNullOrBlank()) {
                SafeSettingsSlider(
                    label = "壁纸模糊",
                    value = config.appWallpaperBlurDp,
                    range = 0f..28f,
                    step = 1f,
                    formatValue = { "${it.roundToInt()} dp" },
                    canInteract = canInteract,
                    onValueCommit = { v -> onUpdateGlobal { it.copy(appWallpaperBlurDp = v) } }
                )
            }
        }
    }

    run {
        val palette = LocalReaderPalette.current
        val isFullCustom = config.themeId == ReaderThemes.CUSTOM_THEME_ID
        val hasCustomAccent = !config.customAccentColorHex.isNullOrBlank()
        val summary = when {
            isFullCustom -> "已启用完整自定义纸面"
            hasCustomAccent -> "自定义强调色 ${config.customAccentColorHex}"
            else -> "支持独立定制强调色或整套纸面"
        }
        CollapsibleSettingsCard(
            title = "精细调色器 (HSL / Hex)",
            summary = summary,
            defaultExpanded = false,
            canInteract = canInteract
        ) {
            LuminaHslColorPicker(
                currentPalette = palette,
                customBgHex = config.customBgColorHex,
                customTextHex = config.customTextColorHex,
                customAccentHex = config.customAccentColorHex,
                isFullCustomTheme = isFullCustom,
                canInteract = canInteract,
                onApplyAccentOnly = { accentHex ->
                    // 严禁强改 themeId，保留当前预设纸张！
                    val updater: (ReaderConfig) -> ReaderConfig = { current ->
                        current.copy(customAccentColorHex = accentHex)
                    }
                    onPreviewChange(updater)
                    onUpdateGlobal(updater)
                },
                onApplyFullTheme = { bgHex, textHex, accentHex ->
                    val updater: (ReaderConfig) -> ReaderConfig = { current ->
                        val isDarkCustom = ReaderThemes.resolve(
                            current.copy(
                                themeId = ReaderThemes.CUSTOM_THEME_ID,
                                customBgColorHex = bgHex,
                                customTextColorHex = textHex,
                                customAccentColorHex = accentHex
                            )
                        ).isDark
                        if (isDarkCustom) {
                            current.copy(
                                themeId = ReaderThemes.CUSTOM_THEME_ID,
                                customBgColorHex = bgHex,
                                customTextColorHex = textHex,
                                customAccentColorHex = accentHex,
                                lastDarkThemeId = ReaderThemes.CUSTOM_THEME_ID,
                                lastDarkCustomBgHex = bgHex,
                                lastDarkCustomTextHex = textHex,
                                lastDarkCustomAccentHex = accentHex
                            )
                        } else {
                            current.copy(
                                themeId = ReaderThemes.CUSTOM_THEME_ID,
                                customBgColorHex = bgHex,
                                customTextColorHex = textHex,
                                customAccentColorHex = accentHex,
                                lastLightThemeId = ReaderThemes.CUSTOM_THEME_ID,
                                lastLightCustomBgHex = bgHex,
                                lastLightCustomTextHex = textHex,
                                lastLightCustomAccentHex = accentHex
                            )
                        }
                    }
                    onPreviewChange(updater)
                    onUpdateGlobal(updater)
                },
                onResetCustom = {
                    val updater: (ReaderConfig) -> ReaderConfig = { current ->
                        current.copy(
                            themeId = if (current.themeId == ReaderThemes.CUSTOM_THEME_ID) {
                                ReaderThemes.FrostWhite.id
                            } else {
                                current.themeId
                            },
                            customBgColorHex = null,
                            customTextColorHex = null,
                            customAccentColorHex = null
                        )
                    }
                    onPreviewChange(updater)
                    onUpdateGlobal(updater)
                }
            )
        }
    }
}

// ==================== 2. 液态玻璃 ====================

@Composable
internal fun LiquidGlassSectionContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onPreviewChange: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        val activeGlassStyle = remember(config.glassMode, config.glassOpacity) {
            when {
                config.glassMode == GlassMode.PURE_PAPER -> "paper"
                config.glassMode == GlassMode.FROSTED_LITE -> "lite"
                config.glassOpacity <= 0.42f -> "crystal"
                else -> "balanced"
            }
        }
        val styleLabel = when (activeGlassStyle) {
            "crystal" -> "清透水晶"
            "balanced" -> "均衡磨砂"
            "lite" -> "轻磨砂"
            else -> "纯纸面"
        }
        val styleDesc = when (activeGlassStyle) {
            "crystal" -> "GPU 实时背景模糊 + 边缘透镜折射，高通透水晶质感"
            "balanced" -> "GPU 实时背景模糊 + 适度遮罩，通透与文字清晰度兼得"
            "lite" -> "轻量半透明磨砂底色，无实时模糊开销，续航更省电"
            else -> "100% 不透明实体纸面卡片，彻底零透字"
        }
        val glowLabel = if (config.ambientGlowEnabled) "光晕 ${(config.ambientGlowStrength * 100).roundToInt()}%" else "无光晕"
        val summaryText = if (config.glassMode == GlassMode.PURE_PAPER) {
            "$styleLabel · $glowLabel"
        } else {
            "$styleLabel · 透 ${(config.glassOpacity * 100).roundToInt()}% · $glowLabel"
        }

        SettingsSectionCard(
            title = "玻璃材质与光晕",
            summary = summaryText
        ) {
            val glassStyleOptions = remember {
                listOf(
                    "crystal" to "清透水晶",
                    "balanced" to "均衡磨砂",
                    "lite" to "轻磨砂",
                    "paper" to "纯纸面"
                )
            }
            GlassSegmentedControl(
                options = glassStyleOptions,
                selected = activeGlassStyle,
                onSelect = { style ->
                    if (!canInteract()) return@GlassSegmentedControl
                    val updater: (ReaderConfig) -> ReaderConfig = when (style) {
                        "crystal" -> { it ->
                            it.copy(
                                glassMode = GlassMode.LIQUID_BLUR,
                                glassOpacity = 0.28f,
                                glassBlurDp = 22f,
                                glassLensEnabled = true,
                                glassLensStrength = 1.25f
                            )
                        }
                        "balanced" -> { it ->
                            it.copy(
                                glassMode = GlassMode.LIQUID_BLUR,
                                glassOpacity = 0.54f,
                                glassBlurDp = 18f,
                                glassLensEnabled = true,
                                glassLensStrength = 0.85f
                            )
                        }
                        "lite" -> { it ->
                            it.copy(
                                glassMode = GlassMode.FROSTED_LITE,
                                glassOpacity = it.glassOpacity.coerceIn(0.45f, 0.80f)
                            )
                        }
                        else -> { it -> it.copy(glassMode = GlassMode.PURE_PAPER) }
                    }
                    onPreviewChange(updater)
                    onUpdateGlobal(updater)
                }
            )

            Text(
                text = styleDesc,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )

            LuminaAnimatedExpand(visible = config.glassMode != GlassMode.PURE_PAPER) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val opacityRange = if (config.glassMode == GlassMode.LIQUID_BLUR) 0.18f..0.88f else 0.25f..0.90f
                    SafeSettingsSlider(
                        label = "不透明度",
                        value = config.glassOpacity.coerceIn(opacityRange.start, opacityRange.endInclusive),
                        range = opacityRange,
                        step = 0.05f,
                        formatValue = { "${(it * 100f).roundToInt()}%" },
                        canInteract = canInteract,
                        onValuePreview = { v -> onPreviewChange { it.copy(glassOpacity = v) } },
                        onValueCommit = { v -> onUpdateGlobal { it.copy(glassOpacity = v) } }
                    )
                    LuminaAnimatedExpand(visible = config.glassMode == GlassMode.LIQUID_BLUR) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SafeSettingsSlider(
                                label = "模糊半径",
                                value = config.glassBlurDp.coerceIn(4f, 32f),
                                range = 4f..32f,
                                step = 1f,
                                formatValue = { "${it.roundToInt()} dp" },
                                canInteract = canInteract,
                                onValuePreview = { v -> onPreviewChange { it.copy(glassBlurDp = v) } },
                                onValueCommit = { v -> onUpdateGlobal { it.copy(glassBlurDp = v) } }
                            )
                            MiniSwitch("边缘透镜折射", config.glassLensEnabled, canInteract) { v ->
                                onPreviewChange { it.copy(glassLensEnabled = v) }
                                onUpdateGlobal { it.copy(glassLensEnabled = v) }
                            }
                            LuminaAnimatedExpand(visible = config.glassLensEnabled) {
                                SafeSettingsSlider(
                                    label = "折射强度",
                                    value = config.glassLensStrength.coerceIn(0.3f, 1.6f),
                                    range = 0.3f..1.6f,
                                    step = 0.1f,
                                    formatValue = { "${(it * 100f).roundToInt()}%" },
                                    canInteract = canInteract,
                                    onValuePreview = { v -> onPreviewChange { it.copy(glassLensStrength = v) } },
                                    onValueCommit = { v -> onUpdateGlobal { it.copy(glassLensStrength = v) } }
                                )
                            }
                        }
                    }
                }
            }
            val cornerStyleOptions = remember {
                listOf(
                    CornerRadiusStyle.SOFT to "柔和圆角",
                    CornerRadiusStyle.STANDARD to "标准圆角",
                    CornerRadiusStyle.SHARP to "利落微圆"
                )
            }
            GlassSegmentedControl(
                options = cornerStyleOptions,
                selected = config.cornerRadiusStyle,
                onSelect = { s ->
                    if (canInteract()) {
                        onPreviewChange { it.copy(cornerRadiusStyle = s) }
                        onUpdateGlobal { it.copy(cornerRadiusStyle = s) }
                    }
                }
            )
            HorizontalDivider(color = palette.divider.copy(alpha = 0.55f))
            MiniSwitch("环境光晕", config.ambientGlowEnabled, canInteract) { v ->
                onPreviewChange { it.copy(ambientGlowEnabled = v) }
                onUpdateGlobal { it.copy(ambientGlowEnabled = v) }
            }
            LuminaAnimatedExpand(visible = config.ambientGlowEnabled) {
                SafeSettingsSlider(
                    label = "光晕强度",
                    value = config.ambientGlowStrength,
                    range = 0f..1f,
                    step = 0.05f,
                    formatValue = { "${(it * 100f).roundToInt()}%" },
                    canInteract = canInteract,
                    onValuePreview = { v -> onPreviewChange { it.copy(ambientGlowStrength = v) } },
                    onValueCommit = { v -> onUpdateGlobal { it.copy(ambientGlowStrength = v) } }
                )
            }
        }
    }

    run {
        val palette = LocalReaderPalette.current
        SettingsSectionCard(
            title = "极速无动画 / 墨水屏模式",
            summary = if (config.eInkFastMode) "已开启 · 零模糊零动画高对比" else "常规 120Hz 液态玻璃动效"
        ) {
            MiniSwitch(
                title = "一键开启极速 / 墨水屏模式",
                checked = config.eInkFastMode,
                canInteract = canInteract
            ) { enabled ->
                val updater: (ReaderConfig) -> ReaderConfig = {
                    if (enabled) {
                        it.copy(
                            eInkFastMode = true,
                            glassMode = GlassMode.PURE_PAPER,
                            motionStyle = MotionStyle.OFF,
                            pageTurnEffect = PageTurnEffect.NONE,
                            volumeKeyTurnPage = true
                        )
                    } else {
                        it.copy(
                            eInkFastMode = false,
                            glassMode = GlassMode.LIQUID_BLUR,
                            motionStyle = MotionStyle.FLUID,
                            pageTurnEffect = PageTurnEffect.CURL
                        )
                    }
                }
                onPreviewChange(updater)
                onUpdateGlobal(updater)
            }
            Text(
                text = "开启后瞬间关闭所有实时模糊、过渡动效与阴影，适合墨水屏设备或追求极致省电与瞬时响应。",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
        }
    }
}

// ==================== 动效与书架（归属外观） ====================

@Composable
internal fun MotionAndShelfSectionContent(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    run {
        val motionLabel = when (config.motionStyle) {
            MotionStyle.OFF -> "关闭"
            MotionStyle.STANDARD -> "标准"
            MotionStyle.FLUID -> "流体弹性"
        }
        SettingsSectionCard(
            title = "流体动效与触感",
            summary = "$motionLabel · ${String.format(Locale.US, "%.2f", config.motionSpeedScale)}x"
        ) {
            val motionStyleOptions = remember {
                listOf(
                    MotionStyle.OFF to "关闭",
                    MotionStyle.STANDARD to "标准",
                    MotionStyle.FLUID to "流体弹性"
                )
            }
            GlassSegmentedControl(
                options = motionStyleOptions,
                selected = config.motionStyle,
                onSelect = { s -> if (canInteract()) onUpdateGlobal { it.copy(motionStyle = s) } }
            )
            LuminaAnimatedExpand(visible = config.motionStyle != MotionStyle.OFF) {
                SafeSettingsSlider(
                    label = "速度倍率",
                    value = config.motionSpeedScale,
                    range = 0.6f..1.4f,
                    step = 0.1f,
                    formatValue = { "${String.format(Locale.US, "%.2f", it)}x" },
                    canInteract = canInteract,
                    onValueCommit = { v -> onUpdateGlobal { it.copy(motionSpeedScale = v) } }
                )
            }
            MiniSwitch("按压缩放", config.pressScaleEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(pressScaleEnabled = v) }
            }
            MiniSwitch("错落入场", config.staggerAnimationEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(staggerAnimationEnabled = v) }
            }
            MiniSwitch("触感反馈", config.hapticsEnabled, canInteract) { v ->
                onUpdateGlobal { it.copy(hapticsEnabled = v) }
            }
        }
    }

    run {
        val densityLabel = when (config.shelfDensity) {
            ShelfDensity.COMPACT -> "紧凑"
            ShelfDensity.COMFORTABLE -> "均衡"
            ShelfDensity.SPACIOUS -> "宽松"
        }
        SettingsSectionCard(
            title = "书架界面",
            summary = "$densityLabel · ${if (config.showHeroBanner) "横条开" else "横条关"}"
        ) {
            val shelfDensityOptions = remember {
                listOf(
                    ShelfDensity.COMPACT to "紧凑",
                    ShelfDensity.COMFORTABLE to "均衡",
                    ShelfDensity.SPACIOUS to "宽松"
                )
            }
            GlassSegmentedControl(
                options = shelfDensityOptions,
                selected = config.shelfDensity,
                onSelect = { d -> if (canInteract()) onUpdateGlobal { it.copy(shelfDensity = d) } }
            )
            MiniSwitch("继续阅读横条", config.showHeroBanner, canInteract) { v ->
                onUpdateGlobal { it.copy(showHeroBanner = v) }
            }
            if (config.showHeroBanner) {
                MiniSwitch("续读岛封面流光（胶囊内柔和光晕）", config.shelfStudyHeroEnabled, canInteract) { v ->
                    onUpdateGlobal { it.copy(shelfStudyHeroEnabled = v) }
                }
            }
            MiniSwitch("低清封面相框", config.smartCoverFraming, canInteract) { v ->
                onUpdateGlobal { it.copy(smartCoverFraming = v) }
            }
        }
    }
}
