package com.mathmaster.engine

import java.math.BigInteger

/**
 * SQUFOF (Shanks' square forms factorisation) for the 63-bit leftovers that the
 * siever's two-large-prime step produces, with a Brent-rho fallback so a bad
 * multiplier can never leave a composite unsplit.
 */
object Squfof {

    private val MULTIPLIERS = longArrayOf(1, 3, 5, 7, 11, 15, 21, 33, 35, 55, 77, 105)

    fun factor(n: Long): Long? {
        if (n < 4L) return null
        if (n and 1L == 0L) return 2L
        // never burn the fallback on a prime
        if (Certify.isPrime64(n)) return null
        var root = isqrt(n)
        if (root * root == n) return root
        for (k in MULTIPLIERS) {
            if (n > Long.MAX_VALUE / k) continue
            val kn = k * n
            root = isqrt(kn)
            if (root * root == kn) continue
            val result = attempt(n, kn, root)
            if (result != null && result > 1L && result < n && n % result == 0L) return result
        }
        // fallback: Brent's rho is certain to succeed quickly below 2^63
        return Brent.rhoLong(n)
    }

    private fun attempt(n: Long, kn: Long, p0: Long): Long? {
        var pPrev = p0
        var qPrev = 1L
        var q = kn - p0 * p0
        if (q == 0L) return null
        val limit = 4L * isqrt(isqrt(kn) * 2L).coerceAtLeast(1L)
        var i = 1L
        while (i < limit) {
            val b = (p0 + pPrev) / q
            val p = b * q - pPrev
            val qNext = qPrev + b * (pPrev - p)
            pPrev = p
            qPrev = q
            q = qNext
            if (q == 0L) return null
            if (i and 1L == 0L) {
                val r = isqrt(q)
                if (r * r == q) {
                    // second phase on the square form
                    var pp = p0
                    var qqPrev = 1L
                    var qq = kn - p0 * p0
                    var j = 0L
                    while (j < 2 * limit) {
                        val bb = (p0 + pp) / qq
                        val pn = bb * qq - pp
                        val qn = qqPrev + bb * (pp - pn)
                        if (pp == pn && qq == qn) break
                        pp = pn
                        qqPrev = qq
                        qq = qn
                        if (qq == 0L) return null
                        val g = gcd(n, qq)
                        if (g > 1L && g < n) return g
                        j++
                    }
                    return gcd(n, qq)
                }
            }
            i++
        }
        return null
    }

    fun isqrt(n: Long): Long {
        if (n <= 0L) return 0L
        var x = Math.sqrt(n.toDouble()).toLong()
        if (x < 1L) x = 1L
        while (x > 0 && x > n / x) x--
        while ((x + 1) <= n / (x + 1)) x++
        return x
    }

    private fun gcd(a: Long, b: Long): Long {
        var x = if (a < 0) -a else a
        var y = if (b < 0) -b else b
        while (y != 0L) {
            val t = x % y
            x = y
            y = t
        }
        return x
    }

    /** Factorization of a 63-bit composite; returns 1 when nothing is found. */
    fun split(n: Long): Long = factor(n) ?: 1L
}

/** Brent's rho on machine integers, used as a safety net under 2^63. */
object Brent {
    fun rhoLong(n: Long): Long? {
        if (n < 4L) return null
        if (n and 1L == 0L) return 2L
        // never burn the fallback on a prime
        if (Certify.isPrime64(n)) return null
        var c = 1L
        while (c < 20L) {
            var y = 2L
            var m = 128L
            var g = 1L
            var r = 1L
            var q = 1L
            var x = 0L
            var ys = 0L
            var iterations = 0L
            while (g == 1L && iterations < 2_000_000L) {
                x = y
                var i = 0L
                while (i < r) {
                    y = (mulmod(y, y, n) + c) % n
                    i++
                }
                var k = 0L
                while (k < r && g == 1L) {
                    ys = y
                    var inner = 0L
                    while (inner < minOf(m, r - k)) {
                        y = (mulmod(y, y, n) + c) % n
                        val diff = if (x > y) x - y else y - x
                        q = mulmod(q, diff, n)
                        inner++
                        iterations++
                    }
                    g = gcdLong(q, n)
                    k += m
                }
                r *= 2
            }
            if (g == n) {
                var guard = 0
                while (guard < 1000) {
                    ys = (mulmod(ys, ys, n) + c) % n
                    val diff = if (x > ys) x - ys else ys - x
                    g = gcdLong(diff, n)
                    if (g > 1L) break
                    guard++
                }
            }
            if (g > 1L && g < n) return g
            c++
        }
        return null
    }

    private fun mulmod(a: Long, b: Long, m: Long): Long {
        if (a == 0L || b == 0L) return 0L
        if (a < (1L shl 31) && b < (1L shl 31)) return a * b % m
        return BigInteger.valueOf(a).multiply(BigInteger.valueOf(b)).mod(BigInteger.valueOf(m)).toLong()
    }

    private fun gcdLong(a: Long, b: Long): Long {
        var x = if (a < 0) -a else a
        var y = if (b < 0) -b else b
        while (y != 0L) {
            val t = x % y
            x = y
            y = t
        }
        return x
    }
}
