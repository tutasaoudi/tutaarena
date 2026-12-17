package com.mathmaster.engine

import java.math.BigInteger

/**
 * Primality certificates, kept explicitly separate from probabilistic tests:
 *
 *  * below 2^64  — Miller–Rabin with a base set that is deterministic there,
 *  * Pocklington — a real proof when a fully factored part F of n−1 exceeds √n,
 *  * Baillie–PSW — a strong probabilistic test (MR base 2 + strong Lucas),
 *    reported as probabilistic, never as proven.
 */
object Certify {

    data class Cert(
        val verified: Boolean,
        val proven: Boolean,
        val method: String,
        val detail: String,
        val checks: Int,
        val millis: Long
    )

    private val BASES_64 = longArrayOf(
        2, 325, 9375, 28178, 450775, 9780504, 1795265022
    )

    /** Deterministic for every n < 2^64 (Sorenson–Webster base set). */
    fun isPrime64(n: Long): Boolean {
        if (n < 2L) return false
        for (p in longArrayOf(2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37)) {
            if (n % p == 0L) return n == p
        }
        if (n < 41L) return true
        var d = n - 1
        var s = 0
        while (d and 1L == 0L) {
            d = d shr 1
            s++
        }
        for (a in BASES_64) {
            val base = a % n
            if (base == 0L) continue
            var x = powMod(base, d, n)
            if (x == 1L || x == n - 1) continue
            var composite = true
            for (r in 1 until s) {
                x = mulMod(x, x, n)
                if (x == n - 1) {
                    composite = false
                    break
                }
            }
            if (composite) return false
        }
        return true
    }

    /** Miller–Rabin with the first 12 primes + strong Lucas, i.e. Baillie–PSW. */
    fun bailliePsw(n: BigInteger): Boolean {
        if (n < BigInteger.valueOf(2)) return false
        for (p in intArrayOf(2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37)) {
            val big = BigInteger.valueOf(p.toLong())
            if (n.mod(big) == BigInteger.ZERO) return n == big
        }
        if (!millerRabin(n, BigInteger.TWO)) return false
        return strongLucas(n)
    }

    fun millerRabin(n: BigInteger, base: BigInteger): Boolean {
        if (n < BigInteger.TWO) return false
        val nMinusOne = n.subtract(BigInteger.ONE)
        var d = nMinusOne
        var s = 0
        while (!d.testBit(0)) {
            d = d.shiftRight(1)
            s++
        }
        var x = base.mod(n).modPow(d, n)
        if (x == BigInteger.ONE || x == nMinusOne) return true
        for (r in 1 until s) {
            x = x.multiply(x).mod(n)
            if (x == nMinusOne) return true
        }
        return false
    }

    /** Strong Lucas probable-prime test with Selfridge's parameter choice. */
    fun strongLucas(n: BigInteger): Boolean {
        if (n < BigInteger.valueOf(3)) return false
        if (!n.testBit(0)) return false
        val sqrtN = NumberTheory.isqrt(n)
        if (f > sqrtN && provenPrimes.isNotEmpty()) {
            var checks = 0
            for (a in 2..60) {
                val witness = BigInteger.valueOf(a.toLong())
                if (witness.gcd(n) != BigInteger.ONE) continue
                if (witness.modPow(nMinusOne, n) != BigInteger.ONE) continue
                var localChecks = 0
                var ok = true
                for (r in provenPrimes) {
                    val exponent = nMinusOne.divide(r)
                    val g = witness.modPow(exponent, n).subtract(BigInteger.ONE).abs().gcd(n)
                    if (g != BigInteger.ONE) {
                        ok = false
                        break
                    }
                    localChecks++
                }
                checks += localChecks
                if (ok) {
                    return Cert(
                        true, true,
                        "Pocklington (F > √n)",
                        "F = $f (${f.bitLength()} bits) divides n−1 and exceeds √n; " +
                            "${provenPrimes.size} prime factors of F proven; witness a = $a; " +
                            "$checks modular checks",
                        checks,
                        System.currentTimeMillis() - started
                    )
                }
            }
        }
        val bpsw = bailliePsw(n)
        return Cert(
            bpsw, false,
            "Baillie–PSW (probabilistic)",
            "MR base 2 + strong Lucas: ${if (bpsw) "probable prime" else "composite"}; " +
                "no Pocklington factor F > √n was found within the budget",
            1,
            System.currentTimeMillis() - started
        )
    }

    private fun mulMod(a: Long, b: Long, m: Long): Long {
        if (a == 0L || b == 0L) return 0L
        if (a < (1L shl 31) && b < (1L shl 31)) return a * b % m
        return BigInteger.valueOf(a).multiply(BigInteger.valueOf(b)).mod(BigInteger.valueOf(m)).toLong()
    }

    private fun powMod(base: Long, exponent: Long, m: Long): Long {
        var result = 1L % m
        var b = base % m
        var e = exponent
        while (e > 0) {
            if (e and 1L == 1L) result = mulMod(result, b, m)
            b = mulMod(b, b, m)
            e = e shr 1
        }
        return result
    }
}
