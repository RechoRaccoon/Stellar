package com.mediaviewer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import com.mediaviewer.platform.IosContext
import com.mediaviewer.platform.IosPaths
import com.mediaviewer.platform.IosUri
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.platform.PrivateFiles
import com.mediaviewer.platform.currentTimeMillis
import com.mediaviewer.platform.localFileExists
import com.mediaviewer.platform.sharedPreferences
import com.mediaviewer.platform.synchronizedCompat
import com.mediaviewer.platform.writeLocalFile
import com.mediaviewer.stream.IosAacEncoder
import com.mediaviewer.stream.IosAudioRig
import com.mediaviewer.ui.compat.ActivityResultContracts
import com.mediaviewer.ui.compat.rememberLauncherForActivityResult
import com.mediaviewer.util.VrmLibrary
import com.mediaviewer.util.VrmModel
import com.mediaviewer.platform.IosFaceBridge
import com.mediaviewer.vrm.VrmCamView
import com.mediaviewer.vrm.VrmRecorder
import com.mediaviewer.vrm.VrmSceneOptions
import com.mediaviewer.vrm.VrmStage
import com.mediaviewer.vrm.VrmTake
import com.mediaviewer.vrm.VrmTelFrame
import com.mediaviewer.vrm.VrmTrackMode
import androidx.compose.ui.graphics.graphicsLayer
import platform.UIKit.UIView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.AVFoundation.AVAssetExportPresetHighestQuality
import platform.AVFoundation.AVAssetExportPresetPassthrough
import platform.AVFoundation.AVAssetExportSession
import platform.AVFoundation.AVAssetExportSessionStatusCompleted
import platform.AVFoundation.AVAssetTrack
import platform.AVFoundation.AVFileTypeMPEG4
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVMutableComposition
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.AVURLAssetPreferPreciseDurationAndTimingKey
import platform.AVFoundation.addMutableTrackWithMediaType
import platform.AVFoundation.duration
import platform.AVFoundation.tracksWithMediaType
import platform.CoreMedia.CMTimeCompare
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.CMTimeRangeMake
import platform.CoreMedia.kCMPersistentTrackID_Invalid
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

private const val AVATAR_FOLDER = "vrm"

/**
 * v3 VRM Cam on iOS: ARKit/Vision tracking + mic while recording, then an
 * offline SceneKit render of the take. v2's live recorder, streamer and
 * soundboard are never started.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun VrmCamV3Ios(
    liquidGlass: Boolean,
    tint: Color,
    onClose: () -> Unit,
    onCapture: (imageUri: PlatformUri?, videoUri: PlatformUri?) -> Unit
) {
    val scope = rememberCoroutineScope()
    val prefs = remember { IosContext.sharedPreferences(VrmLibrary.PREFS) }
    val stage = remember { VrmStage() }
    val recorder = remember { VrmRecorder(stage) }

    var models by remember { mutableStateOf(VrmLibrary.load(prefs)) }
    var selectedId by remember { mutableStateOf(VrmLibrary.selected(prefs)) }
    var modelBusy by remember { mutableStateOf(false) }
    var hasAvatar by remember { mutableStateOf(false) }
    var trackMode by remember { mutableStateOf(VrmTrackMode.fromName(prefs.getString("vrm_cam_mode", VrmTrackMode.UPPER_BODY.name))) }
    var camView by remember { mutableStateOf(VrmCamView.AVATAR) }
    var recording by remember { mutableStateOf(false) }
    var elapsedS by remember { mutableIntStateOf(0) }
    var recordStartMs by remember { mutableLongStateOf(0L) }
    val frames = remember { ArrayList<VrmTelFrame>() }
    var take by remember { mutableStateOf<VrmTake?>(null) }
    var audioPath by remember { mutableStateOf<String?>(null) }
    var audioRig by remember { mutableStateOf<IosAudioRig?>(null) }
    val audioFrames = remember { ArrayList<ByteArray>() }

    var exportOpen by remember { mutableStateOf(false) }
    var fileName by remember { mutableStateOf("vrm-cam") }
    var fps by remember { mutableIntStateOf(30) }
    var customFps by remember { mutableStateOf("") }
    var bitrate by remember { mutableIntStateOf(8_000_000) }
    var exporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var status by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val idle = UIApplication.sharedApplication.idleTimerDisabled
        val previousSmoothing = com.mediaviewer.vrm.AvatarRetargeter.smoothingScale
        UIApplication.sharedApplication.idleTimerDisabled = true
        stage.startTracking()
        onDispose {
            UIApplication.sharedApplication.idleTimerDisabled = idle
            com.mediaviewer.vrm.AvatarRetargeter.smoothingScale = previousSmoothing
            stage.onCamSample = null
            runCatching { audioRig?.stop() }
            runCatching { IosFaceBridge.tracker?.setPreviewEnabled(false) }
            stage.setSeeThrough(false)
            stage.release()
        }
    }

    LaunchedEffect(trackMode) {
        stage.camMode = trackMode
        prefs.edit().putString("vrm_cam_mode", trackMode.name).apply()
        stage.setTracking(
            body = trackMode.wantsPose,
            legs = trackMode.wantsLegs,
            hands = trackMode.wantsHands,
            headFallback = trackMode.wantsPose,
            fast = true,
            visionIntervalMs = 16
        )
        stage.armIk = trackMode.wantsHands
        // v3 Cam always rests an arm whose hand isn't tracked.
        stage.armsNeedHands = true
        stage.setSmoothing(0.55)
    }

    LaunchedEffect(recording, exporting, camView) {
        stage.setMaxFps(if (exporting) fps.coerceIn(24, 60) else 60)
        val seeThrough = !exporting && camView.showsCamera
        stage.setSeeThrough(seeThrough)
        runCatching { IosFaceBridge.tracker?.setPreviewEnabled(seeThrough) }
    }

    LaunchedEffect(selectedId, models) {
        val model = models.firstOrNull { it.id == selectedId } ?: models.firstOrNull()
        if (model == null) { hasAvatar = false; return@LaunchedEffect }
        val bytes = withContext(Dispatchers.IO) {
            PrivateFiles.read(IosContext, PrivateFiles.rootUri(IosContext) + "/" + AVATAR_FOLDER + "/" + model.source)
        }
        if (bytes == null) { status = "The avatar file is missing"; hasAvatar = false; return@LaunchedEffect }
        val error = stage.load(bytes, VrmSceneOptions())
        hasAvatar = error == null && stage.hasAvatar()
        if (error != null) status = error
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        modelBusy = true
        scope.launch {
            val id = "m" + currentTimeMillis()
            val name = "avatar_$id.vrm"
            val shown = VrmLibrary.nameFrom(PrivateFiles.displayName(IosContext, uri))
            val saved = withContext(Dispatchers.IO) { PrivateFiles.copyIn(IosContext, uri, AVATAR_FOLDER, name) }
            if (saved != null) {
                val thumb = withContext(Dispatchers.IO) {
                    PrivateFiles.read(IosContext, saved)?.let { VrmLibrary.embeddedThumbnail(it) }
                        ?.let { (img, ext) -> PrivateFiles.write(IosContext, VrmLibrary.THUMB_FOLDER, "$id.$ext", img) }
                }
                val model = VrmModel(id, name, shown, thumb.orEmpty())
                models = models + model
                selectedId = id
                VrmLibrary.save(prefs, models, id)
            } else status = "That file couldn't be read."
            modelBusy = false
        }
    }

    fun startTake() {
        if (!hasAvatar) { status = "Choose a VRM avatar"; return }
        frames.clear()
        audioFrames.clear()
        take = null
        recordStartMs = currentTimeMillis()
        elapsedS = 0
        recording = true
        stage.camRecordStartMs = recordStartMs
        stage.camRecordStartNanos = com.mediaviewer.platform.nanoTime()
        stage.onCamSample = { sample -> synchronizedCompat(frames) { frames.add(sample) } }
        val path = IosPaths.cacheDir() + "/vrm-cam-${recordStartMs}.aac"
        audioPath = path
        val rig = IosAudioRig { frame, _ ->
            synchronizedCompat(audioFrames) { audioFrames.add(IosAacEncoder.adts(frame, 44_100)) }
        }
        rig.pitchSemitones = 0f
        if (rig.start(withMic = true)) audioRig = rig else audioRig = null
    }

    fun stopTake() {
        if (!recording) return
        recording = false
        stage.onCamSample = null
        stage.camRecordStartMs = 0L
        stage.camRecordStartNanos = 0L
        runCatching { audioRig?.stop() }
        audioRig = null
        val duration = (currentTimeMillis() - recordStartMs).coerceAtLeast(1L)
        val sound = synchronizedCompat(audioFrames) {
            if (audioFrames.isEmpty()) null
            else {
                val all = ByteArray(audioFrames.sumOf { it.size })
                var at = 0
                for (f in audioFrames) { f.copyInto(all, at); at += f.size }
                all
            }
        }
        val path = audioPath
        if (sound != null && path != null) writeLocalFile(path, sound) else audioPath = null
        take = VrmTake(startedAtMs = recordStartMs, durationMs = duration, frames = synchronizedCompat(frames) { frames.toList() }, audioFile = audioPath)
        exportOpen = true
    }

    LaunchedEffect(recording) {
        while (recording) {
            elapsedS = ((currentTimeMillis() - recordStartMs) / 1000L).toInt()
            delay(200)
        }
    }

    fun exportTake() {
        val current = take ?: return
        exporting = true
        exportProgress = 0f
        camView = VrmCamView.AVATAR
        scope.launch {
            stage.stopTracking()
            stage.replaying = true
            val previousSmoothing = com.mediaviewer.vrm.AvatarRetargeter.smoothingScale
            com.mediaviewer.vrm.AvatarRetargeter.smoothingScale = 0f
            val video = try {
                delay(200)
                val error = recorder.start(withMic = false)
                if (error != null) {
                    exporting = false
                    stage.replaying = false
                    stage.startTracking()
                    status = error
                    return@launch
                }
                val start = currentTimeMillis()
                val duration = current.durationMs
                while (true) {
                    val t = currentTimeMillis() - start
                    stage.replaySample = current.sampleAt(t)
                    exportProgress = (t.toFloat() / duration).coerceIn(0f, 1f)
                    if (t >= duration) break
                    delay(8)
                }
                recorder.stop()
            } finally {
                stage.replaying = false
                stage.replaySample = null
                com.mediaviewer.vrm.AvatarRetargeter.smoothingScale = previousSmoothing
                stage.startTracking()
            }
            val sound = current.audioFile
            val joined = if (video != null && sound != null && localFileExists(sound)) {
                joinAv(video, sound) ?: video
            } else video
            exporting = false
            exportOpen = false
            if (joined != null) onCapture(null, IosUri("file://$joined")) else status = "Export failed"
        }
    }

    VrmCamV3Chrome(
        tint = tint,
        recording = recording,
        elapsedS = elapsedS,
        trackMode = trackMode,
        camView = camView,
        canRecord = hasAvatar,
        exporting = exporting,
        exportProgress = exportProgress,
        exportOpen = exportOpen,
        fileName = fileName,
        fps = fps,
        customFps = customFps,
        bitrate = bitrate,
        models = models,
        selectedModelId = selectedId,
        modelBusy = modelBusy,
        status = status ?: if (!hasAvatar) "Choose a VRM avatar" else null,
        onClose = onClose,
        onTrackMode = { trackMode = it },
        onCamView = { camView = it },
        onRecord = { if (recording) stopTake() else startTake() },
        onExportOpen = { if (take != null) exportOpen = true else status = "Record something first" },
        onExportClose = { if (!exporting) exportOpen = false },
        onFileName = { fileName = it },
        onFps = { fps = it },
        onCustomFps = { customFps = it; it.toIntOrNull()?.let { n -> fps = n } },
        onBitrate = { bitrate = it },
        onExport = { exportTake() },
        onSelectModel = { selectedId = it.id; VrmLibrary.save(prefs, models, it.id) },
        onAddModel = { picker.launch(arrayOf("public.item")) },
        preview = {
            Box(Modifier.fillMaxSize().onSizeChanged { stage.setViewSize(it.width, it.height) }) {
                val preview = remember { IosFaceBridge.tracker?.previewView() as? UIView }
                if (preview != null && camView.showsCamera && !exporting) {
                    UIKitView(
                        factory = { preview },
                        modifier = Modifier.fillMaxSize(),
                        properties = UIKitInteropProperties(interactionMode = null)
                    )
                }
                // Keep the SceneKit view mounted. Removing it stopped the
                // render loop and, with it, live posing; tracking itself
                // now logs from ARKit/Vision callbacks either way.
                UIKitView(
                    factory = { stage.view },
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        alpha = if (camView.showsAvatar || exporting) 1f else 0f
                    },
                    properties = UIKitInteropProperties(interactionMode = null)
                )
                if (camView.showsLandmarks && !exporting) {
                    IosCamDebugPreview(stage, Modifier.fillMaxSize())
                }
            }
        }
    )
}

@Composable
private fun IosCamDebugPreview(stage: VrmStage, modifier: Modifier) {
    var sample by remember { mutableStateOf(stage.lastVision) }
    LaunchedEffect(stage) {
        while (true) {
            sample = stage.lastVision
            delay(16)
        }
    }
    val s = sample
    Canvas(modifier) {
        val aspect = (s?.aspect ?: 0.75f).coerceIn(0.2f, 5f)
        fun at(x: Float, y: Float): Offset {
            val mx = 1f - x
            val my = 1f - y
            val viewAspect = if (size.height > 0f) size.width / size.height else aspect
            return if (aspect > viewAspect) {
                val shown = viewAspect / aspect
                val left = (1f - shown) / 2f
                Offset(((mx - left) / shown) * size.width, my * size.height)
            } else {
                val shown = aspect / viewAspect
                val top = (1f - shown) / 2f
                Offset(mx * size.width, ((my - top) / shown) * size.height)
            }
        }
        if (s != null) {
            var i = 0
            while (i + 2 < s.body.size) {
                if (s.body[i + 2] >= 0.35f) drawCircle(Color(0xFFFFD166), 3f, at(s.body[i], s.body[i + 1]))
                i += 3
            }
            i = 0
            while (i + 2 < s.hands.size) {
                if (s.hands[i + 2] >= 0.35f) drawCircle(Color.White, 2f, at(s.hands[i], s.hands[i + 1]))
                i += 3
            }
        }
    }
}

private suspend fun joinAv(video: String, sound: String): String? {
    val videoAsset = AVURLAsset.URLAssetWithURL(NSURL.fileURLWithPath(video), null)
    val soundAsset = AVURLAsset.URLAssetWithURL(
        NSURL.fileURLWithPath(sound), mapOf<Any?, Any?>(AVURLAssetPreferPreciseDurationAndTimingKey to true)
    )
    val videoTrack = videoAsset.tracksWithMediaType(AVMediaTypeVideo ?: "vide").firstOrNull() as? AVAssetTrack ?: return null
    val soundTrack = soundAsset.tracksWithMediaType(AVMediaTypeAudio ?: "soun").firstOrNull() as? AVAssetTrack ?: return null
    val zero = CMTimeMake(0, 1000)
    val composition = AVMutableComposition.composition()
    val v = composition.addMutableTrackWithMediaType(AVMediaTypeVideo ?: "vide", kCMPersistentTrackID_Invalid) ?: return null
    val s = composition.addMutableTrackWithMediaType(AVMediaTypeAudio ?: "soun", kCMPersistentTrackID_Invalid) ?: return null
    if (!v.insertTimeRange(CMTimeRangeMake(zero, videoAsset.duration), ofTrack = videoTrack, atTime = zero, error = null)) return null
    val soundLength = if (CMTimeCompare(soundAsset.duration, videoAsset.duration) > 0) videoAsset.duration else soundAsset.duration
    if (!s.insertTimeRange(CMTimeRangeMake(zero, soundLength), ofTrack = soundTrack, atTime = zero, error = null)) return null
    val out = video.removeSuffix(".mp4") + "-sound.mp4"
    for (preset in listOf(AVAssetExportPresetPassthrough, AVAssetExportPresetHighestQuality)) {
        val export = AVAssetExportSession(asset = composition, presetName = preset)
        export.setOutputURL(NSURL.fileURLWithPath(out))
        export.setOutputFileType(AVFileTypeMPEG4)
        val ok: Boolean = suspendCancellableCoroutine { cont ->
            export.exportAsynchronouslyWithCompletionHandler {
                if (cont.isActive) cont.resume(export.status == AVAssetExportSessionStatusCompleted)
            }
        }
        if (ok && localFileExists(out)) return out
    }
    return null
}
