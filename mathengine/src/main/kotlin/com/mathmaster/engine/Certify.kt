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
        if (sqrtN.multiply(sqrtN) == n) return false
        var d = BigInteger.valueOf(5)
        var sign = 1
        var guard = 0
        while (guard < 1000) {
            val jacobi = jacobi(d, n)
            if (jacobi == -1) break
            if (jacobi == 0) return false
            d = d.abs().add(BigInteger.TWO).multiply(BigInteger.valueOf(sign.toLong()))
            sign = -sign
            guard++
        }
        if (guard >= 1000) return false
        val q = BigInteger.ONE.subtract(d).divide(BigInteger.valueOf(4))
        val nPlusOne = n.add(BigInteger.ONE)
        var dd = nPlusOne
        var s = 0
        while (!dd.testBit(0)) {
            dd = dd.shiftRight(1)
            s++
        }
        // U_dd, V_dd via binary chain
        var u = BigInteger.ONE
        var v = BigInteger.ONE
        var qk = q.mod(n)
        for (bit in dd.bitLength() - 2 downTo 0) {
            val u2 = u.multiply(v).mod(n)
            val v2 = v.multiply(v).subtract(qk.shiftLeft(1)).mod(n)
            u = u2
            v = v2
            qk = qk.multiply(qk).mod(n)
            if (dd.testBit(bit)) {
                val uNext = u.add(v)
                val vNext = d.multiply(u).add(v)
                u = half(uNext, n)
                v = half(vNext, n)
                qk = qk.multiply(q).mod(n)
            }
        }
        if (u.signum() == 0) return true
        if (v.signum() == 0) return true
        for (r in 1 until s) {
            v = v.multiply(v).subtract(qk.shiftLeft(1)).mod(n)
            qk = qk.multiply(qk).mod(n)
            if (v.signum() == 0) return true
        }
        return false
    }

    private fun half(value: BigInteger, n: BigInteger): BigInteger {
        var x = value.mod(n)
        if (x.testBit(0)) x = x.add(n)
        return x.shiftRight(1).mod(n)
    }

    fun jacobi(a: BigInteger, n: BigInteger): Int {
        if (n.signum() <= 0 || !n.testBit(0)) return 0
        var x = a.mod(n)
        var result = 1
        var nn = n
        while (x.signum() != 0) {
            while (!x.testBit(0)) {
                x = x.shiftRight(1)
                val mod8 = nn.mod(BigInteger.valueOf(8)).toInt()
                if (mod8 == 3 || mod8 == 5) result = -result
            }
            val t = x
            x = nn
            nn = t
            if (x.mod(BigInteger.valueOf(4)) == BigInteger.valueOf(3) &&
                nn.mod(BigInteger.valueOf(4)) == BigInteger.valueOf(3)
            ) {
                result = -result
            }
            x = x.mod(nn)
        }
        return if (nn == BigInteger.ONE) result else 0
    }

    /** Full certificate attempt for [n]. */
    fun certify(n: BigInteger, budgetMs: Long = 6_000): Cert {
        val started = System.currentTimeMillis()
        if (n < BigInteger.TWO) {
            return Cert(false, false, "out of domain", "n < 2", 0, 0)
        }
        if (n.bitLength() < 64) {
            val ok = isPrime64(n.toLong())
            return Cert(
                ok, ok,
                "deterministic (≤ 2^64, Sorenson–Webster bases)",
                if (ok) "7 MR bases are a proof below 2^64" else "composite witness found",
                7, System.currentTimeMillis() - started
            )
        }
        // Pocklington: factor part of n−1 by trial division
        val nMinusOne = n.subtract(BigInteger.ONE)
        var rest = nMinusOne
        var f = BigInteger.ONE
        val provenPrimes = ArrayList<BigInteger>()
        val limit = 1_000_000
        for (p in NumberTheory.sieve(limit)) {
            if (System.currentTimeMillis() - started > budgetMs) break
            val big = BigInteger.valueOf(p.toLong())
            if (rest.mod(big) == BigInteger.ZERO) {
                var power = BigInteger.ONE
                while (rest.mod(big) == BigInteger.ZERO) {
                    rest = rest.divide(big)
                    power = power.multiply(big)
                }
                f = f.multiply(power)
                provenPrimes.add(big)
            }
        }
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
