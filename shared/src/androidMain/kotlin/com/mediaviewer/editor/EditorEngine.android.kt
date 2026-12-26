package com.mediaviewer.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import com.mediaviewer.platform.MediaBridge
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.PlatformUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/** Android: MediaMetadataRetriever / MediaExtractor to read, MediaCodec +
 *  MediaMuxer to write. Everything stays in the app cache until saved. */
actual object EditorEngine {
    actual suspend fun probe(context: PlatformContext, uri: PlatformUri): MediaProbe = withContext(Dispatchers.IO) {
        val mime = MediaBridge.mimeTypeOf(context, uri)
        val name = uri.lastPathSegment?.substringAfterLast('/') ?: "Media"
        val kind = clipKindOf(mime, name)
        if (kind == ClipKind.IMAGE) {
            val bytes = MediaBridge.readBytes(context, uri)
            val size = bytes?.let { MediaBridge.imageSize(it) } ?: (0 to 0)
            return@withContext MediaProbe(kind, EditorTimeline.IMAGE_MS, size.first, size.second, false, name)
        }
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val (dw, dh) = if (rot == 90 || rot == 270) h to w else w to h
            val audio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes" || kind == ClipKind.AUDIO
            MediaProbe(kind, dur.coerceAtLeast(EditorTimeline.MIN_CLIP_MS), dw, dh, audio, name)
        } finally {
            runCatching { r.release() }
        }
    }

    actual suspend fun export(
        context: PlatformContext, timeline: EditorTimeline, settings: ExportSettings, onProgress: (Float) -> Unit,
    ): String = withContext(Dispatchers.Default) {
        if (!timeline.hasMedia) error("Add something to the timeline first")
        val dir = File(context.cacheDir, "editor").apply { mkdirs() }
        val out = File(dir, "export-${System.currentTimeMillis()}.${settings.format.ext}")
        when (settings.format) {
            ExportFormat.WAV -> out.writeBytes(EditorPcm.wav(mixAudio(context, timeline)))
            ExportFormat.MP3 -> encodeMp3(context, mixAudio(context, timeline), settings.audioBitrate, out)
            ExportFormat.GIF -> writeGif(context, timeline, settings, out, onProgress)
            ExportFormat.MP4 -> writeMp4(context, timeline, settings, out, onProgress)
        }
        onProgress(1f)
        out.absolutePath
    }

    actual fun readExport(path: String): ByteArray = File(path).readBytes()

    actual fun playable(source: String): String = source

    private fun canvasSize(context: PlatformContext, timeline: EditorTimeline, longSide: Int): Pair<Int, Int> {
        var w = 1280; var h = 720
        timeline.clips.firstOrNull { it.visual }?.let { clip ->
            val uri = Uri.parse(clip.source)
            if (clip.kind == ClipKind.IMAGE) {
                MediaBridge.readBytes(context, uri)?.let { MediaBridge.imageSize(it) }?.let { if (it.first > 0) { w = it.first; h = it.second } }
            } else {
                val d = MediaBridge.videoDimensions(context, uri)
                if (d.first > 0) { w = d.first; h = d.second }
            }
        }
        return editorFit(w, h, longSide, even = true)
    }

    private fun frameAt(context: PlatformContext, timeline: EditorTimeline, timeMs: Long, w: Int, h: Int, retrievers: HashMap<String, MediaMetadataRetriever>, images: HashMap<String, Bitmap>): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        timeline.clips.filter { it.visual && it.contains(timeMs) }.sortedByDescending { it.track }.forEach { clip ->
            val src = when (clip.kind) {
                ClipKind.IMAGE -> images.getOrPut(clip.source) {
                    val bytes = MediaBridge.readBytes(context, Uri.parse(clip.source)) ?: return@getOrPut Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
                }
                else -> {
                    val r = retrievers.getOrPut(clip.source) { MediaMetadataRetriever().also { it.setDataSource(context, Uri.parse(clip.source)) } }
                    r.getFrameAtTime(clip.sourceAt(timeMs) * 1000, MediaMetadataRetriever.OPTION_CLOSEST) 
                }
            } ?: return@forEach
            val scale = minOf(w.toFloat() / src.width, h.toFloat() / src.height)
            val dw = (src.width * scale).toInt(); val dh = (src.height * scale).toInt()
            val left = (w - dw) / 2; val top = (h - dh) / 2
            canvas.drawBitmap(src, null, Rect(left, top, left + dw, top + dh), paint)
        }
        return bmp
    }

    private fun writeGif(context: PlatformContext, timeline: EditorTimeline, settings: ExportSettings, out: File, onProgress: (Float) -> Unit) {
        val (w, h) = canvasSize(context, timeline, settings.longSide.takeIf { it > 0 } ?: 480)
        val gif = EditorGif(w, h)
        val retrievers = HashMap<String, MediaMetadataRetriever>()
        val images = HashMap<String, Bitmap>()
        val fps = settings.fps.coerceIn(1, 50)
        val step = 1000L / fps
        val duration = timeline.durationMs.coerceAtLeast(step)
        var t = 0L
        try {
            while (t < duration) {
                val bmp = frameAt(context, timeline, t, w, h, retrievers, images)
                val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h); bmp.recycle()
                gif.frame(px, step.toInt())
                t += step
                onProgress((t.toFloat() / duration).coerceIn(0f, 0.99f))
            }
            out.writeBytes(gif.finish())
        } finally {
            retrievers.values.forEach { runCatching { it.release() } }
            images.values.forEach { it.recycle() }
        }
    }

    private fun writeMp4(context: PlatformContext, timeline: EditorTimeline, settings: ExportSettings, out: File, onProgress: (Float) -> Unit) {
        val (w, h) = canvasSize(context, timeline, 0)
        val fps = settings.fps.coerceIn(1, 120)
        val duration = timeline.durationMs.coerceAtLeast(1000L / fps)
        val pcm = mixAudio(context, timeline, duration)
        val videoMime = MediaFormat.MIMETYPE_VIDEO_AVC
        val encoder = MediaCodec.createEncoderByType(videoMime)
        val format = MediaFormat.createVideoFormat(videoMime, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, settings.videoBitrate.coerceIn(500_000, 40_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        val retrievers = HashMap<String, MediaMetadataRetriever>()
        val images = HashMap<String, Bitmap>()
        val stepUs = 1_000_000L / fps
        var frame = 0
        val frames = ((duration * fps) / 1000L).toInt().coerceAtLeast(1)
        val videoSamples = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()
        var videoFormat: MediaFormat? = null
        try {
            val info = MediaCodec.BufferInfo()
            fun drain(end: Boolean) {
                var idle = 0
                while (true) {
                    val idx = encoder.dequeueOutputBuffer(info, if (end) 10_000 else 0)
                    when {
                        idx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!end) return
                            if (++idle > 200) return
                        }
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> videoFormat = encoder.outputFormat
                        idx >= 0 -> {
                            val buf = encoder.getOutputBuffer(idx)
                            if (buf != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                val bytes = ByteArray(info.size)
                                buf.position(info.offset); buf.get(bytes)
                                val copy = MediaCodec.BufferInfo().apply { set(0, bytes.size, info.presentationTimeUs, info.flags) }
                                videoSamples += bytes to copy
                            }
                            encoder.releaseOutputBuffer(idx, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                    }
                }
            }
            while (frame < frames) {
                val inIx = encoder.dequeueInputBuffer(10_000)
                if (inIx >= 0) {
                    val bmp = frameAt(context, timeline, frame * 1000L / fps, w, h, retrievers, images)
                    val image = encoder.getInputImage(inIx)
                    if (image != null) argbToYuv(bmp, image)
                    bmp.recycle()
                    encoder.queueInputBuffer(inIx, 0, w * h * 3 / 2, frame * stepUs, 0)
                    frame++
                    onProgress(frame.toFloat() / frames * 0.8f)
                }
                drain(false)
            }
            val inIx = encoder.dequeueInputBuffer(50_000)
            if (inIx >= 0) encoder.queueInputBuffer(inIx, 0, 0, frames * stepUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(true)
        } finally {
            runCatching { encoder.stop(); encoder.release() }
            retrievers.values.forEach { runCatching { it.release() } }
            images.values.forEach { it.recycle() }
        }
        val vFormat = videoFormat ?: error("The video encoder produced nothing")
        val (aFormat, audioSamples) = encodeAac(pcm, settings.audioBitrate)
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val vTrack = muxer.addTrack(vFormat)
            val aTrack = muxer.addTrack(aFormat)
            muxer.start()
            for ((bytes, info) in videoSamples) muxer.writeSampleData(vTrack, ByteBuffer.wrap(bytes), info)
            for ((bytes, info) in audioSamples) muxer.writeSampleData(aTrack, ByteBuffer.wrap(bytes), info)
            muxer.stop()
        } finally {
            runCatching { muxer.release() }
        }
        onProgress(0.99f)
    }

    private fun encodeAac(pcm: ShortArray, bitrate: Int): Pair<MediaFormat, List<Pair<ByteArray, MediaCodec.BufferInfo>>> {
        val mime = MediaFormat.MIMETYPE_AUDIO_AAC
        val format = MediaFormat.createAudioFormat(mime, EditorPcm.RATE, EditorPcm.CHANNELS).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate.coerceIn(64_000, 320_000))
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val codec = MediaCodec.createEncoderByType(mime)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val input = ByteArray(pcm.size * 2)
        var p = 0
        for (s in pcm) { input[p++] = s.toByte(); input[p++] = (s.toInt() shr 8).toByte() }
        val samples = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()
        var outFormat: MediaFormat? = null
        val info = MediaCodec.BufferInfo()
        var offset = 0
        var eos = false
        var pts = 0L
        try {
            while (true) {
                if (!eos) {
                    val ix = codec.dequeueInputBuffer(10_000)
                    if (ix >= 0) {
                        val buf = codec.getInputBuffer(ix)!!
                        buf.clear()
                        val n = minOf(buf.remaining(), input.size - offset)
                        if (n > 0) buf.put(input, offset, n)
                        offset += n
                        val flags = if (offset >= input.size) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                        codec.queueInputBuffer(ix, 0, n.coerceAtLeast(0), pts, flags)
                        pts += (n / (2 * EditorPcm.CHANNELS)) * 1_000_000L / EditorPcm.RATE
                        if (flags != 0) eos = true
                    }
                }
                val ox = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    ox == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outFormat = codec.outputFormat
                    ox >= 0 -> {
                        val buf = codec.getOutputBuffer(ox)
                        if (buf != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val bytes = ByteArray(info.size)
                            buf.position(info.offset); buf.get(bytes)
                            val copy = MediaCodec.BufferInfo().apply { set(0, bytes.size, info.presentationTimeUs, info.flags) }
                            samples += bytes to copy
                        }
                        codec.releaseOutputBuffer(ox, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } finally {
            runCatching { codec.stop(); codec.release() }
        }
        return (outFormat ?: format) to samples
    }

    private fun encodeMp3(context: PlatformContext, pcm: ShortArray, bitrate: Int, out: File) {
        val mime = "audio/mpeg"
        val encoderName = MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(
            MediaFormat.createAudioFormat(mime, EditorPcm.RATE, EditorPcm.CHANNELS)
        ) ?: error("MP3 isn't available on this device")
        val codec = MediaCodec.createByCodecName(encoderName)
        val format = MediaFormat.createAudioFormat(mime, EditorPcm.RATE, EditorPcm.CHANNELS).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val bytes = java.io.ByteArrayOutputStream()
        val info = MediaCodec.BufferInfo()
        var offset = 0
        val input = ByteArray(pcm.size * 2)
        var p = 0
        for (s in pcm) { input[p++] = s.toByte(); input[p++] = (s.toInt() shr 8).toByte() }
        var eos = false
        while (true) {
            if (!eos) {
                val ix = codec.dequeueInputBuffer(10_000)
                if (ix >= 0) {
                    val buf = codec.getInputBuffer(ix)!!
                    buf.clear()
                    val n = minOf(buf.remaining(), input.size - offset)
                    if (n > 0) buf.put(input, offset, n)
                    offset += n
                    val flags = if (offset >= input.size) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                    codec.queueInputBuffer(ix, 0, n.coerceAtLeast(0), 0, flags)
                    if (flags != 0) eos = true
                }
            }
            val ox = codec.dequeueOutputBuffer(info, 10_000)
            if (ox >= 0) {
                val buf = codec.getOutputBuffer(ox)
                if (buf != null && info.size > 0) {
                    val chunk = ByteArray(info.size)
                    buf.position(info.offset); buf.get(chunk)
                    bytes.write(chunk)
                }
                codec.releaseOutputBuffer(ox, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        codec.stop(); codec.release()
        out.writeBytes(bytes.toByteArray())
    }

    private fun mixAudio(context: PlatformContext, timeline: EditorTimeline, durationMs: Long = timeline.durationMs): ShortArray {
        val pieces = timeline.clips.filter { it.audible }.mapNotNull { clip ->
            val pcm = decodePcm(context, Uri.parse(clip.source), clip.inMs, clip.outMs) ?: return@mapNotNull null
            EditorPcm.Piece(clip.startMs, pcm)
        }
        return EditorPcm.mix(pieces, durationMs.coerceAtLeast(1L))
    }

    private fun decodePcm(context: PlatformContext, uri: Uri, inMs: Long, outMs: Long): ShortArray? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            extractor.seekTo(inMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            val samples = ArrayList<Short>()
            var inEos = false
            var outEos = false
            val srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val srcCh = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            while (!outEos) {
                if (!inEos) {
                    val ix = codec.dequeueInputBuffer(5_000)
                    if (ix >= 0) {
                        val buf = codec.getInputBuffer(ix)!!
                        val n = extractor.readSampleData(buf, 0)
                        val pts = extractor.sampleTime
                        if (n < 0 || pts > outMs * 1000) {
                            codec.queueInputBuffer(ix, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inEos = true
                        } else {
                            codec.queueInputBuffer(ix, 0, n, pts, 0)
                            extractor.advance()
                        }
                    }
                }
                val ox = codec.dequeueOutputBuffer(info, 5_000)
                if (ox >= 0) {
                    val buf = codec.getOutputBuffer(ox)
                    if (buf != null && info.size > 0 && info.presentationTimeUs >= inMs * 1000) {
                        val shorts = ShortArray(info.size / 2)
                        buf.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                        var i = 0
                        while (i < shorts.size) {
                            val l = shorts[i]
                            val r = if (srcCh > 1 && i + 1 < shorts.size) shorts[i + 1] else l
                            samples += l; samples += r
                            i += srcCh
                        }
                    }
                    codec.releaseOutputBuffer(ox, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outEos = true
                }
            }
            codec.stop(); codec.release()
            val raw = samples.toShortArray()
            return if (srcRate == EditorPcm.RATE) raw else resample(raw, srcRate, EditorPcm.RATE)
        } catch (_: Exception) {
            return null
        } finally {
            extractor.release()
        }
    }

    private fun resample(input: ShortArray, from: Int, to: Int): ShortArray {
        if (from <= 0 || input.isEmpty()) return input
        val frames = input.size / 2
        val outFrames = (frames.toLong() * to / from).toInt().coerceAtLeast(1)
        val out = ShortArray(outFrames * 2)
        for (i in 0 until outFrames) {
            val src = (i.toLong() * from / to).toInt().coerceIn(0, frames - 1)
            out[i * 2] = input[src * 2]
            out[i * 2 + 1] = input[src * 2 + 1]
        }
        return out
    }

    private fun argbToYuv(bmp: Bitmap, image: android.media.Image) {
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h)
        val yP = image.planes[0]; val uP = image.planes[1]; val vP = image.planes[2]
        val yBuf = yP.buffer; val uBuf = uP.buffer; val vBuf = vP.buffer
        val yStride = yP.rowStride; val uStride = uP.rowStride; val vStride = vP.rowStride
        val uPix = uP.pixelStride; val vPix = vP.pixelStride
        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = px[y * w + x]
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                val Y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yBuf.put(y * yStride + x, Y.coerceIn(0, 255).toByte())
                if (y % 2 == 0 && x % 2 == 0) {
                    val U = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val V = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    uBuf.put(y / 2 * uStride + x / 2 * uPix, U.coerceIn(0, 255).toByte())
                    vBuf.put(y / 2 * vStride + x / 2 * vPix, V.coerceIn(0, 255).toByte())
                }
            }
        }
    }
}
