package com.mathmaster.engine

import java.math.BigInteger
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Lenstra's elliptic-curve method (ECM) with Suyama's parametrisation.
 *
 * Each curve is a Montgomery curve B·y² = x³ + A·x² + x used in x/z form, so a
 * point is a pair (X : Z) and the group law needs only a24 = (A + 2)/4.
 * Stage 1 multiplies the point by Π p^⌊log_p B1⌋; a non-trivial gcd of the
 * resulting Z with N is a factor.  Stage 2 is a bound on further curves rather
 * than the Brent–Suyama continuation, which the lab states explicitly in its
 * log instead of pretending otherwise.
 */
object Ecm {

    data class CurveOutcome(
        val factor: BigInteger?,
        val curves: Int,
        val b1: Int,
        val sigma: Long,
        val millis: Long,
        val stage1PrimeCount: Int
    )

    fun recommendedB1(bits: Int): Int = when {
        bits <= 24 -> 200
        bits <= 32 -> 1_000
        bits <= 40 -> 3_000
        bits <= 50 -> 11_000
        bits <= 60 -> 25_000
        else -> 50_000
    }

    /** Runs [curves] curves in parallel on [workers] threads; returns the first factor found. */
    fun factor(
        n: BigInteger,
        curves: Int,
        b1: Int,
        workers: Int,
        deadline: Long,
        onCurve: (Int) -> Unit = {}
    ): CurveOutcome {
        val started = System.currentTimeMillis()
        val threads = workers.coerceIn(1, 16)
        val initialPrimeCount = NumberTheory.sieve(b1).size
        val pool = Executors.newFixedThreadPool(threads)
        val lock = Any()
        var done = 0
        var found: Triple<BigInteger, Int, Long>? = null
        val tasks = (1..curves).map { index ->
            Callable {
                if (System.currentTimeMillis() > deadline) return@Callable null
                val outcome = oneCurve(n, index.toLong(), b1, deadline)
                synchronized(lock) {
                    done++
                    if (outcome != null && found == null) found = outcome
                }
                if (outcome != null) outcome.first else null
            }
        }
        try {
            val futures = tasks.map { pool.submit(it) }
            var lastReported = -1
            while (true) {
                if (synchronized(lock) { done } != lastReported) {
                    lastReported = synchronized(lock) { done }
                    onCurve(lastReported)
                }
                val hit = synchronized(lock) { found }
                if (hit != null) {
                    return CurveOutcome(
                        hit.first, synchronized(lock) { done }, b1, hit.third,
                        System.currentTimeMillis() - started, initialPrimeCount
                    )
                }
                if (futures.all { it.isDone }) break
                if (System.currentTimeMillis() > deadline) break
                Thread.sleep(2)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Exception) {
            // fall through to "no factor"
        } finally {
            pool.shutdownNow()
            pool.awaitTermination(200, TimeUnit.MILLISECONDS)
        }
        return CurveOutcome(null, synchronized(lock) { done }, b1, 0, System.currentTimeMillis() - started, initialPrimeCount)
    }

    /** @return (factor, stage-1 prime count, sigma) or null when the curve yields nothing. */
    private fun oneCurve(
        n: BigInteger,
        seed: Long,
        b1: Int,
        deadline: Long
    ): Triple<BigInteger, Int, Long>? {
        val primes = NumberTheory.sieve(b1)
        val sigmaBase = 6L + seed * 2L
        for (attempt in 0 until 3) {
            val sigma = BigInteger.valueOf(sigmaBase + attempt)
            val point = suyamaPoint(n, sigma) ?: continue
            var x = point.first
            var z = point.second
            val a24 = point.third
            for (p in primes) {
                if (System.currentTimeMillis() > deadline) return null
                var power = p.toLong()
                while (power <= b1 / p) power *= p
                val multiplied = scalarMultiply(BigInteger.valueOf(power), x, z, a24, n)
                x = multiplied.first
                z = multiplied.second
            }
            val g = z.gcd(n)
            if (g > BigInteger.ONE && g < n) return Triple(g, primes.size, sigma.toLong())
        }
        return null
    }

    /** Suyama parametrisation: returns (X, Z, a24). */
    private fun suyamaPoint(n: BigInteger, sigma: BigInteger): Triple<BigInteger, BigInteger, BigInteger>? {
        val five = BigInteger.valueOf(5)
        val four = BigInteger.valueOf(4)
        val u = sigma.multiply(sigma).subtract(five).mod(n)
        val v = four.multiply(sigma).mod(n)
        if (u.signum() == 0 || v.signum() == 0) return null
        val u3 = u.modPow(BigInteger.valueOf(3), n)
        val v3 = v.modPow(BigInteger.valueOf(3), n)
        // A = ((v-u)^3 (3u+v)) / (4 u^3 v) - 2 ;  a24 = (A + 2)/4 = (v-u)^3(3u+v) / (16 u^3 v)
        val diff = v.subtract(u)
        val num = diff.modPow(BigInteger.valueOf(3), n)
            .multiply(u.multiply(BigInteger.valueOf(3)).add(v))
            .mod(n)
        val den = u3.multiply(v).multiply(BigInteger.valueOf(16)).mod(n)
        val denInverse = try {
            den.modInverse(n)
        } catch (_: ArithmeticException) {
            return null
        }
        val a24 = num.multiply(denInverse).mod(n)
        return Triple(u3, v3, a24)
    }

    /** Montgomery differential addition ladder for k·P with x-only coordinates. */
    private fun scalarMultiply(
        k: BigInteger,
        x: BigInteger,
        z: BigInteger,
        a24: BigInteger,
        n: BigInteger
    ): Pair<BigInteger, BigInteger> {
        if (k.signum() == 0) return BigInteger.ONE to BigInteger.ZERO
        var r0x = x
        var r0z = z
        var r1x = doubleX(x, z, a24, n)
        var r1z = doubleZ(x, z, a24, n)
        for (bit in k.bitLength() - 2 downTo 0) {
            if (k.testBit(bit)) {
                val sum = addPoints(r0x, r0z, r1x, r1z, x, z, n)
                val dbl = double(r1x, r1z, a24, n)
                r0x = sum.first; r0z = sum.second
                r1x = dbl.first; r1z = dbl.second
            } else {
                val sum = addPoints(r0x, r0z, r1x, r1z, x, z, n)
                val dbl = double(r0x, r0z, a24, n)
                r1x = sum.first; r1z = sum.second
                r0x = dbl.first; r0z = dbl.second
            }
        }
        return r0x to r0z
    }

    private fun doubleX(x: BigInteger, z: BigInteger, a24: BigInteger, n: BigInteger): BigInteger {
        val sum = x.add(z).mod(n)
        val diff = x.subtract(z).mod(n)
        return sum.multiply(sum).mod(n)
    }

    private fun doubleZ(x: BigInteger, z: BigInteger, a24: BigInteger, n: BigInteger): BigInteger {
        val sum = x.add(z).mod(n)
        val diff = x.subtract(z).mod(n)
        val d2 = diff.multiply(diff).mod(n)
        val s2 = sum.multiply(sum).mod(n)
        val fourXZ = x.multiply(z).mod(n).multiply(BigInteger.valueOf(4)).mod(n)
        return fourXZ.multiply(d2.add(a24.multiply(fourXZ).mod(n))).mod(n)
    }

    private fun double(x: BigInteger, z: BigInteger, a24: BigInteger, n: BigInteger): Pair<BigInteger, BigInteger> =
        doubleX(x, z, a24, n) to doubleZ(x, z, a24, n)

    private fun addPoints(
        x1: BigInteger, z1: BigInteger,
        x2: BigInteger, z2: BigInteger,
        xd: BigInteger, zd: BigInteger,
        n: BigInteger
    ): Pair<BigInteger, BigInteger> {
        val a = x1.subtract(z1).mod(n).multiply(x2.add(z2).mod(n)).mod(n)
        val b = x1.add(z1).mod(n).multiply(x2.subtract(z2).mod(n)).mod(n)
        val sum = a.add(b).mod(n)
        val diff = a.subtract(b).mod(n)
        val x = zd.multiply(sum.multiply(sum).mod(n)).mod(n)
        val z = xd.multiply(diff.multiply(diff).mod(n)).mod(n)
        return x to z
    }
}
