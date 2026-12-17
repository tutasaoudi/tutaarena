package com.mathmaster.engine

import java.math.BigInteger

/**
 * Coppersmith's partial-key-exposure attack: given N and the high bits p̂ of a
 * prime factor p = p̂ + x₀ with |x₀| < 2^u, build the Howgrave–Graham lattice
 *
 *     g_i(x) = N^(m−i) · (x + p̂)^i     i = 0 … m−1
 *     h_k(x) = x^k · (x + p̂)^m         k = 0 … t
 *
 * scale x → X·x, reduce with exact integer LLL, turn the short vectors back into
 * polynomials and read their integer roots.  Every lattice vector vanishes at x₀
 * modulo p^m, so a vector short enough to satisfy |g(x₀)| < p^m / √dim has x₀ as an
 * honest integer root.  p and q are returned only after p·q = N is checked.
 */
object Coppersmith {

    data class Result(
        val p: BigInteger?,
        val q: BigInteger?,
        val m: Int,
        val t: Int,
        val dimension: Int,
        val unknownBits: Int,
        val swaps: Int,
        val rootBits: Int,
        val millis: Long,
        val verified: Boolean,
        val detail: String
    ) {
        val success: Boolean get() = verified && p != null && q != null
    }

    private fun polyMultiply(a: List<BigInteger>, b: List<BigInteger>): List<BigInteger> {
        val out = MutableList(a.size + b.size - 1) { BigInteger.ZERO }
        for (i in a.indices) {
            if (a[i].signum() == 0) continue
            for (j in b.indices) {
                if (b[j].signum() == 0) continue
                out[i + j] = out[i + j].add(a[i].multiply(b[j]))
            }
        }
        return out
    }

    private fun polyPower(base: List<BigInteger>, exponent: Int): List<BigInteger> {
        var acc = listOf(BigInteger.ONE)
        for (i in 0 until exponent) acc = polyMultiply(acc, base)
        return acc
    }

    private fun buildLattice(
        n: BigInteger,
        p0: BigInteger,
        x: BigInteger,
        m: Int,
        t: Int
    ): List<Array<BigInteger>> {
        val dim = m + t + 1
        val xPows = Array(dim) { BigInteger.ONE }
        for (j in 1 until dim) xPows[j] = xPows[j - 1].multiply(x)
        val f = listOf(p0, BigInteger.ONE)
        val basis = ArrayList<Array<BigInteger>>(dim)

        for (i in 0 until m) {
            val nPow = n.pow(m - i)
            val fPow = polyPower(f, i)
            val row = Array(dim) { BigInteger.ZERO }
            for (j in fPow.indices) {
                row[j] = nPow.multiply(fPow[j]).multiply(xPows[j])
            }
            basis.add(row)
        }
        val fm = polyPower(f, m)
        for (k in 0..t) {
            val row = Array(dim) { BigInteger.ZERO }
            for (j in fm.indices) {
                val col = j + k
                if (col < dim) row[col] = fm[j].multiply(xPows[col])
            }
            basis.add(row)
        }
        return basis
    }

    /** Tries the usual (m, t) ladder and returns the first combination that factors N. */
    fun knownHighBits(
        n: BigInteger,
        p0: BigInteger,
        unknownBits: Int,
        budgetMs: Long = 10_000
    ): Result {
        val started = System.currentTimeMillis()
        if (n < BigInteger.valueOf(4) || unknownBits < 1) {
            return Result(null, null, 0, 0, 0, unknownBits, 0, 0, 0, false, "مدخلات خارج النطاق")
        }
        val x = BigInteger.ONE.shiftLeft(unknownBits)
        val ladder = listOf(Pair(2, 1), Pair(3, 2), Pair(4, 3))
        var lastM = 0
        var lastT = 0
        var lastDim = 0
        var swaps = 0
        var rootBits = 0

        for ((m, t) in ladder) {
            if (System.currentTimeMillis() - started > budgetMs) break
            lastM = m
            lastT = t
            lastDim = m + t + 1
            val basis = buildLattice(n, p0, x, m, t)
            val reduced = Lll.reduce(basis, budgetMs = (budgetMs - (System.currentTimeMillis() - started)).coerceAtLeast(1_000))
            swaps += reduced.swaps
            val xPows = Array(lastDim) { BigInteger.ONE }
            for (j in 1 until lastDim) xPows[j] = xPows[j - 1].multiply(x)

            for (row in reduced.basis.take(3)) {
                val coeffs = ArrayList<BigInteger>(lastDim)
                var exact = true
                for (j in 0 until lastDim) {
                    val divide = row[j].divideAndRemainder(xPows[j])
                    if (divide[1].signum() != 0) {
                        exact = false
                        break
                    }
                    coeffs.add(divide[0])
                }
                if (!exact) continue
                val roots = PolyRoots.integerRoots(coeffs, x.negate(), x, budgetMs = 2_000)
                for (root in roots.roots) {
                    val candidate = p0.add(root)
                    if (candidate <= BigInteger.ONE || candidate >= n) continue
                    val g = candidate.gcd(n)
                    if (g > BigInteger.ONE && g < n) {
                        val other = n.divide(g)
                        if (g.multiply(other) == n) {
                            val millis = System.currentTimeMillis() - started
                            return Result(
                                g, other, m, t, lastDim, unknownBits, swaps, root.bitLength(), millis, true,
                                "LLL ${lastDim}×${lastDim} (m = $m, t = $t) · الجذر x₀ = $root (${root.bitLength()} بت) · p·q = N ✓"
                            )
                        }
                    }
                }
            }
        }
        val millis = System.currentTimeMillis() - started
        return Result(
            null, null, lastM, lastT, lastDim, unknownBits, swaps, rootBits, millis, false,
            "لم يُعثر على جذر صغير ضمن X = 2^$unknownBits (الحد النظري ≈ N^(1/4)؛ جرّب بتات مجهولة أقل)"
        )
    }
}
