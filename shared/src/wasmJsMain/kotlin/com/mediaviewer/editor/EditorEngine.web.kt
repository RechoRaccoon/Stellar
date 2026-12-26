package com.mediaviewer.editor

import com.mediaviewer.platform.JsBytes
import com.mediaviewer.platform.MediaBridge
import com.mediaviewer.platform.PlatformContext
import com.mediaviewer.platform.PlatformUri
import com.mediaviewer.platform.WebBlobs
import com.mediaviewer.platform.WebFiles
import com.mediaviewer.platform.toByteArray
import com.mediaviewer.platform.webPath
import com.mediaviewer.platform.webPathOf
import kotlinx.coroutines.await
import kotlin.js.JsAny
import kotlin.js.Promise

/** Web: the browser's own media elements and canvas, still entirely local. */
actual object EditorEngine {
    actual suspend fun probe(context: PlatformContext, uri: PlatformUri): MediaProbe {
        val name = uri.webPath?.let { WebBlobs.nameOf(it) } ?: uri.toString().substringAfterLast('/')
        val mime = MediaBridge.mimeTypeOf(context, uri)
        val kind = clipKindOf(mime, name)
        if (kind == ClipKind.IMAGE) {
            val bytes = MediaBridge.readBytes(context, uri)
            val size = bytes?.let { MediaBridge.imageSize(it) } ?: (0 to 0)
            return MediaProbe(kind, EditorTimeline.IMAGE_MS, size.first, size.second, false, name)
        }
        val url = playable(uri.toString())
        val meta = probeInBrowser(url, kind == ClipKind.AUDIO).await<JsAny>()
        return MediaProbe(
            kind,
            metaInt(meta, "durationMs").toLong().coerceAtLeast(EditorTimeline.MIN_CLIP_MS),
            metaInt(meta, "w"), metaInt(meta, "h"),
            kind != ClipKind.IMAGE, name
        )
    }

    actual suspend fun export(
        context: PlatformContext, timeline: EditorTimeline, settings: ExportSettings, onProgress: (Float) -> Unit,
    ): String {
        if (!timeline.hasMedia) error("Add something to the timeline first")
        onProgress(0.05f)
        val path = "/tmp/editor-export-${settings.format.ext}"
        val bytes = when (settings.format) {
            ExportFormat.WAV -> EditorPcm.wav(mixInBrowser(timeline))
            ExportFormat.MP3 -> EditorPcm.wav(mixInBrowser(timeline)) // browsers rarely encode MP3; WAV is the local fallback bytes, named by the saver
            ExportFormat.GIF -> exportGif(timeline, settings, onProgress)
            ExportFormat.MP4 -> exportMp4(timeline, settings, onProgress)
        }
        WebFiles.write(path, bytes)
        onProgress(1f)
        return path
    }

    actual fun readExport(path: String): ByteArray = WebFiles.read(path) ?: ByteArray(0)

    actual fun playable(source: String): String = webPathOf(source)?.let { WebBlobs.objectUrl(it) } ?: source

    private suspend fun mixInBrowser(timeline: EditorTimeline): ShortArray {
        val pieces = ArrayList<EditorPcm.Piece>()
        for (clip in timeline.clips.filter { it.audible }) {
            val url = playable(clip.source)
            val raw = runCatching { decodePcm(url, clip.inMs / 1000.0, clip.outMs / 1000.0).await<JsBytes>().toByteArray() }.getOrNull() ?: continue
            val samples = ShortArray(raw.size / 2) { i ->
                ((raw[i * 2].toInt() and 0xFF) or (raw[i * 2 + 1].toInt() shl 8)).toShort()
            }
            pieces += EditorPcm.Piece(clip.startMs, samples)
        }
        return EditorPcm.mix(pieces, timeline.durationMs.coerceAtLeast(1L))
    }

    private suspend fun exportGif(timeline: EditorTimeline, settings: ExportSettings, onProgress: (Float) -> Unit): ByteArray {
        val clip = timeline.visualAt(0L) ?: timeline.clips.first { it.visual }
        val url = playable(clip.source)
        val fps = settings.fps.coerceIn(1, 30)
        val side = settings.longSide.takeIf { it > 0 } ?: 480
        val raw = videoFramesInBrowser(url, side, fps, clip.durationMs / 1000.0).await<JsBytes>().toByteArray()
        fun int(at: Int) = (raw[at].toInt() and 0xFF) or ((raw[at + 1].toInt() and 0xFF) shl 8) or
            ((raw[at + 2].toInt() and 0xFF) shl 16) or ((raw[at + 3].toInt() and 0xFF) shl 24)
        if (raw.size < 12) error("Couldn't read the video")
        val w = int(0); val h = int(4); val count = int(8)
        val gif = EditorGif(w, h)
        val delay = 1000 / fps
        for (f in 0 until count) {
            val px = IntArray(w * h) { i ->
                val o = 12 + f * w * h * 4 + i * 4
                (0xFF shl 24) or ((raw[o].toInt() and 0xFF) shl 16) or ((raw[o + 1].toInt() and 0xFF) shl 8) or (raw[o + 2].toInt() and 0xFF)
            }
            gif.frame(px, delay)
            onProgress((f + 1).toFloat() / count.coerceAtLeast(1) * 0.95f)
        }
        return gif.finish()
    }

    private suspend fun exportMp4(timeline: EditorTimeline, settings: ExportSettings, onProgress: (Float) -> Unit): ByteArray {
        val visual = timeline.clips.firstOrNull { it.visual }
        val url = visual?.let { playable(it.source) }
        onProgress(0.2f)
        val recorded = recordTimeline(url, timeline.durationMs / 1000.0, settings.fps, visual?.kind == ClipKind.IMAGE).await<JsBytes>()
        onProgress(0.9f)
        return recorded.toByteArray()
    }
}

private fun metaInt(o: JsAny, key: String): Int = js("o[key] | 0")

private fun probeInBrowser(url: String, audio: Boolean): Promise<JsAny> = js("""new Promise((resolve, reject) => {
    const el = document.createElement(audio ? 'audio' : 'video');
    el.preload = 'metadata';
    el.onloadedmetadata = () => resolve({
        durationMs: Math.round((isFinite(el.duration) ? el.duration : 0) * 1000),
        w: el.videoWidth || 0, h: el.videoHeight || 0
    });
    el.onerror = () => reject(new Error("Couldn't read that file"));
    el.src = url;
})""")

private fun decodePcm(url: String, start: Double, end: Double): Promise<JsBytes> = js("""new Promise(async (resolve, reject) => {
    try {
        const ctx = new (window.AudioContext || window.webkitAudioContext)({ sampleRate: 44100 });
        const buf = await (await fetch(url)).arrayBuffer();
        const audio = await ctx.decodeAudioData(buf.slice(0));
        const from = Math.max(0, Math.floor(start * 44100));
        const to = Math.min(audio.length, Math.floor(end * 44100));
        const frames = Math.max(1, to - from);
        const out = new Int16Array(frames * 2);
        const left = audio.getChannelData(0);
        const right = audio.numberOfChannels > 1 ? audio.getChannelData(1) : left;
        for (let i = 0; i < frames; i++) {
            const l = left[from + i] || 0, r = right[from + i] || 0;
            out[i * 2] = Math.max(-32768, Math.min(32767, (l * 32767) | 0));
            out[i * 2 + 1] = Math.max(-32768, Math.min(32767, (r * 32767) | 0));
        }
        resolve(new Uint8Array(out.buffer));
        ctx.close();
    } catch (e) { reject(e); }
})""")

private fun videoFramesInBrowser(url: String, maxSide: Int, fps: Int, maxSeconds: Double): Promise<JsBytes> = js("""new Promise((resolve, reject) => {
    const v = document.createElement('video');
    v.muted = true; v.playsInline = true; v.preload = 'auto'; v.src = url;
    v.onerror = () => reject(new Error("Couldn't read the video"));
    v.onloadeddata = async () => {
        try {
            const vw = v.videoWidth || 480, vh = v.videoHeight || 480;
            const s = Math.min(1, maxSide / Math.max(vw, vh));
            const w = Math.max(1, Math.round(vw * s)), h = Math.max(1, Math.round(vh * s));
            const c = document.createElement('canvas'); c.width = w; c.height = h;
            const g = c.getContext('2d', { willReadFrequently: true });
            const end = Math.min(isFinite(v.duration) ? v.duration : 0, maxSeconds);
            const step = 1 / fps;
            const frames = [];
            for (let t = 0; t < end || frames.length === 0; t += step) {
                await new Promise((ok) => { v.onseeked = ok; v.currentTime = Math.min(t, Math.max(0, end - 0.001)); });
                g.drawImage(v, 0, 0, w, h);
                frames.push(g.getImageData(0, 0, w, h).data);
                if (t > 30) break;
            }
            const out = new Uint8Array(12 + frames.length * w * h * 4);
            const view = new DataView(out.buffer);
            view.setInt32(0, w, true); view.setInt32(4, h, true); view.setInt32(8, frames.length, true);
            frames.forEach((d, i) => out.set(d, 12 + i * w * h * 4));
            resolve(out);
        } catch (e) { reject(e); }
    };
})""")

private fun recordTimeline(url: String?, seconds: Double, fps: Int, image: Boolean): Promise<JsBytes> = js("""new Promise(async (resolve, reject) => {
    try {
        const c = document.createElement('canvas');
        c.width = 1280; c.height = 720;
        const g = c.getContext('2d');
        const stream = c.captureStream(fps || 30);
        const mime = MediaRecorder.isTypeSupported('video/mp4') ? 'video/mp4' : (MediaRecorder.isTypeSupported('video/webm;codecs=vp9') ? 'video/webm;codecs=vp9' : 'video/webm');
        const rec = new MediaRecorder(stream, { mimeType: mime });
        const chunks = [];
        rec.ondataavailable = (e) => { if (e.data && e.data.size) chunks.push(e.data); };
        rec.onstop = async () => {
            const blob = new Blob(chunks, { type: mime });
            resolve(new Uint8Array(await blob.arrayBuffer()));
        };
        rec.start();
        if (url && !image) {
            const v = document.createElement('video');
            v.muted = false; v.playsInline = true; v.src = url;
            await v.play().catch(() => {});
            const draw = () => { g.drawImage(v, 0, 0, c.width, c.height); if (!v.ended) requestAnimationFrame(draw); };
            draw();
            await new Promise((ok) => { v.onended = ok; setTimeout(ok, Math.max(500, seconds * 1000 + 200)); });
            v.pause();
        } else if (url && image) {
            const img = new Image();
            await new Promise((ok, bad) => { img.onload = ok; img.onerror = bad; img.src = url; });
            const until = Date.now() + Math.max(500, seconds * 1000);
            while (Date.now() < until) { g.drawImage(img, 0, 0, c.width, c.height); await new Promise((ok) => setTimeout(ok, 1000 / (fps || 30))); }
        } else {
            g.fillStyle = '#000'; g.fillRect(0, 0, c.width, c.height);
            await new Promise((ok) => setTimeout(ok, Math.max(500, seconds * 1000)));
        }
        rec.stop();
    } catch (e) { reject(e); }
})""")
