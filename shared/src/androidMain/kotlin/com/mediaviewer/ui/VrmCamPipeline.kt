package com.mediaviewer.ui

import android.os.SystemClock
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import com.mediaviewer.util.OneEuroFilterBank
import com.mediaviewer.util.VrmData
import com.mediaviewer.vrm.VrmPartConfidence
import com.mediaviewer.vrm.VrmPartGate
import com.mediaviewer.vrm.VrmTelConfidence
import com.mediaviewer.vrm.VrmTelFrame
import com.mediaviewer.vrm.VrmTelHand
import com.mediaviewer.vrm.VrmTrackMode

/**
 * v3 VRM Cam tracking: only the landmarkers the selected mode needs, the
 * same smoothed values for the avatar and the debug preview, and a
 * hysteresis gate so a hand or leg that leaves the frame eases to rest
 * instead of flickering.
 *
 * The debug preview used to draw raw landmarks while the avatar followed
 * One-Euro smoothed ones, which is why the two never quite matched. Both
 * now read [previewFace] / [previewHands] / [previewPose] from this class.
 */
internal class VrmCamPipeline : VrmFrameHook {
    @Volatile var face: FaceLandmarkerResult? = null
        private set
    @Volatile var hand: HandLandmarkerResult? = null
        private set
    @Volatile var pose: PoseLandmarkerResult? = null
        private set
    private val faceSeq = java.util.concurrent.atomic.AtomicInteger(0)
    private val handSeq = java.util.concurrent.atomic.AtomicInteger(0)
    private val poseSeq = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var frameWidth = 480
    @Volatile private var frameHeight = 640
    @Volatile var poseMode = POSE_OFF
        private set
    @Volatile var handTrackingOn = false
        private set
    @Volatile var mode: VrmTrackMode = VrmTrackMode.UPPER_BODY
        private set

    val frameSize = androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize(480, 640))
    val uiTick = androidx.compose.runtime.mutableIntStateOf(0)

    @Volatile var lastFaceTs = 0L
        private set
    @Volatile var lastHandTs = 0L
        private set
    @Volatile var lastPoseTs = 0L
        private set
    /** Smoothed face-landmarker delay, for the Debug HUD. */
    val faceLatencyMs: Float get() = faceLatencyMsInternal

    fun onFace(r: FaceLandmarkerResult) { face = r; lastFaceTs = r.timestampMs(); faceSeq.incrementAndGet() }
    fun onHand(r: HandLandmarkerResult) { hand = r; lastHandTs = r.timestampMs(); handSeq.incrementAndGet() }
    fun onPose(r: PoseLandmarkerResult) { pose = r; lastPoseTs = r.timestampMs(); poseSeq.incrementAndGet() }

    /** Camera-submit uptime of the newest landmarker result, or 0. */
    fun latestResultUptimeMs(): Long = maxOf(lastFaceTs, lastHandTs, lastPoseTs)
    fun onCameraFrame(width: Int, height: Int) {
        if (width != frameWidth || height != frameHeight) {
            frameWidth = width; frameHeight = height
            frameSize.value = androidx.compose.ui.unit.IntSize(width, height)
        }
    }

    @Volatile private var faceLatencyMsInternal = 0f
    @Volatile private var lastFaceRebuildMs = 0L
    fun noteFaceLatency(timestampMs: Long) {
        val lat = (SystemClock.uptimeMillis() - timestampMs).coerceAtLeast(0L).toFloat()
        faceLatencyMsInternal = if (faceLatencyMsInternal <= 0f) lat else faceLatencyMsInternal * 0.85f + lat * 0.15f
    }
    fun shouldRebuildFace(nowMs: Long): Boolean {
        if (lastFaceRebuildMs != 0L && nowMs - lastFaceRebuildMs < 15_000L) return false
        if (faceLatencyMsInternal < FACE_LAG_REBUILD_MS) return false
        lastFaceRebuildMs = nowMs
        faceLatencyMsInternal = 0f
        return true
    }

    var target: RetargetTarget? = null
        set(value) { field = value; expressionsDirty = true }
    var vrmData: VrmData? = null
        set(value) { field = value; expressionsDirty = true }

    fun setMode(next: VrmTrackMode) {
        if (next == mode) return
        mode = next
        handTrackingOn = next.wantsHands
        if (!next.wantsHands) { hand = null; hands = emptyMap() }
        if (!next.wantsPose) { pose = null; body = emptyMap() }
        leftHandGate.reset(); rightHandGate.reset()
        leftArmGate.reset(); rightArmGate.reset()
        leftLegGate.reset(); rightLegGate.reset()
        settingsChanged = true
    }

    // Blendshapes and preview points live in 0..1, so beta has to be large
    // enough that a real movement raises the cutoff; the old 0.3 / 0.4 values
    // left the One-Euro filter acting like a slow low-pass and the avatar
    // trailed the camera even in the exported take.
    private val blendshapeFilters = OneEuroFilterBank(minCutoff = 1.8, beta = 8.0, dCutoff = 1.0)
    private val poseFilters = OneEuroFilterBank(minCutoff = 1.5, beta = 14.0, dCutoff = 1.0)
    private val handFilters = OneEuroFilterBank(minCutoff = 2.0, beta = 28.0, dCutoff = 1.0)
    // Position can stay lively; scale uses its own rest-stable bank so a
    // still face does not pump the avatar in and out.
    private val framingFilters = OneEuroFilterBank(minCutoff = 2.0, beta = 6.0, dCutoff = 1.0)
    private val framingScaleFilters = OneEuroFilterBank(minCutoff = 0.55, beta = 5.0, dCutoff = 1.0)
    private val previewFilters = OneEuroFilterBank(minCutoff = 2.2, beta = 14.0, dCutoff = 1.0)

    private val faceGate = VrmPartGate()
    private val leftHandGate = VrmPartGate()
    private val rightHandGate = VrmPartGate()
    private val leftArmGate = VrmPartGate()
    private val rightArmGate = VrmPartGate()
    private val leftLegGate = VrmPartGate()
    private val rightLegGate = VrmPartGate()
    /** v3 Cam always rests an arm whose hand isn't tracked, matching v2's
     *  "Arms need hands" setting. A short grace keeps a flickering hand
     *  from dropping the arm. */
    private val handSeenMs = HashMap<String, Long>()

    var blendshapes: Map<String, Float> = emptyMap()
        private set
    var body: Map<Int, BodyPoint> = emptyMap()
        private set
    var hands: Map<String, TrackedHand> = emptyMap()
        private set
    var framing: AvatarFraming? = null
        private set
    var confidence: VrmPartConfidence = VrmPartConfidence()
        private set
    var previewFace: List<FloatArray> = emptyList()
        private set
    var previewHands: List<List<FloatArray>> = emptyList()
        private set
    var previewPose: List<FloatArray> = emptyList()
        private set

    private var headMatrix: FloatArray? = null
    private var seenFace = 0
    private var seenHand = 0
    private var seenPose = 0
    private var expressionsDirty = true
    private var settingsChanged = true
    var version = 0
        private set

    /** Latest sample, ready to append to a take. */
    fun snapshot(tMs: Long): VrmTelFrame {
        val bodyOut = body.mapKeys { it.key.toString() }.mapValues { (_, p) ->
            listOf(p.x, p.y, p.z, p.visibility)
        }
        fun handOf(side: String): VrmTelHand? {
            val h = hands[side] ?: return null
            val conf = if (side == "left") confidence.leftHand else confidence.rightHand
            return VrmTelHand(
                points = h.points.map { listOf(it[0], it[1], it[2]) },
                offsetFromEyes = h.offsetFromEyes?.toList() ?: emptyList(),
                confidence = conf
            )
        }
        val f = framing
        return VrmTelFrame(
            tMs = tMs,
            mode = mode.name,
            blendshapes = blendshapes,
            faceMatrix = headMatrix?.toList(),
            body = bodyOut,
            leftHand = handOf("left"),
            rightHand = handOf("right"),
            framing = f?.let { listOf(it.anchorX, it.anchorY, it.eyeDistancePx, it.frameWidth.toFloat(), it.frameHeight.toFloat()) },
            confidence = VrmTelConfidence.from(confidence)
        )
    }

    fun update(): Boolean {
        poseMode = if (mode.wantsPose) POSE_FULL else POSE_OFF
        handTrackingOn = mode.wantsHands
        val fs = faceSeq.get(); val hs = handSeq.get(); val ps = poseSeq.get()
        val faceNew = fs != seenFace
        val handNew = hs != seenHand
        val poseNew = ps != seenPose
        if (!faceNew && !handNew && !poseNew && !settingsChanged) return false
        seenFace = fs; seenHand = hs; seenPose = ps
        settingsChanged = false
        val f = face; val h = if (mode.wantsHands) hand else null; val p = if (mode.wantsPose) pose else null
        val w = frameWidth; val ht = frameHeight

        if (faceNew) {
            blendshapes = smoothedFaceBlendshapes(f, blendshapeFilters)
            headMatrix = headTransformationMatrix(f)
            faceFraming(f, w, ht, framingFilters, framingScaleFilters)?.let { framing = it }
            // A dropped face keeps the last framing so follow mode does not
            // snap back to the default zoom and then jump in again.
            previewFace = smoothPreviewFace(f)
            expressionsDirty = true
        }
        val faceSeen = faceGate.update(if (blendshapes.isNotEmpty() || headMatrix != null) 1f else 0f)

        if (poseNew || settingsChanged) {
            body = if (mode.wantsPose) gateBody(smoothedBodyWorldLandmarks(p, poseFilters)) else emptyMap()
            previewPose = smoothPreviewPose(p)
        }
        if (handNew || poseNew || settingsChanged) {
            val rawHands = if (mode.wantsHands) avatarHands(h, if (mode.wantsPose) p else null, f, w, ht, handFilters) else emptyMap()
            hands = gateHands(rawHands)
            previewHands = smoothPreviewHands(h)
            val now = SystemClock.uptimeMillis()
            for (side in hands.keys) handSeenMs[side] = now
        }

        confidence = VrmPartConfidence(
            face = if (faceSeen) 1f else 0f,
            leftHand = hands["left"]?.let { 1f } ?: 0f,
            rightHand = hands["right"]?.let { 1f } ?: 0f,
            leftArm = armConf("left"),
            rightArm = armConf("right"),
            leftLeg = legConf("left"),
            rightLeg = legConf("right")
        )
        version++
        uiTick.intValue = version
        return true
    }

    private fun armConf(side: String): Float {
        val idx = if (side == "left") 11 else 12
        return body[idx]?.visibility ?: 0f
    }
    private fun legConf(side: String): Float {
        if (!mode.wantsLegs) return 0f
        val idx = if (side == "left") 23 else 24
        return body[idx]?.visibility ?: 0f
    }

    private fun gateBody(raw: Map<Int, BodyPoint>): Map<Int, BodyPoint> {
        fun vis(i: Int) = raw[i]?.visibility ?: 0f
        leftArmGate.update(maxOf(vis(11), vis(13), vis(15)))
        rightArmGate.update(maxOf(vis(12), vis(14), vis(16)))
        if (mode.wantsLegs) {
            leftLegGate.update(maxOf(vis(23), vis(25), vis(27)))
            rightLegGate.update(maxOf(vis(24), vis(26), vis(28)))
        } else {
            leftLegGate.reset(); rightLegGate.reset()
        }
        val keep = HashSet<Int>()
        if (leftArmGate.seen) { keep += 11; keep += 13; keep += 15; keep += 17; keep += 19 }
        if (rightArmGate.seen) { keep += 12; keep += 14; keep += 16; keep += 18; keep += 20 }
        if (mode.wantsLegs && leftLegGate.seen) { keep += 23; keep += 25; keep += 27 }
        if (mode.wantsLegs && rightLegGate.seen) { keep += 24; keep += 26; keep += 28 }
        return raw.filterKeys { it in keep }
    }

    private fun gateHands(raw: Map<String, TrackedHand>): Map<String, TrackedHand> {
        leftHandGate.update(if (raw.containsKey("left")) 1f else 0f)
        rightHandGate.update(if (raw.containsKey("right")) 1f else 0f)
        val out = HashMap<String, TrackedHand>()
        if (leftHandGate.seen) raw["left"]?.let { out["left"] = it }
        if (rightHandGate.seen) raw["right"]?.let { out["right"] = it }
        return out
    }

    private fun smoothPreviewFace(result: FaceLandmarkerResult?): List<FloatArray> {
        val points = result?.faceLandmarks()?.firstOrNull() ?: run {
            previewFilters.resetPrefixed("pf.")
            return emptyList()
        }
        val t = result.timestampMs() / 1000.0
        return points.mapIndexed { i, p ->
            floatArrayOf(
                previewFilters.filter("pf.$i.x", p.x(), t),
                previewFilters.filter("pf.$i.y", p.y(), t)
            )
        }
    }

    private fun smoothPreviewHands(result: HandLandmarkerResult?): List<List<FloatArray>> {
        val hands = result?.landmarks() ?: return emptyList()
        val t = (result.timestampMs() / 1000.0)
        return hands.mapIndexed { hi, hand ->
            hand.mapIndexed { i, p ->
                floatArrayOf(
                    previewFilters.filter("ph.$hi.$i.x", p.x(), t),
                    previewFilters.filter("ph.$hi.$i.y", p.y(), t)
                )
            }
        }
    }

    private fun smoothPreviewPose(result: PoseLandmarkerResult?): List<FloatArray> {
        if (!mode.wantsPose) return emptyList()
        val body = result?.landmarks()?.firstOrNull() ?: return emptyList()
        val t = result.timestampMs() / 1000.0
        return body.mapIndexed { i, p ->
            floatArrayOf(
                previewFilters.filter("pp.$i.x", p.x(), t),
                previewFilters.filter("pp.$i.y", p.y(), t),
                p.visibility()?.orElse(1f) ?: 1f
            )
        }
    }

    private var posedVersion = -1
    override fun hasNewData(): Boolean =
        faceSeq.get() != seenFace || handSeq.get() != seenHand || poseSeq.get() != seenPose || version != posedVersion

    override fun beforeFrame(): AvatarFraming? {
        update()
        posedVersion = version
        applyLive()
        return framing
    }

    fun applyLive() {
        val t = target
        val data = vrmData
        if (t != null && data != null) {
            if (expressionsDirty) {
                expressionsDirty = false
                AvatarRetargeter.applyExpressions(t, data, blendshapes, remapBlink = true)
            }
            AvatarRetargeter.applyPose(
                t,
                TrackingFrame(
                    faceMatrix = headMatrix,
                    body = if (mode.wantsPose) body else null,
                    trackLegs = mode.wantsLegs,
                    hands = hands,
                    armIk = mode.wantsHands,
                    armBodySides = armSidesNow()
                )
            )
        }
    }

    /** Drive the avatar from an interpolated telemetry sample (offline render). */
    fun applySample(sample: VrmTelFrame) {
        val t = target ?: return
        val data = vrmData ?: return
        AvatarRetargeter.applyExpressions(t, data, sample.blendshapes, remapBlink = true)
        val bodyMap = sample.body.mapNotNull { (k, v) ->
            val i = k.toIntOrNull() ?: return@mapNotNull null
            if (v.size < 4) return@mapNotNull null
            i to BodyPoint(v[0], v[1], v[2], v[3])
        }.toMap()
        val handsMap = HashMap<String, TrackedHand>()
        fun take(side: String, h: VrmTelHand?) {
            if (h == null || h.confidence < 0.35f || h.points.size < 21) return
            handsMap[side] = TrackedHand(
                points = h.points.map { floatArrayOf(it.getOrElse(0) { 0f }, it.getOrElse(1) { 0f }, it.getOrElse(2) { 0f }) },
                offsetFromEyes = h.offsetFromEyes.takeIf { it.size >= 3 }?.let { floatArrayOf(it[0], it[1], it[2]) }
            )
        }
        take("left", sample.leftHand)
        take("right", sample.rightHand)
        val mode = VrmTrackMode.fromName(sample.mode)
        AvatarRetargeter.applyPose(
            t,
            TrackingFrame(
                faceMatrix = sample.faceMatrix?.takeIf { it.size == 16 }?.toFloatArray(),
                body = if (mode.wantsPose) bodyMap else null,
                trackLegs = mode.wantsLegs,
                hands = handsMap,
                armIk = mode.wantsHands,
                armBodySides = if (mode.wantsHands) handsMap.keys else null
            )
        )
        framing = sample.framing?.takeIf { it.size >= 5 }?.let {
            AvatarFraming(it[0], it[1], it[2], it[3].toInt(), it[4].toInt())
        }
    }

    private fun armSidesNow(): Set<String>? {
        if (!mode.wantsPose || !mode.wantsHands) return null
        val now = SystemClock.uptimeMillis()
        return handSeenMs.filterValues { now - it <= HAND_GRACE_MS }.keys
    }

    companion object {
        private const val HAND_GRACE_MS = 300L
    }
}

/** Replay hook: poses the avatar from a take at [timeMs]. */
internal class VrmCamReplayHook(
    private val pipeline: VrmCamPipeline,
    private val take: com.mediaviewer.vrm.VrmTake
) : VrmFrameHook {
    @Volatile var timeMs: Long = 0L
    override fun beforeFrame(): AvatarFraming? {
        pipeline.applySample(take.sampleAt(timeMs))
        return pipeline.framing
    }
}
