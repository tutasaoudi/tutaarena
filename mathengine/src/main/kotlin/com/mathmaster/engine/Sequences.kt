package com.mathmaster.engine

import kotlin.math.abs

/** Sequences and series: pattern detection, partial sums and convergence checks. */
object Sequences {

    fun analyzeList(values: DoubleArray): SolveResult {
        if (values.size < 2) return SolveResult.fail("Sequence", "أدخل قيمتين على الأقل / provide at least two terms")
        val diffs = (1 until values.size).map { values[it] - values[it - 1] }
        val ratios = (1 until values.size).mapNotNull {
            if (abs(values[it - 1]) < 1e-15) null else values[it] / values[it - 1]
        }
        val isArithmetic = diffs.all { abs(it - diffs[0]) < 1e-9 }
        val isGeometric = ratios.size == diffs.size && ratios.all { abs(it - ratios[0]) < 1e-9 }
        val steps = mutableListOf<Step>()
        steps.add(Step("Terms", values.joinToString(",\\; ") { Fmt.latexNum(it) }))
        steps.add(Step("First differences", diffs.joinToString(",\\; ") { Fmt.latexNum(it) }))
        if (ratios.isNotEmpty()) steps.add(Step("Ratios", ratios.joinToString(",\\; ") { Fmt.latexNum(it) }))

        return when {
            isGeometric && abs(ratios[0]) > 1e-12 -> {
                val r = ratios[0]
                val a1 = values[0]
                val sum = if (abs(r) < 1) a1 / (1 - r) else Double.NaN
                steps.add(Step("Type", "Geometric sequence"))
                steps.add(Step("Common ratio", "r = ${Fmt.latexNum(r)}"))
                steps.add(Step("n-th term", "a_n = ${Fmt.latexNum(a1)} \\cdot ${Fmt.latexNum(r)}^{n-1}"))
                steps.add(
                    Step(
                        "Sum of the first n terms",
                        "S_n = a_1\\frac{1-r^{n}}{1-r} = ${Fmt.latexNum(a1)}\\frac{1-${Fmt.latexNum(r)}^{n}}{1-${Fmt.latexNum(r)}}"
                    )
                )
                if (abs(r) < 1) {
                    steps.add(Step("Infinite sum (|r| < 1)", "S_\\infty = ${Fmt.latexNum(sum)}"))
                } else {
                    steps.add(Step("Convergence", "|r| \\ge 1 \\Rightarrow the series diverges"))
                }
                SolveResult(
                    title = "Sequence analysis",
                    summary = "Geometric: a₁ = ${Fmt.num(a1)}, r = ${Fmt.num(r)}" + if (abs(r) < 1) ", S∞ = ${Fmt.num(sum, 8)}" else ", diverges",
                    latex = "a_n = ${Fmt.latexNum(a1)} \\cdot ${Fmt.latexNum(r)}^{n-1}",
                    steps = steps
                )
            }
            isArithmetic -> {
                val d = diffs[0]
                val a1 = values[0]
                steps.add(Step("Type", "Arithmetic sequence"))
                steps.add(Step("Common difference", "d = ${Fmt.latexNum(d)}"))
                steps.add(Step("n-th term", "a_n = ${Fmt.latexNum(a1)} + ${Fmt.latexNum(d)}(n-1)"))
                steps.add(
                    Step(
                        "Sum of the first n terms",
                        "S_n = \\frac{n}{2}\\left(2a_1 + (n-1)d\\right)"
                    )
                )
                SolveResult(
                    title = "Sequence analysis",
                    summary = "Arithmetic: a₁ = ${Fmt.num(a1)}, d = ${Fmt.num(d)}",
                    latex = "a_n = ${Fmt.latexNum(a1)} + ${Fmt.latexNum(d)}(n-1)",
                    steps = steps
                )
            }
            else -> {
                steps.add(Step("Type", "Neither arithmetic nor geometric (checked differences and ratios)"))
                SolveResult(
                    title = "Sequence analysis",
                    summary = "No simple arithmetic/geometric pattern detected",
                    steps = steps,
                    exact = false
                )
            }
        }
    }

    fun nthTerm(formula: String, nVar: String = "n", count: Int = 12): SolveResult {
        return try {
            val f = Parser.parse(formula)
            val terms = (1..count).map { n -> Eval.eval(f, mapOf(nVar to n.toDouble())) }
            val limitVal = run {
                val large = (3..12).map { Eval.eval(f, mapOf(nVar to Math.pow(10.0, it.toDouble()))) }
                if (large.all { it.isFinite() }) {
                    val last = large.last()
                    if (abs(last - large[large.size - 2]) < 1e-6 * (1 + abs(last))) last else Double.NaN
                } else Double.NaN
            }
            val steps = listOf(
                Step("General term", "a_n = ${f.toLatex()}"),
                Step("First $count terms", terms.joinToString(",\\; ") { Fmt.latexNum(it) }),
                Step(
                    "Limit as n → ∞",
                    if (limitVal.isFinite()) Fmt.latexNum(limitVal) else "does not converge (or not determined)"
                )
            )
            SolveResult(
                title = "Sequence terms",
                summary = "a₁..a${count} = " + terms.joinToString(", ") { Fmt.num(it, 6) } +
                    if (limitVal.isFinite()) ", limit ≈ ${Fmt.num(limitVal, 8)}" else "",
                latex = "a_n = ${f.toLatex()}",
                steps = steps,
                exact = false
            )
        } catch (e: Exception) {
            SolveResult.fail("Sequence terms", e.message ?: "error")
        }
    }

    fun series(formula: String, nVar: String = "n", from: Int = 1, terms: Int = 2000): SolveResult {
        return try {
            val f = Parser.parse(formula)
            val partial = mutableListOf<Double>()
            var total = 0.0
            for (n in from until from + minOf(terms, 20000)) {
                val term = Eval.eval(f, mapOf(nVar to n.toDouble()))
                if (!term.isFinite()) break
                total += term
                if (n - from < 12 || (n - from) % 200 == 0) partial.add(total)
            }
            val steps = mutableListOf<Step>()
            steps.add(Step("Series", "\\sum_{$nVar=$from}^{\\infty} ${f.toLatex()}"))
            steps.add(Step("Partial sums", partial.take(12).joinToString(",\\; ") { Fmt.latexNum(it) }))

            // ratio test
            val ratioAt = { n: Int ->
                val a1 = Eval.eval(f, mapOf(nVar to (n + 1).toDouble()))
                val a0 = Eval.eval(f, mapOf(nVar to n.toDouble()))
                if (abs(a0) < 1e-15) Double.NaN else abs(a1 / a0)
            }
            val ratios = listOf(10, 50, 100, 500, 1000).map { ratioAt(it) }.filter { it.isFinite() }
            val ratioLimit = ratios.lastOrNull()
            if (ratioLimit != null) {
                steps.add(
                    Step(
                        "Ratio test",
                        "\\lim |a_{n+1}/a_n| \\approx ${Fmt.latexNum(ratioLimit)} \\Rightarrow " +
                            if (ratioLimit < 1 - 1e-6) "\\text{converges}" else if (ratioLimit > 1 + 1e-6) "\\text{diverges}" else "\\text{inconclusive}"
                    )
                )
            }
            val converged = ratios.size >= 2 &&
                abs(ratios.last() - ratios[ratios.size - 2]) < 1e-4 &&
                ratios.last() < 1.0
            SolveResult(
                title = "Series",
                summary = "Partial sum after ${partial.size} terms ≈ ${Fmt.num(total, 10)}" +
                    if (converged) " (ratio test: convergent)" else " (convergence not proven)",
                latex = "\\sum_{$nVar=$from}^{\\infty} ${f.toLatex()} \\approx ${Fmt.latexNum(total)}",
                steps = steps,
                exact = false
            )
        } catch (e: Exception) {
            SolveResult.fail("Series", e.message ?: "error")
        }
    }
}
