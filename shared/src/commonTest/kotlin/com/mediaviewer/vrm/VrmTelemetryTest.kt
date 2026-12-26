package com.mediaviewer.vrm

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VrmTelemetryTest {
    @Test
    fun sampleAtLerpsBlendshapesAndKeepsMode() {
        val a = VrmTelFrame(0, VrmTrackMode.FACE.name, blendshapes = mapOf("jawOpen" to 0f), confidence = VrmTelConfidence(face = 1f))
        val b = VrmTelFrame(100, VrmTrackMode.FACE.name, blendshapes = mapOf("jawOpen" to 1f), confidence = VrmTelConfidence(face = 1f))
        val take = VrmTake(startedAtMs = 0, durationMs = 100, frames = listOf(a, b))
        val mid = take.sampleAt(50)
        assertEquals(0.5f, mid.blendshapes["jawOpen"]!!, 0.001f)
        assertEquals(VrmTrackMode.FACE.name, mid.mode)
    }

    @Test
    fun partGateUsesHysteresis() {
        val gate = VrmPartGate(enter = 0.55f, leave = 0.35f)
        assertTrue(!gate.update(0.4f))
        assertTrue(gate.update(0.6f))
        assertTrue(gate.update(0.4f))
        assertTrue(!gate.update(0.2f))
    }

    @Test
    fun faceModeDoesNotWantBodyOrHands() {
        assertTrue(!VrmTrackMode.FACE.wantsHands)
        assertTrue(!VrmTrackMode.FACE.wantsPose)
        assertTrue(VrmTrackMode.UPPER_BODY.wantsHands)
        assertTrue(!VrmTrackMode.UPPER_BODY.wantsLegs)
        assertTrue(VrmTrackMode.FULL_BODY.wantsLegs)
    }
}
