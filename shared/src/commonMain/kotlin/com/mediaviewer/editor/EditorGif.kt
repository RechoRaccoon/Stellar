package com.mediaviewer.editor

/**
 * A small animated GIF writer for Editor export. Each frame is packed with
 * its own 256-color palette (median cut), which is enough for a shareable
 * GIF without pulling a platform encoder onto every target.
 */
class EditorGif(private val width: Int, private val height: Int) {
    private val out = ArrayList<Byte>(width * height)
    private var started = false

    fun start() {
        if (started) return
        started = true
        writeAscii("GIF89a")
        writeShort(width); writeShort(height)
        out += 0x70.toByte(); out += 0; out += 0 // no global table
        // Netscape loop
        out += 0x21; out += 0xFF.toByte(); out += 11
        writeAscii("NETSCAPE2.0")
        out += 3; out += 1; writeShort(0); out += 0
    }

    /** [argb] is width×height pixels, 0xAARRGGBB. [delayMs] is how long it stays. */
    fun frame(argb: IntArray, delayMs: Int) {
        start()
        val (palette, indexed) = quantize(argb)
        val delayCs = (delayMs / 10).coerceAtLeast(2)
        out += 0x21; out += 0xF9.toByte(); out += 4
        out += 0; writeShort(delayCs); out += 0; out += 0
        out += 0x2C
        writeShort(0); writeShort(0); writeShort(width); writeShort(height)
        out += 0x87.toByte() // local 256-color table
        for (c in palette) {
            out += ((c shr 16) and 0xFF).toByte()
            out += ((c shr 8) and 0xFF).toByte()
            out += (c and 0xFF).toByte()
        }
        out += 8 // LZW min code size
        val compressed = lzw(indexed, 8)
        var i = 0
        while (i < compressed.size) {
            val n = minOf(255, compressed.size - i)
            out += n.toByte()
            for (k in 0 until n) out += compressed[i + k]
            i += n
        }
        out += 0
    }

    fun finish(): ByteArray {
        start()
        out += 0x3B
        return out.toByteArray()
    }

    private fun writeAscii(s: String) { s.forEach { out += it.code.toByte() } }
    private fun writeShort(v: Int) { out += (v and 0xFF).toByte(); out += ((v shr 8) and 0xFF).toByte() }

    private fun quantize(argb: IntArray): Pair<IntArray, ByteArray> {
        val colors = IntArray(argb.size) { argb[it] and 0xFFFFFF }
        val unique = LinkedHashMap<Int, Int>()
        for (c in colors) unique[c] = (unique[c] ?: 0) + 1
        val palette = if (unique.size <= 256) {
            IntArray(256) { i -> unique.keys.elementAtOrNull(i) ?: 0 }
        } else medianCut(colors, 256)
        val map = HashMap<Int, Int>(palette.size * 2)
        palette.forEachIndexed { i, c -> if (c !in map) map[c] = i }
        val indexed = ByteArray(colors.size) { i ->
            (map[colors[i]] ?: nearest(colors[i], palette)).toByte()
        }
        return palette to indexed
    }

    private fun nearest(c: Int, palette: IntArray): Int {
        val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
        var best = 0; var bestD = Int.MAX_VALUE
        for (i in palette.indices) {
            val p = palette[i]
            val dr = r - ((p shr 16) and 0xFF)
            val dg = g - ((p shr 8) and 0xFF)
            val db = b - (p and 0xFF)
            val d = dr * dr + dg * dg + db * db
            if (d < bestD) { bestD = d; best = i; if (d == 0) break }
        }
        return best
    }

    private fun medianCut(colors: IntArray, want: Int): IntArray {
        data class Box(val pixels: IntArray) {
            fun channelRange(): Triple<Int, Int, Int> {
                var r0 = 255; var r1 = 0; var g0 = 255; var g1 = 0; var b0 = 255; var b1 = 0
                for (c in pixels) {
                    val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                    if (r < r0) r0 = r; if (r > r1) r1 = r
                    if (g < g0) g0 = g; if (g > g1) g1 = g
                    if (b < b0) b0 = b; if (b > b1) b1 = b
                }
                return Triple(r1 - r0, g1 - g0, b1 - b0)
            }
            fun average(): Int {
                var r = 0; var g = 0; var b = 0
                for (c in pixels) { r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF }
                val n = pixels.size.coerceAtLeast(1)
                return ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
        val boxes = ArrayList<Box>()
        boxes += Box(colors)
        while (boxes.size < want) {
            val i = boxes.indices.maxByOrNull { boxes[it].pixels.size } ?: break
            val box = boxes[i]
            if (box.pixels.size < 2) break
            val (dr, dg, db) = box.channelRange()
            val shift = when {
                dr >= dg && dr >= db -> 16
                dg >= db -> 8
                else -> 0
            }
            val sorted = box.pixels.sortedBy { (it shr shift) and 0xFF }.toIntArray()
            val mid = sorted.size / 2
            boxes[i] = Box(sorted.copyOfRange(0, mid))
            boxes += Box(sorted.copyOfRange(mid, sorted.size))
        }
        return IntArray(256) { i -> boxes.getOrNull(i)?.average() ?: 0 }
    }

    private fun lzw(indexed: ByteArray, minCode: Int): ByteArray {
        val clear = 1 shl minCode
        val end = clear + 1
        var codeSize = minCode + 1
        var next = end + 1
        val dict = HashMap<Long, Int>()
        val out = ArrayList<Byte>()
        var buf = 0
        var bits = 0
        fun emit(code: Int) {
            buf = buf or (code shl bits)
            bits += codeSize
            while (bits >= 8) {
                out += (buf and 0xFF).toByte()
                buf = buf shr 8
                bits -= 8
            }
        }
        emit(clear)
        var w = indexed[0].toInt() and 0xFF
        for (i in 1 until indexed.size) {
            val k = indexed[i].toInt() and 0xFF
            val key = (w.toLong() shl 16) or k.toLong()
            val found = dict[key]
            if (found != null) {
                w = found
            } else {
                emit(w)
                if (next < 4096) {
                    dict[key] = next++
                    if (next == (1 shl codeSize) + 1 && codeSize < 12) codeSize++
                } else {
                    emit(clear)
                    dict.clear()
                    codeSize = minCode + 1
                    next = end + 1
                }
                w = k
            }
        }
        emit(w)
        emit(end)
        if (bits > 0) out += (buf and 0xFF).toByte()
        return out.toByteArray()
    }
}

/** Fits [w]×[h] so the long side is at most [longSide], even sizes for video. */
fun editorFit(w: Int, h: Int, longSide: Int, even: Boolean = true): Pair<Int, Int> {
    val srcW = w.coerceAtLeast(2)
    val srcH = h.coerceAtLeast(2)
    val cap = if (longSide > 0) longSide else maxOf(srcW, srcH)
    val scale = minOf(1.0, cap.toDouble() / maxOf(srcW, srcH))
    var ow = (srcW * scale).toInt().coerceAtLeast(2)
    var oh = (srcH * scale).toInt().coerceAtLeast(2)
    if (even) { ow = ow / 2 * 2; oh = oh / 2 * 2 }
    return ow.coerceAtLeast(2) to oh.coerceAtLeast(2)
}
