package com.mathmaster.engine

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Univariate polynomial, coeffs[i] multiplies x^i. */
class Poly(coeffs: DoubleArray) {

    val c: DoubleArray = trim(coeffs)

    private fun trim(raw: DoubleArray): DoubleArray {
        if (raw.isEmpty()) return doubleArrayOf(0.0)
        var last = raw.size - 1
        while (last > 0 && abs(raw[last]) < 1e-13) last--
        return raw.copyOfRange(0, last + 1)
    }

    val degree: Int get() = c.size - 1
    val isZero: Boolean get() = c.size == 1 && abs(c[0]) < 1e-13

    fun coeff(i: Int): Double = if (i < c.size) c[i] else 0.0

    fun eval(x: Double): Double {
        var r = 0.0
        for (i in c.indices.reversed()) r = r * x + c[i]
        return r
    }

    fun evalCx(z: Cx): Cx {
        var r = Cx.ZERO
        for (i in c.indices.reversed()) r = r * z + Cx.of(c[i])
        return r
    }

    fun derivative(): Poly = Poly(DoubleArray(maxOf(0, c.size - 1)) { (it + 1) * c[it + 1] })

    fun add(o: Poly): Poly {
        val n = maxOf(c.size, o.c.size)
        return Poly(DoubleArray(n) { c.getOrElse(it) { 0.0 } + o.c.getOrElse(it) { 0.0 } })
    }

    fun sub(o: Poly): Poly = add(o.scale(-1.0))

    fun mul(o: Poly): Poly {
        val out = DoubleArray(c.size + o.c.size - 1)
        for (i in c.indices) for (j in o.c.indices) out[i + j] += c[i] * o.c[j]
        return Poly(out)
    }

    fun scale(k: Double): Poly = Poly(DoubleArray(c.size) { c[it] * k })

    fun isIntegerCoefficients(eps: Double = 1e-9): Boolean = c.all { abs(it - Math.rint(it)) < eps }

    fun toLatex(v: String = "x"): String {
        if (isZero) return "0"
        val sb = StringBuilder()
        for (i in degree downTo 0) {
            val a = c[i]
            if (abs(a) < 1e-13) continue
            val sign = if (a < 0) "-" else "+"
            val absA = abs(a)
            val coefStr = when {
                i == 0 -> Fmt.latexNum(absA)
                abs(absA - 1.0) < 1e-13 -> ""
                else -> Fmt.latexNum(absA)
            }
            val varStr = when {
                i == 0 -> ""
                i == 1 -> v
                else -> "$v^{$i}"
            }
            if (sb.isEmpty()) {
                sb.append(if (a < 0) "-" else "")
                sb.append(coefStr).append(varStr)
            } else {
                sb.append(" ").append(sign).append(" ").append(coefStr).append(varStr)
            }
        }
        return sb.toString()
    }

    override fun toString(): String = toLatex("x")

    /** Numeric roots (real and complex) via Durand–Kerner with Newton polishing. */
    fun roots(): List<Cx> {
        if (degree <= 0) return emptyList()
        if (degree == 1) return listOf(Cx.of(-c[0] / c[1]))
        if (degree == 2) return quadraticRoots(c[2], c[1], c[0])
        return durandKerner()
    }

    fun realRoots(eps: Double = 1e-8): List<Double> =
        roots().filter { abs(it.im) < 1e-6 }.map { polishReal(it.re) }.distinctBy { Math.round(it * 1e6) / 1e6 }.sorted()

    private fun polishReal(x0: Double): Double {
        var x = x0
        val d = derivative()
        repeat(30) {
            val fx = eval(x)
            val dfx = d.eval(x)
            if (abs(dfx) < 1e-14) return x
            val nx = x - fx / dfx
            if (abs(nx - x) < 1e-15) return nx
            x = nx
        }
        return x
    }

    /** Rational roots of a polynomial with integer coefficients. */
    fun rationalRoots(): List<Double> {
        if (!isIntegerCoefficients()) return emptyList()
        val a0 = Math.rint(c[0]).toLong()
        val an = Math.rint(c[degree]).toLong()
        if (an == 0L) return emptyList()
        val ps = divisors(abs(a0).coerceAtLeast(1))
        val qs = divisors(abs(an))
        val out = mutableListOf<Double>()
        if (abs(eval(0.0)) < 1e-9) out.add(0.0)
        for (p in ps) for (q in qs) {
            for (sign in listOf(1.0, -1.0)) {
                val r = sign * p / q
                if (abs(eval(r)) < 1e-9 * (1 + c.maxOf { abs(it) })) {
                    if (out.none { abs(it - r) < 1e-9 }) out.add(r)
                }
            }
        }
        return out.sorted()
    }

    private fun divisors(n: Long): List<Long> {
        val out = mutableListOf<Long>()
        var i = 1L
        while (i * i <= n) {
            if (n % i == 0L) {
                out.add(i)
                if (i != n / i) out.add(n / i)
            }
            i++
        }
        return out.distinct().sorted()
    }

    private fun durandKerner(maxIter: Int = 2000, tol: Double = 1e-14): List<Cx> {
        val n = degree
        val lead = c[n]
        val a = DoubleArray(n + 1) { c[it] / lead }
        val radius = 1.0 + (0 until n).maxOf { abs(a[it]) }
        val roots = Array(n) { k ->
            val angle = 2 * Math.PI * k / n + 0.4
            Cx(radius * cos(angle), radius * sin(angle))
        }
        fun p(z: Cx): Cx {
            var r = Cx.ZERO
            for (i in n downTo 0) r = r * z + Cx.of(a[i])
            return r
        }
        var iter = 0
        var converged = false
        while (iter < maxIter && !converged) {
            var maxDelta = 0.0
            for (i in 0 until n) {
                var denom = Cx.ONE
                for (j in 0 until n) if (j != i) denom *= (roots[i] - roots[j])
                if (denom.abs() < 1e-300) denom = Cx(1e-300, 1e-300)
                val delta = p(roots[i]) / denom
                roots[i] -= delta
                maxDelta = maxOf(maxDelta, delta.abs())
            }
            if (maxDelta < tol) converged = true
            iter++
        }
        return roots.map { cleanRoot(it) }.sortedWith(compareBy({ it.re }, { it.im }))
    }

    private fun cleanRoot(z: Cx): Cx {
        val re = if (abs(z.re) < 1e-10) 0.0 else z.re
        val im = if (abs(z.im) < 1e-10) 0.0 else z.im
        return Cx(re, im)
    }

    companion object {

        fun constant(v: Double) = Poly(doubleArrayOf(v))
        fun x() = Poly(doubleArrayOf(0.0, 1.0))
        fun linear(a: Double, b: Double) = Poly(doubleArrayOf(b, a))
        fun fromRoots(roots: List<Double>) = roots.fold(Poly(doubleArrayOf(1.0))) { acc, r -> acc.mul(linear(1.0, -r)) }
        fun fromRootsCx(roots: List<Cx>): Pair<DoubleArray, Boolean> {
            // real polynomial from conjugate pairs
            var coeffs = doubleArrayOf(1.0)
            var i = 0
            var real = true
            while (i < roots.size) {
                val r = roots[i]
                if (abs(r.im) < 1e-9) {
                    coeffs = Poly(coeffs).mul(linear(1.0, -r.re)).c
                    i++
                } else {
                    val a = r.re
                    val b = abs(r.im)
                    if (i + 1 < roots.size && abs(roots[i + 1].re - a) < 1e-6 && abs(roots[i + 1].im + r.im) < 1e-6) i += 2
                    else { i += 1; real = false }
                    // (x - (a+bi))(x - (a-bi)) = x^2 - 2a x + (a^2+b^2)
                    coeffs = Poly(coeffs).mul(Poly(doubleArrayOf(a * a + b * b, -2 * a, 1.0))).c
                }
            }
            return coeffs to real
        }

        fun quadraticRoots(a: Double, b: Double, c: Double): List<Cx> {
            if (abs(a) < 1e-15) return if (abs(b) < 1e-15) emptyList() else listOf(Cx.of(-c / b))
            val disc = b * b - 4 * a * c
            if (disc >= 0) {
                val sq = sqrt(disc)
                // numerically stable form
                val q = -0.5 * (b + Math.copySign(sq, b))
                val r1 = if (abs(q) < 1e-300) -c / b else q / a
                val r2 = if (abs(q) < 1e-300) r1 else c / q
                return listOf(Cx.of(r1), Cx.of(r2))
            }
            val sq = sqrt(-disc)
            return listOf(Cx(-b / (2 * a), sq / (2 * a)), Cx(-b / (2 * a), -sq / (2 * a)))
        }

        /** Converts an expression into a polynomial in [v], or null when not polynomial. */
        fun fromExpr(e: Expr, v: String): Poly? = when (e) {
            is Expr.Num -> Poly(doubleArrayOf(e.value))
            is Expr.Sym -> when (e.name) {
                v -> x()
                "pi" -> constant(Math.PI)
                "e" -> constant(Math.E)
                else -> null
            }
            is Expr.Add -> {
                val parts = e.args.map { fromExpr(it, v) }
                if (parts.any { it == null }) null
                else parts.fold(Poly(doubleArrayOf(0.0))) { acc, p -> acc.add(p!!) }
            }
            is Expr.Mul -> {
                val parts = e.args.map { fromExpr(it, v) }
                if (parts.any { it == null }) null
                else parts.fold(Poly(doubleArrayOf(1.0))) { acc, p -> acc.mul(p!!) }
            }
            is Expr.Pow -> {
                val base = fromExpr(e.base, v) ?: return null
                val exp = e.exp
                if (exp is Expr.Num && nearInt(exp.value) && exp.value >= 0 && exp.value < 40) {
                    var acc = Poly(doubleArrayOf(1.0))
                    repeat(exp.value.toInt()) { acc = acc.mul(base) }
                    acc
                } else null
            }
            is Expr.Fn -> null
        }
    }
}
