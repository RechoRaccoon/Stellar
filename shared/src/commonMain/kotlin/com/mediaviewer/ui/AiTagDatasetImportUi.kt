package com.mediaviewer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.compat.ActivityResultContracts
import com.mediaviewer.ui.compat.rememberLauncherForActivityResult
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.util.AiTagDatasetImport
import com.mediaviewer.util.Moderation
import com.mediaviewer.util.UiToggles
import com.mediaviewer.util.rememberHapticTap

/**
 * Settings → Dev Tools: pick an exported AI tag dataset and send it through
 * the same private Space and AppView path as the on-device tagger. Only
 * owner, admin, and an active trusted tagger see it.
 */
@Composable
internal fun AiTagDatasetImportContent(tint: Color) {
    LaunchedEffect(Unit) { Moderation.learnMe() }
    if (!AiTagDatasetImport.allowed()) return

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) AiTagDatasetImport.pick(uri)
    }
    val state = AiTagDatasetImport.ui
    val busy = state.phase == AiTagDatasetImport.Phase.Reading || state.phase == AiTagDatasetImport.Phase.Running

    Column(Modifier.fillMaxWidth()) {
        ImportRow {
            Text("Import AI Tag Dataset", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
            ImportPill(if (state.phase == AiTagDatasetImport.Phase.Reading) "…" else "Choose File", tint, enabled = !busy) {
                pick.launch(arrayOf("application/json", "*/*"))
            }
        }
        if (state.error.isNotBlank() && state.name.isBlank()) ImportLine(state.error)
        if (state.name.isNotBlank()) {
            ImportLine(state.name)
            ImportStat("Posts", state.valid.toString())
            ImportStat("Skipped", state.skipped.toString())
            ImportStat("Tags", state.tags.toString())
            ImportStat("Batches", state.batches.toString())
            if (state.batchesDone > 0 || state.phase == AiTagDatasetImport.Phase.Running || state.phase == AiTagDatasetImport.Phase.Paused || state.phase == AiTagDatasetImport.Phase.Done) {
                ImportStat("Batches", "${state.batchesDone} / ${state.batches}")
                ImportStat("Posts", "${state.postsDone} / ${state.valid}")
            }
            if (state.status.isNotBlank()) ImportLine(state.status)
            if (state.error.isNotBlank()) ImportLine(state.error)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (state.phase == AiTagDatasetImport.Phase.Ready)
                    ImportPill("Start", tint, enabled = state.valid > 0) { AiTagDatasetImport.start() }
                if (state.phase == AiTagDatasetImport.Phase.Running)
                    ImportPill("Pause", tint) { AiTagDatasetImport.pause() }
                if (state.phase == AiTagDatasetImport.Phase.Paused)
                    ImportPill("Resume", tint) { AiTagDatasetImport.resume() }
                if (state.fingerprint.isNotBlank() && state.phase != AiTagDatasetImport.Phase.Running && state.phase != AiTagDatasetImport.Phase.Reading)
                    ImportPill("Reset Checkpoint", tint) { AiTagDatasetImport.resetCheckpoint() }
            }
        }
    }
}

@Composable
private fun ImportRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().then(
            if (UiToggles.v3Ui) Modifier.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 6.dp)
            else Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 5.dp)
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        content = content
    )
}

@Composable
private fun ImportLine(text: String) {
    Text(text, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp))
}

@Composable
private fun ImportStat(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color.White, fontSize = 12.sp)
        Text(value, color = Color.White, fontSize = 12.sp)
    }
}

@Composable
private fun ImportPill(label: String, tint: Color, enabled: Boolean = true, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(10.dp)
    Text(
        label,
        color = if (enabled) Color.White else Color.White.copy(alpha = 0.4f),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier.clip(shape).background(if (UiToggles.v3Ui) v3Bar(tint) else Color.White.copy(if (enabled) 0.12f else 0.05f))
            .clickable(enabled = enabled) { tap(); onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}
