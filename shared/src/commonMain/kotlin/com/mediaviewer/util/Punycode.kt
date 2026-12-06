package com.mediaviewer.util

/**
 * Punycode (RFC 3492): how a name with letters beyond ASCII is written in
 * ASCII alone. Bluemoji keys an emoji whose alias isn't plain ASCII by
 * "xn--" + this, as domain names do.
 */
object Punycode {
    private const val BASE = 36
    private const val TMIN = 1
    private const val TMAX = 26
    private const val SKEW = 38
    private const val DAMP = 700
    private const val INITIAL_BIAS = 72
    private const val INITIAL_N = 128

    private fun digit(d: Int): Char = if (d < 26) 'a' + d else '0' + (d - 26)

    private fun adapt(deltaIn: Int, numPoints: Int, first: Boolean): Int {
        var delta = if (first) deltaIn / DAMP else deltaIn / 2
        delta += delta / numPoints
        var k = 0
        while (delta > ((BASE - TMIN) * TMAX) / 2) {
            delta /= BASE - TMIN
            k += BASE
        }
        return k + (BASE - TMIN + 1) * delta / (delta + SKEW)
    }

    fun encode(input: String): String {
        // By code point, so letters outside the BMP count once.
        val cps = ArrayList<Int>()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c.isHighSurrogate() && i + 1 < input.length && input[i + 1].isLowSurrogate()) {
                cps += ((c.code - 0xD800) shl 10) + (input[i + 1].code - 0xDC00) + 0x10000
                i += 2
            } else { cps += c.code; i++ }
        }
        val out = StringBuilder()
        for (cp in cps) if (cp < 0x80) out.append(cp.toChar())
        val basic = out.length
        var h = basic
        if (basic > 0) out.append('-')
        var n = INITIAL_N
        var delta = 0
        var bias = INITIAL_BIAS
        while (h < cps.size) {
            val m = cps.filter { it >= n }.min()
            delta += (m - n) * (h + 1)
            n = m
            for (cp in cps) {
                if (cp < n) delta++
                if (cp == n) {
                    var q = delta
                    var k = BASE
                    while (true) {
                        val t = when { k <= bias -> TMIN; k >= bias + TMAX -> TMAX; else -> k - bias }
                        if (q < t) break
                        out.append(digit(t + (q - t) % (BASE - t)))
                        q = (q - t) / (BASE - t)
                        k += BASE
                    }
                    out.append(digit(q))
                    bias = adapt(delta, h + 1, h == basic)
                    delta = 0
                    h++
                }
            }
            delta++
            n++
        }
        return out.toString()
    }
}
