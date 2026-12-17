package com.mathmaster.engine

import java.math.BigInteger

/**
 * Exact integer LLL reduction (Cohen, *A Course in Computational Algebraic Number
 * Theory*, algorithm 2.6.3 — the integral version that keeps everything in ℤ and
 * never touches floating point).
 *
 * Used by the Coppersmith lattice in [Coppersmith].  The implementation keeps the
 * Gram–Schmidt data as exact integers (the D and λ tables), so the reduced basis is
 * provably a basis of the same lattice: no rounding, no silent loss of a vector.
 */
object Lll {

    data class Result(
        val basis: List<Array<BigInteger>>,
        val swaps: Int,
        val millis: Long,
        val delta: String,
        val converged: Boolean
    )

    fun reduce(
        input: List<Array<BigInteger>>,
        deltaNum: Long = 99L,
        deltaDen: Long = 100L,
        budgetMs: Long = 8_000
    ): Result {
        val started = System.currentTimeMillis()
        val n = input.size
        if (n <= 1) {
            return Result(input.map { it.copyOf() }, 0, 0, "99/100", true)
        }
        val cols = input[0].size
        val basis = input.map { it.copyOf() }.toMutableList()
        val dNum = BigInteger.valueOf(deltaNum)
        val dDen = BigInteger.valueOf(deltaDen)
        val deadline = started + budgetMs

        val det = Array(n + 1) { BigInteger.ONE }
        val lambda = Array(n) { Array(n) { BigInteger.ZERO } }

        for (i in 0 until n) {
            for (j in 0..i) {
                var u = dot(basis[i], basis[j])
                for (k in 0 until j) {
                    if (det[k].signum() == 0) {
                        return Result(basis, 0, System.currentTimeMillis() - started, "99/100", false)
                    }
                    u = det[k + 1].multiply(u).subtract(lambda[i][k].multiply(lambda[j][k])).divide(det[k])
                }
                if (j < i) lambda[i][j] = u else det[i + 1] = u
            }
        }

        fun sizeReduce(k: Int, l: Int) {
            val denom = det[l + 1]
            if (denom.signum() == 0) return
            val lam = lambda[k][l]
            val absLam = lam.abs()
            if (absLam.shiftLeft(1) > denom) {
                var q = absLam.shiftLeft(1).add(denom).divide(denom.shiftLeft(1))
                if (lam.signum() < 0) q = q.negate()
                for (c in 0 until cols) {
                    basis[k][c] = basis[k][c].subtract(q.multiply(basis[l][c]))
                }
                lambda[k][l] = lambda[k][l].subtract(q.multiply(denom))
                for (j in 0 until l) {
                    lambda[k][j] = lambda[k][j].subtract(q.multiply(lambda[l][j]))
                }
            }
        }

        var k = 1
        var swaps = 0
        val maxIter = maxOf(2_000, n * n * 60)
        var iter = 0
        var converged = true

        while (k < n) {
            if (iter++ > maxIter || System.currentTimeMillis() > deadline) {
                converged = false
                break
            }
            sizeReduce(k, k - 1)
            val lam = lambda[k][k - 1]
            val lhs = dDen.multiply(det[k + 1].multiply(det[k - 1]).add(lam.multiply(lam)))
            val rhs = dNum.multiply(det[k]).multiply(det[k])
            if (lhs < rhs && det[k].signum() != 0) {
                val tmp = basis[k - 1]
                basis[k - 1] = basis[k]
                basis[k] = tmp
                for (j in 0 until k - 1) {
                    val t = lambda[k - 1][j]
                    lambda[k - 1][j] = lambda[k][j]
                    lambda[k][j] = t
                }
                val b = det[k + 1].multiply(det[k - 1]).add(lam.multiply(lam)).divide(det[k])
                for (i in k + 1 until n) {
                    val t = lambda[i][k]
                    lambda[i][k] = det[k + 1].multiply(lambda[i][k - 1]).subtract(lam.multiply(t)).divide(det[k])
                    lambda[i][k - 1] = det[k - 1].multiply(t).add(lam.multiply(lambda[i][k - 1])).divide(det[k])
                }
                det[k] = b
                swaps++
                if (k > 1) k--
            } else {
                for (l in k - 2 downTo 0) sizeReduce(k, l)
                k++
            }
        }

        return Result(
            basis,
            swaps,
            System.currentTimeMillis() - started,
            "$deltaNum/$deltaDen",
            converged
        )
    }

    fun dot(a: Array<BigInteger>, b: Array<BigInteger>): BigInteger {
        var sum = BigInteger.ZERO
        for (i in a.indices) {
            if (a[i].signum() != 0) sum = sum.add(a[i].multiply(b[i]))
        }
        return sum
    }

    /** Squared Euclidean norm, without the square root. */
    fun normSquared(row: Array<BigInteger>): BigInteger {
        var sum = BigInteger.ZERO
        for (v in row) sum = sum.add(v.multiply(v))
        return sum
    }

    fun normBits(row: Array<BigInteger>): Int {
        val ns = normSquared(row)
        return if (ns.signum() == 0) 0 else (ns.bitLength() + 1) / 2
    }
}
