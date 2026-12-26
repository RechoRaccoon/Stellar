package com.mediaviewer.editor

/**
 * The Editor's timeline: clips on tracks, a playhead, and the few edits the
 * page can make. Tracks are numbered from the top (0) down. A project starts
 * with one track; dragging a clip above the first or below the last adds one
 * there, and empty tracks at either end are dropped so the board never grows
 * unused rows.
 */

enum class ClipKind { VIDEO, IMAGE, AUDIO }

/** One piece of media on the timeline. Times are milliseconds. */
data class EditorClip(
    val id: Long,
    /** The file, as [com.mediaviewer.platform.PlatformUri.toString]. */
    val source: String,
    val kind: ClipKind,
    val label: String,
    /** How long the file itself is. Images use [IMAGE_MS]. */
    val sourceMs: Long,
    /** Where in the file this clip starts. */
    val inMs: Long,
    /** Where in the file this clip ends (exclusive of nothing: length is out − in). */
    val outMs: Long,
    /** Where the clip sits on the timeline. */
    val startMs: Long,
    val track: Int,
) {
    val durationMs: Long get() = (outMs - inMs).coerceAtLeast(EditorTimeline.MIN_CLIP_MS)
    val endMs: Long get() = startMs + durationMs
    val visual: Boolean get() = kind == ClipKind.VIDEO || kind == ClipKind.IMAGE
    val audible: Boolean get() = kind == ClipKind.AUDIO || kind == ClipKind.VIDEO

    fun contains(timeMs: Long): Boolean = timeMs >= startMs && timeMs < endMs

    /** Time in the source file that [timeMs] on the timeline maps to. */
    fun sourceAt(timeMs: Long): Long = (inMs + (timeMs - startMs)).coerceIn(inMs, (outMs - 1).coerceAtLeast(inMs))
}

data class EditorTimeline(
    val clips: List<EditorClip> = emptyList(),
    val tracks: Int = 1,
    val nextId: Long = 1L,
) {
    val durationMs: Long get() = clips.maxOfOrNull { it.endMs } ?: 0L
    val hasVisual: Boolean get() = clips.any { it.visual }
    val hasMedia: Boolean get() = clips.isNotEmpty()

    fun clip(id: Long?): EditorClip? = id?.let { clips.firstOrNull { c -> c.id == it } }

    fun onTrack(track: Int): List<EditorClip> = clips.filter { it.track == track }.sortedBy { it.startMs }

    /** The picture to show at [timeMs]: the topmost visual clip covering it. */
    fun visualAt(timeMs: Long): EditorClip? =
        clips.filter { it.visual && it.contains(timeMs) }.minByOrNull { it.track }

    fun audibleAt(timeMs: Long): List<EditorClip> =
        clips.filter { it.audible && it.contains(timeMs) }

    fun add(
        source: String, kind: ClipKind, label: String, sourceMs: Long, atMs: Long, track: Int = 0,
    ): Pair<EditorTimeline, EditorClip> {
        val length = when (kind) {
            ClipKind.IMAGE -> IMAGE_MS
            else -> sourceMs.coerceAtLeast(MIN_CLIP_MS)
        }
        val t = track.coerceIn(0, (tracks - 1).coerceAtLeast(0))
        val start = place(t, atMs.coerceAtLeast(0L), length, ignore = null)
        val clip = EditorClip(nextId, source, kind, label, length.coerceAtLeast(sourceMs), 0L, length, start, t)
        return copy(clips = clips + clip, nextId = nextId + 1) to clip
    }

    fun delete(id: Long): EditorTimeline = copy(clips = clips.filterNot { it.id == id }).cleaned()

    /** Cuts [id] at [timeMs] into two clips. Unchanged if the playhead isn't inside it. */
    fun split(id: Long, timeMs: Long): EditorTimeline {
        val clip = clip(id) ?: return this
        if (timeMs <= clip.startMs + MIN_CLIP_MS || timeMs >= clip.endMs - MIN_CLIP_MS) return this
        val cut = clip.sourceAt(timeMs)
        val left = clip.copy(outMs = cut)
        val right = clip.copy(id = nextId, inMs = cut, startMs = timeMs)
        return copy(clips = clips.map { if (it.id == id) left else it } + right, nextId = nextId + 1)
    }

    fun trimStart(id: Long, newStartMs: Long): EditorTimeline {
        val clip = clip(id) ?: return this
        val start = newStartMs.coerceIn(clip.startMs - clip.inMs, clip.endMs - MIN_CLIP_MS)
        val delta = start - clip.startMs
        val next = clip.copy(startMs = start, inMs = (clip.inMs + delta).coerceAtLeast(0L))
        return replace(next)
    }

    fun trimEnd(id: Long, newEndMs: Long): EditorTimeline {
        val clip = clip(id) ?: return this
        val maxEnd = clip.startMs + (clip.sourceMs - clip.inMs)
        val end = newEndMs.coerceIn(clip.startMs + MIN_CLIP_MS, maxEnd)
        return replace(clip.copy(outMs = clip.inMs + (end - clip.startMs)))
    }

    /**
     * Moves [id] so it starts at [startMs] on [track]. [track] may be -1 (a new
     * track above) or [tracks] (a new track below). Overlaps on the same track
     * are slid to the nearest free place.
     */
    fun move(id: Long, startMs: Long, track: Int): EditorTimeline {
        val clip = clip(id) ?: return this
        var next = this
        var dest = track
        if (dest < 0) {
            next = next.copy(
                clips = next.clips.map { if (it.id == id) it else it.copy(track = it.track + 1) },
                tracks = next.tracks + 1,
            )
            dest = 0
        } else if (dest >= next.tracks) {
            next = next.copy(tracks = next.tracks + 1)
            dest = next.tracks - 1
        }
        val start = next.place(dest, startMs.coerceAtLeast(0L), clip.durationMs, ignore = id)
        return next.replace(clip.copy(startMs = start, track = dest)).cleaned()
    }

    fun cleaned(): EditorTimeline {
        if (clips.isEmpty()) return copy(tracks = 1)
        val used = clips.map { it.track }
        val min = used.min()
        val max = used.max()
        val shifted = if (min == 0) clips else clips.map { it.copy(track = it.track - min) }
        return copy(clips = shifted, tracks = (max - min + 1).coerceAtLeast(1))
    }

    private fun replace(clip: EditorClip) = copy(clips = clips.map { if (it.id == clip.id) clip else it })

    /** A start on [track] of length [length] as close as it can be to [wanted], missing [ignore]. */
    private fun place(track: Int, wanted: Long, length: Long, ignore: Long?): Long {
        val others = clips.filter { it.track == track && it.id != ignore }.sortedBy { it.startMs }
        var start = wanted
        // Slide right until nothing overlaps, then try left if that pushed it far.
        fun hits(at: Long) = others.any { at < it.endMs && at + length > it.startMs }
        if (!hits(start)) return start
        val after = others.filter { it.endMs > start }.minByOrNull { it.startMs }
        if (after != null) start = after.endMs
        if (!hits(start)) return start
        for (other in others) {
            val left = other.startMs - length
            if (left >= 0 && !hits(left)) return left
            val right = other.endMs
            if (!hits(right)) return right
        }
        return (others.maxOfOrNull { it.endMs } ?: 0L)
    }

    companion object {
        const val MIN_CLIP_MS = 80L
        const val IMAGE_MS = 3_000L
    }
}

enum class ExportFormat(val ext: String, val mime: String, val video: Boolean, val audio: Boolean, val fps: Boolean) {
    MP4("mp4", "video/mp4", video = true, audio = true, fps = true),
    GIF("gif", "image/gif", video = true, audio = false, fps = true),
    MP3("mp3", "audio/mpeg", video = false, audio = true, fps = false),
    WAV("wav", "audio/wav", video = false, audio = true, fps = false),
}

data class ExportSettings(
    val fileName: String = "Stellar",
    val format: ExportFormat = ExportFormat.MP4,
    val fps: Int = 30,
    val videoBitrate: Int = 8_000_000,
    val audioBitrate: Int = 192_000,
    /** GIF / picture size: 0 = original, else the long side in pixels. */
    val longSide: Int = 0,
) {
    val safeName: String
        get() = fileName.trim().ifBlank { "Stellar" }
            .replace('/', '-').replace('\\', '-').replace(':', '-')
            .let { if (it.endsWith(".${format.ext}", ignoreCase = true)) it else "$it.${format.ext}" }
}

fun clipKindOf(mime: String?, name: String): ClipKind {
    val type = mime.orEmpty().lowercase()
    val ext = name.substringAfterLast('.', "").lowercase()
    return when {
        type.startsWith("audio/") || ext in AUDIO_EXT -> ClipKind.AUDIO
        type.startsWith("image/") || ext in IMAGE_EXT -> ClipKind.IMAGE
        else -> ClipKind.VIDEO
    }
}

private val AUDIO_EXT = setOf("mp3", "wav", "ogg", "m4a", "aac", "flac", "opus", "wma")
private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")

data class MediaProbe(
    val kind: ClipKind,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val hasAudio: Boolean,
    val name: String,
)

/** Mixes overlapping clips as 16-bit stereo PCM, and writes a WAV of it. */
object EditorPcm {
    const val RATE = 44_100
    const val CHANNELS = 2

    data class Piece(val startMs: Long, val samples: ShortArray)

    fun mix(pieces: List<Piece>, durationMs: Long): ShortArray {
        val frames = ((durationMs.coerceAtLeast(0L) * RATE) / 1000L).toInt().coerceAtLeast(1)
        val out = IntArray(frames * CHANNELS)
        for (piece in pieces) {
            val offset = ((piece.startMs * RATE) / 1000L).toInt() * CHANNELS
            val n = minOf(piece.samples.size, out.size - offset).coerceAtLeast(0)
            for (i in 0 until n) {
                val at = offset + i
                if (at in out.indices) out[at] += piece.samples[i].toInt()
            }
        }
        return ShortArray(out.size) { i -> out[i].coerceIn(-32768, 32767).toShort() }
    }

    fun wav(pcm: ShortArray, rate: Int = RATE, channels: Int = CHANNELS): ByteArray {
        val dataBytes = pcm.size * 2
        val out = ByteArray(44 + dataBytes)
        fun ascii(at: Int, s: String) { s.forEachIndexed { i, c -> out[at + i] = c.code.toByte() } }
        fun le16(at: Int, v: Int) { out[at] = v.toByte(); out[at + 1] = (v shr 8).toByte() }
        fun le32(at: Int, v: Int) {
            out[at] = v.toByte(); out[at + 1] = (v shr 8).toByte(); out[at + 2] = (v shr 16).toByte(); out[at + 3] = (v shr 24).toByte()
        }
        ascii(0, "RIFF"); le32(4, 36 + dataBytes); ascii(8, "WAVE")
        ascii(12, "fmt "); le32(16, 16); le16(20, 1); le16(22, channels)
        le32(24, rate); le32(28, rate * channels * 2); le16(32, channels * 2); le16(34, 16)
        ascii(36, "data"); le32(40, dataBytes)
        var p = 44
        for (s in pcm) { out[p++] = s.toByte(); out[p++] = (s.toInt() shr 8).toByte() }
        return out
    }

    fun clock(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L)
        val m = total / 60
        val s = total % 60
        val cs = (ms.coerceAtLeast(0L) % 1000L) / 10
        return "$m:${s.toString().padStart(2, '0')}.${cs.toString().padStart(2, '0')}"
    }
}
