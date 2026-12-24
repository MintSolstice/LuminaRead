package com.luminaread.app.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.luminaread.app.core.reader.QuotePosterGenerator
import com.luminaread.app.core.reader.QuotePosterInput
import com.luminaread.app.core.reader.QuotePosterStyle
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.theme.LocalReaderPalette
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
    val scope = rememberCoroutineScope()

    var selectedStyle by remember { mutableStateOf(QuotePosterStyle.EDITORIAL) }
    var showDate by remember { mutableStateOf(input.showDate) }
    var previewBmp by remember { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember { mutableStateOf(true) }
    var isBusyExport by remember { mutableStateOf(false) }

    LaunchedEffect(input, selectedStyle, showDate, typeface) {
        isRendering = true
        val old = previewBmp
        val next = QuotePosterGenerator.renderPosterBitmap(
            input = input.copy(showDate = showDate),
            style = selectedStyle,
            typeface = typeface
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
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "生成高清书摘海报",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (showDate) palette.accent.copy(alpha = 0.14f) else palette.background.copy(alpha = 0.5f))
                        .border(0.6.dp, if (showDate) palette.accent else palette.divider, RoundedCornerShape(8.dp))
                        .clickable { showDate = !showDate }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (showDate) "显示日期 ✓" else "隐藏日期",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (showDate) palette.accent else palette.textSecondary
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 4 套出版模板快切胶囊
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
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) palette.accent.copy(alpha = 0.16f) else palette.background.copy(alpha = 0.5f))
                                .border(0.8.dp, if (sel) palette.accent else palette.divider, RoundedCornerShape(10.dp))
                                .clickable { selectedStyle = st }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = st.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (sel) palette.accent else palette.textPrimary
                            )
                        }
                    }
                }

                // 高清海报预览框
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 240.dp, max = 360.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.background.copy(alpha = 0.55f))
                        .border(0.6.dp, palette.divider, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = previewBmp
                    if (bmp != null && !bmp.isRecycled) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "书摘海报预览",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat())
                                .padding(6.dp)
                                .clip(RoundedCornerShape(10.dp))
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = previewBmp != null && !isBusyExport,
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
                        Icon(Icons.Outlined.Share, null, modifier = Modifier.size(16.dp), tint = Color.White)
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("去分享", color = Color.White)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = palette.textSecondary) }
        }
    )
}
