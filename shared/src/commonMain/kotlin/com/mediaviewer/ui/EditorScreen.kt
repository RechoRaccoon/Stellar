package com.mediaviewer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.mediaviewer.editor.ClipKind
import com.mediaviewer.editor.EditorClip
import com.mediaviewer.editor.EditorEngine
import com.mediaviewer.editor.EditorPcm
import com.mediaviewer.editor.EditorTimeline
import com.mediaviewer.editor.ExportFormat
import com.mediaviewer.editor.ExportSettings
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.platform.LocalPlatform
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.platform.ioDispatcher
import com.mediaviewer.platform.writeBytesToPickedFile
import com.mediaviewer.ui.compat.ActivityResultContracts
import com.mediaviewer.ui.compat.BackHandler
import com.mediaviewer.ui.compat.LocalContext
import com.mediaviewer.ui.compat.rememberLauncherForActivityResult
import com.mediaviewer.ui.compat.showPlatformToast
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.ui.theme.RoundedCornerShape
import com.mediaviewer.ui.theme.background
import com.mediaviewer.util.rememberHapticTap
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val TRACK_H = 52.dp
private val HANDLE = 14.dp
private const val PX_PER_MS = 0.08f

/**
 * v3's Editor: a local, multi-track video and audio timeline. Preview at the
 * top only while something visual is on it; time and playback under the
 * tracks; Split and Delete in the dock's place.
 */
@Composable
fun EditorScreen(tint: Color, showing: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tap = rememberHapticTap()
    var timeline by remember { mutableStateOf(EditorTimeline()) }
    var selected by remember { mutableStateOf<Long?>(null) }
    var playhead by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportOpen by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var settings by remember { mutableStateOf(ExportSettings()) }
    var pendingSave by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val kept = withContext(ioDispatcher) { LocalPlatform.importMedia(context, uri, "editor") } ?: uri
            val probe = runCatching { EditorEngine.probe(context, kept) }.getOrElse {
                showPlatformToast(tr("Couldn't read that file")); return@launch
            }
            val (next, clip) = timeline.add(kept.toString(), probe.kind, probe.name, probe.durationMs, playhead)
            timeline = next
            selected = clip.id
        }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(settings.format.mime)) { dest ->
        val path = pendingSave ?: return@rememberLauncherForActivityResult
        pendingSave = null
        if (dest == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(ioDispatcher) {
                    writeBytesToPickedFile(context, dest, EditorEngine.readExport(path))
                }
            }.onSuccess { showPlatformToast(tr("Exported")) }
                .onFailure { showPlatformToast(tr("Couldn't save the file")) }
        }
    }

    fun close() {
        playing = false
        onClose()
    }
    BackHandler(enabled = showing) {
        when {
            exportOpen && !exporting -> exportOpen = false
            else -> close()
        }
    }

    LaunchedEffect(playing, timeline.durationMs) {
        if (!playing) return@LaunchedEffect
        var last = 0L
        while (playing) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1_000_000L).coerceAtMost(64L)
                    val next = playhead + dt
                    if (next >= timeline.durationMs && timeline.durationMs > 0L) {
                        playhead = timeline.durationMs
                        playing = false
                    } else playhead = next
                }
                last = now
            }
        }
    }

    DockGivesWay(showing) { reach ->
        Box(reach.fillMaxSize().background(v3Bar(tint))) {
            SpaceSky(tint, Modifier.matchParentSize())
            Column(Modifier.fillMaxSize()) {
                EditorHeader(tint, canExport = timeline.hasMedia && !exporting, onBack = ::close) {
                    tap(); exportOpen = true
                }
                if (timeline.hasVisual) {
                    EditorPreview(
                        tint, timeline, playhead, playing,
                        modifier = Modifier.fillMaxWidth().weight(1f)
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                    timeline.audibleAt(playhead).forEach { clip ->
                        HiddenAudio(clip, playhead, playing)
                    }
                }
                EditorTimelineBoard(
                    tint, timeline, selected, playhead,
                    onSelect = { selected = it },
                    onSeek = { playing = false; playhead = it.coerceIn(0L, timeline.durationMs.coerceAtLeast(0L)) },
                    onMove = { id, start, track -> timeline = timeline.move(id, start, track) },
                    onTrimStart = { id, start -> timeline = timeline.trimStart(id, start) },
                    onTrimEnd = { id, end -> timeline = timeline.trimEnd(id, end) },
                    onAdd = { picker.launch(arrayOf("video/*", "image/*", "audio/*")) }
                )
                EditorTransport(
                    tint, playhead, timeline.durationMs, playing,
                    onPlay = { if (timeline.hasMedia) playing = !playing },
                    onSeek = { playing = false; playhead = it }
                )
                CreateBar(tint) {
                    CreateKey(tint, Icons.Default.ContentCut, "Split", enabled = selected != null) {
                        selected?.let { timeline = timeline.split(it, playhead) }
                    }
                    CreateKey(tint, Icons.Default.Delete, "Delete", enabled = selected != null) {
                        selected?.let { timeline = timeline.delete(it); selected = null }
                    }
                }
            }
            if (exportOpen) EditorExportSheet(
                tint, settings, exporting, progress,
                onChange = { settings = it },
                onClose = { if (!exporting) exportOpen = false },
                onExport = {
                    if (!timeline.hasMedia || exporting) return@EditorExportSheet
                    exporting = true; progress = 0f; playing = false
                    scope.launch {
                        val result = runCatching {
                            EditorEngine.export(context, timeline, settings) { progress = it }
                        }
                        exporting = false
                        result.onSuccess { path ->
                            pendingSave = path
                            saver.launch(settings.safeName)
                            exportOpen = false
                        }.onFailure {
                            showPlatformToast(it.message ?: tr("Couldn't export"))
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun EditorHeader(tint: Color, canExport: Boolean, onBack: () -> Unit, onExport: () -> Unit) {
    val tap = rememberHapticTap()
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.fillMaxWidth().padding(top = rememberTopCutoutClearance(), start = 12.dp, end = 12.dp, bottom = 8.dp).height(BACK_BUBBLE_SIZE)) {
        ProfileBackBubble(true, tint, null, onClick = onBack)
        Box(
            Modifier.align(Alignment.CenterEnd).height(BACK_BUBBLE_SIZE).clip(shape)
                .then(if (canExport) Modifier.background(v3Fill(tint)) else Modifier.background(v3Bar(tint)))
                .clickable(enabled = canExport) { tap(); onExport() }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) { Text("Export", color = Color.White.copy(alpha = if (canExport) 1f else 0.5f), fontSize = 15.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun EditorPreview(tint: Color, timeline: EditorTimeline, playhead: Long, playing: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val clip = timeline.visualAt(playhead)
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        when (clip?.kind) {
            ClipKind.IMAGE -> AsyncImage(
                model = clip.source, contentDescription = clip.label, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            ClipKind.VIDEO -> {
                val url = remember(clip.source) { EditorEngine.playable(clip.source) }
                val player = remember(url) { FeedVideos.acquire(context, url) }
                DisposableEffect(url) { onDispose { FeedVideos.recycle(url, player) } }
                val want = clip.sourceAt(playhead)
                LaunchedEffect(playing, clip.id, playhead / 80) {
                    if (kotlin.math.abs(player.currentPosition - want) > 120) player.seekTo(want)
                    if (playing) player.play() else player.pause()
                }
                FeedVideoView(player, Modifier.fillMaxSize())
            }
            else -> {}
        }
        // Extra audio, and a video hidden under an image, still play.
        timeline.audibleAt(playhead).filter { it.id != clip?.id || clip?.kind != ClipKind.VIDEO }.forEach { audio ->
            HiddenAudio(audio, playhead, playing)
        }
    }
}

@Composable
private fun HiddenAudio(clip: EditorClip, playhead: Long, playing: Boolean) {
    val context = LocalContext.current
    val url = remember(clip.source) { EditorEngine.playable(clip.source) }
    val player = remember(url) { FeedVideos.acquire(context, url) }
    DisposableEffect(url) { onDispose { FeedVideos.recycle(url, player) } }
    val want = clip.sourceAt(playhead)
    LaunchedEffect(playing, clip.id, playhead / 80) {
        if (kotlin.math.abs(player.currentPosition - want) > 120) player.seekTo(want)
        if (playing) player.play() else player.pause()
    }
}

@Composable
private fun EditorTransport(tint: Color, playhead: Long, duration: Long, playing: Boolean, onPlay: () -> Unit, onSeek: (Long) -> Unit) {
    val tap = rememberHapticTap()
    Column(Modifier.fillMaxWidth().background(v3Bar(tint)).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(v3Fill(tint)).clickable { tap(); onPlay() },
                contentAlignment = Alignment.Center
            ) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = if (playing) tr("Pause") else tr("Play"), tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Text(EditorPcm.clock(playhead), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text("/", color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
            Text(EditorPcm.clock(duration), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
        }
        val frac = if (duration > 0) (playhead.toFloat() / duration).coerceIn(0f, 1f) else 0f
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(22.dp).pointerInput(duration) {
                detectTapGestures { at -> if (duration > 0) onSeek(((at.x / size.width) * duration).roundToLong()) }
            }.pointerInput(duration) {
                detectDragGestures { change, _ ->
                    change.consume()
                    if (duration > 0) onSeek(((change.position.x / size.width) * duration).roundToLong())
                }
            },
            contentAlignment = Alignment.CenterStart
        ) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.2f)))
            Box(Modifier.fillMaxWidth(frac).height(3.dp).background(v3Fill(tint)))
        }
    }
}

@Composable
private fun EditorTimelineBoard(
    tint: Color, timeline: EditorTimeline, selected: Long?, playhead: Long,
    onSelect: (Long?) -> Unit, onSeek: (Long) -> Unit,
    onMove: (Long, Long, Int) -> Unit, onTrimStart: (Long, Long) -> Unit, onTrimEnd: (Long, Long) -> Unit,
    onAdd: () -> Unit,
) {
    val density = LocalDensity.current
    val tap = rememberHapticTap()
    val scroll = rememberScrollState()
    val pxPerMs = PX_PER_MS * density.density
    val duration = timeline.durationMs.coerceAtLeast(4_000L)
    val contentW = with(density) { (duration * PX_PER_MS).dp + 72.dp }
    Column(
        Modifier.fillMaxWidth().height(TRACK_H * timeline.tracks + 8.dp)
            .background(v3Bar(tint))
            .drawBehind { drawRect(v3Fill(tint), size = Size(size.width, 1.dp.toPx())) }
    ) {
        Row(Modifier.fillMaxSize().horizontalScroll(scroll).verticalScroll(rememberScrollState())) {
            Box(Modifier.width(contentW).height(TRACK_H * timeline.tracks).pointerInput(timeline, playhead) {
                detectTapGestures { at ->
                    onSelect(null)
                    onSeek((at.x / pxPerMs).roundToLong())
                }
            }) {
                for (track in 0 until timeline.tracks) {
                    Box(
                        Modifier.offset(y = TRACK_H * track).fillMaxWidth().height(TRACK_H)
                            .drawBehind {
                                drawLine(Color.White.copy(alpha = 0.08f), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                            }
                    )
                    timeline.onTrack(track).forEach { clip ->
                        TimelineClip(
                            tint, clip, selected == clip.id, pxPerMs,
                            onSelect = { onSelect(clip.id) },
                            onMove = { start, dTrack -> onMove(clip.id, start, clip.track + dTrack) },
                            onTrimStart = { onTrimStart(clip.id, it) },
                            onTrimEnd = { onTrimEnd(clip.id, it) }
                        )
                    }
                }
                val x = playhead * pxPerMs
                Box(Modifier.offset { IntOffset(x.roundToInt(), 0) }.width(2.dp).fillMaxHeight().background(Color.White).zIndex(2f))
                Box(
                    Modifier.offset { IntOffset((duration * pxPerMs).roundToInt() + 8, 8) }
                        .size(36.dp).clip(RoundedCornerShape(12.dp)).background(v3Fill(tint))
                        .clickable { tap(); onAdd() }.zIndex(3f),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Add, contentDescription = tr("Add media"), tint = Color.White, modifier = Modifier.size(22.dp)) }
            }
        }
    }
}

@Composable
private fun TimelineClip(
    tint: Color, clip: EditorClip, selected: Boolean, pxPerMs: Float,
    onSelect: () -> Unit, onMove: (Long, Int) -> Unit, onTrimStart: (Long) -> Unit, onTrimEnd: (Long) -> Unit,
) {
    val density = LocalDensity.current
    val width = with(density) { (clip.durationMs * pxPerMs).toDp() }.coerceAtLeast(28.dp)
    val x = clip.startMs * pxPerMs
    var dragX by remember(clip.id) { mutableFloatStateOf(0f) }
    var dragY by remember(clip.id) { mutableFloatStateOf(0f) }
    val trackH = with(density) { TRACK_H.toPx() }
    Box(
        Modifier.offset { IntOffset((x + dragX).roundToInt(), (TRACK_H * clip.track).roundToPx() + dragY.roundToInt()) }
            .padding(vertical = 4.dp).width(width).height(TRACK_H - 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(v3Fill(tint))
            .then(if (selected) Modifier.drawBehind { drawRect(Color.White, size = Size(size.width, 2.dp.toPx())) } else Modifier)
            .pointerInput(clip.id, clip.startMs, clip.track) {
                detectTapGestures { onSelect() }
            }
            .pointerInput(clip.id, clip.startMs, pxPerMs) {
                detectDragGestures(
                    onDragStart = { onSelect() },
                    onDragEnd = {
                        val start = (clip.startMs + dragX / pxPerMs).roundToLong()
                        val dTrack = (dragY / trackH).roundToInt()
                        dragX = 0f; dragY = 0f
                        onMove(start, dTrack)
                    },
                    onDragCancel = { dragX = 0f; dragY = 0f }
                ) { change, amount ->
                    change.consume()
                    dragX += amount.x
                    dragY += amount.y
                }
            }
    ) {
        Text(clip.label, color = Color.White, fontSize = 11.sp, maxLines = 1, modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 16.dp))
        if (selected) {
            Box(
                Modifier.align(Alignment.CenterStart).width(HANDLE).fillMaxHeight().background(Color.White)
                    .pointerInput(clip.id, clip.startMs) {
                        var total = 0f
                        detectDragGestures(
                            onDragEnd = {
                                onTrimStart((clip.startMs + total / pxPerMs).roundToLong())
                                total = 0f
                            }
                        ) { change, amount -> change.consume(); total += amount.x }
                    }
            )
            Box(
                Modifier.align(Alignment.CenterEnd).width(HANDLE).fillMaxHeight().background(Color.White)
                    .pointerInput(clip.id, clip.endMs) {
                        var total = 0f
                        detectDragGestures(
                            onDragEnd = {
                                onTrimEnd((clip.endMs + total / pxPerMs).roundToLong())
                                total = 0f
                            }
                        ) { change, amount -> change.consume(); total += amount.x }
                    }
            )
        }
    }
}
