package com.mathmaster.engine

import kotlin.math.abs
import kotlin.math.max

/**
 * Numerical algorithms used across the engine.
 * Every routine is deterministic and independent of the UI layer.
 */
object Numerics {

    fun clampEps(x: Double) = if (x.isFinite()) x else Double.NaN

    /** Newton-Raphson with numeric derivative fallback. */
    fun newton(
        f: (Double) -> Double,
        x0: Double,
        tol: Double = 1e-12,
        maxIter: Int = 100
    ): Double? {
        var x = x0
        var fx = f(x)
        if (abs(fx) < tol) return x
        repeat(maxIter) {
            val h = max(1e-7, abs(x) * 1e-7)
            val dfx = (f(x + h) - f(x - h)) / (2 * h)
            if (!dfx.isFinite() || abs(dfx) < 1e-14) return@repeat
            val next = x - fx / dfx
            if (!next.isFinite()) return null
            x = next
            fx = f(x)
            if (abs(fx) < tol * max(1.0, abs(x))) return x
            if (abs(fx) < 1e-9) return x
        }
        return if (abs(f(x)) < 1e-6) x else null
    }

    /** Bisection on [a,b] when sign change is present. */
    fun bisection(f: (Double) -> Double, a0: Double, b0: Double, tol: Double = 1e-13, maxIter: Int = 200): Double? {
        var a = a0
        var b = b0
        var fa = f(a)
        var fb = f(b)
        if (fa == 0.0) return a
        if (fb == 0.0) return b
        if (fa * fb > 0) return null
        var mid = (a + b) / 2
        var fmid: Double
        repeat(maxIter) {
            mid = (a + b) / 2
            fmid = f(mid)
            if (abs(fmid) < tol || abs(b - a) < tol * max(1.0, abs(mid))) return mid
            if (fa * fmid < 0) { b = mid; fb = fmid } else { a = mid; fa = fmid }
        }
        return if (abs(f(mid)) < 1e-7) mid else null
    }

    fun secant(f: (Double) -> Double, x0: Double, x1: Double, tol: Double = 1e-12, maxIter: Int = 100): Double? {
        var a = x0
        var b = x1
        var fa = f(a)
        var fb = f(b)
        if (abs(fa) < tol) return a
        if (abs(fb) < tol) return b
        repeat(maxIter) {
            val denom = fb - fa
            if (abs(denom) < 1e-16) return@repeat
            val c = b - fb * (b - a) / denom
            if (!c.isFinite()) return null
            a = b; fa = fb
            b = c; fb = f(b)
            if (abs(fb) < tol || abs(b - a) < tol) return b
        }
        return if (abs(f(b)) < 1e-7) b else null
    }

    /** Scans a range to find all real roots of a continuous function. */
    fun findRoots(
        f: (Double) -> Double,
        from: Double,
        to: Double,
        samples: Int = 4000,
        tol: Double = 1e-10
    ): List<Double> {
        val roots = mutableListOf<Double>()
        if (from >= to) return roots
        val step = (to - from) / samples
        var prevX = from
        var prevF = f(prevX)
        if (abs(prevF) < 1e-12) roots.add(prevX)
        var i = 1
        while (i <= samples) {
            val x = from + step * i
            val fx = f(x)
            if (fx.isFinite() && prevF.isFinite()) {
                if (prevF == 0.0) { addUnique(roots, prevX, tol); }
                if (prevF * fx < 0) {
                    val r = bisection(f, prevX, x, 1e-14, 200)
                        ?: newton(f, (prevX + x) / 2, 1e-13, 60)
                    if (r != null) addUnique(roots, r, 1e-7)
                }
            }
            prevX = x
            prevF = fx
            i++
        }
        return roots.sorted()
    }

    fun addUnique(list: MutableList<Double>, value: Double, tol: Double) {
        if (list.none { abs(it - value) < tol }) list.add(value)
    }

    /** Composite Simpson rule with an even number of panels. */
    fun simpson(f: (Double) -> Double, a: Double, b: Double, n: Int = 2000): Double {
        val nEven = if (n % 2 == 0) n else n + 1
        if (a == b) return 0.0
        val sign = if (b < a) -1.0 else 1.0
        val lo = minOf(a, b)
        val hi = maxOf(a, b)
        val h = (hi - lo) / nEven
        var sum = f(lo) + f(hi)
        for (i in 1 until nEven) {
            sum += (if (i % 2 == 0) 2.0 else 4.0) * f(lo + i * h)
        }
        return sign * sum * h / 3.0
    }

    /** Adaptive Simpson integration with error control. */
    fun adaptiveSimpson(f: (Double) -> Double, a: Double, b: Double, eps: Double = 1e-10): Double {
        fun rec(a: Double, b: Double, fa: Double, fb: Double, fm: Double, whole: Double, depth: Int): Double {
            val m = (a + b) / 2
            val lm = (a + m) / 2
            val rm = (m + b) / 2
            val flm = f(lm)
            val frm = f(rm)
            val left = (m - a) / 6 * (fa + 4 * flm + fm)
            val right = (b - m) / 6 * (fm + 4 * frm + fb)
            val delta = left + right - whole
            if (depth <= 0 || abs(delta) < 15 * eps) return left + right + delta / 15
            return rec(a, m, fa, fm, flm, left, depth - 1) + rec(m, b, fm, fb, frm, right, depth - 1)
        }
        if (a == b) return 0.0
        val sign = if (b < a) -1.0 else 1.0
        val lo = minOf(a, b)
        val hi = maxOf(a, b)
        val fa = f(lo); val fb = f(hi); val fm = f((lo + hi) / 2)
        val whole = (hi - lo) / 6 * (fa + 4 * fm + fb)
        return sign * rec(lo, hi, fa, fb, fm, whole, 40)
    }

    /** Adaptive Simpson in modulus of |f|, useful for improper integrals. */
    fun simpsonHandleSingularity(f: (Double) -> Double, a: Double, b: Double): Double? {
        val eps = 1e-9
        val lo = minOf(a, b)
        val hi = maxOf(a, b)
        val sign = if (b < a) -1.0 else 1.0
        var shift = (hi - lo) * 1e-9
        var value = Double.NaN
        var attempts = 0
        while (attempts < 12) {
            val v = adaptiveSimpson(f, lo + shift, hi - shift, 1e-9)
            if (v.isFinite()) { value = v; break }
            shift *= 10
            attempts++
        }
        return if (value.isNaN()) null else sign * value
    }

    /** Second-order central difference. */
    fun derivative(f: (Double) -> Double, x: Double, h: Double = 1e-6): Double =
        (f(x + h) - f(x - h)) / (2 * h)

    fun secondDerivative(f: (Double) -> Double, x: Double, h: Double = 1e-4): Double =
        (f(x + h) - 2 * f(x) + f(x - h)) / (h * h)

    /** One Runge-Kutta 4 step. */
    fun rk4Step(f: (Double, Double) -> Double, x: Double, y: Double, h: Double): Double {
        val k1 = f(x, y)
        val k2 = f(x + h / 2, y + h * k1 / 2)
        val k3 = f(x + h / 2, y + h * k2 / 2)
        val k4 = f(x + h, y + h * k3)
        return y + h * (k1 + 2 * k2 + 2 * k3 + k4) / 6
    }

    /** Solves y' = f(x,y) with RK4 on [x0, xEnd]. */
    fun rk4(
        f: (Double, Double) -> Double,
        x0: Double,
        y0: Double,
        xEnd: Double,
        steps: Int = 500
    ): List<Pair<Double, Double>> {
        val n = steps.coerceAtLeast(2)
        val h = (xEnd - x0) / n
        val points = mutableListOf<Pair<Double, Double>>()
        var x = x0
        var y = y0
        points.add(x to y)
        repeat(n) {
            y = rk4Step(f, x, y, h)
            x += h
            if (!y.isFinite()) return points
            points.add(x to y)
        }
        return points
    }

    /** Runs a damped Newton iteration for a multivariate system F(x)=0. */
    fun newtonSystem(
        f: (DoubleArray) -> DoubleArray,
        x0: DoubleArray,
        tol: Double = 1e-10,
        maxIter: Int = 200
    ): DoubleArray? {
        var x = x0.copyOf()
        val n = x.size
        repeat(maxIter) {
            val fx = f(x)
            if (fx.any { !it.isFinite() }) return null
            if (fx.maxOf { abs(it) } < tol) return x
            val jac = Array(n) { DoubleArray(n) }
            for (j in 0 until n) {
                val h = max(1e-7, abs(x[j]) * 1e-7)
                val xp = x.copyOf(); xp[j] += h
                val xm = x.copyOf(); xm[j] -= h
                val fp = f(xp)
                val fm = f(xm)
                for (i in 0 until n) jac[i][j] = (fp[i] - fm[i]) / (2 * h)
            }
            val delta = solveLinearSystem(jac, fx) ?: return null
            var improved = false
            for (i in 0 until n) {
                val step = delta[i]
                if (!step.isFinite()) return null
                x[i] -= step
                if (abs(step) > 1e-14) improved = true
            }
            if (!improved) return if (f(x).maxOf { abs(it) } < 1e-6) x else null
        }
        return if (f(x).maxOf { abs(it) } < 1e-6) x else null
    }

    /** Gauss-Jordan elimination with partial pivoting for a square system. */
    fun solveLinearSystem(a0: Array<DoubleArray>, b0: DoubleArray): DoubleArray? {
        val n = b0.size
        if (a0.size != n) return null
        val a = Array(n) { a0[it].copyOf() }
        val b = b0.copyOf()
        for (col in 0 until n) {
            var pivot = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
            if (abs(a[pivot][col]) < 1e-14) return null
            if (pivot != col) {
                val tmp = a[pivot]; a[pivot] = a[col]; a[col] = tmp
                val tb = b[pivot]; b[pivot] = b[col]; b[col] = tb
            }
            val p = a[col][col]
            for (r in 0 until n) {
                if (r == col) continue
                val factor = a[r][col] / p
                if (factor == 0.0) continue
                for (c in col until n) a[r][c] -= factor * a[col][c]
                b[r] -= factor * b[col]
            }
        }
        val x = DoubleArray(n)
        for (i in 0 until n) {
            if (abs(a[i][i]) < 1e-14) return null
            x[i] = b[i] / a[i][i]
        }
        return x
    }

    /** Numeric limit with Richardson-style refinement. */
    fun limitNumeric(f: (Double) -> Double, target: Double, fromRight: Boolean = true, twoSided: Boolean = false): Double? {
        val hs = doubleArrayOf(1e-1, 1e-2, 1e-3, 1e-4, 1e-5, 1e-6, 1e-7)
        fun side(sign: Int): Double? {
            val vals = hs.toList().mapNotNull {
                val x = target + sign * it
                try { f(x).takeIf { v -> v.isFinite() } } catch (_: Exception) { null }
            }
            if (vals.size < 3) return vals.firstOrNull()
            // Richardson extrapolation on the last three values
            val v1 = vals[vals.size - 1]
            val v2 = vals[vals.size - 2]
            val v3 = vals[vals.size - 3]
            val extrapolated = v1 + (v1 - v2) * 0.1 + (v1 - 2 * v2 + v3) * 0.01
            return if (extrapolated.isFinite()) extrapolated else v1
        }
        return if (twoSided) {
            val r = side(1)
            val l = side(-1)
            if (r == null || l == null) null
            else if (abs(r - l) < 1e-5 * max(1.0, abs(r))) (r + l) / 2 else null
        } else side(if (fromRight) 1 else -1)
    }
}
