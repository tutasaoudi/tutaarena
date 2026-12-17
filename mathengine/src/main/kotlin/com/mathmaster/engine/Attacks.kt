package com.mathmaster.engine

import java.math.BigInteger

/**
 * Classical RSA attacks that need no sieving — each one verifies p·q = N before it
 * reports success.
 *
 *  · [Wiener]   — small private exponent d, via the continued fraction of e/N.
 *  · [BatchGcd] — one shared prime across a list of moduli.
 *  · [Lehman]   — deterministic split in about N^(1/3) steps.
 *  · [Pm1]      — Pollard's p−1, stage 1, caller-chosen bound.
 */
object Wiener {

    data class Result(
        val d: BigInteger?,
        val p: BigInteger?,
        val q: BigInteger?,
        val convergents: Int,
        val millis: Long,
        val verified: Boolean,
        val detail: String
    )

    fun attack(n: BigInteger, e: BigInteger, budgetMs: Long = 4_000): Result {
        val started = System.currentTimeMillis()
        if (n < BigInteger.valueOf(4) || e < BigInteger.ONE) {
            return Result(null, null, null, 0, 0, false, "مدخلات خارج النطاق")
        }
        var x = e
        var y = n
        var h2 = BigInteger.ZERO // h_{−2}
        var h1 = BigInteger.ONE  // h_{−1}
        var k2 = BigInteger.ONE  // k_{−2}
        var k1 = BigInteger.ZERO // k_{−1}
        var count = 0

        while (y.signum() != 0 && System.currentTimeMillis() - started < budgetMs) {
            val a = x.divide(y)
            val h = a.multiply(h1).add(h2)   // numerator of the convergent  = k
            val dd = a.multiply(k1).add(k2)  // denominator of the convergent = d
            h2 = h1
            h1 = h
            k2 = k1
            k1 = dd
            count++
            if (h.signum() != 0 && dd.signum() != 0) {
                val edMinus1 = e.multiply(dd).subtract(BigInteger.ONE)
                if (edMinus1.signum() >= 0 && edMinus1.mod(h).signum() == 0) {
                    val phi = edMinus1.divide(h)
                    val sum = n.subtract(phi).add(BigInteger.ONE)
                    val disc = sum.multiply(sum).subtract(n.shiftLeft(2))
                    if (disc.signum() >= 0) {
                        val root = NumberTheory.isPerfectSquare(disc)
                        if (root != null) {
                            val one = sum.subtract(root).shiftRight(1)
                            val two = sum.add(root).shiftRight(1)
                            if (one > BigInteger.ONE && two > BigInteger.ONE && one.multiply(two) == n) {
                                return Result(
                                    dd,
                                    if (one < two) one else two,
                                    if (one < two) two else one,
                                    count,
                                    System.currentTimeMillis() - started,
                                    true,
                                    "d = $dd (${dd.bitLength()} بت) من التقارب رقم $count"
                                )
                            }
                        }
                    }
                }
            }
            val rest = x.subtract(a.multiply(y))
            if (rest.signum() == 0) break
            x = y
            y = rest
        }
        return Result(
            null, null, null, count, System.currentTimeMillis() - started, false,
            "لا d صغير (< N^0.25 / 3) داخل $count تقارباً"
        )
    }
}

object BatchGcd {

    data class Hit(val i: Int, val j: Int, val factor: BigInteger)

    data class Result(
        val hits: List<Hit>,
        val millis: Long,
        val method: String,
        val detail: String
    )

    /** Shared-factor scan: gcd(nᵢ, ∏ nⱼ / nᵢ) for every modulus. */
    fun scan(values: List<BigInteger>, budgetMs: Long = 4_000): Result {
        val started = System.currentTimeMillis()
        val clean = values.filter { it > BigInteger.ONE }
        if (clean.size < 2) {
            return Result(emptyList(), 0, "product ÷ nᵢ", "يلزم مُدخلان على الأقل")
        }
        var product = BigInteger.ONE
        for (v in clean) product = product.multiply(v)
        val hits = ArrayList<Hit>()
        for (i in clean.indices) {
            if (System.currentTimeMillis() - started > budgetMs) break
            val rest = product.divide(clean[i])
            val g = clean[i].gcd(rest)
            if (g > BigInteger.ONE && g < clean[i]) {
                for (j in clean.indices) {
                    if (j == i) continue
                    val shared = clean[i].gcd(clean[j])
                    if (shared > BigInteger.ONE && shared < clean[i] && shared < clean[j]) {
                        val known = hits.any { (it.i == i && it.j == j) || (it.i == j && it.j == i) }
                        if (!known) hits.add(Hit(i, j, shared))
                    }
                }
            }
        }
        val millis = System.currentTimeMillis() - started
        return Result(
            hits, millis, "product ÷ nᵢ",
            if (hits.isEmpty()) "لا عامل مشترك بين ${clean.size} مُدخلاً" else "${hits.size} عامل مشترك مكتشف"
        )
    }
}

object Lehman {

    data class Result(
        val factor: BigInteger?,
        val iterations: Int,
        val millis: Long,
        val budget: BigInteger,
        val detail: String
    )

    fun cbrt(n: BigInteger): BigInteger {
        if (n < BigInteger.valueOf(8)) return BigInteger.ONE
        var x = BigInteger.ONE.shiftLeft(n.bitLength() / 3 + 1)
        val three = BigInteger.valueOf(3)
        while (true) {
            val y = x.shiftLeft(1).add(n.divide(x.multiply(x))).divide(three)
            if (y >= x) return x
            x = y
        }
    }

    fun factor(n: BigInteger, budgetMs: Long = 6_000): Result {
        val started = System.currentTimeMillis()
        if (n < BigInteger.valueOf(4)) return Result(null, 0, 0, BigInteger.ZERO, "خارج النطاق")
        if (n.mod(BigInteger.TWO).signum() == 0) return Result(BigInteger.TWO, 0, 0, BigInteger.ZERO, "زوجي")
        val square = NumberTheory.isPerfectSquare(n)
        if (square != null) return Result(square, 0, 0, BigInteger.ZERO, "مربع كامل")
        val bound = cbrt(n)
        val four = BigInteger.valueOf(4)
        var k = BigInteger.ONE
        var iterations = 0
        while (k <= bound) {
            if (System.currentTimeMillis() - started > budgetMs) break
            iterations++
            val fourKN = n.multiply(four).multiply(k)
            val a = NumberTheory.isqrt(fourKN).add(BigInteger.ONE)
            val b = NumberTheory.isPerfectSquare(a.multiply(a).subtract(fourKN))
            if (b != null) {
                for (candidate in listOf(a.add(b), a.subtract(b))) {
                    val g = candidate.gcd(n)
                    if (g > BigInteger.ONE && g < n) {
                        return Result(
                            g, iterations, System.currentTimeMillis() - started, bound,
                            "k = $k · مربع كامل ⇒ العامل ظهر بعد $iterations تكراراً"
                        )
                    }
                }
            }
            k = k.add(BigInteger.ONE)
        }
        return Result(
            null, iterations, System.currentTimeMillis() - started, bound,
            "أُنجز $iterations تكراراً من ${bound} قبل نفاد الميزانية"
        )
    }
}

object Pm1 {

    data class Result(
        val factor: BigInteger?,
        val b1: Int,
        val primesUsed: Int,
        val millis: Long,
        val detail: String
    )

    /** Stage-1 Pollard p−1: succeeds when p−1 is B1-smooth. */
    fun factor(n: BigInteger, b1: Int = 100_000, budgetMs: Long = 8_000): Result {
        val started = System.currentTimeMillis()
        if (n < BigInteger.valueOf(4)) return Result(null, b1, 0, 0, "خارج النطاق")
        val bound = b1.coerceIn(100, 2_000_000)
        val primes = NumberTheory.sieve(bound)
        var a = BigInteger.TWO
        var used = 0
        for (p in primes) {
            if (System.currentTimeMillis() - started > budgetMs) break
            var power = p.toLong()
            while (power <= bound / p) power *= p
            a = a.modPow(BigInteger.valueOf(power), n)
            used++
            if (used % 8 == 0 || p == primes.last()) {
                val g = a.subtract(BigInteger.ONE).gcd(n)
                if (g > BigInteger.ONE && g < n) {
                    return Result(
                        g, bound, used, System.currentTimeMillis() - started,
                        "p−1 ناعم حتى $bound · ظهر العامل بعد $used عدداً أولياً"
                    )
                }
                if (g == n) break
            }
        }
        return Result(
            null, bound, used, System.currentTimeMillis() - started,
            "لا عامل عند B1 = $bound (p−1 أقل نعومة من الحد، أو يلزم stage 2)"
        )
    }
}
