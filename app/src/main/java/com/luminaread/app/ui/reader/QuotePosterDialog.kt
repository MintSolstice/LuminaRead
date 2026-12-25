package com.luminaread.app.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luminaread.app.core.reader.QuotePosterAspectRatio
import com.luminaread.app.core.reader.QuotePosterFontScale
import com.luminaread.app.core.reader.QuotePosterGenerator
import com.luminaread.app.core.reader.QuotePosterInput
import com.luminaread.app.core.reader.QuotePosterStyle
import com.luminaread.app.ui.components.LuminaSubCard
import com.luminaread.app.ui.glass.AccentGlazeTokens
import com.luminaread.app.ui.glass.LocalLuminaConfig
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.glass.luminaCapsuleShape
import com.luminaread.app.ui.glass.luminaPressable
import com.luminaread.app.ui.glass.luminaShape
import com.luminaread.app.ui.theme.LocalReaderPalette
import com.luminaread.app.ui.theme.ReaderThemes
import kotlinx.coroutines.launch

@Composable
fun QuotePosterDialog(
    input: QuotePosterInput,
    typeface: android.graphics.Typeface? = null,
    onMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val scope = rememberCoroutineScope()
    val activeGlaze = remember(palette.accent, palette.isDark, config.glassMode, config.eInkFastMode) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }
    val onAccent = remember(palette.accent) { ReaderThemes.contrastTextOn(palette.accent) }
    val chipShape = remember { luminaShape(10.dp) }
    val capsuleShape = remember { luminaCapsuleShape() }
    val previewBoxShape = remember { luminaShape(14.dp) }
    val previewImgShape = remember { luminaShape(10.dp) }
    val btnShape = remember { luminaShape(12.dp) }

    var selectedStyle by remember { mutableStateOf(QuotePosterStyle.EDITORIAL) }
    var showDate by remember { mutableStateOf(input.showDate) }
    var showCover by remember { mutableStateOf(input.showCover) }
    var fontScale by remember { mutableStateOf(input.fontScale) }
    var aspectRatio by remember { mutableStateOf(input.aspectRatio) }
    var previewBmp by remember { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(true) }
    var isBusyExport by remember { mutableStateOf(false) }

    val accentArgb = remember(palette.accent) { palette.accent.toArgb() }

    LaunchedEffect(input, selectedStyle, showDate, showCover, fontScale, aspectRatio, typeface, accentArgb) {
        isRendering = true
        val old = previewBmp
        val next = QuotePosterGenerator.renderPosterBitmap(
            input = input.copy(
                showDate = showDate,
                showCover = showCover,
                fontScale = fontScale,
                aspectRatio = aspectRatio
            ),
            style = selectedStyle,
            typeface = typeface,
            context = context,
            accentColor = accentArgb
        )
        previewBmp = next
        if (old != null && old !== next && !old.isRecycled) {
            old.recycle()
        }
        isRendering = false
    }

    DisposableEffect(Unit) {
        onDispose {
            val b = previewBmp
            previewBmp = null
            if (b != null && !b.isRecycled) b.recycle()
        }
    }

    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "金句海报工坊",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                PosterToggleChip(
                    label = if (showCover) "书封 ✓" else "无书封",
                    selected = showCover,
                    onClick = { showCover = !showCover }
                )
                PosterToggleChip(
                    label = if (showDate) "日期 ✓" else "无日期",
                    selected = showDate,
                    onClick = { showDate = !showDate }
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 6 套出版/杂志/拍立得模板快切条
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QuotePosterStyle.entries.forEach { st ->
                        val sel = selectedStyle == st
                        Box(
                            modifier = Modifier
                                .then(
                                    if (sel && activeGlaze.shadowElevation > 0.dp) {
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
                                    if (sel) {
                                        Modifier
                                            .background(activeGlaze.fillBrush, chipShape)
                                            .background(activeGlaze.specularBrush, chipShape)
                                            .border(0.85.dp, activeGlaze.borderBrush, chipShape)
                                    } else {
                                        Modifier
                                            .background(palette.background.copy(alpha = 0.5f), chipShape)
                                            .border(0.6.dp, palette.divider, chipShape)
                                    }
                                )
                                .luminaPressable(pressedScale = 0.94f) { selectedStyle = st }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = st.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (sel) activeGlaze.contentColor else palette.textPrimary
                            )
                        }
                    }
                }

                // 高清海报预览框
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 210.dp, max = 330.dp)
                        .clip(previewBoxShape)
                        .background(palette.background.copy(alpha = 0.55f), previewBoxShape)
                        .border(0.6.dp, palette.divider, previewBoxShape),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = previewBmp
                    if (bmp != null && !bmp.isRecycled) {
                        val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = "书摘海报预览",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat())
                                .padding(6.dp)
                                .clip(previewImgShape)
                        )
                    }
                    if (isRendering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            strokeWidth = 2.2.dp,
                            color = palette.accent
                        )
                    }
                }

                // 工坊微调条：字号（小/中/大） + 比例（3:4 卡片 / 9:16 长图 / 自适应）
                LuminaSubCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "字号",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                QuotePosterFontScale.entries.forEach { fs ->
                                    val sel = fontScale == fs
                                    Box(
                                        modifier = Modifier
                                            .clip(capsuleShape)
                                            .background(
                                                if (sel) palette.accent.copy(alpha = if (palette.isDark) 0.24f else 0.14f)
                                                else palette.background.copy(alpha = 0.45f),
                                                capsuleShape
                                            )
                                            .border(
                                                width = if (sel) 0.8.dp else 0.5.dp,
                                                color = if (sel) palette.accent.copy(alpha = 0.65f) else palette.divider,
                                                shape = capsuleShape
                                            )
                                            .luminaPressable(pressedScale = 0.94f) { fontScale = fs }
                                            .padding(horizontal = 10.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = fs.label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (sel) palette.accent else palette.textPrimary
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "画幅",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textSecondary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                QuotePosterAspectRatio.entries.forEach { ar ->
                                    val sel = aspectRatio == ar
                                    Box(
                                        modifier = Modifier
                                            .clip(capsuleShape)
                                            .background(
                                                if (sel) palette.accent.copy(alpha = if (palette.isDark) 0.24f else 0.14f)
                                                else palette.background.copy(alpha = 0.45f),
                                                capsuleShape
                                            )
                                            .border(
                                                width = if (sel) 0.8.dp else 0.5.dp,
                                                color = if (sel) palette.accent.copy(alpha = 0.65f) else palette.divider,
                                                shape = capsuleShape
                                            )
                                            .luminaPressable(pressedScale = 0.94f) { aspectRatio = ar }
                                            .padding(horizontal = 9.dp, vertical = 3.dp)
                                    ) {
                                        Text(
                                            text = ar.label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (sel) palette.accent else palette.textPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = previewBmp != null && !isBusyExport,
                        shape = btnShape,
                        onClick = {
                            val bmp = previewBmp ?: return@OutlinedButton
                            isBusyExport = true
                            scope.launch {
                                val res = QuotePosterGenerator.savePosterToGallery(context, bmp, input.bookTitle)
                                isBusyExport = false
                                res.onSuccess { path -> onMessage("已保存到相册：$path") }
                                    .onFailure { err -> onMessage("保存失败：${err.message}") }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Download, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("存相册")
                    }
                    Button(
                        enabled = previewBmp != null && !isBusyExport,
                        shape = btnShape,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        onClick = {
                            val bmp = previewBmp ?: return@Button
                            isBusyExport = true
                            scope.launch {
                                val res = QuotePosterGenerator.sharePoster(context, bmp, input.bookTitle)
                                isBusyExport = false
                                res.onFailure { err -> onMessage("分享失败：${err.message}") }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.Share, null, modifier = Modifier.size(16.dp), tint = onAccent)
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("去分享", color = onAccent)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = palette.textSecondary) }
        }
    )
}

@Composable
private fun PosterToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalReaderPalette.current
    val config = LocalLuminaConfig.current
    val chipShape = remember { luminaShape(8.dp) }
    val activeGlaze = remember(palette.accent, palette.isDark, config.glassMode, config.eInkFastMode) {
        AccentGlazeTokens.saturated(palette.accent, palette.isDark, config)
    }
    Box(
        modifier = Modifier
            .clip(chipShape)
            .then(
                if (selected) {
                    Modifier
                        .background(activeGlaze.fillBrush, chipShape)
                        .background(activeGlaze.specularBrush, chipShape)
                        .border(0.75.dp, activeGlaze.borderBrush, chipShape)
                } else {
                    Modifier
                        .background(palette.background.copy(alpha = 0.5f), chipShape)
                        .border(0.6.dp, palette.divider, chipShape)
                }
            )
            .luminaPressable(pressedScale = 0.94f, onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (selected) activeGlaze.contentColor else palette.textSecondary
        )
    }
}
