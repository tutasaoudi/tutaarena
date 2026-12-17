package com.mathmaster.engine

import java.math.BigInteger

/**
 * Special-form detection and parameter planning.
 *
 * * SNFS: n = a^d ± c with small c (a "special" number a computer algebra
 *   system can attack with the special number field sieve).
 * * GNFS: heuristic Cado-NFS style parameters (degree, bounds, large-prime
 *   bounds) estimated from the bit size.  These are planning values — the lab
 *   labels them as estimates and never claims a polynomial has been selected.
 */
object Snfs {

    data class SpecialForm(
        val base: BigInteger,
        val exponent: Int,
        val offset: BigInteger,
        val isSpecial: Boolean
    )

    data class Params(
        val bits: Int,
        val degree: Int,
        val lim0: Int,
        val lim1: Int,
        val lpb0: Int,
        val lpb1: Int,
        val mfb0: Int,
        val mfb1: Int,
        val lambda: Double,
        val type: String
    )

    fun detect(n: BigInteger): SpecialForm? {
        if (n < BigInteger.valueOf(16)) return null
        val maxK = minOf(12, n.bitLength())
        for (k in 4..maxK) {
            val root = kthRoot(n, k)
            if (root < BigInteger.valueOf(2)) continue
            val power = root.pow(k)
            val offset = n.subtract(power)
            if (offset.abs() <= BigInteger.valueOf(10_000)) {
                return SpecialForm(root, k, offset, offset.abs() <= BigInteger.valueOf(1_000))
            }
        }
        return null
    }

    fun params(n: BigInteger): Params {
        val bits = n.bitLength()
        val table: List<Triple<Int, IntArray, Int>> = listOf(
            Triple(120, intArrayOf(50_000, 100_000, 22, 22, 46, 46), 4),
            Triple(160, intArrayOf(120_000, 240_000, 23, 23, 48, 48), 5),
            Triple(200, intArrayOf(600_000, 1_200_000, 24, 25, 48, 50), 5),
            Triple(260, intArrayOf(1_000_000, 2_000_000, 25, 25, 50, 52), 5),
            Triple(320, intArrayOf(2_000_000, 4_000_000, 26, 26, 52, 54), 6),
            Triple(400, intArrayOf(5_000_000, 10_000_000, 27, 27, 54, 56), 6),
            Triple(Int.MAX_VALUE, intArrayOf(10_000_000, 20_000_000, 28, 28, 56, 58), 6)
        )
        val row = table.first { bits <= it.first }
        val v = row.second
        return Params(
            bits = bits,
            degree = row.third,
            lim0 = v[0],
            lim1 = v[1],
            lpb0 = v[2],
            lpb1 = v[3],
            mfb0 = v[4],
            mfb1 = v[5],
            lambda = 2.6,
            type = if (detect(n)?.isSpecial == true) "snfs-candidate/gnfs" else "gnfs"
        )
    }

    fun cadoParamsText(n: BigInteger, threads: Int = 4, special: SpecialForm? = null): String {
        val p = params(n)
        val sb = StringBuilder()
        sb.appendLine("# MATH MASTER — Cado-NFS parameter estimate (heuristic, not a proof of optimality)")
        sb.appendLine("# N has ${n.bitLength()} bits")
        sb.appendLine("name = mathmaster-${p.bits}")
        sb.appendLine("type = ${p.type}")
        sb.appendLine("n = $n")
        sb.appendLine()
        if (special != null) {
            sb.appendLine("# special form detected: ${special.base}^${special.exponent} ${if (special.offset.signum() < 0) "-" else "+"} ${special.offset.abs()}")
            sb.appendLine("# supply the special polynomial pair here (polyselect for SNFS)")
        } else {
            sb.appendLine("# polynomial pair: run tasks.polyselect (degree ${p.degree}) before sieving")
        }
        sb.appendLine("tasks.polyselect.degree = ${p.degree}")
        sb.appendLine("tasks.sieve.lim0 = ${p.lim0}")
        sb.appendLine("tasks.sieve.lim1 = ${p.lim1}")
        sb.appendLine("tasks.sieve.lpb0 = ${p.lpb0}")
        sb.appendLine("tasks.sieve.lpb1 = ${p.lpb1}")
        sb.appendLine("tasks.sieve.mfb0 = ${p.mfb0}")
        sb.appendLine("tasks.sieve.mfb1 = ${p.mfb1}")
        sb.appendLine("tasks.sieve.lambda0 = ${p.lambda}")
        sb.appendLine("tasks.sieve.lambda1 = ${p.lambda}")
        sb.appendLine("tasks.sieve.ncurves0 = 15")
        sb.appendLine("tasks.sieve.ncurves1 = 20")
        sb.appendLine("tasks.threads = $threads")
        sb.appendLine("slaves = $threads")
        return sb.toString()
    }

    fun kthRoot(n: BigInteger, k: Int): BigInteger {
        if (n.signum() == 0) return BigInteger.ZERO
        var x = BigInteger.ONE.shiftLeft((n.bitLength() + k - 1) / k)
        val kBig = BigInteger.valueOf(k.toLong())
        while (true) {
            val y = x.multiply(kBig.subtract(BigInteger.ONE))
                .add(n.divide(x.pow(k - 1)))
                .divide(kBig)
            if (y >= x) break
            x = y
        }
        while (x.pow(k) > n) x = x.subtract(BigInteger.ONE)
        while (x.add(BigInteger.ONE).pow(k) <= n) x = x.add(BigInteger.ONE)
        return x
    }
}

/** Deterministic RSA-style challenge generation (same seed → same modulus). */
object RsaChallenges {

    data class Challenge(val id: String, val label: String, val bits: Int, val smallFactorBits: Int)

    val ALL = listOf(
        Challenge("rsa116", "116-bit", 116, 58),
        Challenge("rsa140", "140-bit", 140, 70),
        Challenge("rsa196", "196-bit balanced", 196, 98),
        Challenge("rsa196u", "196-bit unbalanced", 196, 48),
        Challenge("rsa200", "200-bit", 200, 100),
        Challenge("rsa256", "256-bit", 256, 128),
        Challenge("rsa384", "384-bit", 384, 192),
        Challenge("rsa512", "512-bit", 512, 256)
    )

    fun generate(challenge: Challenge): BigInteger {
        val seed = challenge.id.hashCode().toLong()
        val p = prime("${challenge.id}-p", challenge.smallFactorBits)
        val qBits = (challenge.bits - challenge.smallFactorBits).coerceAtLeast(8)
        val q = prime("${challenge.id}-q", qBits)
        val product = p.multiply(q)
        // make sure the product really has the advertised length
        return if (product.bitLength() == challenge.bits) product else product.setBit(challenge.bits - 1)
    }

    private fun prime(tag: String, bits: Int): BigInteger {
        val random = java.util.Random(tag.hashCode().toLong() * 31 + bits)
        var candidate = BigInteger(bits, random).setBit(bits - 1).setBit(bits - 2)
        candidate = candidate.nextProbablePrime()
        while (!NumberTheory.isPrime(candidate)) candidate = candidate.nextProbablePrime()
        return candidate
    }
}
