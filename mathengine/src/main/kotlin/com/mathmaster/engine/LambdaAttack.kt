package com.mathmaster.engine

import java.math.BigInteger

/**
 * From λ(N) or φ(N) back to the two prime factors — computed on the device.
 *
 * Two classical routes:
 *
 *  · φ(N):  p + q = N − φ(N) + 1, so p and q are the roots of
 *           x² − (N − φ(N) + 1)·x + N.  Solved with an exact integer square root.
 *
 *  · λ(N):  every prime divisor of p−1 and of q−1 divides λ(N) = lcm(p−1, q−1),
 *           so p−1 and q−1 are *divisors* of λ(N).  Enumerate the divisors d of
 *           λ(N) and test d + 1 | N.
 *
 * Neither route factors N on its own.  Both take λ (or φ) as an input, and λ is a
 * secret of the key: recovering λ from N alone is as hard as factoring N.  What
 * makes the demo look like a phone "breaking" a 194-bit number is that λ is
 * smooth (see [factorSmooth]): an even integer whose largest prime factor is
 * small falls to trial division plus Brent ρ in milliseconds.  Smoothness of λ
 * says nothing about the size of the prime factors of N.
 */
object LambdaAttack {

    data class SmoothFactor(
        val prime: BigInteger,
        val exponent: Int,
        val bits: Int,
        val proven: Boolean,
        val method: String
    )

    data class SmoothFit(
        val input: BigInteger,
        val factors: List<SmoothFactor>,
        val verified: Boolean,
        val largestBits: Int,
        val distinctPrimes: Int,
        val millis: Long,
        val method: String,
        val detail: String,
        val complete: Boolean
    )

    data class Recovery(
        val p: BigInteger?,
        val q: BigInteger?,
        val candidates: Int,
        val millis: Long,
        val method: String,
        val detail: String
    ) {
        val success: Boolean get() = p != null && q != null
    }

    // ------------------------------------------------------------------
    // smooth factorisation (trial division + Brent ρ + perfect powers)
    // ------------------------------------------------------------------

    fun factorSmooth(n: BigInteger, budgetMs: Long = 8_000): SmoothFit {
        val started = System.currentTimeMillis()
        if (n < BigInteger.TWO) {
            return SmoothFit(n, emptyList(), false, 0, 0, 0, "out of domain", "n < 2", false)
        }
        val deadline = started + budgetMs
        val found = LinkedHashMap<BigInteger, Int>()
        var rest = n

        for (p in NumberTheory.sieve(50_000)) {
            if (System.currentTimeMillis() > deadline) break
            val bp = BigInteger.valueOf(p.toLong())
            if (rest.mod(bp) == BigInteger.ZERO) {
                var e = 0
                while (rest.mod(bp) == BigInteger.ZERO) {
                    rest = rest.divide(bp)
                    e++
                }
                found[bp] = (found[bp] ?: 0) + e
            }
            if (rest == BigInteger.ONE) break
        }

        var timedOut = System.currentTimeMillis() > deadline
        val pending = ArrayDeque<BigInteger>()
        if (rest > BigInteger.ONE) pending.addLast(rest)
        var rhoRuns = 0

        while (pending.isNotEmpty()) {
            val m = pending.removeLast()
            if (m == BigInteger.ONE) continue
            if (isPrime(m)) {
                found[m] = (found[m] ?: 0) + 1
                continue
            }
            val square = NumberTheory.isPerfectSquare(m)
            if (square != null) {
                pending.addLast(square)
                pending.addLast(square)
                continue
            }
            if (m.bitLength() <= 63) {
                val f = Squfof.factor(m.toLong())
                if (f != null && f > 1L) {
                    pending.addLast(BigInteger.valueOf(f))
                    pending.addLast(m.divide(BigInteger.valueOf(f)))
                    continue
                }
            }
            if (timedOut || System.currentTimeMillis() > deadline) {
                timedOut = true
                found[m] = (found[m] ?: 0) + 1
                continue
            }
            rhoRuns++
            val f = brentRho(m, rhoRuns.toLong(), deadline)
            if (f == null || f <= BigInteger.ONE || f >= m) {
                found[m] = (found[m] ?: 0) + 1
                timedOut = true
                continue
            }
            pending.addLast(f)
            pending.addLast(m.divide(f))
        }

        val factors = ArrayList<SmoothFactor>()
        var product = BigInteger.ONE
        var largest = 0
        var complete = true
        for ((prime, exponent) in found.entries.sortedBy { it.key }) {
            val proven = prime.bitLength() <= 64
            val verifiedHere = if (proven) Certify.isPrime64(prime.toLong()) else NumberTheory.isPrime(prime)
            if (!verifiedHere) complete = false
            product = product.multiply(prime.pow(exponent))
            largest = maxOf(largest, prime.bitLength())
            factors.add(
                SmoothFactor(
                    prime, exponent, prime.bitLength(), proven,
                    if (proven) "deterministic ≤ 2^64" else "Miller–Rabin (probable)"
                )
            )
        }
        val verified = product == n
        val millis = System.currentTimeMillis() - started
        val method = "trial division ≤ 50 000 + SQUFOF/Brent ρ"
        val detail = when {
            !verified -> "الضرب لا يعيد المدخل — النتيجة غير مقبولة"
            timedOut -> "انتهت المهلة قبل إكمال التحليل (${factors.size} عاملاً جزئياً)"
            else -> "تحليل كامل: ${factors.size} عاملاً أولياً متميزاً، أكبر عامل ${largest} بت"
        }
        return SmoothFit(n, factors, verified, largest, factors.size, millis, method, detail, complete && verified)
    }

    /** Pretty `p^e · q · …` rendering of a factorisation. */
    fun render(fit: SmoothFit): String {
        if (fit.factors.isEmpty()) return "—"
        return fit.factors.joinToString(" · ") { f ->
            if (f.exponent == 1) f.prime.toString() else "${f.prime}^${f.exponent}"
        }
    }

    // ------------------------------------------------------------------
    // φ(N) → p, q   (exact quadratic)
    // ------------------------------------------------------------------

    fun fromPhi(n: BigInteger, phi: BigInteger): Recovery {
        val started = System.currentTimeMillis()
        if (n < BigInteger.valueOf(4) || phi <= BigInteger.ZERO) {
            return Recovery(null, null, 0, 0, "φ(N) ⇒ p, q", "مدخلات خارج النطاق")
        }
        val sum = n.subtract(phi).add(BigInteger.ONE) // p + q
        val disc = sum.multiply(sum).subtract(n.shiftLeft(2))
        if (disc.signum() < 0) {
            return Recovery(null, null, 1, System.currentTimeMillis() - started, "مميّز سالب", "φ أكبر من اللازم لهذا N")
        }
        val root = NumberTheory.isqrt(disc)
        if (root.multiply(root) != disc) {
            return Recovery(
                null, null, 1, System.currentTimeMillis() - started,
                "φ(N) ⇒ معادلة تربيعية",
                "المميّز ليس مربعاً كاملاً ⇒ φ لا يطابق N"
            )
        }
        val p = sum.subtract(root).shiftRight(1)
        val q = sum.add(root).shiftRight(1)
        val ok = p > BigInteger.ONE && q > BigInteger.ONE && p.multiply(q) == n
        return Recovery(
            if (ok) p else null,
            if (ok) q else null,
            1,
            System.currentTimeMillis() - started,
            "x² − (N − φ + 1)·x + N = 0",
            if (ok) "p·q = N ✓ بالجذر التربيعي الصحيح فقط" else "الجذور لا تضرب إلى N"
        )
    }

    // ------------------------------------------------------------------
    // λ(N) → p, q   (divisors of λ, test d + 1 | N)
    // ------------------------------------------------------------------

    fun fromLambda(n: BigInteger, lambda: BigInteger, budgetMs: Long = 6_000): Recovery {
        val started = System.currentTimeMillis()
        val fit = factorSmooth(lambda, budgetMs)
        if (!fit.verified || fit.factors.isEmpty()) {
            return Recovery(null, null, 0, System.currentTimeMillis() - started, "λ ⇒ قواسم", fit.detail)
        }
        val limit = NumberTheory.isqrt(n).add(BigInteger.ONE)

        // Build the divisor set as a list, pruning anything already above √N.
        var divisors = arrayListOf(BigInteger.ONE)
        for (f in fit.factors) {
            val powers = ArrayList<BigInteger>(f.exponent + 1)
            var acc = BigInteger.ONE
            powers.add(acc)
            for (i in 1..f.exponent) {
                acc = acc.multiply(f.prime)
                powers.add(acc)
            }
            val next = ArrayList<BigInteger>(divisors.size * powers.size)
            for (d in divisors) {
                for (pw in powers) {
                    val candidate = d.multiply(pw)
                    if (candidate <= limit) next.add(candidate)
                }
            }
            divisors = next
            if (divisors.size > 400_000) break
        }
        divisors.sort()

        var tested = 0
        var p: BigInteger? = null
        var q: BigInteger? = null
        for (d in divisors) {
            if (tested % 4096 == 0 && System.currentTimeMillis() - started > budgetMs * 4) break
            val candidate = d.add(BigInteger.ONE)
            if (candidate <= BigInteger.ONE) continue
            tested++
            if (n.mod(candidate) == BigInteger.ZERO) {
                val other = n.divide(candidate)
                if (candidate > BigInteger.ONE && other > BigInteger.ONE && candidate.multiply(other) == n) {
                    if (candidate < other) {
                        p = candidate
                        q = other
                    } else {
                        p = other
                        q = candidate
                    }
                    break
                }
            }
        }
        val millis = System.currentTimeMillis() - started
        val ok = p != null && q != null
        return Recovery(
            p, q, tested, millis,
            "قواسم λ ثم d+1 | N",
            if (ok) "λ = ${render(fit)} — أكبر عامل ${fit.largestBits} بت ⇒ ${divisors.size} قاسماً فُحص"
            else "لا قاسم d من λ يحقق d+1 | N (λ قد لا يكون كاملاً)"
        )
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private fun isPrime(n: BigInteger): Boolean {
        if (n < BigInteger.TWO) return false
        if (n.bitLength() <= 64) return Certify.isPrime64(n.toLong())
        return NumberTheory.isPrime(n)
    }

    /** Brent's variant of Pollard's ρ for a BigInteger modulus. */
    private fun brentRho(n: BigInteger, seed: Long, deadline: Long): BigInteger? {
        if (n.mod(BigInteger.TWO).signum() == 0) return BigInteger.TWO
        val c = BigInteger.valueOf(seed % 97L + 1L)
        var y = BigInteger.valueOf(seed % 1_000L + 2L)
        val m = BigInteger.valueOf(128L)
        val one = BigInteger.ONE
        var g = one
        var r = 1L
        var x = BigInteger.ZERO
        var ys = BigInteger.ZERO
        val f = { v: BigInteger -> v.multiply(v).add(c).mod(n) }
        var steps = 0L
        while (g == one) {
            x = y
            var i = 0L
            while (i < r) {
                y = f(y)
                i++
            }
            var k = 0L
            var q = one
            while (k < r && g == one) {
                ys = y
                val block = minOf(128L, r - k)
                var j = 0L
                while (j < block) {
                    y = f(y)
                    q = q.multiply(x.subtract(y).abs()).mod(n)
                    j++
                    steps++
                }
                g = q.gcd(n)
                k += block
                if (steps % 8192 == 0L && System.currentTimeMillis() > deadline) return null
            }
            r *= 2
            if (r > 1L shl 24) return null
        }
        if (g == n) {
            do {
                ys = f(ys)
                g = x.subtract(ys).abs().gcd(n)
            } while (g == one)
        }
        return if (g == n) null else g
    }
}
