package com.mathmaster.engine

/**
 * The Riemann zeta function on the critical line, computed offline.
 *
 * ζ(s) is evaluated with the Euler–Maclaurin expansion
 *
 *   ζ(s) = Σ_{n<N} n^{-s} + N^{1-s}/(s-1) + ½N^{-s}
 *          + Σ_{k=1..K} B_{2k}/(2k)! · (s)_{2k-1} · N^{-s-2k+1}
 *
 * (N = 30, K = 10 gives ~1e-12 for |t| ≤ 60 in double precision).  Zeros are
 * located as sign changes of the real Hardy Z function
 *
 *   Z(t) = e^{iθ(t)} ζ(½ + it),   θ(t) = t/2·ln(t/2π) − t/2 − π/8,
 *
 * then refined by bisection.  Every zero reported here is a zero the run
 * actually found; the known reference values are only used to show the error.
 */
object Zeta {

    private val BERNOULLI_EVEN = doubleArrayOf(
        1.0 / 6.0,          // B2/2!
        -1.0 / 30.0,        // B4/4!
        1.0 / 42.0,         // B6/6!
        -1.0 / 30.0,
        5.0 / 66.0,
        -691.0 / 2730.0,
        7.0 / 6.0,
        -3617.0 / 510.0,
        43867.0 / 798.0,
        -174611.0 / 330.0
    )

    private val FACTORIAL = DoubleArray(22).also {
        it[0] = 1.0
        for (k in 1 until it.size) it[k] = it[k - 1] * k
    }

    data class Zero(val index: Int, val t: Double, val residual: Double, val reference: Double?)

    data class Value(val re: Double, val im: Double)

    /** ζ(σ + it) for σ = 1/2 (the only place the lab uses it) and general σ. */
    fun zeta(sigma: Double, t: Double, n: Int = 30, terms: Int = 10): Value {
        var re = 0.0
        var im = 0.0
        val upper = n.coerceAtLeast(2)
        for (k in 1 until upper) {
            val ln = Math.log(k.toDouble())
            val magnitude = Math.exp(-sigma * ln)
            val angle = -t * ln
            re += magnitude * Math.cos(angle)
            im += magnitude * Math.sin(angle)
        }
        val lnN = Math.log(upper.toDouble())
        // N^{1-s}/(s-1)
        val mag = Math.exp((1.0 - sigma) * lnN)
        val nr = mag * Math.cos(-t * lnN)
        val ni = mag * Math.sin(-t * lnN)
        val dr = sigma - 1.0
        val denom = dr * dr + t * t
        re += (nr * dr + ni * t) / denom
        im += (ni * dr - nr * t) / denom
        // + ½ N^{-s}
        val mag2 = Math.exp(-sigma * lnN)
        re += 0.5 * mag2 * Math.cos(-t * lnN)
        im += 0.5 * mag2 * Math.sin(-t * lnN)
        // Bernoulli corrections
        val limit = terms.coerceIn(0, BERNOULLI_EVEN.size)
        for (k in 1..limit) {
            var pr = 1.0
            var pi = 0.0
            for (j in 0 until 2 * k - 1) {
                val ar = sigma + j
                val ai = t
                val nr2 = pr * ar - pi * ai
                val ni2 = pr * ai + pi * ar
                pr = nr2
                pi = ni2
            }
            val coefficient = BERNOULLI_EVEN[k - 1] / FACTORIAL[2 * k]
            val pw = Math.pow(upper.toDouble(), (-sigma - 2 * k + 1).toDouble())
            val angle = -t * lnN
            val cr = coefficient * pw * Math.cos(angle)
            val ci = coefficient * pw * Math.sin(angle)
            re += pr * cr - pi * ci
            im += pr * ci + pi * cr
        }
        return Value(re, im)
    }

    fun theta(t: Double): Double {
        if (t <= 0.0) return 0.0
        return t / 2.0 * Math.log(t / (2.0 * Math.PI)) - t / 2.0 - Math.PI / 8.0
    }

    /** Hardy's Z function — real on the critical line. */
    fun hardyZ(t: Double): Double {
        if (t <= 0.0) return 0.0
        val value = zeta(0.5, t)
        val angle = theta(t)
        return Math.cos(angle) * value.re - Math.sin(angle) * value.im
    }

    /** First [count] zeros on the critical line with t in (0, [limit]). */
    fun zeros(count: Int = 10, limit: Double = 60.0, step: Double = 0.05): List<Zero> {
        val out = ArrayList<Zero>()
        var t = 10.0
        var previous = hardyZ(t)
        while (out.size < count && t < limit) {
            val next = t + step
            val current = hardyZ(next)
            if (previous == 0.0) {
                out.add(Zero(out.size + 1, t, 0.0, reference(out.size)))
            } else if (previous * current < 0.0) {
                var a = t
                var b = next
                var fa = previous
                repeat(90) {
                    val mid = (a + b) / 2.0
                    val fm = hardyZ(mid)
                    if (fa * fm <= 0.0) {
                        b = mid
                    } else {
                        a = mid
                        fa = fm
                    }
                }
                val root = (a + b) / 2.0
                out.add(Zero(out.size + 1, root, Math.abs(hardyZ(root)), reference(out.size)))
            }
            previous = current
            t = next
        }
        return out
    }

    /** The published values, used only to report the error of this implementation. */
    fun reference(index: Int): Double? = when (index) {
        0 -> 14.134725142
        1 -> 21.022039639
        2 -> 25.010857580
        3 -> 30.424876126
        4 -> 32.935061588
        5 -> 37.586178159
        6 -> 40.918719012
        7 -> 43.327073281
        8 -> 48.005150881
        9 -> 49.773832478
        else -> null
    }
}
