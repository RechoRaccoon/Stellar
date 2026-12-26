package com.mediaviewer.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.editor.ExportFormat
import com.mediaviewer.editor.ExportSettings
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.background
import com.mediaviewer.util.rememberHapticTap

private val FPS_CHOICES = listOf(24, 30, 60, 120)
private val VIDEO_RATES = listOf(2_000_000 to "Low", 8_000_000 to "Medium", 16_000_000 to "High")
private val AUDIO_RATES = listOf(96_000 to "Low", 192_000 to "Medium", 320_000 to "High")
private val GIF_SIDES = listOf(0 to "Original", 720 to "720", 480 to "480", 320 to "320")

/** Export options: name, type, and only the fields that type uses. */
@Composable
internal fun EditorExportSheet(
    tint: Color,
    settings: ExportSettings,
    busy: Boolean,
    progress: Float,
    onChange: (ExportSettings) -> Unit,
    onExport: () -> Unit,
    onClose: () -> Unit,
) {
    val tap = rememberHapticTap()
    var customFps by remember { mutableStateOf(if (settings.fps in FPS_CHOICES) "" else settings.fps.toString()) }
    val fpsPick = when {
        customFps.isNotBlank() -> -1
        settings.fps in FPS_CHOICES -> FPS_CHOICES.indexOf(settings.fps)
        else -> -1
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
            .clickable(enabled = !busy, onClick = onClose),
        contentAlignment = Alignment.Center
    ) {
        PopupSheetSurface(
            liquidGlass = false, tint = tint, backdrop = null,
            modifier = Modifier.fillMaxWidth().padding(16.dp).clickable(enabled = false) {},
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PopupSheetHeader("Export", liquidGlass = false, tint = tint, backdrop = null, onClose = onClose)
                Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("File name", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Field(tint, settings.fileName, "Stellar") { onChange(settings.copy(fileName = it)) }
                    Text("File type", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    EdgeCells(
                        labels = ExportFormat.entries.map { it.name },
                        selected = settings.format.ordinal, tint = tint, fit = true, height = 36.dp
                    ) { onChange(settings.copy(format = ExportFormat.entries[it])) }
                    if (settings.format.fps) {
                        Text("FPS", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        EdgeCells(
                            labels = FPS_CHOICES.map { it.toString() } + "Custom",
                            selected = if (fpsPick >= 0) fpsPick else FPS_CHOICES.size,
                            tint = tint, fit = true, height = 36.dp
                        ) { i ->
                            if (i < FPS_CHOICES.size) {
                                customFps = ""
                                onChange(settings.copy(fps = FPS_CHOICES[i]))
                            } else customFps = settings.fps.toString()
                        }
                        if (fpsPick < 0 || customFps.isNotBlank()) {
                            Field(tint, customFps.ifBlank { settings.fps.toString() }, "30", KeyboardType.Number) { typed ->
                                customFps = typed.filter { it.isDigit() }.take(3)
                                customFps.toIntOrNull()?.coerceIn(1, 120)?.let { onChange(settings.copy(fps = it)) }
                            }
                        }
                    }
                    if (settings.format == ExportFormat.MP4) {
                        Text("Bitrate", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        EdgeCells(
                            labels = VIDEO_RATES.map { it.second },
                            selected = VIDEO_RATES.indexOfFirst { it.first == settings.videoBitrate }.coerceAtLeast(1),
                            tint = tint, fit = true, height = 36.dp
                        ) { onChange(settings.copy(videoBitrate = VIDEO_RATES[it].first)) }
                        Text("Audio bitrate", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        EdgeCells(
                            labels = AUDIO_RATES.map { it.second },
                            selected = AUDIO_RATES.indexOfFirst { it.first == settings.audioBitrate }.coerceAtLeast(1),
                            tint = tint, fit = true, height = 36.dp
                        ) { onChange(settings.copy(audioBitrate = AUDIO_RATES[it].first)) }
                    }
                    if (settings.format == ExportFormat.GIF) {
                        Text("Quality", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        EdgeCells(
                            labels = GIF_SIDES.map { it.second },
                            selected = GIF_SIDES.indexOfFirst { it.first == settings.longSide }.coerceAtLeast(0),
                            tint = tint, fit = true, height = 36.dp
                        ) { onChange(settings.copy(longSide = GIF_SIDES[it].first)) }
                    }
                    if (settings.format == ExportFormat.MP3) {
                        Text("Bitrate", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        EdgeCells(
                            labels = AUDIO_RATES.map { it.second },
                            selected = AUDIO_RATES.indexOfFirst { it.first == settings.audioBitrate }.coerceAtLeast(1),
                            tint = tint, fit = true, height = 36.dp
                        ) { onChange(settings.copy(audioBitrate = AUDIO_RATES[it].first)) }
                    }
                    val shape = RoundedCornerShape(12.dp)
                    Box(
                        Modifier.fillMaxWidth().height(44.dp).clip(shape)
                            .then(if (!busy) Modifier.background(v3Fill(tint)) else Modifier.background(v3Bar(tint)).border(1.dp, v3Fill(tint), shape))
                            .clickable(enabled = !busy) { tap(); onExport() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (busy) Text("${(progress * 100).toInt()}%", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        else Text("Export", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun Field(tint: Color, value: String, placeholder: String, keyboard: KeyboardType = KeyboardType.Text, onValue: (String) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    BasicTextField(
        value = value, onValueChange = onValue, singleLine = true,
        textStyle = LocalTextStyle.current.merge(TextStyle(color = Color.White, fontSize = 15.sp)),
        cursorBrush = SolidColor(v3Fill(tint)),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth().height(40.dp).clip(shape).background(v3Bar(tint)).border(1.dp, v3Fill(tint), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(placeholder, color = Color.White.copy(alpha = 0.4f), fontSize = 15.sp)
                inner()
            }
        }
    )
}
