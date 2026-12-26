package com.mediaviewer.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.ui.theme.PlainText
import androidx.core.content.ContextCompat
import com.mediaviewer.platform.PrivateFiles
import com.mediaviewer.platform.sharedPreferences
import com.mediaviewer.stream.PitchedAudioRecorder
import com.mediaviewer.util.FaceLandmarkerHelper
import com.mediaviewer.util.HandLandmarkerHelper
import com.mediaviewer.util.PoseLandmarkerHelper
import com.mediaviewer.util.TrackingModels
import com.mediaviewer.util.VrmLibrary
import com.mediaviewer.util.VrmModel
import com.mediaviewer.util.VrmParser
import com.mediaviewer.vrm.VrmCamMic
import com.mediaviewer.vrm.VrmCamView
import com.mediaviewer.vrm.VrmTake
import com.mediaviewer.vrm.VrmTelFrame
import com.mediaviewer.vrm.VrmTrackMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * v3 VRM Cam. Tracking + mic only while recording; the video is rendered
 * afterwards from the telemetry log. v2's live encoder, streamer,
 * soundboard and overlays are never constructed here.
 */
@Composable
internal fun VrmCamV3Android(
    liquidGlass: Boolean,
    tint: Color,
    onClose: () -> Unit,
    onCapture: (imageUri: Uri?, videoUri: Uri?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.sharedPreferences(VrmLibrary.PREFS) }

    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val cameraPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { hasCamera = it }
    LaunchedEffect(Unit) { if (!hasCamera) cameraPermission.launch(Manifest.permission.CAMERA) }

    var models by remember { mutableStateOf(VrmLibrary.load(prefs)) }
    var selectedId by remember { mutableStateOf(VrmLibrary.selected(prefs)) }
    var modelBusy by remember { mutableStateOf(false) }
    var vrmBytes by remember { mutableStateOf<ByteArray?>(null) }
    var parsed by remember { mutableStateOf<com.mediaviewer.util.VrmData?>(null) }

    var trackMode by remember { mutableStateOf(VrmTrackMode.fromName(prefs.getString("vrm_cam_mode", VrmTrackMode.UPPER_BODY.name))) }
    var camView by remember { mutableStateOf(VrmCamView.AVATAR) }
    var recording by remember { mutableStateOf(false) }
    var elapsedS by remember { mutableIntStateOf(0) }
    var recordStartMs by remember { mutableLongStateOf(0L) }
    var recordUptimeOrigin by remember { mutableLongStateOf(0L) }
    val frames = remember { ArrayList<VrmTelFrame>() }
    val recordingNow = remember { booleanArrayOf(false) }
    val recordOriginNow = remember { longArrayOf(0L) }
    val recordStartNow = remember { longArrayOf(0L) }
    val lastLoggedVersion = remember { intArrayOf(-1) }
    var take by remember { mutableStateOf<VrmTake?>(null) }
    var audioFile by remember { mutableStateOf<File?>(null) }
    var mic by remember { mutableStateOf<VrmCamMic?>(null) }

    var exportOpen by remember { mutableStateOf(false) }
    var fileName by remember { mutableStateOf("vrm-cam") }
    var fps by remember { mutableIntStateOf(30) }
    var customFps by remember { mutableStateOf("") }
    var bitrate by remember { mutableIntStateOf(8_000_000) }
    var exporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var replayTimeMs by remember { mutableLongStateOf(0L) }
    var status by remember { mutableStateOf<String?>(null) }

    var trackersReady by remember { mutableStateOf(TrackingModels.isReady(context)) }
    var trackerNote by remember { mutableStateOf<String?>(if (trackersReady) null else "Downloading trackers…") }

    val pipeline = remember { VrmCamPipeline() }
    val replayHook = remember(take) { take?.let { VrmCamReplayHook(pipeline, it) } }
    val captureController = remember { VrmCaptureController() }
    var retarget by remember { mutableStateOf<RetargetTarget?>(null) }

    val trackingExecutor = remember {
        Executors.newSingleThreadExecutor { r -> Thread(r, "vrm-cam-tracking") }
    }
    val gate = remember { TrackerGate() }
    var faceHelper by remember { mutableStateOf<FaceLandmarkerHelper?>(null) }
    var handHelper by remember { mutableStateOf<HandLandmarkerHelper?>(null) }
    var poseHelper by remember { mutableStateOf<PoseLandmarkerHelper?>(null) }

    LaunchedEffect(Unit) {
        if (!TrackingModels.isReady(context)) {
            trackerNote = "Downloading trackers…"
            runCatching { TrackingModels.startDownload(context).await() }
                .onFailure { trackerNote = it.message ?: "Couldn't download the trackers" }
            trackersReady = TrackingModels.isReady(context)
            if (trackersReady) trackerNote = null
        }
    }

    LaunchedEffect(trackersReady, trackMode) {
        if (!trackersReady) return@LaunchedEffect
        pipeline.setMode(trackMode)
        prefs.edit().putString("vrm_cam_mode", trackMode.name).apply()
        withContext(Dispatchers.Default) {
            if (faceHelper == null) {
                faceHelper = FaceLandmarkerHelper.create(
                    context,
                    onResult = {
                        gate.release(TrackerGate.FACE, it.timestampMs())
                        pipeline.noteFaceLatency(it.timestampMs())
                        pipeline.onFace(it)
                    },
                    onError = { status = it }
                )
            }
            if (trackMode.wantsHands) {
                if (handHelper == null) {
                    handHelper = HandLandmarkerHelper.create(context, onResult = {
                        gate.release(TrackerGate.HAND, it.timestampMs())
                        pipeline.onHand(it)
                    })
                }
            } else {
                val h = handHelper; handHelper = null
                trackingExecutor.execute { runCatching { h?.close() } }
            }
            if (trackMode.wantsPose) {
                if (poseHelper == null) {
                    poseHelper = PoseLandmarkerHelper.create(context, onResult = {
                        gate.release(TrackerGate.POSE, it.timestampMs())
                        pipeline.onPose(it)
                    })
                }
            } else {
                val p = poseHelper; poseHelper = null
                trackingExecutor.execute { runCatching { p?.close() } }
            }
        }
    }

    DisposableEffect(Unit) {
        val previousSmoothing = AvatarRetargeter.smoothingScale
        // Live v3 Cam follows a bit tighter than v2's default; export sets
        // this to 0 so the take is not smoothed a second time.
        AvatarRetargeter.smoothingScale = 0.55f
        onDispose {
            AvatarRetargeter.smoothingScale = previousSmoothing
            val f = faceHelper; val h = handHelper; val p = poseHelper
            trackingExecutor.execute {
                runCatching { f?.close() }; runCatching { h?.close() }; runCatching { p?.close() }
            }
            trackingExecutor.shutdown()
            runCatching { mic?.stop() }
        }
    }

    LaunchedEffect(selectedId, models) {
        val model = models.firstOrNull { it.id == selectedId } ?: models.firstOrNull()
        if (model == null) { vrmBytes = null; parsed = null; return@LaunchedEffect }
        val bytes = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.openInputStream(Uri.parse(model.source))?.use { it.readBytes() } }.getOrNull()
        }
        vrmBytes = bytes
        parsed = bytes?.let { withContext(Dispatchers.Default) { runCatching { VrmParser.parse(it) }.getOrNull() } }
        pipeline.vrmData = parsed
    }

    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        modelBusy = true
        scope.launch {
            val id = "m" + System.currentTimeMillis()
            val name = VrmLibrary.nameFrom(PrivateFiles.displayName(context, uri))
            val bytes = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() }
            val thumb = withContext(Dispatchers.IO) {
                VrmLibrary.embeddedThumbnail(bytes ?: ByteArray(0))?.let { (img, ext) ->
                    PrivateFiles.write(context, VrmLibrary.THUMB_FOLDER, "$id.$ext", img).orEmpty()
                }.orEmpty()
            }
            val next = models + VrmModel(id, uri.toString(), name, thumb)
            models = next; selectedId = id
            VrmLibrary.save(prefs, next, id)
            modelBusy = false
        }
    }

    val micPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { /* recording starts either way; silence if denied */ }

    fun startTake() {
        if (vrmBytes == null) { status = "Choose a VRM avatar"; return }
        frames.clear()
        take = null
        recordStartMs = SystemClock.elapsedRealtime()
        recordStartNow[0] = recordStartMs
        recordUptimeOrigin = SystemClock.uptimeMillis()
        recordOriginNow[0] = recordUptimeOrigin
        lastLoggedVersion[0] = -1
        elapsedS = 0
        recording = true
        recordingNow[0] = true
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted) micPermission.launch(Manifest.permission.RECORD_AUDIO)
        val af = File(context.cacheDir, "vrm_cam_${System.currentTimeMillis()}.m4a")
        val recorder = VrmCamMic(af)
        if (granted && recorder.start()) { mic = recorder; audioFile = af } else { af.delete(); mic = null; audioFile = null }
    }

    fun stopTake() {
        if (!recording) return
        recording = false
        recordingNow[0] = false
        val duration = (SystemClock.elapsedRealtime() - recordStartMs).coerceAtLeast(1L)
        runCatching { mic?.stop() }
        mic = null
        take = VrmTake(
            startedAtMs = recordStartMs,
            durationMs = duration,
            frames = frames.toList(),
            audioFile = audioFile?.absolutePath
        )
        exportOpen = true
    }

    // Tracking is applied here, not only from the avatar's frame loop, so
    // Debug (and a paused avatar) still consume landmarker results.
    LaunchedEffect(Unit) {
        while (true) {
            val changed = pipeline.update()
            if (recordingNow[0] && changed && pipeline.version != lastLoggedVersion[0]) {
                lastLoggedVersion[0] = pipeline.version
                val origin = recordOriginNow[0]
                val captured = pipeline.latestResultUptimeMs()
                val tMs = if (origin > 0L && captured > 0L) (captured - origin).coerceAtLeast(0L)
                else (SystemClock.elapsedRealtime() - recordStartNow[0]).coerceAtLeast(0L)
                frames.add(pipeline.snapshot(tMs))
            }
            delay(4)
        }
    }

    LaunchedEffect(recording) {
        while (recording) {
            elapsedS = ((SystemClock.elapsedRealtime() - recordStartMs) / 1000L).toInt()
            delay(200)
        }
    }

    fun exportTake() {
        val current = take ?: return
        if (vrmBytes == null) return
        exporting = true
        exportProgress = 0f
        camView = VrmCamView.AVATAR
        scope.launch {
            // Give the avatar a moment to load if Debug had it hidden.
            val waitUntil = SystemClock.elapsedRealtime() + 4_000
            while (captureController.session == null && SystemClock.elapsedRealtime() < waitUntil) delay(50)
            val outFps = (if (fps > 0) fps else customFps.toIntOrNull() ?: 30).coerceIn(1, 120)
            // Replay the logged poses as they were; a second smoothing pass
            // on top of the recorded One-Euro values is what made exports
            // look delayed even after the live preview was ignored.
            val previousSmoothing = AvatarRetargeter.smoothingScale
            AvatarRetargeter.smoothingScale = 0f
            try {
                if (!captureController.startRecording(context, withAudio = false, fps = outFps, bitrate = bitrate)) {
                    exporting = false
                    status = "Couldn't start export"
                    return@launch
                }
                val start = SystemClock.elapsedRealtime()
                val duration = current.durationMs
                while (true) {
                    val t = SystemClock.elapsedRealtime() - start
                    replayTimeMs = t
                    replayHook?.timeMs = t
                    exportProgress = (t.toFloat() / duration).coerceIn(0f, 1f)
                    if (t >= duration) break
                    delay(8)
                }
                val videoUri = captureController.stopRecording(context)
                val audioPath = current.audioFile
                val finalUri = if (videoUri != null && audioPath != null && File(audioPath).isFile) {
                    withContext(Dispatchers.IO) {
                        val dir = File(context.cacheDir, "camera_capture")
                        val videoFile = dir.listFiles()?.filter { it.extension == "mp4" }?.maxByOrNull { it.lastModified() }
                        val merged = File(dir, "${fileName.ifBlank { "vrm-cam" }}_${System.currentTimeMillis()}.mp4")
                        if (videoFile != null && PitchedAudioRecorder.muxVideoAndAudio(videoFile, File(audioPath), merged)) {
                            androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", merged)
                        } else videoUri
                    }
                } else videoUri
                exporting = false
                exportOpen = false
                if (finalUri != null) onCapture(null, finalUri) else status = "Export failed"
            } finally {
                AvatarRetargeter.smoothingScale = previousSmoothing
            }
        }
    }

    SideEffect {
        pipeline.target = retarget
        pipeline.vrmData = parsed
    }

    val helpersReady = trackersReady && faceHelper != null &&
        (!trackMode.wantsHands || handHelper != null) &&
        (!trackMode.wantsPose || poseHelper != null)

    VrmCamV3Chrome(
        tint = tint,
        recording = recording,
        elapsedS = elapsedS,
        trackMode = trackMode,
        camView = camView,
        canRecord = vrmBytes != null && helpersReady && hasCamera,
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
        status = status ?: trackerNote ?: when {
            !hasCamera -> "Camera permission is needed"
            vrmBytes == null -> "Choose a VRM avatar"
            else -> null
        },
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
        onAddModel = { picker.launch(arrayOf("*/*")) },
        preview = {
            Box(Modifier.fillMaxSize()) {
                // Keep the camera bound across view toggles. Unmounting
                // VrmCameraTracking unbinds CameraX and drops the analyzer.
                if (hasCamera && trackersReady && faceHelper != null && !exporting) {
                    VrmCameraTracking(
                        trackingExecutor = trackingExecutor,
                        faceHelper = faceHelper,
                        handHelper = handHelper,
                        poseHelper = poseHelper,
                        poseMode = { pipeline.poseMode },
                        handsEnabled = { pipeline.handTrackingOn },
                        gate = gate,
                        faceNeedsRebuild = { pipeline.shouldRebuildFace(it) },
                        frameIntervalMs = 0L,
                        maxInferSide = 480,
                        onFrame = { w, h -> pipeline.onCameraFrame(w, h) },
                        onCameraError = { status = it },
                        showPreview = true,
                        previewVisible = camView.showsCamera,
                        analysisWidth = 480,
                        analysisHeight = 360,
                        rotateOnCpu = false
                    )
                }
                // Keep Filament alive while Debug is showing. Tearing the
                // TextureView down froze the screen and left tracking dead
                // until the avatar finished loading again.
                if (vrmBytes != null) {
                    VrmAvatarView(
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            alpha = if (camView.showsAvatar || exporting) 1f else 0f
                        },
                        vrmBytes = vrmBytes,
                        parsedVrmData = parsed,
                        backgroundTint = tint,
                        onRetargetTargetReady = { retarget = it; pipeline.target = it },
                        frameHook = if (exporting) replayHook else pipeline,
                        followTracking = true,
                        springBones = true,
                        maxFps = if (exporting) fps.coerceIn(24, 60) else 60,
                        captureController = captureController,
                        transparentBackground = camView.transparentAvatar && !exporting
                    )
                }
                if (camView.showsLandmarks && !exporting) {
                    VrmCamDebugPreview(pipeline, trackMode, Modifier.fillMaxSize())
                }
            }
        }
    )
}

@Composable
private fun VrmCamDebugPreview(pipeline: VrmCamPipeline, mode: VrmTrackMode, modifier: Modifier) {
    val faceColor = Color(0xFF7CFFB2)
    val handColor = Color(0xFF6FD3FF)
    val poseColor = Color(0xFFFFD166)
    Box(modifier) {
    Canvas(Modifier.fillMaxSize()) {
        pipeline.uiTick.intValue
        val w = size.width
        val h = size.height
        val frame = pipeline.frameSize.value
        val imgW = frame.width.toFloat().coerceAtLeast(1f)
        val imgH = frame.height.toFloat().coerceAtLeast(1f)
        fun px(x: Float, y: Float) = fillCropPoint(1f - x, y, imgW, imgH, w, h)
        // Raw landmarks, not the smoothed preview copies: Debug is for
        // seeing whether tracking is locked to the live camera.
        val face = pipeline.face?.faceLandmarks()?.firstOrNull()
        if (face != null) for (p in face) drawCircle(faceColor, 1.6f, px(p.x(), p.y()))
        if (mode.wantsHands) {
            val hands = pipeline.hand?.landmarks().orEmpty()
            for (hand in hands) {
                var i = 0
                while (i < HAND_CONNECTIONS.size) {
                    val a = hand.getOrNull(HAND_CONNECTIONS[i]); val b = hand.getOrNull(HAND_CONNECTIONS[i + 1])
                    if (a != null && b != null) drawLine(handColor, px(a.x(), a.y()), px(b.x(), b.y()), strokeWidth = 2f)
                    i += 2
                }
            }
        }
        if (mode.wantsPose) {
            val body = pipeline.pose?.landmarks()?.firstOrNull()
            if (body != null) {
                var i = 0
                while (i < POSE_CONNECTIONS.size) {
                    val a = body.getOrNull(POSE_CONNECTIONS[i]); val b = body.getOrNull(POSE_CONNECTIONS[i + 1])
                    val av = a?.visibility()?.orElse(1f) ?: 0f
                    val bv = b?.visibility()?.orElse(1f) ?: 0f
                    if (a != null && b != null && av >= 0.35f && bv >= 0.35f) {
                        drawLine(poseColor, px(a.x(), a.y()), px(b.x(), b.y()), strokeWidth = 3f)
                    }
                    i += 2
                }
            }
        }
    }
    PlainText(
        "${pipeline.faceLatencyMs.toInt()} ms",
        color = Color.White,
        fontSize = 12.sp,
        modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
    )
    }
}

/** Maps a 0…1 landmark onto a FILL_CENTER camera preview. */
private fun fillCropPoint(
    x: Float, y: Float,
    imgW: Float, imgH: Float,
    viewW: Float, viewH: Float
): Offset {
    val imgAspect = imgW / imgH
    val viewAspect = viewW / viewH
    return if (imgAspect > viewAspect) {
        val shown = viewAspect / imgAspect
        val left = (1f - shown) / 2f
        Offset(((x - left) / shown) * viewW, y * viewH)
    } else {
        val shown = imgAspect / viewAspect
        val top = (1f - shown) / 2f
        Offset(x * viewW, ((y - top) / shown) * viewH)
    }
}
