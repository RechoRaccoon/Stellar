package com.mediaviewer.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EditorTimelineTest {
    private fun video(timeline: EditorTimeline, at: Long = 0L, track: Int = 0, length: Long = 4_000L) =
        timeline.add("file://clip.mp4", ClipKind.VIDEO, "clip", length, at, track)

    @Test
    fun startsWithOneTrackAndAddsAtThePlayhead() {
        val (t, clip) = video(EditorTimeline(), at = 1_000L)
        assertEquals(1, t.tracks)
        assertEquals(1_000L, clip.startMs)
        assertEquals(5_000L, t.durationMs)
        assertTrue(t.hasVisual)
    }

    @Test
    fun splitMakesTwoClipsAtThePlayhead() {
        val (added, clip) = video(EditorTimeline())
        val split = added.split(clip.id, 1_500L)
        assertEquals(2, split.clips.size)
        val left = split.clips.minBy { it.startMs }
        val right = split.clips.maxBy { it.startMs }
        assertEquals(1_500L, left.durationMs)
        assertEquals(1_500L, right.startMs)
        assertEquals(1_500L, right.inMs)
    }

    @Test
    fun trimHandlesShortenAClip() {
        val (added, clip) = video(EditorTimeline())
        val trimmed = added.trimStart(clip.id, 500L).trimEnd(clip.id, 3_000L)
        val c = trimmed.clips.single()
        assertEquals(500L, c.startMs)
        assertEquals(500L, c.inMs)
        assertEquals(3_000L, c.endMs)
    }

    @Test
    fun draggingAboveOrBelowAddsATrack() {
        val (one, a) = video(EditorTimeline())
        val (two, b) = one.add("file://b.mp4", ClipKind.VIDEO, "b", 2_000L, 0L)
        val above = two.move(b.id, 0L, -1)
        assertEquals(2, above.tracks)
        assertEquals(0, above.clip(b.id)!!.track)
        assertEquals(1, above.clip(a.id)!!.track)
        val below = above.move(b.id, 0L, above.tracks)
        assertEquals(2, below.tracks)
        assertEquals(1, below.clip(b.id)!!.track)
    }

    @Test
    fun emptyTracksAreCleanedUp() {
        val (one, a) = video(EditorTimeline())
        val (two, b) = one.add("file://b.mp3", ClipKind.AUDIO, "b", 2_000L, 0L)
        val stacked = two.move(b.id, 0L, -1)
        assertEquals(2, stacked.tracks)
        val cleaned = stacked.delete(a.id)
        assertEquals(1, cleaned.tracks)
        assertEquals(0, cleaned.clips.single().track)
        assertFalse(cleaned.hasVisual)
    }

    @Test
    fun wavHeaderIsWellFormed() {
        val wav = EditorPcm.wav(shortArrayOf(0, 0, 100, -100))
        assertEquals("RIFF", wav.decodeToString(0, 4))
        assertEquals("WAVE", wav.decodeToString(8, 12))
        assertEquals(44 + 8, wav.size)
    }
}
