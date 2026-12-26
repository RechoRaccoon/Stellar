package com.mediaviewer.vrm

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v3 VRM Cam mic capture: AudioRecord → AAC, with no pitch shifter and no
 * soundboard mix. Those stay in v2's [com.mediaviewer.stream.PitchedAudioRecorder].
 */
class VrmCamMic(private val file: File) {
    private val sampleRate = 44_100
    private val running = AtomicBoolean(false)
    private var record: AudioRecord? = null
    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var muxerStarted = false
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start(): Boolean = try {
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = AudioRecord(
            MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 8192) * 2
        )
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release(); throw IllegalStateException("AudioRecord init failed")
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        c.start()
        muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        r.startRecording()
        record = r; codec = c
        running.set(true)
        thread = Thread({ loop() }, "vrm-cam-mic").also { it.start() }
        true
    } catch (e: Exception) {
        Log.e(TAG, "Couldn't start mic", e)
        release()
        false
    }

    private fun loop() {
        val r = record ?: return
        val c = codec ?: return
        val buf = ShortArray(1024)
        val bytes = ByteArray(2048)
        val info = MediaCodec.BufferInfo()
        var samples = 0L
        try {
            while (running.get()) {
                val n = r.read(buf, 0, buf.size)
                if (n <= 0) { Thread.sleep(5); continue }
                for (i in 0 until n) {
                    val v = buf[i].toInt()
                    bytes[i * 2] = (v and 0xFF).toByte(); bytes[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                }
                queue(c, bytes, n * 2, samples * 1_000_000L / sampleRate, 0)
                samples += n
                drain(c, info, false)
            }
            queue(c, bytes, 0, samples * 1_000_000L / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            drain(c, info, true)
        } catch (e: Exception) {
            Log.e(TAG, "Mic loop failed", e)
        }
    }

    private fun queue(c: MediaCodec, data: ByteArray, len: Int, ptsUs: Long, flags: Int) {
        val index = c.dequeueInputBuffer(20_000)
        if (index < 0) return
        val inBuf = c.getInputBuffer(index) ?: return
        inBuf.clear()
        val l = minOf(len, inBuf.remaining())
        inBuf.put(data, 0, l)
        c.queueInputBuffer(index, 0, l, ptsUs, flags)
    }

    private fun drain(c: MediaCodec, info: MediaCodec.BufferInfo, untilEos: Boolean) {
        val m = muxer ?: return
        var idleSpins = 0
        while (true) {
            val index = c.dequeueOutputBuffer(info, if (untilEos) 10_000 else 0)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted) { track = m.addTrack(c.outputFormat); m.start(); muxerStarted = true }
                continue
            }
            if (index < 0) {
                if (!untilEos || ++idleSpins > 100) return
                continue
            }
            val out = c.getOutputBuffer(index)
            val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
            if (out != null && info.size > 0 && muxerStarted && !isConfig) {
                out.position(info.offset); out.limit(info.offset + info.size)
                m.writeSampleData(track, out, info)
            }
            c.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    fun stop(): Boolean {
        running.set(false)
        runCatching { thread?.join(3000) }
        val ok = muxerStarted
        release()
        return ok && file.length() > 0
    }

    private fun release() {
        runCatching { record?.stop() }; runCatching { record?.release() }; record = null
        runCatching { codec?.stop() }; runCatching { codec?.release() }; codec = null
        if (muxerStarted) runCatching { muxer?.stop() }
        runCatching { muxer?.release() }; muxer = null
    }

    companion object { private const val TAG = "VrmCamMic" }
}
