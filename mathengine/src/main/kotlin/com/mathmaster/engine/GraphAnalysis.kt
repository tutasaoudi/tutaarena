package com.mathmaster.engine

import kotlin.math.abs

/** Everything the graphing screens need: roots, extrema, tangents, asymptotes, areas. */
object GraphAnalysis {

    fun roots(f: Expr, v: String, a: Double, b: Double): List<Double> =
        Numerics.findRoots({ x -> safeEval(f, v, x) }, a, b, 3000)

    fun intersections(f: Expr, g: Expr, v: String, a: Double, b: Double): List<Pair<Double, Double>> =
        Numerics.findRoots({ x -> safeEval(f, v, x) - safeEval(g, v, x) }, a, b, 3000)
            .map { it to safeEval(f, v, it) }

    data class Extremum(val x: Double, val y: Double, val kind: String)

    fun extrema(f: Expr, v: String, a: Double, b: Double): List<Extremum> {
        val d1 = Diff.d(f, v)
        val d2 = Diff.d(d1, v)
        return Numerics.findRoots({ x -> safeEval(d1, v, x) }, a, b, 3000).mapNotNull { x ->
            val y = safeEval(f, v, x)
            val s = safeEval(d2, v, x)
            if (!y.isFinite() || !s.isFinite()) null
            else Extremum(x, y, when {
                s > 1e-7 -> "minimum"
                s < -1e-7 -> "maximum"
                else -> "stationary"
            })
        }
    }

    fun inflectionPoints(f: Expr, v: String, a: Double, b: Double): List<Double> {
        val d2 = Diff.d(Diff.d(f, v), v)
        return Numerics.findRoots({ x -> safeEval(d2, v, x) }, a, b, 3000).filter { x ->
            val l = safeEval(d2, v, x - 1e-3)
            val r = safeEval(d2, v, x + 1e-3)
            l.isFinite() && r.isFinite() && l * r < 0
        }
    }

    data class Asymptotes(
        val vertical: List<Double> = emptyList(),
        val horizontal: List<Double> = emptyList(),
        val oblique: List<Pair<Double, Double>> = emptyList()
    )

    fun asymptotes(f: Expr, v: String): Asymptotes {
        val vertical = mutableListOf<Double>()
        var prev = Double.NaN
        var i = 0
        val from = -50.0
        val to = 50.0
        val n = 4000
        while (i <= n) {
            val x = from + (to - from) * i / n
            val y = safeEval(f, v, x)
            if ((!y.isFinite() || abs(y) > 1e6) && prev.isFinite() && abs(prev) < 1e3) vertical.add(x)
            prev = y
            i++
        }
        val horizontal = mutableListOf<Double>()
        for (sign in listOf(1.0, -1.0)) {
            val vals = (6..12).map { safeEval(f, v, sign * Math.pow(10.0, it.toDouble())) }
            if (vals.all { it.isFinite() }) {
                val last = vals.last()
                if (vals.dropLast(3).all { abs(it - last) < 1e-4 * (1 + abs(last)) }) horizontal.add(last)
            }
        }
        val oblique = mutableListOf<Pair<Double, Double>>()
        for (sign in listOf(1.0, -1.0)) {
            val big = sign * 1e6
            val y1 = safeEval(f, v, big)
            val y2 = safeEval(f, v, big * 2)
            if (y1.isFinite() && y2.isFinite()) {
                val m = (y2 - y1) / (big)
                val b = y1 - m * big
                if (abs(m) > 1e-6 && abs(m) < 1e6) oblique.add(m to b)
            }
        }
        return Asymptotes(
            vertical.distinctBy { Math.round(it * 50) }.take(12),
            horizontal.distinct(),
            oblique.distinctBy { Math.round(it.first * 1e4) }
        )
    }

    fun tangent(f: Expr, v: String, x0: Double): SolveResult {
        return try {
            val slope = safeEval(Diff.d(f, v), v, x0)
            val y0 = safeEval(f, v, x0)
            if (!slope.isFinite() || !y0.isFinite())
                return SolveResult.fail("Tangent", "القيمة غير معرّفة عند هذه النقطة / undefined at this point")
            val b = y0 - slope * x0
            SolveResult(
                title = "Tangent line",
                summary = "y = ${Fmt.num(slope, 8)}$v ${if (b < 0) "-" else "+"} ${Fmt.num(abs(b), 8)}",
                latex = "y = ${Fmt.latexNum(slope)}(x - ${Fmt.latexNum(x0)}) + ${Fmt.latexNum(y0)}",
                steps = listOf(
                    Step("Point", "(${Fmt.latexNum(x0)},\\, ${Fmt.latexNum(y0)})"),
                    Step("Derivative", "f'($v) = ${Diff.d(f, v).toLatex()}"),
                    Step("Slope at the point", "m = ${Fmt.latexNum(slope)}"),
                    Step("Tangent", "y - ${Fmt.latexNum(y0)} = ${Fmt.latexNum(slope)}(x - ${Fmt.latexNum(x0)})")
                )
            )
        } catch (e: Exception) {
            SolveResult.fail("Tangent", e.message ?: "error")
        }
    }

    fun arcLength(f: Expr, v: String, a: Double, b: Double): Double {
        val d = Diff.d(f, v)
        return Numerics.adaptiveSimpson({ x -> Math.sqrt(1 + Math.pow(safeEval(d, v, x), 2.0)) }, a, b, 1e-9)
    }

    fun volumeOfRevolution(f: Expr, v: String, a: Double, b: Double, axis: String = "x"): Double =
        if (axis == "x") Math.PI * Numerics.adaptiveSimpson({ x -> Math.pow(safeEval(f, v, x), 2.0) }, a, b, 1e-9)
        else 2 * Math.PI * Numerics.adaptiveSimpson({ x -> abs(x) * abs(safeEval(f, v, x)) }, a, b, 1e-9)

    fun analyze(f: Expr, v: String = "x", a: Double = -10.0, b: Double = 10.0): SolveResult {
        return try {
            val d1 = Diff.d(f, v)
            val d2 = Diff.d(d1, v)
            val roots = roots(f, v, a, b)
            val ext = extrema(f, v, a, b)
            val infl = inflectionPoints(f, v, a, b)
            val asym = asymptotes(f, v)
            val length = arcLength(f, v, a, b)
            val steps = mutableListOf<Step>()
            steps.add(Step("f($v)", f.toLatex()))
            steps.add(Step("f'($v)", d1.toLatex()))
            steps.add(Step("f''($v)", d2.toLatex()))
            steps.add(Step("Roots", if (roots.isEmpty()) "none in the window" else roots.joinToString(",\\; ") { Fmt.latexNum(it) }))
            ext.forEach {
                steps.add(Step(it.kind.replaceFirstChar { c -> c.uppercase() }, "(${Fmt.latexNum(it.x)},\\, ${Fmt.latexNum(it.y)})"))
            }
            steps.add(Step("Inflection points", if (infl.isEmpty()) "none" else infl.joinToString(",\\; ") { Fmt.latexNum(it) }))
            if (asym.vertical.isNotEmpty()) steps.add(Step("Vertical asymptotes", asym.vertical.joinToString(",\\; ") { "$v = ${Fmt.latexNum(it)}" }))
            if (asym.horizontal.isNotEmpty()) steps.add(Step("Horizontal asymptotes", asym.horizontal.joinToString(",\\; ") { "y = ${Fmt.latexNum(it)}" }))
            if (asym.oblique.isNotEmpty()) steps.add(Step("Oblique asymptotes", asym.oblique.joinToString(",\\; ") { "y = ${Fmt.latexNum(it.first)}x + ${Fmt.latexNum(it.second)}" }))
            steps.add(Step("Arc length on the window", Fmt.latexNum(length)))
            val monoton = monotonicity(d1, v, a, b)
            steps.add(Step("Monotonicity", monoton))
            SolveResult(
                title = "Function analysis",
                summary = "roots: ${roots.size}, extrema: ${ext.size}, inflections: ${infl.size}",
                steps = steps,
                exact = false
            )
        } catch (e: Exception) {
            SolveResult.fail("Function analysis", e.message ?: "error")
        }
    }

    private fun monotonicity(d1: Expr, v: String, a: Double, b: Double): String {
        val samples = (0..20).map { a + (b - a) * it / 20.0 }
        val signs = samples.map { safeEval(d1, v, it) }
        val increasing = signs.filter { it.isFinite() }.all { it >= -1e-9 }
        val decreasing = signs.filter { it.isFinite() }.all { it <= 1e-9 }
        return when {
            increasing -> "increasing on [$a, $b]"
            decreasing -> "decreasing on [$a, $b]"
            else -> "not monotonic on [$a, $b]"
        }
    }

    fun safeEval(f: Expr, v: String, x: Double): Double = try {
        Eval.eval(f, mapOf(v to x))
    } catch (_: Exception) {
        Double.NaN
    }
}
