package com.mathmaster.engine

import java.math.BigInteger

/**
 * Exact integer roots of an integer polynomial inside an integer box.
 *
 * Square-free-ness is not required: the routine builds the Sturm chain over ℚ and
 * counts roots in half-integer brackets, so a double root (which never changes the
 * sign) is still isolated.  Every reported value k comes with g(k) = 0 verified in
 * exact rational arithmetic — no floating point anywhere.
 */
object PolyRoots {

    data class Outcome(
        val roots: List<BigInteger>,
        val nodes: Int,
        val millis: Long,
        val detail: String
    )

    /** Exact rational with a positive denominator. */
    private class Frac private constructor(val num: BigInteger, val den: BigInteger) {

        companion object {
            val ZERO = Frac(BigInteger.ZERO, BigInteger.ONE)
            val ONE = Frac(BigInteger.ONE, BigInteger.ONE)
            val HALF = Frac(BigInteger.ONE, BigInteger.TWO)
            fun of(v: BigInteger): Frac = Frac(v, BigInteger.ONE)
            fun of(v: Long): Frac = Frac(BigInteger.valueOf(v), BigInteger.ONE)
            fun make(num: BigInteger, den: BigInteger): Frac {
                var n = num
                var d = den
                if (d.signum() < 0) {
                    n = n.negate()
                    d = d.negate()
                }
                val g = n.gcd(d)
                if (g > BigInteger.ONE) {
                    n = n.divide(g)
                    d = d.divide(g)
                }
                return Frac(n, d)
            }
        }

        operator fun plus(o: Frac): Frac = make(num.multiply(o.den).add(o.num.multiply(den)), den.multiply(o.den))
        operator fun minus(o: Frac): Frac = make(num.multiply(o.den).subtract(o.num.multiply(den)), den.multiply(o.den))
        operator fun times(o: Frac): Frac = make(num.multiply(o.num), den.multiply(o.den))
        operator fun div(o: Frac): Frac = make(num.multiply(o.den), den.multiply(o.num))
        fun signum(): Int = num.signum()
        fun isZero(): Boolean = num.signum() == 0
    }

    private fun trim(poly: List<Frac>): List<Frac> {
        var end = poly.size
        while (end > 1 && poly[end - 1].isZero()) end--
        return poly.subList(0, end).toList()
    }

    private fun isZeroPoly(poly: List<Frac>): Boolean = poly.size == 1 && poly[0].isZero()

    private fun evaluate(poly: List<Frac>, x: Frac): Frac {
        var acc = Frac.ZERO
        for (i in poly.indices.reversed()) acc = acc.times(x).plus(poly[i])
        return acc
    }

    private fun derivative(poly: List<Frac>): List<Frac> {
        if (poly.size <= 1) return listOf(Frac.ZERO)
        val out = ArrayList<Frac>(poly.size - 1)
        for (i in 1 until poly.size) {
            out.add(Frac.make(poly[i].num.multiply(BigInteger.valueOf(i.toLong())), poly[i].den))
        }
        return trim(out)
    }

    private fun remainder(a: List<Frac>, b: List<Frac>): List<Frac> {
        var rest = trim(a)
        val divisor = trim(b)
        if (isZeroPoly(divisor)) return listOf(Frac.ZERO)
        while (rest.size >= divisor.size && !isZeroPoly(rest)) {
            val shift = rest.size - divisor.size
            val factor = Frac.make(rest[rest.size - 1].num.multiply(divisor[divisor.size - 1].den),
                rest[rest.size - 1].den.multiply(divisor[divisor.size - 1].num))
            val scaled = ArrayList<Frac>(rest.size)
            for (i in 0 until shift) scaled.add(rest[i])
            for (i in divisor.indices) {
                val subtract = factor.times(divisor[i])
                val index = i + shift
                val current = if (index < rest.size) rest[index] else Frac.ZERO
                scaled.add(current.minus(subtract))
            }
            rest = trim(scaled)
            if (isZeroPoly(rest)) break
        }
        return rest
    }

    private fun sturmChain(poly: List<Frac>): List<List<Frac>> {
        val chain = ArrayList<List<Frac>>()
        chain.add(poly)
        val d = derivative(poly)
        if (isZeroPoly(d)) return chain
        chain.add(d)
        while (true) {
            val r = remainder(chain[chain.size - 2], chain[chain.size - 1])
            if (isZeroPoly(r)) break
            chain.add(trim(r.map { Frac.make(it.num.negate(), it.den) }))
            if (chain[chain.size - 1].size == 1) break
        }
        return chain
    }

    private fun variations(chain: List<List<Frac>>, x: Frac): Int {
        var previous = 0
        var changes = 0
        for (poly in chain) {
            val sign = evaluate(poly, x).signum()
            if (sign == 0) continue
            if (previous != 0 && sign != previous) changes++
            previous = sign
        }
        return changes
    }

    fun integerRoots(
        coeffs: List<BigInteger>,
        lo: BigInteger,
        hi: BigInteger,
        budgetMs: Long = 3_000
    ): Outcome {
        val started = System.currentTimeMillis()
        if (coeffs.isEmpty()) return Outcome(emptyList(), 0, 0, "متعددة حدود فارغة")
        val poly = trim(coeffs.map { Frac.of(it) })
        val degree = poly.size - 1
        if (degree <= 0) return Outcome(emptyList(), 0, 0, "درجة صفر — لا جذور")
        if (lo > hi) return Outcome(emptyList(), 0, 0, "مجال مقلوب")

        val chain = sturmChain(poly)
        val found = LinkedHashSet<BigInteger>()
        val stack = ArrayDeque<Pair<BigInteger, BigInteger>>()
        stack.addLast(Pair(lo, hi))
        var nodes = 0
        var stopped = false

        while (stack.isNotEmpty()) {
            if (nodes > 50_000 || System.currentTimeMillis() - started > budgetMs) {
                stopped = true
                break
            }
            nodes++
            val (a, b) = stack.removeLast()
            val lowV = variations(chain, Frac.of(a).minus(Frac.HALF))
            val highV = variations(chain, Frac.of(b).plus(Frac.HALF))
            if (lowV - highV <= 0) continue
            if (a == b) {
                if (evaluate(poly, Frac.of(a)).isZero()) found.add(a)
                continue
            }
            val mid = a.add(b).shiftRight(1)
            stack.addLast(Pair(a, mid))
            stack.addLast(Pair(mid.add(BigInteger.ONE), b))
        }

        val millis = System.currentTimeMillis() - started
        val roots = found.sorted()
        val detail = buildString {
            append("درجة $degree · عقد $nodes · ${roots.size} جذراً صحيحاً")
            if (stopped) append(" · توقف عند الميزانية")
        }
        return Outcome(roots, nodes, millis, detail)
    }
}
