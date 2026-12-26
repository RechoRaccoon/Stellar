package com.mediaviewer.vrm

/**
 * The one tracking choice v3 VRM Cam shows. Each mode only runs the
 * trackers it needs: Face never starts body or hand inference.
 */
enum class VrmTrackMode(val label: String) {
    FACE("Face"),
    UPPER_BODY("Upper Body"),
    FULL_BODY("Full Body");

    val wantsFace: Boolean get() = true
    val wantsHands: Boolean get() = this != FACE
    val wantsPose: Boolean get() = this != FACE
    val wantsLegs: Boolean get() = this == FULL_BODY

    companion object {
        fun fromName(name: String?): VrmTrackMode =
            entries.firstOrNull { it.name == name } ?: UPPER_BODY
    }
}

/** How sure tracking is of each part, 0 = gone … 1 = fully seen. */
data class VrmPartConfidence(
    val face: Float = 0f,
    val leftHand: Float = 0f,
    val rightHand: Float = 0f,
    val leftArm: Float = 0f,
    val rightArm: Float = 0f,
    val leftLeg: Float = 0f,
    val rightLeg: Float = 0f
) {
    fun lerp(other: VrmPartConfidence, t: Float) = VrmPartConfidence(
        face = mix(face, other.face, t),
        leftHand = mix(leftHand, other.leftHand, t),
        rightHand = mix(rightHand, other.rightHand, t),
        leftArm = mix(leftArm, other.leftArm, t),
        rightArm = mix(rightArm, other.rightArm, t),
        leftLeg = mix(leftLeg, other.leftLeg, t),
        rightLeg = mix(rightLeg, other.rightLeg, t)
    )

    companion object {
        private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
    }
}

/**
 * A joint stays "seen" until its confidence drops through [LEAVE], and
 * only comes back once it rises through [ENTER], so a value hovering
 * around the old hard cutoff doesn't flicker the avatar between tracked
 * and rest.
 */
class VrmPartGate(private val enter: Float = 0.55f, private val leave: Float = 0.35f) {
    var seen: Boolean = false
        private set

    fun update(confidence: Float): Boolean {
        seen = if (seen) confidence >= leave else confidence >= enter
        return seen
    }

    fun reset() { seen = false }
}
