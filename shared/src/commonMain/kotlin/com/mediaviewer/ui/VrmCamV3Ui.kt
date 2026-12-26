package com.mediaviewer.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.compat.BackHandler
import com.mediaviewer.ui.compat.jformat
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.ui.theme.background
import com.mediaviewer.util.VrmModel
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.vrm.VrmCamExport
import com.mediaviewer.vrm.VrmCamView
import com.mediaviewer.vrm.VrmTrackMode

/**
 * v3 VRM Cam chrome: stars, Back, Export, the preview, tracking mode,
 * record, and the view toggle (Avatar / Overlay / Debug). Platform screens
 * fill [preview] with the avatar, the live selfie, or both.
 */
@Composable
fun VrmCamV3Chrome(
    tint: Color,
    recording: Boolean,
    elapsedS: Int,
    trackMode: VrmTrackMode,
    camView: VrmCamView,
    canRecord: Boolean,
    exporting: Boolean,
    exportProgress: Float,
    exportOpen: Boolean,
    fileName: String,
    fps: Int,
    customFps: String,
    bitrate: Int,
    models: List<VrmModel>,
    selectedModelId: String?,
    modelBusy: Boolean,
    status: String?,
    onClose: () -> Unit,
    onTrackMode: (VrmTrackMode) -> Unit,
    onCamView: (VrmCamView) -> Unit,
    onRecord: () -> Unit,
    onExportOpen: () -> Unit,
    onExportClose: () -> Unit,
    onFileName: (String) -> Unit,
    onFps: (Int) -> Unit,
    onCustomFps: (String) -> Unit,
    onBitrate: (Int) -> Unit,
    onExport: () -> Unit,
    onSelectModel: (VrmModel) -> Unit,
    onAddModel: () -> Unit,
    preview: @Composable () -> Unit
) {
    val tap = rememberHapticTap()
    BackHandler {
        when {
            exportOpen && !exporting -> onExportClose()
            recording -> onRecord()
            else -> onClose()
        }
    }
    Box(Modifier.fillMaxSize()) {
        SpaceSky(tint, Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProfileBackBubble(liquidGlass = false, tint = tint, backdrop = null, onClick = onClose)
                Spacer(Modifier.weight(1f))
                if (!recording) {
                    Box(
                        Modifier.height(38.dp).clip(com.mediaviewer.ui.theme.RoundedCornerShape(12.dp))
                            .background(v3Fill(tint))
                            .clickable(enabled = canRecord || exportOpen) { tap(); onExportOpen() }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) { Text("Export", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                preview()
                if (status != null) {
                    Text(
                        status, color = Color.White, fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.Center).padding(24.dp)
                    )
                }
            }
            if (recording) {
                Box(Modifier.fillMaxWidth().height(36.dp).background(v3Bar(tint)), contentAlignment = Alignment.Center) {
                    Text(formatCamClock(elapsedS), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            VrmModelRow(
                models = models, selectedId = selectedModelId, tint = tint, busy = modelBusy,
                onSelect = onSelectModel, onAdd = onAddModel,
                onRequestDelete = {}, onChangeThumb = {},
                modifier = Modifier.background(v3Bar(tint)).padding(horizontal = 8.dp)
            )
            EdgeCells(
                labels = VrmTrackMode.entries.map { it.label },
                selected = VrmTrackMode.entries.indexOf(trackMode),
                tint = tint, fit = true, height = 42.dp,
                onSelect = { if (!recording) onTrackMode(VrmTrackMode.entries[it]) }
            )
            Row(Modifier.fillMaxWidth().height(56.dp).background(v3Bar(tint))) {
                CamTool(
                    label = camView.label,
                    icon = when (camView) {
                        VrmCamView.AVATAR -> Icons.Default.Videocam
                        VrmCamView.OVERLAY -> Icons.Default.Layers
                        VrmCamView.DEBUG -> Icons.Default.Visibility
                    },
                    on = camView != VrmCamView.AVATAR, tint = tint, modifier = Modifier.weight(1f)
                ) { onCamView(camView.next()) }
                Box(Modifier.width(1.dp).height(56.dp).background(v3Fill(tint)))
                CamTool(
                    label = if (recording) "Stop" else "Record",
                    icon = if (recording) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                    on = recording, tint = tint, modifier = Modifier.weight(1f),
                    enabled = canRecord || recording
                ) { onRecord() }
            }
        }
        if (exportOpen) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).clickable(enabled = !exporting) { onExportClose() })
            Column(
                Modifier.align(Alignment.Center).padding(24.dp).fillMaxWidth()
                    .clip(com.mediaviewer.ui.theme.RoundedCornerShape(12.dp))
                    .background(v3SpaceColor(tint))
                    .border(1.dp, v3Fill(tint), com.mediaviewer.ui.theme.RoundedCornerShape(12.dp))
                    .clickable(enabled = false) {}
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Export", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                CamField(fileName, "File name", tint, onFileName)
                Text("Frame rate", color = Color.White, fontSize = 13.sp)
                EdgeCells(
                    labels = VrmCamExport.FPS.map { "$it" } + "Custom",
                    selected = VrmCamExport.FPS.indexOf(fps).let { if (it >= 0) it else VrmCamExport.FPS.size },
                    tint = tint, fit = true,
                    onSelect = { i ->
                        if (i < VrmCamExport.FPS.size) onFps(VrmCamExport.FPS[i]) else onFps(customFps.toIntOrNull() ?: 30)
                    }
                )
                if (VrmCamExport.FPS.indexOf(fps) < 0) CamField(customFps, "Custom", tint, onCustomFps, KeyboardType.Number)
                Text("Bitrate", color = Color.White, fontSize = 13.sp)
                EdgeCells(
                    labels = VrmCamExport.BITRATES.map { VrmCamExport.bitrateLabel(it) },
                    selected = VrmCamExport.BITRATES.indexOf(bitrate).coerceAtLeast(0),
                    tint = tint, fit = true,
                    onSelect = { onBitrate(VrmCamExport.BITRATES[it]) }
                )
                Text("MP4", color = Color.White, fontSize = 13.sp)
                if (exporting) {
                    Text("Rendering ${(exportProgress * 100).toInt()}%", color = Color.White, fontSize = 14.sp)
                    Box(Modifier.fillMaxWidth().height(8.dp).background(v3Bar(tint))) {
                        Box(Modifier.fillMaxWidth(exportProgress.coerceIn(0f, 1f)).height(8.dp).background(v3Fill(tint)))
                    }
                } else {
                    Box(
                        Modifier.fillMaxWidth().height(44.dp).background(v3Fill(tint)).clickable { tap(); onExport() },
                        contentAlignment = Alignment.Center
                    ) { Text("Export", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

@Composable
private fun CamTool(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    on: Boolean,
    tint: Color,
    modifier: Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val tap = rememberHapticTap()
    val fill = if (on) v3Fill(tint) else v3Bar(tint)
    Row(
        modifier.fillMaxSize().background(fill).clickable(enabled = enabled) { tap(); onClick() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CamField(
    value: String,
    hint: String,
    tint: Color,
    onChange: (String) -> Unit,
    keyboard: KeyboardType = KeyboardType.Text
) {
    Box(
        Modifier.fillMaxWidth().height(42.dp).background(v3Bar(tint)).border(1.dp, v3Fill(tint)).padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            modifier = Modifier.fillMaxWidth()
        )
        if (value.isEmpty()) Text(hint, color = Color.White.copy(alpha = 0.45f), fontSize = 15.sp)
    }
}

internal fun formatCamClock(totalSeconds: Int): String {
    val s = totalSeconds.coerceAtLeast(0)
    return "%d:%02d".jformat(s / 60, s % 60)
}

/** Desktop / web: the same v3 Cam page, without a camera. */
@Composable
fun VrmCamV3Unavailable(tint: Color, onClose: () -> Unit, message: String) {
    VrmCamV3Chrome(
        tint = tint, recording = false, elapsedS = 0, trackMode = VrmTrackMode.FACE,
        camView = VrmCamView.AVATAR, canRecord = false, exporting = false, exportProgress = 0f,
        exportOpen = false, fileName = "", fps = 30, customFps = "", bitrate = 8_000_000,
        models = emptyList(), selectedModelId = null, modelBusy = false, status = message,
        onClose = onClose, onTrackMode = {}, onCamView = {}, onRecord = {},
        onExportOpen = {}, onExportClose = {}, onFileName = {}, onFps = {}, onCustomFps = {},
        onBitrate = {}, onExport = {}, onSelectModel = {}, onAddModel = {},
        preview = {}
    )
}
