package com.mediaviewer.util

import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * An animated WebP's frames, for a banner or profile icon made of one (see
 * GifPick): they become a video the same way a GIF's do (GifVideo).
 *
 * Only the container is read here (RIFF: VP8X, ANIM, ANMF). Each frame's
 * picture is made into a WebP of its own and decoded by the platform's own
 * decoder, then laid on the canvas as the frame says (where, blended or not,
 * cleared after or not).
 */
object WebpAnimation {
    private class Chunk(val tag: String, val start: Int, val size: Int)

    private fun u24(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8) or ((b[i + 2].toInt() and 0xFF) shl 16)
    private fun u32(b: ByteArray, i: Int) = u24(b, i) or ((b[i + 3].toInt() and 0xFF) shl 24)
    private fun tag(b: ByteArray, i: Int) = b.decodeToString(i, i + 4)

    fun isWebp(b: ByteArray) = b.size >= 16 && tag(b, 0) == "RIFF" && tag(b, 8) == "WEBP"

    /** The chunks between [from] and [to] (each padded to an even size). */
    private fun chunks(b: ByteArray, from: Int, to: Int): List<Chunk> {
        val out = ArrayList<Chunk>()
        var p = from
        while (p + 8 <= to) {
            val size = u32(b, p + 4)
            if (size < 0 || p + 8 + size > to) break
            out += Chunk(tag(b, p), p + 8, size)
            p += 8 + size + (size and 1)
        }
        return out
    }

    private fun top(b: ByteArray) = if (isWebp(b)) chunks(b, 12, minOf(b.size, 8 + u32(b, 4).coerceAtLeast(0))) else emptyList()

    /** Whether it moves: animated (VP8X says so) with more than one frame. */
    fun isAnimated(b: ByteArray): Boolean {
        val all = top(b)
        val x = all.firstOrNull { it.tag == "VP8X" } ?: return false
        return (b[x.start].toInt() and 0x02) != 0 && all.count { it.tag == "ANMF" } > 1
    }

    /** The canvas's width and height; 0 to 0 if it can't be read. */
    fun size(b: ByteArray): Pair<Int, Int> {
        val x = top(b).firstOrNull { it.tag == "VP8X" && it.size >= 10 } ?: return 0 to 0
        return (u24(b, x.start + 4) + 1) to (u24(b, x.start + 7) + 1)
    }

    /** A still WebP of one frame's picture ([parts]: its ALPH and VP8, or VP8L). */
    private fun still(b: ByteArray, parts: List<Chunk>, w: Int, h: Int): ByteArray {
        val alpha = parts.firstOrNull { it.tag == "ALPH" }
        val image = parts.first { it.tag == "VP8 " || it.tag == "VP8L" }
        val body = ArrayList<ByteArray>()
        fun chunk(tag: String, data: ByteArray) {
            val head = ByteArray(8)
            tag.encodeToByteArray().copyInto(head)
            val n = data.size
            head[4] = n.toByte(); head[5] = (n shr 8).toByte(); head[6] = (n shr 16).toByte(); head[7] = (n shr 24).toByte()
            body += head; body += data
            if (n and 1 == 1) body += ByteArray(1)
        }
        if (alpha != null && image.tag == "VP8 ") {
            val x = ByteArray(10)
            x[0] = 0x10 // has alpha
            val w1 = w - 1; val h1 = h - 1
            x[4] = w1.toByte(); x[5] = (w1 shr 8).toByte(); x[6] = (w1 shr 16).toByte()
            x[7] = h1.toByte(); x[8] = (h1 shr 8).toByte(); x[9] = (h1 shr 16).toByte()
            chunk("VP8X", x)
            chunk("ALPH", b.copyOfRange(alpha.start, alpha.start + alpha.size))
        }
        chunk(image.tag, b.copyOfRange(image.start, image.start + image.size))
        val size = 4 + body.sumOf { it.size }
        val out = ByteArray(8 + size)
        "RIFF".encodeToByteArray().copyInto(out)
        out[4] = size.toByte(); out[5] = (size shr 8).toByte(); out[6] = (size shr 16).toByte(); out[7] = (size shr 24).toByte()
        "WEBP".encodeToByteArray().copyInto(out, 8)
        var p = 12
        body.forEach { it.copyInto(out, p); p += it.size }
        return out
    }

    /**
     * Calls [onFrame] with the whole canvas (ARGB, reused between calls) after
     * each frame, and how long that frame shows, as GifDecoder.decode does.
     * Throws when it can't be read.
     */
    fun decode(b: ByteArray, background: Int = 0xFF000000.toInt(), onFrame: (canvas: IntArray, width: Int, height: Int, delayMs: Long) -> Unit) {
        val (cw, ch) = size(b)
        if (cw <= 0 || ch <= 0) error("This WebP can't be read")
        val canvas = IntArray(cw * ch) { background }
        val frames = top(b).filter { it.tag == "ANMF" && it.size >= 16 }
        if (frames.isEmpty()) error("This WebP can't be read")
        for (f in frames) {
            val s = f.start
            val fx = u24(b, s) * 2; val fy = u24(b, s + 3) * 2
            val fw = u24(b, s + 6) + 1; val fh = u24(b, s + 9) + 1
            // (As browsers do, a frame of 0 or 10ms or less shows for 100ms.)
            val delay = u24(b, s + 12).toLong().let { if (it <= 10L) 100L else it }
            val flags = b[s + 15].toInt()
            val blend = flags and 0x02 == 0
            val dispose = flags and 0x01 != 0
            val parts = chunks(b, s + 16, s + f.size)
            if (parts.none { it.tag == "VP8 " || it.tag == "VP8L" }) continue
            val picture = still(b, parts, fw, fh).decodeToImageBitmap()
            val pw = minOf(picture.width, fw); val ph = minOf(picture.height, fh)
            val pixels = IntArray(picture.width * picture.height)
            picture.readPixels(pixels)
            for (y in 0 until ph) {
                val cy = fy + y
                if (cy >= ch) break
                for (x in 0 until pw) {
                    val cx = fx + x
                    if (cx >= cw) break
                    val src = pixels[y * picture.width + x]
                    val i = cy * cw + cx
                    canvas[i] = if (!blend) src else over(src, canvas[i])
                }
            }
            onFrame(canvas, cw, ch, delay)
            if (dispose) for (y in fy until minOf(fy + fh, ch)) for (x in fx until minOf(fx + fw, cw)) canvas[y * cw + x] = background
        }
    }

    /** [src] over [dst], both ARGB. */
    private fun over(src: Int, dst: Int): Int {
        val a = (src ushr 24) and 0xFF
        if (a == 255) return src
        if (a == 0) return dst
        val da = (dst ushr 24) and 0xFF
        val outA = a + da * (255 - a) / 255
        if (outA == 0) return 0
        fun ch(shift: Int): Int {
            val s = (src ushr shift) and 0xFF; val d = (dst ushr shift) and 0xFF
            return (s * a + d * da * (255 - a) / 255) / outA
        }
        return (outA shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
