package com.mediaviewer.vrm

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.acos
import kotlin.math.sin
import kotlin.math.sqrt

/** One tracked hand as logged for offline rendering. */
@Serializable
data class VrmTelHand(
    /** 21 world landmarks, each [x, y, z]. */
    val points: List<List<Float>> = emptyList(),
    /** Wrist relative to the eyes, or empty. */
    val offsetFromEyes: List<Float> = emptyList(),
    val confidence: Float = 0f
)

/**
 * One timestamped tracking sample. Offline rendering interpolates between
 * these: SLERP for the head matrix, linear blends for blendshapes,
 * positions and confidences.
 */
@Serializable
data class VrmTelFrame(
    val tMs: Long,
    val mode: String,
    val blendshapes: Map<String, Float> = emptyMap(),
    val faceMatrix: List<Float>? = null,
    /** BlazePose index → [x, y, z, visibility]. */
    val body: Map<String, List<Float>> = emptyMap(),
    val leftHand: VrmTelHand? = null,
    val rightHand: VrmTelHand? = null,
    /** [anchorX, anchorY, eyeDistancePx, frameWidth, frameHeight]. */
    val framing: List<Float>? = null,
    val confidence: VrmTelConfidence = VrmTelConfidence()
)

@Serializable
data class VrmTelConfidence(
    val face: Float = 0f,
    val leftHand: Float = 0f,
    val rightHand: Float = 0f,
    val leftArm: Float = 0f,
    val rightArm: Float = 0f,
    val leftLeg: Float = 0f,
    val rightLeg: Float = 0f
) {
    fun toParts() = VrmPartConfidence(face, leftHand, rightHand, leftArm, rightArm, leftLeg, rightLeg)

    companion object {
        fun from(p: VrmPartConfidence) = VrmTelConfidence(
            p.face, p.leftHand, p.rightHand, p.leftArm, p.rightArm, p.leftLeg, p.rightLeg
        )
    }
}

/** A finished take: tracking log + optional mic recording, ready to render. */
@Serializable
data class VrmTake(
    val version: Int = 1,
    val startedAtMs: Long,
    val durationMs: Long,
    val frames: List<VrmTelFrame>,
    val audioFile: String? = null
) {
    fun sampleAt(tMs: Long): VrmTelFrame {
        if (frames.isEmpty()) return VrmTelFrame(tMs, VrmTrackMode.FACE.name)
        if (tMs <= frames.first().tMs) return frames.first()
        if (tMs >= frames.last().tMs) return frames.last()
        var lo = 0
        var hi = frames.lastIndex
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (frames[mid].tMs <= tMs) lo = mid else hi = mid
        }
        val a = frames[lo]
        val b = frames[hi]
        val span = (b.tMs - a.tMs).coerceAtLeast(1L).toFloat()
        val t = ((tMs - a.tMs) / span).coerceIn(0f, 1f)
        return lerpFrame(a, b, t, tMs)
    }

    companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun encode(take: VrmTake): String = json.encodeToString(serializer(), take)
        fun decode(text: String): VrmTake = json.decodeFromString(serializer(), text)
    }
}

internal fun lerpFrame(a: VrmTelFrame, b: VrmTelFrame, t: Float, tMs: Long): VrmTelFrame {
    val keys = a.blendshapes.keys + b.blendshapes.keys
    val shapes = keys.associateWith { k ->
        val av = a.blendshapes[k] ?: 0f
        val bv = b.blendshapes[k] ?: 0f
        av + (bv - av) * t
    }
    val bodyKeys = a.body.keys + b.body.keys
    val body = bodyKeys.associateWith { k ->
        val av = a.body[k]
        val bv = b.body[k]
        when {
            av == null -> bv!!
            bv == null -> av
            else -> listOf(
                mix(av.getOrElse(0) { 0f }, bv.getOrElse(0) { 0f }, t),
                mix(av.getOrElse(1) { 0f }, bv.getOrElse(1) { 0f }, t),
                mix(av.getOrElse(2) { 0f }, bv.getOrElse(2) { 0f }, t),
                mix(av.getOrElse(3) { 0f }, bv.getOrElse(3) { 0f }, t)
            )
        }
    }
    return VrmTelFrame(
        tMs = tMs,
        mode = if (t < 0.5f) a.mode else b.mode,
        blendshapes = shapes,
        faceMatrix = lerpMatrix(a.faceMatrix, b.faceMatrix, t),
        body = body,
        leftHand = lerpHand(a.leftHand, b.leftHand, t),
        rightHand = lerpHand(a.rightHand, b.rightHand, t),
        framing = lerpList(a.framing, b.framing, t),
        confidence = VrmTelConfidence.from(a.confidence.toParts().lerp(b.confidence.toParts(), t))
    )
}

private fun lerpHand(a: VrmTelHand?, b: VrmTelHand?, t: Float): VrmTelHand? {
    if (a == null) return b
    if (b == null) return a
    val n = maxOf(a.points.size, b.points.size)
    val points = (0 until n).map { i ->
        val ap = a.points.getOrNull(i)
        val bp = b.points.getOrNull(i)
        when {
            ap == null -> bp!!
            bp == null -> ap
            else -> listOf(mix(ap[0], bp[0], t), mix(ap[1], bp[1], t), mix(ap[2], bp[2], t))
        }
    }
    return VrmTelHand(points, lerpList(a.offsetFromEyes, b.offsetFromEyes, t) ?: emptyList(), mix(a.confidence, b.confidence, t))
}

private fun lerpList(a: List<Float>?, b: List<Float>?, t: Float): List<Float>? {
    if (a == null || a.isEmpty()) return b
    if (b == null || b.isEmpty()) return a
    val n = minOf(a.size, b.size)
    return (0 until n).map { mix(a[it], b[it], t) }
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Hold the last good head matrix when one sample is missing, so a dropped
 *  frame doesn't snap the head or wipe rotation for the in-between export frames. */
internal fun lerpMatrix(a: List<Float>?, b: List<Float>?, t: Float): List<Float>? {
    val aOk = a != null && a.size == 16
    val bOk = b != null && b.size == 16
    if (!aOk) return if (bOk) b else a
    if (!bOk) return a
    return slerpMatrix(a, b, t)
}

/** SLERP of two column-major 4x4 rotation matrices; falls back to whichever exists. */
internal fun slerpMatrix(a: List<Float>?, b: List<Float>?, t: Float): List<Float>? {
    if (a == null || a.size != 16) return b
    if (b == null || b.size != 16) return a
    val qa = quatFromMatrix(a)
    val qb = quatFromMatrix(b)
    return matrixFromQuat(slerp(qa, qb, t))
}

private data class Q(val x: Float, val y: Float, val z: Float, val w: Float)

private fun quatFromMatrix(m: List<Float>): Q {
    val m00 = m[0]; val m10 = m[1]; val m20 = m[2]
    val m01 = m[4]; val m11 = m[5]; val m21 = m[6]
    val m02 = m[8]; val m12 = m[9]; val m22 = m[10]
    val trace = m00 + m11 + m22
    val q = when {
        trace > 0f -> {
            val s = sqrt(trace + 1f) * 2f
            Q((m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25f * s)
        }
        m00 > m11 && m00 > m22 -> {
            val s = sqrt(1f + m00 - m11 - m22) * 2f
            Q(0.25f * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s)
        }
        m11 > m22 -> {
            val s = sqrt(1f + m11 - m00 - m22) * 2f
            Q((m01 + m10) / s, 0.25f * s, (m12 + m21) / s, (m02 - m20) / s)
        }
        else -> {
            val s = sqrt(1f + m22 - m00 - m11) * 2f
            Q((m02 + m20) / s, (m12 + m21) / s, 0.25f * s, (m10 - m01) / s)
        }
    }
    val len = sqrt(q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w)
    return if (len < 1e-8f) Q(0f, 0f, 0f, 1f) else Q(q.x / len, q.y / len, q.z / len, q.w / len)
}

private fun slerp(a: Q, b: Q, t: Float): Q {
    var bx = b.x; var by = b.y; var bz = b.z; var bw = b.w
    var dot = a.x * bx + a.y * by + a.z * bz + a.w * bw
    if (dot < 0f) { bx = -bx; by = -by; bz = -bz; bw = -bw; dot = -dot }
    if (dot > 0.9995f) {
        val x = a.x + (bx - a.x) * t
        val y = a.y + (by - a.y) * t
        val z = a.z + (bz - a.z) * t
        val w = a.w + (bw - a.w) * t
        val len = sqrt(x * x + y * y + z * z + w * w).coerceAtLeast(1e-8f)
        return Q(x / len, y / len, z / len, w / len)
    }
    val theta = acos(dot.coerceIn(-1f, 1f))
    val s = sin(theta)
    val wa = sin((1f - t) * theta) / s
    val wb = sin(t * theta) / s
    return Q(a.x * wa + bx * wb, a.y * wa + by * wb, a.z * wa + bz * wb, a.w * wa + bw * wb)
}

private fun matrixFromQuat(q: Q): List<Float> {
    val xx = q.x * q.x; val yy = q.y * q.y; val zz = q.z * q.z
    val xy = q.x * q.y; val xz = q.x * q.z; val yz = q.y * q.z
    val wx = q.w * q.x; val wy = q.w * q.y; val wz = q.w * q.z
    return listOf(
        1f - 2f * (yy + zz), 2f * (xy + wz), 2f * (xz - wy), 0f,
        2f * (xy - wz), 1f - 2f * (xx + zz), 2f * (yz + wx), 0f,
        2f * (xz + wy), 2f * (yz - wx), 1f - 2f * (xx + yy), 0f,
        0f, 0f, 0f, 1f
    )
}

/** Output sizes offered after a take. */
object VrmCamExport {
    val FPS = listOf(24, 30, 60)
    val BITRATES = listOf(4_000_000, 8_000_000, 12_000_000, 20_000_000)
    fun bitrateLabel(bps: Int) = "${bps / 1_000_000} Mbps"
}
