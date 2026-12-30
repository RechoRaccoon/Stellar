package com.mediaviewer.editor

import com.mediaviewer.platform.IosPaths
import com.mediaviewer.platform.IosUri
import com.mediaviewer.platform.IosVideoFrames
import com.mediaviewer.platform.MediaBridge
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.platform.currentTimeMillis
import com.mediaviewer.platform.readLocalFile
import com.mediaviewer.platform.writeLocalFile
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.AVFoundation.AVAssetExportPresetHighestQuality
import platform.AVFoundation.AVAssetExportSession
import platform.AVFoundation.AVAssetExportSessionStatusCompleted
import platform.AVFoundation.AVAssetTrack
import platform.AVFoundation.AVFileTypeAppleM4A
import platform.AVFoundation.AVFileTypeMPEG4
import platform.AVFoundation.AVMediaTypeAudio
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVMutableComposition
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.addMutableTrackWithMediaType
import platform.AVFoundation.duration
import platform.AVFoundation.naturalSize
import platform.AVFoundation.tracksWithMediaType
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.CMTimeRangeMake
import platform.CoreMedia.kCMPersistentTrackID_Invalid
import platform.Foundation.NSURL
import kotlin.coroutines.resume

/** iOS: AVFoundation reads and writes, on the device. */
@OptIn(ExperimentalForeignApi::class)
actual object EditorEngine {
    actual suspend fun probe(context: PlatformContext, uri: PlatformUri): MediaProbe = withContext(Dispatchers.IO) {
        val path = MediaBridge.pathOf(uri)
        val name = path.substringAfterLast('/')
        val kind = clipKindOf(MediaBridge.mimeTypeOf(context, uri), name)
        if (kind == ClipKind.IMAGE) {
            val bytes = readLocalFile(path)
            val size = bytes?.let { MediaBridge.imageSize(it) } ?: (0 to 0)
            return@withContext MediaProbe(kind, EditorTimeline.IMAGE_MS, size.first, size.second, false, name)
        }
        val asset = AVURLAsset.URLAssetWithURL(NSURL.fileURLWithPath(path), null)
        val seconds = CMTimeGetSeconds(asset.duration).takeIf { it.isFinite() && it > 0 } ?: 0.0
        val track = asset.tracksWithMediaType(AVMediaTypeVideo ?: "vide").firstOrNull() as? AVAssetTrack
        val (w, h) = track?.naturalSize?.useContents { width.toInt() to height.toInt() } ?: (0 to 0)
        val audio = asset.tracksWithMediaType(AVMediaTypeAudio ?: "soun").isNotEmpty() || kind == ClipKind.AUDIO
        MediaProbe(kind, (seconds * 1000).toLong().coerceAtLeast(EditorTimeline.MIN_CLIP_MS), w, h, audio, name)
    }

    actual suspend fun export(
        context: PlatformContext, timeline: EditorTimeline, settings: ExportSettings, onProgress: (Float) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        if (!timeline.hasMedia) error("Add something to the timeline first")
        val out = IosPaths.cacheDir() + "/editor-${currentTimeMillis()}.${settings.format.ext}"
        when (settings.format) {
            ExportFormat.WAV -> writeLocalFile(out, EditorPcm.wav(silence(timeline.durationMs)))
            ExportFormat.MP3 -> exportComposition(timeline, out, AVFileTypeAppleM4A, onProgress)
            ExportFormat.GIF -> writeGif(timeline, settings, out, onProgress)
            ExportFormat.MP4 -> exportComposition(timeline, out, AVFileTypeMPEG4, onProgress)
        }
        onProgress(1f)
        out
    }

    actual fun readExport(path: String): ByteArray = readLocalFile(path) ?: ByteArray(0)

    actual fun playable(source: String): String = source

    private suspend fun exportComposition(timeline: EditorTimeline, out: String, fileType: String?, onProgress: (Float) -> Unit) {
        val composition = AVMutableComposition.composition()
        val videoTrack = composition.addMutableTrackWithMediaType(AVMediaTypeVideo ?: "vide", kCMPersistentTrackID_Invalid)
        val audioTrack = composition.addMutableTrackWithMediaType(AVMediaTypeAudio ?: "soun", kCMPersistentTrackID_Invalid)
        for (clip in timeline.clips.sortedWith(compareBy({ it.track }, { it.startMs }))) {
            val path = MediaBridge.pathOf(IosUri(clip.source))
            val asset = AVURLAsset.URLAssetWithURL(NSURL.fileURLWithPath(path), null)
            val range = CMTimeRangeMake(CMTimeMake(clip.inMs, 1000), CMTimeMake(clip.durationMs, 1000))
            val at = CMTimeMake(clip.startMs, 1000)
            if (clip.kind == ClipKind.VIDEO) {
                (asset.tracksWithMediaType(AVMediaTypeVideo ?: "vide").firstOrNull() as? AVAssetTrack)?.let {
                    videoTrack?.insertTimeRange(range, ofTrack = it, atTime = at, error = null)
                }
            }
            if (clip.audible) {
                (asset.tracksWithMediaType(AVMediaTypeAudio ?: "soun").firstOrNull() as? AVAssetTrack)?.let {
                    audioTrack?.insertTimeRange(range, ofTrack = it, atTime = at, error = null)
                }
            }
        }
        onProgress(0.25f)
        val export = AVAssetExportSession(asset = composition, presetName = AVAssetExportPresetHighestQuality)
        export.outputURL = NSURL.fileURLWithPath(out)
        export.outputFileType = fileType
        val ok = suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { export.cancelExport() }
            export.exportAsynchronouslyWithCompletionHandler {
                if (cont.isActive) cont.resume(export.status == AVAssetExportSessionStatusCompleted)
            }
        }
        if (!ok) error("Couldn't export")
        onProgress(0.95f)
    }

    private suspend fun writeGif(timeline: EditorTimeline, settings: ExportSettings, out: String, onProgress: (Float) -> Unit) {
        val clip = timeline.clips.firstOrNull { it.visual } ?: error("Add a picture or video to export a GIF")
        val path = MediaBridge.pathOf(IosUri(clip.source))
        val frames = if (clip.kind == ClipKind.VIDEO) {
            IosVideoFrames.read(path, settings.longSide.takeIf { it > 0 } ?: 480, settings.fps.coerceIn(1, 30), clip.durationMs / 1000.0)
        } else {
            val bytes = readLocalFile(path) ?: error("Couldn't read the picture")
            val (w0, h0) = MediaBridge.imageSize(bytes)
            val (w, h) = editorFit(w0.coerceAtLeast(2), h0.coerceAtLeast(2), settings.longSide.takeIf { it > 0 } ?: 480, even = false)
            com.mediaviewer.platform.VideoFrames(w, h, listOf(IntArray(w * h) { 0xFF000000.toInt() }), 1000 / settings.fps.coerceAtLeast(1))
        }
        val gif = EditorGif(frames.width, frames.height)
        frames.frames.forEachIndexed { i, px ->
            gif.frame(px, frames.frameMs)
            onProgress((i + 1).toFloat() / frames.frames.size.coerceAtLeast(1) * 0.95f)
        }
        writeLocalFile(out, gif.finish())
    }

    private fun silence(durationMs: Long): ShortArray {
        val frames = ((durationMs.coerceAtLeast(1L) * EditorPcm.RATE) / 1000L).toInt().coerceAtLeast(1)
        return ShortArray(frames * 2)
    }
}
