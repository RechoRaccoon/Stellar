package com.mediaviewer.util.crypto

import com.mediaviewer.platform.secureRandomBytes

/**
 * ECDSA over P-256 with SHA-256 ("ES256"), in plain Kotlin so it runs the
 * same on Android, iOS, desktop and the web. AT Protocol's OAuth needs it
 * for DPoP: every request carries a small token signed with a key that
 * only this device holds. A signature takes a few milliseconds.
 *
 * Numbers are 256-bit, kept as 8 little-endian 32-bit words, and all the
 * arithmetic is Montgomery multiplication (the same routine works for the
 * field prime and for the curve order).
 */
object P256 {
    class KeyPair(val d: ByteArray, val x: ByteArray, val y: ByteArray)

    /** A new private key (32 bytes) with its public point. */
    fun generate(): KeyPair {
        while (true) {
            val d = secureRandomBytes(32)
            val k = fromBytes(d)
            if (isZero(k) || cmp(k, N) >= 0) continue
            val (x, y) = publicPoint(d)
            return KeyPair(d, x, y)
        }
    }

    /** The public point (x, y) of private key [d]. */
    fun publicPoint(d: ByteArray): Pair<ByteArray, ByteArray> {
        val p = mulG(fromBytes(d))
        val (x, y) = toAffine(p)
        return toBytes(x) to toBytes(y)
    }

    /** Signs SHA-256([message]) with [d]: r || s, 64 bytes (JWS form). */
    fun sign(d: ByteArray, message: ByteArray): ByteArray {
        val e = reduceN(fromBytes(Sha256.hash(message)))
        val priv = fromBytes(d)
        while (true) {
            // A fresh secret per signature, mixed with the key and message so
            // a weak random source alone can't give it away.
            val k = reduceN(fromBytes(Sha256.hmac(secureRandomBytes(32) + d, Sha256.hash(message))))
            if (isZero(k)) continue
            val (rx, _) = toAffine(mulG(k))
            val r = reduceN(rx)
            if (isZero(r)) continue
            // s = k⁻¹ (e + r·d) mod n
            val rd = FN.mul(FN.mul(FN.to(r), FN.to(priv)), ONE_W)
            val sum = addMod(e, rd, N)
            val kInv = FN.inverse(k)
            val s = FN.mul(FN.mul(FN.to(kInv), FN.to(sum)), ONE_W)
            if (isZero(s)) continue
            return toBytes(r) + toBytes(s)
        }
    }

    /** Checks a JWS-form signature (used by the tests). */
    fun verify(x: ByteArray, y: ByteArray, message: ByteArray, sig: ByteArray): Boolean {
        if (sig.size != 64) return false
        val r = fromBytes(sig.copyOfRange(0, 32)); val s = fromBytes(sig.copyOfRange(32, 64))
        if (isZero(r) || isZero(s) || cmp(r, N) >= 0 || cmp(s, N) >= 0) return false
        val e = reduceN(fromBytes(Sha256.hash(message)))
        val w = FN.inverse(s)
        val u1 = FN.mul(FN.mul(FN.to(e), FN.to(w)), ONE_W)
        val u2 = FN.mul(FN.mul(FN.to(r), FN.to(w)), ONE_W)
        val q = Jac(FP.to(fromBytes(x)), FP.to(fromBytes(y)), FP.to(ONE_W))
        val pt = add(mulPoint(G, u1), mulPoint(q, u2))
        if (isZero(pt.z)) return false
        val (px, _) = toAffine(pt)
        return cmp(reduceN(px), r) == 0
    }

    // ── 256-bit words ─────────────────────────────────────────────────────

    private fun fromBytes(b: ByteArray): IntArray {
        require(b.size == 32)
        return IntArray(8) { i ->
            val o = 28 - i * 4
            ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
                ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)
        }
    }

    private fun toBytes(a: IntArray): ByteArray {
        val out = ByteArray(32)
        for (i in 0 until 8) {
            val o = 28 - i * 4
            out[o] = (a[i] ushr 24).toByte(); out[o + 1] = (a[i] ushr 16).toByte()
            out[o + 2] = (a[i] ushr 8).toByte(); out[o + 3] = a[i].toByte()
        }
        return out
    }

    private fun hex(s: String): IntArray {
        val b = ByteArray(32) { i -> s.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        return fromBytes(b)
    }

    private fun u(x: Int): ULong = x.toUInt().toULong()
    private fun isZero(a: IntArray) = a.all { it == 0 }

    private fun cmp(a: IntArray, b: IntArray): Int {
        for (i in 7 downTo 0) {
            val x = a[i].toUInt(); val y = b[i].toUInt()
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }

    /** a - b (wrapping); returns the borrow. */
    private fun subInPlace(a: IntArray, b: IntArray): Int {
        var borrow = 0L
        for (i in 0 until 8) {
            val d = (a[i].toLong() and 0xFFFFFFFFL) - (b[i].toLong() and 0xFFFFFFFFL) - borrow
            a[i] = d.toInt()
            borrow = if (d < 0) 1 else 0
        }
        return borrow.toInt()
    }

    private fun addMod(a: IntArray, b: IntArray, m: IntArray): IntArray {
        val out = IntArray(8)
        var carry = 0L
        for (i in 0 until 8) {
            val s = (a[i].toLong() and 0xFFFFFFFFL) + (b[i].toLong() and 0xFFFFFFFFL) + carry
            out[i] = s.toInt(); carry = s ushr 32
        }
        if (carry != 0L || cmp(out, m) >= 0) subInPlace(out, m)
        return out
    }

    private fun subMod(a: IntArray, b: IntArray, m: IntArray): IntArray {
        val out = a.copyOf()
        if (subInPlace(out, b) != 0) {
            var carry = 0L
            for (i in 0 until 8) {
                val s = (out[i].toLong() and 0xFFFFFFFFL) + (m[i].toLong() and 0xFFFFFFFFL) + carry
                out[i] = s.toInt(); carry = s ushr 32
            }
        }
        return out
    }

    private fun reduceN(a: IntArray): IntArray {
        val out = a.copyOf()
        if (cmp(out, N) >= 0) subInPlace(out, N)
        return out
    }

    /** Montgomery arithmetic modulo an odd 256-bit [m] (R = 2²⁵⁶). */
    @OptIn(ExperimentalUnsignedTypes::class)
    private class Mont(val m: IntArray) {
        private val m0inv: UInt
        val r2: IntArray

        init {
            // -m⁻¹ mod 2³² by Newton's iteration.
            var inv = 1u
            repeat(5) { inv *= 2u - m[0].toUInt() * inv }
            m0inv = (0u - inv)
            // R² mod m: start from 1 and double 512 times.
            var x = IntArray(8).also { it[0] = 1 }
            repeat(512) { x = addModRaw(x, x) }
            r2 = x
        }

        private fun addModRaw(a: IntArray, b: IntArray): IntArray {
            val out = IntArray(8)
            var carry = 0L
            for (i in 0 until 8) {
                val s = (a[i].toLong() and 0xFFFFFFFFL) + (b[i].toLong() and 0xFFFFFFFFL) + carry
                out[i] = s.toInt(); carry = s ushr 32
            }
            if (carry != 0L || cmpRaw(out, m) >= 0) subRaw(out, m)
            return out
        }

        fun mul(a: IntArray, b: IntArray): IntArray {
            val t = ULongArray(10)
            val mask = 0xFFFFFFFFuL
            for (i in 0 until 8) {
                var c = 0uL
                val bi = b[i].toUInt().toULong()
                for (j in 0 until 8) {
                    val s = t[j] + a[j].toUInt().toULong() * bi + c
                    t[j] = s and mask; c = s shr 32
                }
                var s = t[8] + c
                t[8] = s and mask; t[9] = s shr 32
                val q = ((t[0].toUInt() * m0inv)).toULong()
                s = t[0] + q * m[0].toUInt().toULong()
                c = s shr 32
                for (j in 1 until 8) {
                    s = t[j] + q * m[j].toUInt().toULong() + c
                    t[j - 1] = s and mask; c = s shr 32
                }
                s = t[8] + c
                t[7] = s and mask
                t[8] = t[9] + (s shr 32)
            }
            val out = IntArray(8) { t[it].toInt() }
            if (t[8] != 0uL || cmpRaw(out, m) >= 0) subRaw(out, m)
            return out
        }

        fun to(a: IntArray) = mul(a, r2)

        /** a⁻¹ mod m (m prime), for a plain (non-Montgomery) [a]. */
        fun inverse(a: IntArray): IntArray {
            val e = m.copyOf().also { subRaw(it, IntArray(8).also { t -> t[0] = 2 }) }
            var result = to(IntArray(8).also { it[0] = 1 })
            val base = to(a)
            for (i in 255 downTo 0) {
                result = mul(result, result)
                if ((e[i / 32] ushr (i % 32)) and 1 == 1) result = mul(result, base)
            }
            return mul(result, IntArray(8).also { it[0] = 1 })
        }

        private fun cmpRaw(a: IntArray, b: IntArray): Int {
            for (i in 7 downTo 0) {
                val x = a[i].toUInt(); val y = b[i].toUInt()
                if (x != y) return if (x > y) 1 else -1
            }
            return 0
        }

        private fun subRaw(a: IntArray, b: IntArray) {
            var borrow = 0L
            for (i in 0 until 8) {
                val d = (a[i].toLong() and 0xFFFFFFFFL) - (b[i].toLong() and 0xFFFFFFFFL) - borrow
                a[i] = d.toInt()
                borrow = if (d < 0) 1 else 0
            }
        }
    }

    private val P = hex("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff")
    private val N = hex("ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551")
    private val B = hex("5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b")
    private val ONE_W = IntArray(8).also { it[0] = 1 }
    private val FP = Mont(P)
    private val FN = Mont(N)

    // ── The curve (Jacobian coordinates, Montgomery form, a = -3) ────────

    private class Jac(val x: IntArray, val y: IntArray, val z: IntArray)

    private val G = Jac(
        FP.to(hex("6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296")),
        FP.to(hex("4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5")),
        FP.to(ONE_W)
    )
    private val INF = Jac(IntArray(8), FP.to(ONE_W), IntArray(8))

    private fun fm(a: IntArray, b: IntArray) = FP.mul(a, b)
    private fun fa(a: IntArray, b: IntArray) = addMod(a, b, P)
    private fun fs(a: IntArray, b: IntArray) = subMod(a, b, P)

    private fun double(p: Jac): Jac {
        if (isZero(p.z)) return p
        // dbl-2001-b
        val delta = fm(p.z, p.z)
        val gamma = fm(p.y, p.y)
        val beta = fm(p.x, gamma)
        val t = fm(fs(p.x, delta), fa(p.x, delta))
        val alpha = fa(fa(t, t), t)
        val beta4 = fa(fa(beta, beta), fa(beta, beta))
        val beta8 = fa(beta4, beta4)
        val x3 = fs(fm(alpha, alpha), beta8)
        val yz = fa(p.y, p.z)
        val z3 = fs(fs(fm(yz, yz), gamma), delta)
        val g2 = fm(gamma, gamma)
        val g8 = fa(fa(fa(g2, g2), fa(g2, g2)), fa(fa(g2, g2), fa(g2, g2)))
        val y3 = fs(fm(alpha, fs(beta4, x3)), g8)
        return Jac(x3, y3, z3)
    }

    private fun add(p: Jac, q: Jac): Jac {
        if (isZero(p.z)) return q
        if (isZero(q.z)) return p
        val z1z1 = fm(p.z, p.z); val z2z2 = fm(q.z, q.z)
        val u1 = fm(p.x, z2z2); val u2 = fm(q.x, z1z1)
        val s1 = fm(fm(p.y, q.z), z2z2); val s2 = fm(fm(q.y, p.z), z1z1)
        val h = fs(u2, u1)
        val rr = fs(s2, s1)
        if (isZero(h)) return if (isZero(rr)) double(p) else INF
        val hh = fm(h, h)
        val hhh = fm(h, hh)
        val v = fm(u1, hh)
        val x3 = fs(fs(fm(rr, rr), hhh), fa(v, v))
        val y3 = fs(fm(rr, fs(v, x3)), fm(s1, hhh))
        val z3 = fm(fm(p.z, q.z), h)
        return Jac(x3, y3, z3)
    }

    private fun mulPoint(p: Jac, k: IntArray): Jac {
        var r = INF
        for (i in 255 downTo 0) {
            r = double(r)
            val added = add(r, p)
            if ((k[i / 32] ushr (i % 32)) and 1 == 1) r = added
        }
        return r
    }

    private fun mulG(k: IntArray) = mulPoint(G, k)

    private fun toAffine(p: Jac): Pair<IntArray, IntArray> {
        val zPlain = FP.mul(p.z, ONE_W)
        val zInv = FP.to(FP.inverse(zPlain))
        val zInv2 = fm(zInv, zInv)
        val x = FP.mul(fm(p.x, zInv2), ONE_W)
        val y = FP.mul(fm(p.y, fm(zInv2, zInv)), ONE_W)
        return x to y
    }

    /** (Keeps the curve constant referenced: points are checked against it in tests.) */
    internal fun onCurve(x: ByteArray, y: ByteArray): Boolean {
        val xm = FP.to(fromBytes(x)); val ym = FP.to(fromBytes(y))
        val lhs = fm(ym, ym)
        val x3 = fm(fm(xm, xm), xm)
        val threeX = fa(fa(xm, xm), xm)
        val rhs = fa(fs(x3, threeX), FP.to(B))
        return cmp(lhs, rhs) == 0
    }
}
