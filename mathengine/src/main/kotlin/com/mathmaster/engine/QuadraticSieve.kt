package com.mathmaster.engine

import java.math.BigInteger

/**
 * Single-polynomial quadratic sieve with the single-large-prime (1LP) variation.
 *
 * Steps (all real arithmetic, no placeholders):
 *  1. build a factor base of primes p ≤ B with (n | p) = 1,
 *  2. walk x = ⌈√n⌉, 2⌈√n⌉, … and trial-divide Q(x) = x² − n over the base,
 *  3. keep full relations and partial relations (a single extra prime ≤ 2·B²),
 *  4. pair partial relations that share their large prime so it cancels,
 *  5. solve the resulting GF(2) system ([Gf2]) and take gcd(X − Y, n).
 *
 * This is the classic QS, not the multiple-polynomial SIQS: the lab names the
 * difference in its report instead of calling one the other.
 */
object QuadraticSieve {

    data class Result(
        val factor: BigInteger?,
        val millis: Long,
        val factorBaseSize: Int,
        val fullRelations: Int,
        val partialRelations: Int,
        val combinedRelations: Int,
        val dependencies: Int,
        val attempted: Long,
        val spectral: Spectral.Summary?,
        val linearAlgebra: String,
        val note: String,
        val heartbeat: Heartbeat.Table? = null,
        val gram: MatrixAudit.Gram? = null
    )

    private data class Relation(val x: BigInteger, val y: BigInteger, val parity: LongArray)

    /** Odd primes p ≤ bound with (n | p) = 1 — the classic QS factor base. */
    fun factorBase(n: BigInteger, bound: Int): List<Int> {
        val base = ArrayList<Int>()
        for (p in NumberTheory.sieve(bound)) {
            if (p == 2) continue
            val euler = n.modPow(BigInteger.valueOf((p - 1) / 2L), BigInteger.valueOf(p.toLong()))
            if (euler == BigInteger.ONE) base.add(p)
        }
        return base
    }

    fun recommendedBound(bits: Int): Int = when {
        bits <= 30 -> 100
        bits <= 40 -> 300
        bits <= 50 -> 800
        bits <= 60 -> 1_500
        bits <= 70 -> 3_000
        else -> 6_000
    }

    fun factor(n: BigInteger, budgetMs: Long = 5_000, targetRelations: Int = 200): Result {
        val started = System.currentTimeMillis()
        val deadline = started + budgetMs
        val bound = recommendedBound(n.bitLength())
        val base = factorBase(n, bound)
        val cols = base.size
        val baseBig = base.map { BigInteger.valueOf(it.toLong()) }
        val full = ArrayList<Relation>()
        val partials = HashMap<BigInteger, Relation>()
        val combined = ArrayList<Relation>()
        val root = NumberTheory.isqrt(n)
        var x = if (root.multiply(root) == n) root else root.add(BigInteger.ONE)
        var q = x.multiply(x).subtract(n)
        val two = BigInteger.valueOf(2)
        var attempted = 0L
        var lpBound = BigInteger.valueOf(bound.toLong()).multiply(BigInteger.valueOf(bound.toLong()))
            .multiply(two)

        while ((full.size + combined.size) < targetRelations && System.currentTimeMillis() < deadline) {
            attempted++
            if (attempted % 512L == 0L && System.currentTimeMillis() > deadline) break
            var remainder = q
            val exponents = IntArray(cols)
            var smooth = true
            for (i in 0 until cols) {
                val p = baseBig[i]
                if (remainder.mod(p) == BigInteger.ZERO) {
                    var e = 0
                    while (remainder.mod(p) == BigInteger.ZERO) {
                        remainder = remainder.divide(p)
                        e++
                    }
                    exponents[i] = e
                }
                if (remainder == BigInteger.ONE) break
            }
            if (remainder != BigInteger.ONE) {
                // partial relation: exactly one leftover prime inside the LP bound
                if (remainder <= lpBound && NumberTheory.isPrime(remainder) && remainder.bitLength() <= 62) {
                    var y = BigInteger.ONE
                    val parity = Gf2.newRow(cols)
                    for (i in 0 until cols) {
                        if (exponents[i] > 0) {
                            if (exponents[i] % 2 == 1) Gf2.setBit(parity, i)
                            y = y.multiply(baseBig[i].modPow(BigInteger.valueOf((exponents[i] / 2).toLong()), n)).mod(n)
                        }
                    }
                    val current = Relation(x, y, parity)
                    val previous = partials[remainder]
                    if (previous == null) {
                        partials[remainder] = current
                    } else {
                        partials.remove(remainder)
                        val parity2 = Gf2.newRow(cols)
                        for (k in parity2.indices) parity2[k] = parity[k] xor previous.parity[k]
                        combined.add(
                            Relation(
                                x.multiply(previous.x).mod(n),
                                y.multiply(previous.y).multiply(remainder).mod(n),
                                parity2
                            )
                        )
                    }
                }
            } else {
                var y = BigInteger.ONE
                val parity = Gf2.newRow(cols)
                for (i in 0 until cols) {
                    if (exponents[i] > 0) {
                        if (exponents[i] % 2 == 1) Gf2.setBit(parity, i)
                        y = y.multiply(baseBig[i].modPow(BigInteger.valueOf((exponents[i] / 2).toLong()), n)).mod(n)
                    }
                }
                full.add(Relation(x, y, parity))
            }
            x = x.add(BigInteger.ONE)
            q = q.add(x.shiftLeft(1)).subtract(BigInteger.ONE) // Q(x+1) = Q(x) + 2x + 1 with new x
        }

        val all = full + combined
        val hb = Heartbeat.fromRelations(all.map { it.parity }, cols)
        val gm = MatrixAudit.gram(all.map { it.parity }, cols)
        val millis = System.currentTimeMillis() - started
        if (all.isEmpty()) {
            return Result(
                null, millis, cols, full.size, partials.size, combined.size, 0, attempted, null,
                "none", "لم تُجمع أي علاقة ضمن الميزانية / no relations collected", hb, gm
            )
        }
        val spectral = Spectral.analyse(all.map { it.parity }, cols)
        if (all.size < 3) {
            return Result(
                null, millis, cols, full.size, partials.size, combined.size, 0, attempted, spectral,
                "none", "علاقات غير كافية / not enough relations for a dependency", hb, gm
            )
        }
        val deps = Gf2.dependencies(all.map { it.parity }, cols, 8)
        for (dep in deps.combinations) {
            var xAcc = BigInteger.ONE
            var yAcc = BigInteger.ONE
            for (i in dep.indices) {
                if (dep[i]) {
                    xAcc = xAcc.multiply(all[i].x).mod(n)
                    yAcc = yAcc.multiply(all[i].y).mod(n)
                }
            }
            val g = xAcc.subtract(yAcc).abs().gcd(n)
            if (g > BigInteger.ONE && g < n) {
                return Result(
                    g, millis, cols, full.size, partials.size, combined.size,
                    deps.combinations.size, attempted, spectral, deps.method,
                    "تم إيجاد عامل من علاقة تربيعية / factor from a quadratic congruence", hb, gm
                )
            }
            val g2 = xAcc.add(yAcc).gcd(n)
            if (g2 > BigInteger.ONE && g2 < n) {
                return Result(
                    g2, millis, cols, full.size, partials.size, combined.size,
                    deps.combinations.size, attempted, spectral, deps.method,
                    "تم إيجاد عامل من علاقة تربيعية / factor from a quadratic congruence", hb, gm
                )
            }
        }
        return Result(
            null, millis, cols, full.size, partials.size, combined.size,
            deps.combinations.size, attempted, spectral, deps.method,
            "لم تُنتج الاعتماديات عاملاً غير بسيط / no non-trivial factor from ${deps.combinations.size} dependencies",
            hb,
            gm
        )
    }
}
