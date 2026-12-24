package com.luminaread.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminaread.app.core.audio.AmbientMixPreset
import com.luminaread.app.core.audio.AmbientPresets
import com.luminaread.app.core.audio.AmbientScene
import com.luminaread.app.core.audio.AmbientSoundState
import com.luminaread.app.data.prefs.ReaderConfig
import com.luminaread.app.ui.components.LuminaSwitch
import com.luminaread.app.ui.glass.LuminaAlertDialog
import com.luminaread.app.ui.theme.LocalReaderPalette
import kotlin.math.roundToInt

/**
 * v3.0.0 沉浸感官控制台弹窗：
 * - 上半区：无损护眼暖色温滤镜（0%–60%，可限定仅夜间模式生效）；
 * - 下半区：纯本地 0 体积 DSP 5 声景自由多轨混音白噪音 + 定时渐弱 + 听书自动压低垫底。
 */
@Composable
fun AmbientAndEyeCareDialog(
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
    val warmthPct = (config.eyeCareWarmth * 100f).roundToInt()

    LuminaAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.MusicNote, null, tint = palette.accent, modifier = Modifier.size(20.dp))
                Text(
                    text = "护眼暖光与沉浸声景",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (ambientState.isPlaying) palette.accent
                            else palette.background.copy(alpha = 0.7f)
                        )
                        .border(0.7.dp, if (ambientState.isPlaying) palette.accent else palette.divider, CircleShape)
                        .clickable(onClick = onTogglePlayPause)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = if (ambientState.isPlaying) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            tint = if (ambientState.isPlaying) Color.White else palette.textPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (ambientState.isPlaying) "播放中" else "开启声景",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = if (ambientState.isPlaying) Color.White else palette.textPrimary
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. 无损护眼暖光
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.background.copy(alpha = 0.56f))
                        .border(0.6.dp, palette.divider, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.WbSunny, null, tint = Color(0xFFD9953B), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "无损护眼暖光",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = if (warmthPct <= 0) "关闭" else "${warmthPct}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (warmthPct > 0) Color(0xFFD9953B) else palette.textSecondary
                        )
                    }
                    // 视觉暖度色带
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Color(0xFFF6F6F2),
                                        Color(0xFFFFE5B4),
                                        Color(0xFFFFB74D)
                                    )
                                )
                            )
                    )
                    Slider(
                        value = config.eyeCareWarmth.coerceIn(0f, 0.60f),
                        onValueChange = onEyeCareWarmthChange,
                        valueRange = 0f..0.60f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color(0xFFD9953B),
                            activeTrackColor = Color(0xFFD9953B)
                        )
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

                // 2. 精选一键混音预设
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "精选混音组合（0 体积纯本地实时合成）",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AmbientPresets.all.forEach { preset ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.accent.copy(alpha = 0.12f))
                                    .border(0.6.dp, palette.accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                    .clickable { onApplyPreset(preset) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = palette.accent
                                )
                            }
                        }
                    }
                }

                // 3. 5 声景独立多轨混音
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AmbientScene.entries.forEach { scene ->
                        val vol = ambientState.volumes[scene] ?: 0f
                        val active = vol > 0.01f
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (active) palette.accent.copy(alpha = 0.10f)
                                    else palette.background.copy(alpha = 0.45f)
                                )
                                .border(
                                    0.6.dp,
                                    if (active) palette.accent.copy(alpha = 0.42f) else palette.divider,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable { onToggleScene(scene) }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(scene.emoji, fontSize = 15.sp)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = scene.label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                        ),
                                        color = if (active) palette.accent else palette.textPrimary
                                    )
                                    Text(
                                        text = scene.subtitle,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = palette.textSecondary
                                    )
                                }
                                Text(
                                    text = if (active) "${(vol * 100f).roundToInt()}%" else "关",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (active) palette.accent else palette.textSecondary
                                )
                            }
                            if (active) {
                                Slider(
                                    value = vol,
                                    onValueChange = { onSceneVolumeChange(scene, it) },
                                    valueRange = 0f..1f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = palette.accent,
                                        activeTrackColor = palette.accent
                                    ),
                                    modifier = Modifier.height(28.dp)
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = palette.divider.copy(alpha = 0.6f))

                // 4. 总音量 + 定时停止 + 听书压低垫底
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("声景总音量", style = MaterialTheme.typography.labelMedium, color = palette.textPrimary, modifier = Modifier.weight(1f))
                        Text(
                            text = "${(ambientState.masterVolume * 100f).roundToInt()}%" +
                                if (ambientState.isDuckedByTts) "（听书压低中）" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                    Slider(
                        value = ambientState.masterVolume,
                        onValueChange = onMasterVolumeChange,
                        valueRange = 0.05f..1f,
                        colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent),
                        modifier = Modifier.height(28.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Outlined.Timer, null, tint = palette.textSecondary, modifier = Modifier.size(15.dp))
                        Text("定时渐弱", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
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
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) palette.accent.copy(alpha = 0.16f) else palette.background.copy(alpha = 0.5f))
                                    .border(0.6.dp, if (sel) palette.accent else palette.divider, RoundedCornerShape(8.dp))
                                    .clickable { onSetSleepTimer(mins) }
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (mins == null) "关闭" else "${mins}分",
                                    style = MaterialTheme.typography.labelSmall,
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
                            Text("听书时自动压低音量垫底", style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
                            Text("朗读开启时声景柔和降至 28%，不抢人声", style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                        }
                        LuminaSwitch(
                            checked = config.ambientDuckWithTts,
                            onCheckedChange = onAmbientDuckWithTtsChange
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成", color = palette.accent) }
        }
    )
}
