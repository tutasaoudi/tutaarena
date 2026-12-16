package com.mathmaster.engine

import kotlin.math.abs

/** Systems of equations: exact Gaussian elimination for linear systems, Newton for nonlinear ones. */
object SystemSolver {

    fun solve(input: String, variableOrder: List<String>? = null): SolveResult {
        return try {
            val raw = input.split('\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
            if (raw.isEmpty()) return SolveResult.fail("Solve system", "لا توجد معادلات / no equations supplied")
            val eqs = raw.map { Parser.parseEquation(it) }
            val vars = variableOrder?.takeIf { it.isNotEmpty() }
                ?: (eqs.flatMap { it.lhs.freeVars() + it.rhs.freeVars() }.distinct().sortedBy { orderOf(it) })
            solveEquations(eqs, vars)
        } catch (e: MathException) {
            SolveResult.fail("Solve system", e.message ?: "invalid input")
        } catch (e: Exception) {
            SolveResult.fail("Solve system", "خطأ: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun orderOf(name: String): Int = when (name) {
        "x" -> 0; "y" -> 1; "z" -> 2; "w" -> 3; "t" -> 4; else -> 10
    }

    fun solveEquations(eqs: List<Equation>, vars: List<String>): SolveResult {
        if (vars.isEmpty()) return SolveResult.fail("Solve system", "لا توجد متغيرات / no variables found")
        val zeros = eqs.map { it.zeroForm }
        val steps = mutableListOf<Step>()
        steps.add(Step("System", eqs.mapIndexed { i, e -> "(${i + 1})\\; ${e.toLatex()}" }.joinToString(",\\quad ")))
        steps.add(Step("Variables", vars.joinToString(", ")))

        // --- linear detection -------------------------------------------
        val a = Array(zeros.size) { DoubleArray(vars.size) }
        val b = DoubleArray(zeros.size)
        var linear = true
        for ((i, f) in zeros.withIndex()) {
            for ((j, v) in vars.withIndex()) {
                val dv = Simplify.simplify(Diff.d(f, v))
                if (dv.hasVar(v) || dv.freeVars().isNotEmpty()) { linear = false; break }
                a[i][j] = if (dv is Expr.Num) dv.value else (try { Eval.eval(dv, emptyMap()) } catch (_: Exception) { return failNonLinear(zeros, vars, steps) })
            }
            if (!linear) break
            val constant = try { Eval.eval(f, vars.associateWith { 0.0 }) } catch (_: Exception) { 0.0 }
            b[i] = -constant
        }
        if (!linear) return failNonLinear(zeros, vars, steps)

        // --- Gaussian elimination on the augmented matrix ---------------
        val augmented = Matrix.of(
            Array(zeros.size) { i -> DoubleArray(vars.size + 1) { j -> if (j < vars.size) a[i][j] else b[i] } }
        )
        steps.add(Step("Coefficient matrix A", Matrix.of(a).toLatex()))
        steps.add(Step("Right-hand side b", Matrix.column(b).toLatex()))
        val (rref, pivots) = augmented.rref(1e-10)
        steps.add(Step("Gauss–Jordan (reduced row echelon form of [A | b])", "[A|b] \\rightarrow ${rref.toLatex()}"))
        steps.add(Step("Method", "Gauss–Jordan elimination with partial pivoting"))

        val coeffPivots = pivots.filter { it < vars.size }
        val rankA = coeffPivots.size
        val rankAug = pivots.size
        steps.add(Step("Rank of A / rank of [A|b]", "$rankA / $rankAug"))

        if (rankAug > rankA) {
            return SolveResult(
                title = "Solve system",
                summary = "The system is inconsistent — no solution",
                latex = "S = \\varnothing",
                steps = steps + Step(
                    "Conclusion",
                    "A row of the form 0 = non-zero appears, so the system has no solution."
                )
            )
        }

        if (rankA == vars.size) {
            val aMat = Matrix.of(a)
            val bMat = Matrix.column(b)
            val solution = aMat.solve(bMat) ?: return SolveResult.fail("Solve system", "فشل الحل العددي")
            val values = vars.mapIndexed { i, v -> v to solution.data[i][0] }
            val residual = (0 until zeros.size).map { i ->
                try { Eval.eval(zeros[i], values.toMap()) } catch (_: Exception) { Double.NaN }
            }
            steps.add(
                Step(
                    "Unique solution",
                    values.joinToString(",\\; ") { "${it.first} = ${Fmt.latexNum(it.second)}" }
                )
            )
            steps.add(
                Step(
                    "Verification (residuals)",
                    residual.joinToString(",\\; ") { "r = ${Fmt.num(it, 3)}" }
                )
            )
            val exactVal = values.all { Fmt.rational(it.second) != null }
            return SolveResult(
                title = "Solve system",
                summary = values.joinToString(", ") { "${it.first} = ${Fmt.smart(it.second)}" },
                latex = values.joinToString(",\\; ") { "${it.first} = ${Fmt.latexNum(it.second)}" },
                steps = steps,
                exact = exactVal
            )
        }

        // --- infinite solutions, parametric description ------------------
        val freeCols = (0 until vars.size).filter { it !in coeffPivots }
        val params = freeCols.mapIndexed { i, _ -> "t${if (freeCols.size == 1) "" else (i + 1).toString()}" }
        val expressions = mutableMapOf<String, String>()
        coeffPivots.forEachIndexed { rowIndex, col ->
            val parts = mutableListOf<String>()
            val constant = rref.data[rowIndex][vars.size]
            if (abs(constant) > 1e-12) parts.add(Fmt.num(constant))
            freeCols.forEachIndexed { i, fc ->
                val coef = -rref.data[rowIndex][fc]
                if (abs(coef) > 1e-12) parts.add("${Fmt.num(coef)}·${params[i]}")
            }
            expressions[vars[col]] = if (parts.isEmpty()) "0" else parts.joinToString(" + ").replace("+ -", "- ")
        }
        freeCols.forEachIndexed { i, fc -> expressions[vars[fc]] = params[i] }
        steps.add(
            Step(
                "Infinitely many solutions",
                "rank(A) = $rankA < ${vars.size} → ${freeCols.size} free parameter(s)"
            )
        )
        steps.add(
            Step(
                "Parametric solution",
                expressions.entries.joinToString(",\\; ") { "${it.key} = ${it.value}" }
            )
        )
        return SolveResult(
            title = "Solve system",
            summary = "Infinitely many solutions: " + expressions.entries.joinToString(", ") { "${it.key} = ${it.value}" },
            latex = "S = \\{" + expressions.entries.joinToString(",\\; ") { "${it.key} = ${it.value}" } + "\\}",
            steps = steps,
            exact = true
        )
    }

    // ------------------------------------------------------------------
    // Nonlinear systems
    // ------------------------------------------------------------------

    private fun failNonLinear(zeros: List<Expr>, vars: List<String>, steps: MutableList<Step>): SolveResult {
        steps.add(Step("Type", "Nonlinear system — switching to Newton–Raphson (multivariate)"))
        val f = { x: DoubleArray -> DoubleArray(zeros.size) { i ->
            try { Eval.eval(zeros[i], vars.mapIndexed { j, v -> v to x[j] }.toMap()) } catch (_: Exception) { Double.NaN }
        } }
        if (zeros.size != vars.size) {
            return SolveResult.fail(
                "Solve system",
                "الطريقة العددية تتطلب عدد معادلات يساوي عدد المتغيرات (${zeros.size} ≠ ${vars.size})"
            )
        }
        val seeds = listOf(
            DoubleArray(vars.size) { 0.1 },
            DoubleArray(vars.size) { 1.0 },
            DoubleArray(vars.size) { -1.0 },
            DoubleArray(vars.size) { if (it % 2 == 0) 0.5 else -0.7 }
        )
        for (seed in seeds) {
            val sol = Numerics.newtonSystem(f, seed)
            if (sol != null) {
                val values = vars.mapIndexed { i, v -> v to sol[i] }
                val residual = f(sol).maxOf { abs(it) }
                steps.add(
                    Step(
                        "Solution (numerical, seed ${seed.joinToString(",") { Fmt.num(it, 3) }})",
                        values.joinToString(",\\; ") { "${it.first} \\approx ${Fmt.latexNum(it.second)}" }
                    )
                )
                steps.add(Step("Residual", "max |F| = ${Fmt.num(residual, 3)}"))
                steps.add(Step("Note", "System is nonlinear: the answer is a numerical approximation, not a symbolic closed form."))
                return SolveResult(
                    title = "Solve system",
                    summary = values.joinToString(", ") { "${it.first} ≈ ${Fmt.num(it.second, 9)}" },
                    latex = values.joinToString(",\\; ") { "${it.first} \\approx ${Fmt.latexNum(it.second)}" },
                    steps = steps,
                    exact = false
                )
            }
        }
        return SolveResult(
            title = "Solve system",
            summary = "No solution found by the numerical solver",
            steps = steps + Step("Conclusion", "Newton's method did not converge from the tried seeds; the system may have no real solution."),
            exact = false
        )
    }
}
