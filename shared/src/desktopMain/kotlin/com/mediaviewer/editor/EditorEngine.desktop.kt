package com.mediaviewer.editor

import com.mediaviewer.platform.DesktopFfmpeg
import com.mediaviewer.platform.DesktopImages
import com.mediaviewer.platform.DesktopPaths
import com.mediaviewer.platform.MediaBridge
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.platform.fileOfUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bytedeco.ffmpeg.global.avcodec
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FFmpegFrameRecorder
import org.bytedeco.javacv.Java2DFrameConverter
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import java.awt.image.BufferedImage
import java.io.File
import java.nio.ShortBuffer

/** Desktop: FFmpeg (the same JavaCV build playback uses) reads and writes. */
actual object EditorEngine {
    actual suspend fun probe(context: PlatformContext, uri: PlatformUri): MediaProbe = withContext(Dispatchers.IO) {
        val path = MediaBridge.pathOf(uri)
        val name = File(path).name
        val mime = MediaBridge.mimeTypeOf(context, uri)
        val kind = clipKindOf(mime, name)
        if (kind == ClipKind.IMAGE) {
            val bytes = MediaBridge.readBytes(context, uri)
            val size = bytes?.let { MediaBridge.imageSize(it) } ?: (0 to 0)
            return@withContext MediaProbe(kind, EditorTimeline.IMAGE_MS, size.first, size.second, false, name)
        }
        val p = DesktopFfmpeg.probe(path)
        MediaProbe(
            kind,
            ((p?.durationUs ?: 0L) / 1000L).coerceAtLeast(EditorTimeline.MIN_CLIP_MS),
            p?.width ?: 0, p?.height ?: 0, p?.hasAudio == true || kind == ClipKind.AUDIO, name
        )
    }

    actual suspend fun export(
        context: PlatformContext, timeline: EditorTimeline, settings: ExportSettings, onProgress: (Float) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        if (!timeline.hasMedia) error("Add something to the timeline first")
        val out = File(DesktopPaths.cacheDir, "editor-${System.currentTimeMillis()}.${settings.format.ext}")
        when (settings.format) {
            ExportFormat.WAV -> out.writeBytes(EditorPcm.wav(mixAudio(timeline)))
            ExportFormat.MP3 -> writeAudio(timeline, settings, out, mp3 = true)
            ExportFormat.GIF -> writeGif(timeline, settings, out, onProgress)
            ExportFormat.MP4 -> writeMp4(timeline, settings, out, onProgress)
        }
        onProgress(1f)
        out.absolutePath
    }

    actual fun readExport(path: String): ByteArray = File(path).readBytes()

    actual fun playable(source: String): String = fileOfUri(source)?.absolutePath ?: source

    private fun pathOf(source: String) = fileOfUri(source)?.absolutePath ?: source

    private fun canvasSize(timeline: EditorTimeline, longSide: Int): Pair<Int, Int> {
        var w = 1280; var h = 720
        timeline.clips.firstOrNull { it.visual }?.let { clip ->
            val path = pathOf(clip.source)
            if (clip.kind == ClipKind.IMAGE) {
                DesktopImages.decode(File(path).readBytes())?.let { w = it.width; h = it.height }
            } else DesktopFfmpeg.displaySize(path).let { if (it.first > 0) { w = it.first; h = it.second } }
        }
        return editorFit(w, h, longSide, even = settingsEven(longSide))
    }

    private fun settingsEven(longSide: Int) = true

    private fun frameAt(timeline: EditorTimeline, timeMs: Long, w: Int, h: Int, grabbers: HashMap<String, FFmpegFrameGrabber>, images: HashMap<String, Image>): IntArray {
        val info = ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL)
        val bitmap = Bitmap().apply { allocPixels(info) }
        val canvas = Canvas(bitmap)
        canvas.clear(0xFF000000.toInt())
        timeline.clips.filter { it.visual && it.contains(timeMs) }.sortedByDescending { it.track }.forEach { clip ->
            val image = when (clip.kind) {
                ClipKind.IMAGE -> images.getOrPut(clip.source) {
                    Image.makeFromEncoded(File(pathOf(clip.source)).readBytes())
                }
                else -> {
                    val g = grabbers.getOrPut(clip.source) { FFmpegFrameGrabber(pathOf(clip.source)).also { it.start() } }
                    runCatching { g.setTimestamp(clip.sourceAt(timeMs) * 1000) }
                    val frame = g.grabImage() ?: return@forEach
                    val conv = Java2DFrameConverter()
                    val bi = conv.convert(frame) ?: return@forEach
                    val px = IntArray(bi.width * bi.height)
                    bi.getRGB(0, 0, bi.width, bi.height, px, 0, bi.width)
                    Image.makeRaster(ImageInfo(bi.width, bi.height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), pxToBgra(px), bi.width * 4)
                }
            }
            val scale = minOf(w.toFloat() / image.width, h.toFloat() / image.height)
            val dw = image.width * scale; val dh = image.height * scale
            val left = (w - dw) / 2f; val top = (h - dh) / 2f
            canvas.drawImageRect(image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeXYWH(left, top, dw, dh), SamplingMode.LINEAR, null, true)
        }
        val out = IntArray(w * h)
        val bytes = bitmap.readPixels(info, w * 4, 0, 0) ?: ByteArray(w * h * 4)
        for (i in 0 until w * h) {
            val o = i * 4
            val r = bytes[o].toInt() and 0xFF
            val g = bytes[o + 1].toInt() and 0xFF
            val b = bytes[o + 2].toInt() and 0xFF
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        bitmap.close()
        return out
    }

    private fun pxToBgra(argb: IntArray): ByteArray {
        val out = ByteArray(argb.size * 4)
        for (i in argb.indices) {
            val c = argb[i]
            out[i * 4] = (c and 0xFF).toByte()
            out[i * 4 + 1] = ((c shr 8) and 0xFF).toByte()
            out[i * 4 + 2] = ((c shr 16) and 0xFF).toByte()
            out[i * 4 + 3] = 0xFF.toByte()
        }
        return out
    }

    private fun writeGif(timeline: EditorTimeline, settings: ExportSettings, out: File, onProgress: (Float) -> Unit) {
        val (w, h) = canvasSize(timeline, settings.longSide.takeIf { it > 0 } ?: 480)
        val gif = EditorGif(w, h)
        val grabbers = HashMap<String, FFmpegFrameGrabber>()
        val images = HashMap<String, Image>()
        val fps = settings.fps.coerceIn(1, 50)
        val step = 1000L / fps
        val duration = timeline.durationMs.coerceAtLeast(step)
        try {
            var t = 0L
            while (t < duration) {
                gif.frame(frameAt(timeline, t, w, h, grabbers, images), step.toInt())
                t += step
                onProgress((t.toFloat() / duration).coerceIn(0f, 0.99f))
            }
            out.writeBytes(gif.finish())
        } finally {
            grabbers.values.forEach { runCatching { it.stop(); it.release() } }
            images.values.forEach { it.close() }
        }
    }

    private fun writeMp4(timeline: EditorTimeline, settings: ExportSettings, out: File, onProgress: (Float) -> Unit) {
        val (w, h) = canvasSize(timeline, 0)
        val fps = settings.fps.coerceIn(1, 120)
        val duration = timeline.durationMs.coerceAtLeast(1000L / fps)
        val pcm = mixAudio(timeline, duration)
        val recorder = FFmpegFrameRecorder(out, w, h, 2).apply {
            format = "mp4"
            videoCodec = avcodec.AV_CODEC_ID_H264
            pixelFormat = org.bytedeco.ffmpeg.global.avutil.AV_PIX_FMT_YUV420P
            frameRate = fps.toDouble()
            videoBitrate = settings.videoBitrate
            audioCodec = avcodec.AV_CODEC_ID_AAC
            sampleRate = EditorPcm.RATE
            audioBitrate = settings.audioBitrate
            setVideoOption("preset", "veryfast")
            setOption("movflags", "+faststart")
            start()
        }
        val grabbers = HashMap<String, FFmpegFrameGrabber>()
        val images = HashMap<String, Image>()
        val converter = Java2DFrameConverter()
        try {
            val frames = ((duration * fps) / 1000L).toInt().coerceAtLeast(1)
            val samplesPerFrame = EditorPcm.RATE / fps
            for (i in 0 until frames) {
                val argb = frameAt(timeline, i * 1000L / fps, w, h, grabbers, images)
                val bi = BufferedImage(w, h, BufferedImage.TYPE_3BYTE_BGR)
                bi.setRGB(0, 0, w, h, argb, 0, w)
                recorder.record(converter.convert(bi))
                val start = i * samplesPerFrame * 2
                val end = minOf(pcm.size, start + samplesPerFrame * 2)
                if (start < pcm.size) {
                    val chunk = pcm.copyOfRange(start, end)
                    recorder.recordSamples(EditorPcm.RATE, 2, ShortBuffer.wrap(chunk))
                }
                onProgress((i + 1).toFloat() / frames * 0.99f)
            }
        } finally {
            runCatching { recorder.stop(); recorder.release() }
            grabbers.values.forEach { runCatching { it.stop(); it.release() } }
            images.values.forEach { it.close() }
        }
    }

    private fun writeAudio(timeline: EditorTimeline, settings: ExportSettings, out: File, mp3: Boolean) {
        val pcm = mixAudio(timeline)
        val recorder = FFmpegFrameRecorder(out, 0, 0, 2).apply {
            format = if (mp3) "mp3" else "wav"
            audioCodec = if (mp3) avcodec.AV_CODEC_ID_MP3 else avcodec.AV_CODEC_ID_PCM_S16LE
            sampleRate = EditorPcm.RATE
            audioBitrate = settings.audioBitrate
            start()
        }
        try {
            recorder.recordSamples(EditorPcm.RATE, 2, ShortBuffer.wrap(pcm))
        } finally {
            runCatching { recorder.stop(); recorder.release() }
        }
    }

    private fun mixAudio(timeline: EditorTimeline, durationMs: Long = timeline.durationMs): ShortArray {
        val pieces = timeline.clips.filter { it.audible }.mapNotNull { clip ->
            val pcm = decodePcm(pathOf(clip.source), clip.inMs, clip.outMs) ?: return@mapNotNull null
            EditorPcm.Piece(clip.startMs, pcm)
        }
        return EditorPcm.mix(pieces, durationMs.coerceAtLeast(1L))
    }

    private fun decodePcm(path: String, inMs: Long, outMs: Long): ShortArray? = runCatching {
        val g = FFmpegFrameGrabber(path)
        g.sampleRate = EditorPcm.RATE
        g.audioChannels = 2
        g.start()
        g.setTimestamp(inMs * 1000)
        val samples = ArrayList<Short>()
        try {
            while (true) {
                val f = g.grabSamples() ?: break
                if (f.timestamp / 1000 > outMs) break
                val buf = f.samples?.getOrNull(0) as? ShortBuffer ?: continue
                buf.rewind()
                while (buf.hasRemaining()) samples += buf.get()
            }
        } finally {
            runCatching { g.stop(); g.release() }
        }
        samples.toShortArray()
    }.getOrNull()
}
