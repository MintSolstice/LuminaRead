package com.luminaread.app.ui.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.luminaread.app.data.prefs.BackdropTextureStyle
import com.luminaread.app.data.prefs.ControlSurfaceStyle
import com.luminaread.app.data.prefs.CornerRadiusStyle
import com.luminaread.app.data.prefs.GlassLightFieldTier
import com.luminaread.app.data.prefs.GlassMode
import com.luminaread.app.data.prefs.GlassPresetProfiles
import com.luminaread.app.data.prefs.MotionStyle
import com.luminaread.app.data.prefs.PageTurnEffect
import com.luminaread.app.data.prefs.PaperTextureType
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.data.prefs.ShelfBadgeLevel
import com.luminaread.app.data.prefs.ShelfBoardMaterial
import com.luminaread.app.data.prefs.ShelfDensity
import com.luminaread.app.data.prefs.ShelfHeroStyle
import com.luminaread.app.data.prefs.ShelfLayoutStyle
import com.luminaread.app.ui.components.LuminaAtelierPresetRow
import com.luminaread.app.ui.components.LuminaCategorizedAccentSelector
import com.luminaread.app.ui.components.LuminaCategorizedThemeGrid
import com.luminaread.app.ui.components.LuminaHslColorPicker
import com.luminaread.app.ui.components.SafeSettingsSlider
import com.luminaread.app.ui.glass.GlassPill
import com.luminaread.app.ui.glass.GlassSegmentedControl
import com.luminaread.app.ui.glass.GlassSlidingPillRow
import com.luminaread.app.ui.glass.GlassSurface
import com.luminaread.app.ui.glass.GlassTier
import com.luminaread.app.ui.glass.LuminaAnimatedExpand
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

// ==================== 液态玻璃实景实时预览台（归位「液态玻璃」折叠组顶部） ====================

@Composable
internal fun GlassRefractionPreviewCard(
    config: ReaderConfig,
    modifier: Modifier = Modifier
) {
    val palette = remember(config) { ReaderThemes.resolve(config) }
    val previewBackdrop = rememberLayerBackdrop()
    var previewHeightPx by remember { mutableIntStateOf(0) }
    // 等待手风琴展开高度越过有效像素后再激活 AGSL lens，彻底根治手风琴展开第 1 帧 0px 冷挂载白闪；滚动期间保持常驻不变白
    val usePreviewBackdrop = !config.eInkFastMode &&
        config.glassMode == GlassMode.LIQUID_BLUR &&
        previewHeightPx > 48
    val glowS = maxOf(
        if (config.ambientGlowEnabled) config.ambientGlowStrength.coerceIn(0f, 1f) else 0f,
        config.accentBackdropTintStrength.coerceIn(0f, 1f) * 0.65f
    )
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
            .onSizeChanged { sz ->
                if (sz.height != previewHeightPx) previewHeightPx = sz.height
            }
            .clip(cardShape)
            .border(0.75.dp, palette.divider.copy(alpha = 0.85f), cardShape)
    ) {
        val isPurePaperPreview = config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER
        val stageBgBrush = remember(palette.background, palette.surfaceVariant, palette.isDark, isPurePaperPreview) {
            if (isPurePaperPreview) {
                Brush.verticalGradient(
                    colors = listOf(
                        palette.background,
                        palette.background
                    )
                )
            } else {
                Brush.linearGradient(
                    colors = listOf(
                        palette.background,
                        palette.surfaceVariant.copy(alpha = if (palette.isDark) 0.92f else 0.72f),
                        palette.background
                    )
                )
            }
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
                        val previewGlowScale = when {
                            isPurePaperPreview -> 0f
                            config.glassMode == GlassMode.FROSTED_LITE -> 0.58f
                            else -> 1f
                        }
                        val orbBase1 = ((0.10f + 0.52f * glowS) * previewGlowScale).coerceIn(0f, 0.74f)
                        val orbBase2 = ((0.08f + 0.44f * glowS) * previewGlowScale).coerceIn(0f, 0.64f)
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
                            if (orbBase1 > 0.005f) {
                                drawCircle(brush = orb1Brush, radius = orb1Radius, center = orb1Center)
                            }
                            if (orbBase2 > 0.005f) {
                                drawCircle(brush = orb2Brush, radius = orb2Radius, center = orb2Center)
                            }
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
                            text = when (config.glassMode) {
                                GlassMode.PURE_PAPER -> "纯纸面 · 实时效果"
                                GlassMode.FROSTED_LITE -> "轻磨砂 · 实时效果"
                                GlassMode.LIQUID_BLUR -> "液态玻璃 · 实时效果"
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary,
                            maxLines = 1
                        )
                        Text(
                            text = when (config.glassMode) {
                                GlassMode.PURE_PAPER -> "温润出版纸感 · 零透底遮罩"
                                GlassMode.FROSTED_LITE -> "清爽空气轻磨砂 · 透 ${(config.glassOpacity * 100).roundToInt()}% · 零模糊满帧"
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
                        color = LocalContentColor.current,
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

// ==================== 1. 视觉主题（拆平为 4 张独立 LazyColumn 子卡，零兄弟重测） ====================

@Composable
internal fun AppearanceAtelierRowCard(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onApplyAtelierPreset: (AtelierStylePreset) -> Unit
) {
    // 1. 一键风格套装（极紧凑一行横滑 50dp 迷你卡，右端柔和渐隐防硬切第 4 张卡）
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithCache {
                val fadeW = 26.dp.toPx()
                val endStart = if (size.width > fadeW) (1f - fadeW / size.width).coerceIn(0.75f, 0.98f) else 0.85f
                val fadeBrush = Brush.horizontalGradient(
                    0f to Color.Black,
                    endStart to Color.Black,
                    1f to Color.Transparent
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(brush = fadeBrush, blendMode = BlendMode.DstIn)
                }
            }
    ) {
        LuminaAtelierPresetRow(
            config = config,
            onApplyPreset = onApplyAtelierPreset,
            canInteract = canInteract
        )
    }
}

@Composable
internal fun AppearanceThemeAndAccentCard(
    config: ReaderConfig,
    isCompact: Boolean,
    canInteract: () -> Boolean,
    onPreviewChange: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    // 2. 主题与强调色（无内部套娃 LuminaSubCard，高频精选 + 按需展开）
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
            LuminaCategorizedThemeGrid(
                selectedThemeId = config.themeId,
                columns = themeCols,
                defaultCompact = true,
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

            HorizontalDivider(color = palette.divider.copy(alpha = 0.36f))

            LuminaCategorizedAccentSelector(
                selectedAccentPresetId = effectiveAccentPresetId,
                customAccentHex = config.customAccentColorHex,
                themeBaseAccent = baseThemeAccent,
                isDarkTheme = palette.isDark,
                columns = accentCols,
                defaultCompact = true,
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
                },
                expandedFooter = {
                    HorizontalDivider(color = palette.divider.copy(alpha = 0.36f))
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
                    if (config.separateDayNightAccent) {
                        val lightAccentLabel = AccentPresets.findById(config.lightAccentPresetId)?.name ?: "跟随主题"
                        val darkAccentLabel = AccentPresets.findById(config.darkAccentPresetId)?.name ?: "跟随主题"
                        Text(
                            text = "日间 $lightAccentLabel · 夜间 $darkAccentLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                }
            )

            if (!config.eInkFastMode && config.glassMode != GlassMode.PURE_PAPER) {
                HorizontalDivider(color = palette.divider.copy(alpha = 0.36f))
                SafeSettingsSlider(
                    label = "强调色背景氛围",
                    value = config.accentBackdropTintStrength.coerceIn(0f, 1f),
                    range = 0f..1f,
                    step = 0.05f,
                    formatValue = {
                        val pct = (it * 100f).roundToInt()
                        if (pct <= 0) "纯原色" else "$pct%"
                    },
                    canInteract = canInteract,
                    onValuePreview = { v ->
                        onPreviewChange { it.copy(accentBackdropTintStrength = v) }
                    },
                    onValueCommit = { v ->
                        onUpdateGlobal { it.copy(accentBackdropTintStrength = v) }
                    }
                )
            }
        }
    }
}

@Composable
internal fun AppearancePaperAndWallpaperCard(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onPreviewChange: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onPickWallpaper: () -> Unit
) {
    // 3. 纸感与壁纸（精简去掉重复 64dp 纸纹预览框，仅留紧凑纸感选择与强度滑块）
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
            val paperAnimMod = if (com.luminaread.app.ui.glass.LuminaMotion.isMotionDisabled(config)) {
                Modifier.fillMaxWidth()
            } else {
                Modifier
                    .fillMaxWidth()
                    .animateContentSize(com.luminaread.app.ui.glass.LuminaMotion.intSizeSpring(config))
            }
            Column(modifier = paperAnimMod, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (config.paperTexture != PaperTextureType.NONE) {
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val wpShape = remember(config.cornerRadiusStyle) {
                        luminaShape(glassCornerRadius(GlassTier.CARD, config.cornerRadiusStyle).coerceAtMost(11.dp))
                    }
                    val isPlainWallpaperBtn = config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER
                    val wpBorderColor = if (isPlainWallpaperBtn) {
                        palette.divider
                    } else {
                        palette.divider.copy(alpha = if (palette.isDark) 0.72f else 0.90f)
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(wpShape)
                            .background(
                                palette.surfaceVariant.copy(
                                    alpha = if (isPlainWallpaperBtn) 1f else if (palette.isDark) 0.64f else 0.78f
                                ),
                                wpShape
                            )
                            .border(0.7.dp, wpBorderColor, wpShape)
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
                if (!config.appWallpaperUri.isNullOrBlank()) {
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
    }
}

@Composable
internal fun AppearanceHslColorPickerCard(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onPreviewChange: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    // 4. 精细调色器 (HSL / Hex)（默认折叠，独立 LazyColumn Item，展开零兄弟重测）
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
            title = "自定义精细调色",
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

// ==================== 2. 液态玻璃（拆平为 3 张独立 LazyColumn 子卡 + 拍平 3 层嵌套动画） ====================

@Composable
internal fun LiquidGlassControlStyleCard(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onPreviewChange: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    // 控件表面双流派切换（紧贴上方实时预览台，立即联动预览与全站胶囊/分段/导航栏）
    run {
        val styleOptions = remember {
            listOf(
                ControlSurfaceStyle.FLOATING_WHITE to ControlSurfaceStyle.FLOATING_WHITE.label,
                ControlSurfaceStyle.TINTED_GLAZE to ControlSurfaceStyle.TINTED_GLAZE.label
            )
        }
        val styleSummary = when (config.controlSurfaceStyle) {
            ControlSurfaceStyle.FLOATING_WHITE -> "无色高透水晶凝珠"
            ControlSurfaceStyle.TINTED_GLAZE -> "通透宝石彩光辉晕"
        }
        SettingsSectionCard(
            title = "控件表面风格",
            summary = styleSummary
        ) {
            GlassSegmentedControl(
                options = styleOptions,
                selected = config.controlSurfaceStyle,
                onSelect = { style ->
                    if (!canInteract()) return@GlassSegmentedControl
                    val updater: (ReaderConfig) -> ReaderConfig = { it.copy(controlSurfaceStyle = style) }
                    onPreviewChange(updater)
                    onUpdateGlobal(updater)
                },
                height = 38.dp
            )
        }
    }
}

@Composable
internal fun LiquidGlassMaterialAndGlowCard(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onPreviewChange: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onShowMessage: (String) -> Unit = {}
) {
    run {
        val palette = LocalReaderPalette.current
        val activeGlassStyle = remember(config.glassMode, config.activeGlassPresetId, config.glassOpacity) {
            GlassPresetProfiles.resolveActivePresetId(config)
        }
        val isPresetModified = remember(
            config.glassMode,
            config.activeGlassPresetId,
            config.glassOpacity,
            config.glassBlurDp,
            config.glassLensEnabled,
            config.glassLensStrength,
            config.ambientGlowEnabled,
            config.ambientGlowStrength
        ) {
            GlassPresetProfiles.isActivePresetModified(config)
        }
        val styleLabel = GlassPresetProfiles.labelFor(activeGlassStyle)
        val styleDesc = when (activeGlassStyle) {
            GlassPresetProfiles.PRESET_CRYSTAL -> "高透折射水晶"
            GlassPresetProfiles.PRESET_BALANCED -> "温润实时磨砂"
            GlassPresetProfiles.PRESET_LITE -> "无模糊轻磨砂"
            else -> "不透明纯纸面"
        }
        val glowLabel = if (config.ambientGlowEnabled) "光晕 ${(config.ambientGlowStrength * 100).roundToInt()}%" else "无光晕"
        val summaryText = if (config.glassMode == GlassMode.PURE_PAPER) {
            "$styleLabel · $glowLabel"
        } else {
            "$styleLabel · 透 ${(config.glassOpacity * 100).roundToInt()}% · $glowLabel"
        }
        val resetChipShape = remember(config.cornerRadiusStyle) {
            com.luminaread.app.ui.glass.luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
        }

        SettingsSectionCard(
            title = "玻璃材质与光晕",
            summary = summaryText,
            trailing = {
                Row(
                    modifier = Modifier
                        .clip(resetChipShape)
                        .background(
                            if (isPresetModified) {
                                palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.09f)
                            } else {
                                if (palette.isDark) Color.White.copy(alpha = 0.06f)
                                else Color(0xFF0F172A).copy(alpha = 0.055f)
                            },
                            resetChipShape
                        )
                        .border(
                            0.5.dp,
                            if (isPresetModified) {
                                palette.accent.copy(alpha = if (palette.isDark) 0.24f else 0.14f)
                            } else {
                                Color.Transparent
                            },
                            resetChipShape
                        )
                        .luminaPressable(pressedScale = 0.95f) {
                            if (!canInteract()) return@luminaPressable
                            val updater: (ReaderConfig) -> ReaderConfig = {
                                GlassPresetProfiles.resetActivePresetToDefault(it)
                            }
                            onPreviewChange(updater)
                            onUpdateGlobal(updater)
                            onShowMessage("已恢复「$styleLabel」原厂默认参数")
                        }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.RestartAlt,
                        contentDescription = "恢复默认",
                        tint = if (isPresetModified) palette.accent else palette.textSecondary.copy(alpha = 0.82f),
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "恢复默认",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (isPresetModified) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (isPresetModified) palette.accent else palette.textSecondary.copy(alpha = 0.82f)
                    )
                }
            }
        ) {
            val glassStyleOptions = remember {
                listOf(
                    GlassPresetProfiles.PRESET_CRYSTAL to "清透水晶",
                    GlassPresetProfiles.PRESET_BALANCED to "均衡磨砂",
                    GlassPresetProfiles.PRESET_LITE to "轻磨砂",
                    GlassPresetProfiles.PRESET_PAPER to "纯纸面"
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsFieldLabel(title = "材质质感", trailingHint = styleDesc)
                GlassSegmentedControl(
                    options = glassStyleOptions,
                    selected = activeGlassStyle,
                    onSelect = { style ->
                        if (!canInteract()) return@GlassSegmentedControl
                        val updater: (ReaderConfig) -> ReaderConfig = {
                            GlassPresetProfiles.switchPreset(it, style)
                        }
                        onPreviewChange(updater)
                        onUpdateGlobal(updater)
                    }
                )
            }

            // 拍平 3 层嵌套 LuminaAnimatedExpand：统一由单层阻尼弹簧 animateContentSize 驱动，切预设 120Hz 零互搏掉帧
            val glassParamsMod = if (com.luminaread.app.ui.glass.LuminaMotion.isMotionDisabled(config)) {
                Modifier.fillMaxWidth()
            } else {
                Modifier
                    .fillMaxWidth()
                    .animateContentSize(com.luminaread.app.ui.glass.LuminaMotion.intSizeSpring(config))
            }
            Column(modifier = glassParamsMod, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (config.glassMode != GlassMode.PURE_PAPER) {
                    val opacityRange = if (config.glassMode == GlassMode.LIQUID_BLUR) 0.06f..0.88f else 0.25f..0.90f
                    SafeSettingsSlider(
                        label = "不透明度",
                        value = config.glassOpacity.coerceIn(opacityRange.start, opacityRange.endInclusive),
                        range = opacityRange,
                        step = if (config.glassMode == GlassMode.LIQUID_BLUR) 0.02f else 0.05f,
                        formatValue = { "${(it * 100f).roundToInt()}%" },
                        canInteract = canInteract,
                        onValuePreview = { v ->
                            onPreviewChange { GlassPresetProfiles.updateActivePresetParams(it) { c -> c.copy(glassOpacity = v) } }
                        },
                        onValueCommit = { v ->
                            onUpdateGlobal { GlassPresetProfiles.updateActivePresetParams(it) { c -> c.copy(glassOpacity = v) } }
                        }
                    )
                    if (config.glassMode == GlassMode.LIQUID_BLUR) {
                        SafeSettingsSlider(
                            label = "模糊半径",
                            value = config.glassBlurDp.coerceIn(4f, 24f),
                            range = 4f..24f,
                            step = 1f,
                            formatValue = { "${it.roundToInt()} dp" },
                            canInteract = canInteract,
                            onValuePreview = { v ->
                                onPreviewChange { GlassPresetProfiles.updateActivePresetParams(it) { c -> c.copy(glassBlurDp = v) } }
                            },
                            onValueCommit = { v ->
                                onUpdateGlobal { GlassPresetProfiles.updateActivePresetParams(it) { c -> c.copy(glassBlurDp = v) } }
                            }
                        )
                        if (config.glassBlurDp > 16f) {
                            Text(
                                text = "推荐 6~14 dp",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        MiniSwitch("边缘透镜折射", config.glassLensEnabled, canInteract) { v ->
                            val updater: (ReaderConfig) -> ReaderConfig = {
                                GlassPresetProfiles.updateActivePresetParams(it) { c -> c.copy(glassLensEnabled = v) }
                            }
                            onPreviewChange(updater)
                            onUpdateGlobal(updater)
                        }
                        if (config.glassLensEnabled) {
                            SafeSettingsSlider(
                                label = "折射强度",
                                value = config.glassLensStrength.coerceIn(0.3f, 1.6f),
                                range = 0.3f..1.6f,
                                step = 0.1f,
                                formatValue = { "${(it * 100f).roundToInt()}%" },
                                canInteract = canInteract,
                                onValuePreview = { v ->
                                    onPreviewChange { GlassPresetProfiles.updateActivePresetParams(it) { c -> c.copy(glassLensStrength = v) } }
                                },
                                onValueCommit = { v ->
                                    onUpdateGlobal { GlassPresetProfiles.updateActivePresetParams(it) { c -> c.copy(glassLensStrength = v) } }
                                }
                            )
                        }
                    }
                }
                val cornerStyleOptions = remember {
                    listOf(
                        CornerRadiusStyle.SOFT to "柔和圆角",
                        CornerRadiusStyle.STANDARD to "标准圆角",
                        CornerRadiusStyle.SHARP to "利落微圆角"
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsFieldLabel(title = "界面圆角")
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
                }
                HorizontalDivider(color = palette.divider.copy(alpha = 0.40f))
                if (config.glassMode == GlassMode.PURE_PAPER) {
                    val paperBackdropOptions = remember {
                        listOf(
                            BackdropTextureStyle.PURE to "温润纯纸",
                            BackdropTextureStyle.SKY_GRAIN to "宣纸纤纹"
                        )
                    }
                    val activePaperBackdrop = if (config.backdropTextureStyle == BackdropTextureStyle.SKY_GRAIN) {
                        BackdropTextureStyle.SKY_GRAIN
                    } else {
                        BackdropTextureStyle.PURE
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SettingsFieldLabel(title = "纸面底纹", trailingHint = "纯纸面自动收起玻璃光雾")
                        GlassSegmentedControl(
                            options = paperBackdropOptions,
                            selected = activePaperBackdrop,
                            onSelect = { style ->
                                if (canInteract()) {
                                    onPreviewChange { it.copy(backdropTextureStyle = style) }
                                    onUpdateGlobal { it.copy(backdropTextureStyle = style) }
                                }
                            }
                        )
                    }
                    if (activePaperBackdrop == BackdropTextureStyle.SKY_GRAIN) {
                        SafeSettingsSlider(
                            label = "纸纹强度",
                            value = config.backdropTextureStrength,
                            range = 0.15f..1f,
                            step = 0.05f,
                            formatValue = { "${(it * 100f).roundToInt()}%" },
                            canInteract = canInteract,
                            onValuePreview = { v ->
                                onPreviewChange { it.copy(backdropTextureStrength = v) }
                            },
                            onValueCommit = { v ->
                                onUpdateGlobal { it.copy(backdropTextureStrength = v) }
                            }
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SettingsFieldLabel(title = "背景质感", trailingHint = config.backdropTextureStyle.desc)
                        val backdropTextureOptions = remember {
                            BackdropTextureStyle.entries.map { it to it.label }
                        }
                        GlassSegmentedControl(
                            options = backdropTextureOptions,
                            selected = config.backdropTextureStyle,
                            onSelect = { style ->
                                if (canInteract()) {
                                    onPreviewChange { it.copy(backdropTextureStyle = style) }
                                    onUpdateGlobal { it.copy(backdropTextureStyle = style) }
                                }
                            }
                        )
                    }
                    if (config.backdropTextureStyle != BackdropTextureStyle.PURE) {
                        SafeSettingsSlider(
                            label = "质感强度",
                            value = config.backdropTextureStrength,
                            range = 0.15f..1f,
                            step = 0.05f,
                            formatValue = { "${(it * 100f).roundToInt()}%" },
                            canInteract = canInteract,
                            onValuePreview = { v ->
                                onPreviewChange { it.copy(backdropTextureStrength = v) }
                            },
                            onValueCommit = { v ->
                                onUpdateGlobal { it.copy(backdropTextureStrength = v) }
                            }
                        )
                    }
                    SafeSettingsSlider(
                        label = "强调色天光微染",
                        value = config.accentBackdropTintStrength.coerceIn(0f, 1f),
                        range = 0f..1f,
                        step = 0.05f,
                        formatValue = {
                            val pct = (it * 100f).roundToInt()
                            if (pct <= 0) "关闭" else "$pct%"
                        },
                        canInteract = canInteract,
                        onValuePreview = { v ->
                            onPreviewChange { it.copy(accentBackdropTintStrength = v) }
                        },
                        onValueCommit = { v ->
                            onUpdateGlobal { it.copy(accentBackdropTintStrength = v) }
                        }
                    )
                    if (config.backdropTextureStyle == BackdropTextureStyle.PURE) {
                        MiniSwitch("纸面柔和微光", config.ambientGlowEnabled, canInteract) { v ->
                            val updater: (ReaderConfig) -> ReaderConfig = {
                                GlassPresetProfiles.updateActivePresetParams(it) { c ->
                                    c.copy(
                                        ambientGlowEnabled = v,
                                        ambientGlowStrength = if (v && c.ambientGlowStrength < 0.1f) 0.65f else c.ambientGlowStrength
                                    )
                                }
                            }
                            onPreviewChange(updater)
                            onUpdateGlobal(updater)
                        }
                        if (config.ambientGlowEnabled) {
                            SafeSettingsSlider(
                                label = "微光强度",
                                value = config.ambientGlowStrength,
                                range = 0f..1f,
                                step = 0.05f,
                                formatValue = { "${(it * 100f).roundToInt()}%" },
                                canInteract = canInteract,
                                onValuePreview = { v ->
                                    onPreviewChange { GlassPresetProfiles.updateActivePresetParams(it) { c -> c.copy(ambientGlowStrength = v) } }
                                },
                                onValueCommit = { v ->
                                    onUpdateGlobal { GlassPresetProfiles.updateActivePresetParams(it) { c -> c.copy(ambientGlowStrength = v) } }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LiquidGlassLightFieldCard(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onPreviewChange: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onShowMessage: (String) -> Unit = {}
) {
    val palette = LocalReaderPalette.current
    val disabled = config.eInkFastMode || config.glassMode == GlassMode.PURE_PAPER
    val isModified = remember(
        config.glassLightFieldTier,
        config.glassLightIntensity,
        config.glassPrismDispersion,
        config.glassInnerCausticStrength,
        config.glassScrollParallaxStrength,
        config.glassTiltHighlightEnabled,
        config.glassAccentRimTintStrength
    ) {
        config.glassLightFieldTier != GlassLightFieldTier.STANDARD ||
            kotlin.math.abs(config.glassLightIntensity - 1.0f) >= 0.02f ||
            kotlin.math.abs(config.glassPrismDispersion - 0.90f) >= 0.02f ||
            kotlin.math.abs(config.glassInnerCausticStrength - 0.85f) >= 0.02f ||
            kotlin.math.abs(config.glassScrollParallaxStrength - 1.0f) >= 0.02f ||
            !config.glassTiltHighlightEnabled ||
            kotlin.math.abs(config.glassAccentRimTintStrength - 0.55f) >= 0.02f
    }
    val resetChipShape = remember(config.cornerRadiusStyle) {
        com.luminaread.app.ui.glass.luminaTierShape(GlassTier.PILL, config.cornerRadiusStyle)
    }
    val summaryText = if (disabled) {
        "纯纸面或墨水屏模式下自动关闭"
    } else {
        "${config.glassLightFieldTier.label} · 强度 ${(config.glassLightIntensity * 100f).roundToInt()}% · 棱彩 ${(config.glassPrismDispersion * 100f).roundToInt()}%"
    }

    SettingsSectionCard(
        title = "玻璃光场与流光",
        summary = summaryText,
        trailing = {
            Row(
                modifier = Modifier
                    .clip(resetChipShape)
                    .background(
                        if (isModified) {
                            palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.09f)
                        } else {
                            if (palette.isDark) Color.White.copy(alpha = 0.06f)
                            else Color(0xFF0F172A).copy(alpha = 0.055f)
                        },
                        resetChipShape
                    )
                    .border(
                        0.5.dp,
                        if (isModified) palette.accent.copy(alpha = if (palette.isDark) 0.28f else 0.18f) else Color.Transparent,
                        resetChipShape
                    )
                    .luminaPressable(pressedScale = 0.95f) {
                        if (!canInteract()) return@luminaPressable
                        val updater: (ReaderConfig) -> ReaderConfig = {
                            it.copy(
                                glassLightFieldTier = GlassLightFieldTier.STANDARD,
                                glassLightIntensity = 1.0f,
                                glassPrismDispersion = 0.90f,
                                glassInnerCausticStrength = 0.85f,
                                glassScrollParallaxStrength = 1.0f,
                                glassTiltHighlightEnabled = true,
                                glassAccentRimTintStrength = 0.55f
                            )
                        }
                        onPreviewChange(updater)
                        onUpdateGlobal(updater)
                        onShowMessage("已恢复玻璃光场默认参数")
                    }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = "恢复默认",
                    tint = if (isModified) palette.accent else palette.textSecondary.copy(alpha = 0.82f),
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "重置光场",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isModified) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isModified) palette.accent else palette.textSecondary.copy(alpha = 0.82f)
                )
            }
        }
    ) {
        if (disabled) {
            Text(
                text = "切换至非纯纸面模式后可调光场参数",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
        } else {
            val tierOptions = remember {
                GlassLightFieldTier.entries.map { it to it.label }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsFieldLabel(title = "光场档位")
                GlassSegmentedControl(
                    options = tierOptions,
                    selected = config.glassLightFieldTier,
                    onSelect = { tier ->
                        if (!canInteract()) return@GlassSegmentedControl
                        val updater: (ReaderConfig) -> ReaderConfig = { it.copy(glassLightFieldTier = tier) }
                        onPreviewChange(updater)
                        onUpdateGlobal(updater)
                    },
                    height = 38.dp
                )
            }

            SafeSettingsSlider(
                label = "光场总强度",
                value = config.glassLightIntensity.coerceIn(0.40f, 1.65f),
                range = 0.40f..1.65f,
                step = 0.05f,
                formatValue = { "${(it * 100f).roundToInt()}%" },
                canInteract = canInteract,
                onValuePreview = { v -> onPreviewChange { it.copy(glassLightIntensity = v) } },
                onValueCommit = { v -> onUpdateGlobal { it.copy(glassLightIntensity = v) } }
            )

            SafeSettingsSlider(
                label = "边缘棱彩光泽",
                value = config.glassPrismDispersion.coerceIn(0f, 1.50f),
                range = 0f..1.50f,
                step = 0.05f,
                formatValue = { "${(it * 100f).roundToInt()}%" },
                canInteract = canInteract,
                onValuePreview = { v -> onPreviewChange { it.copy(glassPrismDispersion = v) } },
                onValueCommit = { v -> onUpdateGlobal { it.copy(glassPrismDispersion = v) } }
            )

            SafeSettingsSlider(
                label = "玻璃内侧回光",
                value = config.glassInnerCausticStrength.coerceIn(0f, 1.50f),
                range = 0f..1.50f,
                step = 0.05f,
                formatValue = { "${(it * 100f).roundToInt()}%" },
                canInteract = canInteract,
                onValuePreview = { v -> onPreviewChange { it.copy(glassInnerCausticStrength = v) } },
                onValueCommit = { v -> onUpdateGlobal { it.copy(glassInnerCausticStrength = v) } }
            )

            SafeSettingsSlider(
                label = "滚动随动流光",
                value = config.glassScrollParallaxStrength.coerceIn(0f, 1.50f),
                range = 0f..1.50f,
                step = 0.05f,
                formatValue = { "${(it * 100f).roundToInt()}%" },
                canInteract = canInteract,
                onValuePreview = { v -> onPreviewChange { it.copy(glassScrollParallaxStrength = v) } },
                onValueCommit = { v -> onUpdateGlobal { it.copy(glassScrollParallaxStrength = v) } }
            )

            SafeSettingsSlider(
                label = "边框强调色流光",
                value = config.glassAccentRimTintStrength.coerceIn(0f, 1.0f),
                range = 0f..1.0f,
                step = 0.05f,
                formatValue = { "${(it * 100f).roundToInt()}%" },
                canInteract = canInteract,
                onValuePreview = { v -> onPreviewChange { it.copy(glassAccentRimTintStrength = v) } },
                onValueCommit = { v -> onUpdateGlobal { it.copy(glassAccentRimTintStrength = v) } }
            )

            HorizontalDivider(color = palette.divider.copy(alpha = 0.40f))

            MiniSwitch("手持微倾流动高光", config.glassTiltHighlightEnabled, canInteract) { v ->
                val updater: (ReaderConfig) -> ReaderConfig = { it.copy(glassTiltHighlightEnabled = v) }
                onPreviewChange(updater)
                onUpdateGlobal(updater)
            }
        }
    }
}

@Composable
internal fun LiquidGlassEInkModeCard(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onPreviewChange: ((ReaderConfig) -> ReaderConfig) -> Unit,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        SettingsSectionCard(
            title = "极速无动画 / 墨水屏模式",
            summary = if (config.eInkFastMode) "已开启 · 高对比零动画" else "常规液态玻璃与动效"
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
                        val restoreId = if (it.activeGlassPresetId == GlassPresetProfiles.PRESET_PAPER) {
                            GlassPresetProfiles.PRESET_CRYSTAL
                        } else {
                            it.activeGlassPresetId.ifBlank { GlassPresetProfiles.PRESET_CRYSTAL }
                        }
                        GlassPresetProfiles.switchPreset(
                            it.copy(
                                eInkFastMode = false,
                                motionStyle = MotionStyle.FLUID,
                                pageTurnEffect = PageTurnEffect.CURL
                            ),
                            restoreId
                        )
                    }
                }
                onPreviewChange(updater)
                onUpdateGlobal(updater)
            }
            Text(
                text = "关闭模糊、动画与阴影以极致省电",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
        }
    }
}

// ==================== 3. 动效与书架（拆平为 2 张独立 LazyColumn 子卡） ====================

@Composable
internal fun MotionFluidSettingsCard(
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
            val animMod = if (com.luminaread.app.ui.glass.LuminaMotion.isMotionDisabled(config)) {
                Modifier.fillMaxWidth()
            } else {
                Modifier.fillMaxWidth().animateContentSize(com.luminaread.app.ui.glass.LuminaMotion.intSizeSpring(config))
            }
            Column(modifier = animMod, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsFieldLabel(title = "动效风格")
                    GlassSegmentedControl(
                        options = motionStyleOptions,
                        selected = config.motionStyle,
                        onSelect = { s -> if (canInteract()) onUpdateGlobal { it.copy(motionStyle = s) } }
                    )
                }
                if (config.motionStyle != MotionStyle.OFF) {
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
    }
}

@Composable
internal fun ShelfShowcaseSettingsCard(
    config: ReaderConfig,
    canInteract: () -> Boolean,
    onUpdateGlobal: ((ReaderConfig) -> ReaderConfig) -> Unit
) {
    run {
        val palette = LocalReaderPalette.current
        val densityLabel = when (config.shelfDensity) {
            ShelfDensity.COMPACT -> "紧凑"
            ShelfDensity.COMFORTABLE -> "均衡"
            ShelfDensity.SPACIOUS -> "宽松"
        }
        val usesBoard = config.shelfLayoutStyle == ShelfLayoutStyle.SHELF_BOARD ||
            config.shelfLayoutStyle == ShelfLayoutStyle.SPINE_LIBRARY

        val layoutOptions = remember { ShelfLayoutStyle.entries.map { it to it.label } }
        val boardMaterialOptions = remember { ShelfBoardMaterial.entries.map { it to it.label } }
        val shelfDensityOptions = remember {
            listOf(
                ShelfDensity.COMPACT to "紧凑",
                ShelfDensity.COMFORTABLE to "均衡",
                ShelfDensity.SPACIOUS to "宽松"
            )
        }
        val badgeLevelOptions = remember { ShelfBadgeLevel.entries.map { it to it.label } }
        val heroStyleOptions = remember { ShelfHeroStyle.entries.map { it to it.label } }

        SettingsSectionCard(
            title = "书架陈列与界面",
            summary = "${config.shelfLayoutStyle.label} · $densityLabel · ${config.shelfBadgeLevel.label}角标"
        ) {
            val shelfAnimMod = if (com.luminaread.app.ui.glass.LuminaMotion.isMotionDisabled(config)) {
                Modifier.fillMaxWidth()
            } else {
                Modifier.fillMaxWidth().animateContentSize(com.luminaread.app.ui.glass.LuminaMotion.intSizeSpring(config))
            }
            Column(modifier = shelfAnimMod, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 1. 书架陈列样式（5 选 1 紧凑横滑胶囊）
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "陈列样式",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = palette.textPrimary
                    )
                    Text(
                        text = config.shelfLayoutStyle.desc,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                GlassSlidingPillRow(
                    options = layoutOptions,
                    selected = config.shelfLayoutStyle,
                    onSelect = { style -> if (canInteract()) onUpdateGlobal { it.copy(shelfLayoutStyle = style) } },
                    itemHorizontalPadding = 12.dp,
                    itemVerticalPadding = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // 2. 层板材质（仅在选中层板书柜 / 书脊典藏时显示）
            if (usesBoard) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "层板材质",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = palette.textPrimary
                    )
                    GlassSegmentedControl(
                        options = boardMaterialOptions,
                        selected = config.shelfBoardMaterial,
                        onSelect = { m -> if (canInteract()) onUpdateGlobal { it.copy(shelfBoardMaterial = m) } },
                        height = 36.dp
                    )
                }
            }

            // 3. 排布密度
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "排布密度",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                    color = palette.textPrimary
                )
                GlassSegmentedControl(
                    options = shelfDensityOptions,
                    selected = config.shelfDensity,
                    onSelect = { d -> if (canInteract()) onUpdateGlobal { it.copy(shelfDensity = d) } },
                    height = 36.dp
                )
            }

            // 4. 封面角标档位
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "封面角标",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = palette.textPrimary
                    )
                    Text(
                        text = config.shelfBadgeLevel.desc,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
                GlassSegmentedControl(
                    options = badgeLevelOptions,
                    selected = config.shelfBadgeLevel,
                    onSelect = { lv -> if (canInteract()) onUpdateGlobal { it.copy(shelfBadgeLevel = lv) } },
                    height = 36.dp
                )
            }

            HorizontalDivider(color = palette.divider.copy(alpha = 0.36f))

            // 5. 顶部续读区开关与 Hero 形态
            MiniSwitch("顶部续读区", config.showHeroBanner, canInteract) { v ->
                onUpdateGlobal { it.copy(showHeroBanner = v) }
            }
            if (config.showHeroBanner) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SettingsFieldLabel(title = "续读卡片样式")
                        GlassSegmentedControl(
                            options = heroStyleOptions,
                            selected = config.shelfHeroStyle,
                            onSelect = { hero -> if (canInteract()) onUpdateGlobal { it.copy(shelfHeroStyle = hero) } },
                            height = 36.dp
                        )
                    }
                    if (config.glassMode != GlassMode.PURE_PAPER && !config.eInkFastMode) {
                        MiniSwitch("续读岛封面流光", config.shelfStudyHeroEnabled, canInteract) { v ->
                            onUpdateGlobal { it.copy(shelfStudyHeroEnabled = v) }
                        }
                    }
                }
            }

            // 6. 动态氛围弥散背景与低清封面相框（纯纸面自动保持纯净纸底，隐藏玻璃氛围开关）
            if (config.glassMode != GlassMode.PURE_PAPER && !config.eInkFastMode) {
                MiniSwitch("动态氛围弥散背景", config.ambientShelfCanvas, canInteract) { v ->
                    onUpdateGlobal { it.copy(ambientShelfCanvas = v) }
                }
            }
            MiniSwitch("低清封面相框", config.smartCoverFraming, canInteract) { v ->
                onUpdateGlobal { it.copy(smartCoverFraming = v) }
            }
            }
        }
    }
}
