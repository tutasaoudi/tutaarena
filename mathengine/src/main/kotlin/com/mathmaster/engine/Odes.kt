package com.mathmaster.engine

import kotlin.math.abs

/**
 * Ordinary differential equations.
 *
 * First order: exact solutions for quadrature, autonomous, separable and
 * linear equations (when the required integrals are elementary), plus a
 * Runge–Kutta 4 numerical solution that is always available.
 * Second order linear with constant coefficients: closed form from the
 * characteristic equation.
 */
object Odes {

    private fun normalise(input: String): String = input
        .replace("d²y/dx²", "Y2")
        .replace("d^2y/dx^2", "Y2")
        .replace("dy/dx", "Y1")
        .replace("y′", "Y1")
        .replace("y″", "Y2")
        .replace("y''", "Y2")
        .replace("y'", "Y1")
        .replace("’", "'")

    fun solve(
        input: String,
        x0: Double = 0.0,
        y0: Double = 1.0,
        dy0: Double = 0.0,
        xEnd: Double = 5.0
    ): SolveResult {
        return try {
            val norm = normalise(input)
            if (norm.contains("Y2")) solveSecondOrder(norm, input, x0, y0, dy0, xEnd)
            else solveFirstOrder(norm, input, x0, y0, xEnd)
        } catch (e: MathException) {
            SolveResult.fail("ODE", e.message ?: "invalid input")
        } catch (e: Exception) {
            SolveResult.fail("ODE", "خطأ: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    // ------------------------------------------------------------------
    // Second order linear, constant coefficients
    // ------------------------------------------------------------------

    private fun solveSecondOrder(norm: String, original: String, x0: Double, y0: Double, dy0: Double, xEnd: Double): SolveResult {
        val steps = mutableListOf<Step>()
        val norm2 = norm.replace("y", "Y")
        val eq = Parser.parseEquation(norm2)
        val zero = Simplify.expand(eq.zeroForm)
        steps.add(Step("Differential equation", original))
        steps.add(Step("Type", "Second order linear ODE with constant coefficients"))
        steps.add(
            Step(
                "Standard form",
                "${stepSym(zero, "Y2")}\\,y'' + ${stepSym(zero, "Y1")}\\,y' + ${stepSym(zero, "Y")}\\,y = 0"
            )
        )

        val syms = listOf("Y2", "Y1", "Y")
        val coeffs = syms.map { s ->
            val d = Simplify.simplify(Diff.d(zero, s))
            if (d.hasVar(s) || d.freeVars().isNotEmpty()) {
                return SolveResult.fail(
                    "ODE",
                    "المعادلة ليست خطية بمعاملات ثابتة / not a linear equation with constant coefficients"
                )
            }
            if (d is Expr.Num) d.value else Eval.eval(d, emptyMap())
        }
        val a2 = coeffs[0]
        val a1 = coeffs[1]
        val a0 = coeffs[2]
        if (abs(a2) < 1e-12) return SolveResult.fail("ODE", "المعامل الرئيسي صفر — ليست معادلة من الدرجة الثانية")
        steps.add(
            Step(
                "Coefficients",
                "a_2 = ${Fmt.latexNum(a2)},\\; a_1 = ${Fmt.latexNum(a1)},\\; a_0 = ${Fmt.latexNum(a0)}"
            )
        )
        val charPoly = Poly(doubleArrayOf(a0, a1, a2))
        steps.add(
            Step(
                "Characteristic equation",
                "${Fmt.latexNum(a2)}r^{2} + ${Fmt.latexNum(a1)}r + ${Fmt.latexNum(a0)} = 0"
            )
        )
        val roots = charPoly.roots()
        val r1 = roots.getOrNull(0) ?: Cx.ZERO
        val r2 = roots.getOrNull(1) ?: r1
        val real = roots.all { abs(it.im) < 1e-9 }
        val repeated = real && abs(r1.re - r2.re) < 1e-9
        val y1: (Double) -> Double
        val y2: (Double) -> Double
        val generalSolution: String
        when {
            real && !repeated -> {
                steps.add(Step("Distinct real roots", "r_1 = ${Fmt.latexNum(r1.re)},\\; r_2 = ${Fmt.latexNum(r2.re)}"))
                generalSolution = "y = C_1 e^{${Fmt.latexNum(r1.re)}x} + C_2 e^{${Fmt.latexNum(r2.re)}x}"
                y1 = { x -> Math.exp(r1.re * x) }
                y2 = { x -> Math.exp(r2.re * x) }
            }
            real -> {
                steps.add(Step("Repeated real root", "r = ${Fmt.latexNum(r1.re)}"))
                generalSolution = "y = (C_1 + C_2 x) e^{${Fmt.latexNum(r1.re)}x}"
                y1 = { x -> Math.exp(r1.re * x) }
                y2 = { x -> x * Math.exp(r1.re * x) }
            }
            else -> {
                val alpha = r1.re
                val beta = abs(r1.im)
                steps.add(Step("Complex conjugate roots", "r = ${Fmt.latexNum(alpha)} \\pm ${Fmt.latexNum(beta)}i"))
                generalSolution =
                    "y = e^{${Fmt.latexNum(alpha)}x}\\left(C_1 \\cos(${Fmt.latexNum(beta)}x) + C_2 \\sin(${Fmt.latexNum(beta)}x)\\right)"
                y1 = { x -> Math.exp(alpha * x) * Math.cos(beta * x) }
                y2 = { x -> Math.exp(alpha * x) * Math.sin(beta * x) }
            }
        }
        steps.add(Step("General solution", generalSolution))

        val d1 = { x: Double -> (y1(x + 1e-6) - y1(x - 1e-6)) / 2e-6 }
        val d2 = { x: Double -> (y2(x + 1e-6) - y2(x - 1e-6)) / 2e-6 }
        val m = Matrix.of(arrayOf(doubleArrayOf(y1(x0), y2(x0)), doubleArrayOf(d1(x0), d2(x0))))
        val sol = m.solve(Matrix.column(doubleArrayOf(y0, dy0)))
        var c1 = 0.0
        var c2 = 0.0
        if (sol != null) {
            c1 = sol.data[0][0]
            c2 = sol.data[1][0]
            steps.add(
                Step(
                    "Initial conditions",
                    "y(${Fmt.latexNum(x0)}) = ${Fmt.latexNum(y0)},\\; y'(${Fmt.latexNum(x0)}) = ${Fmt.latexNum(dy0)}"
                )
            )
            steps.add(Step("Constants", "C_1 = ${Fmt.latexNum(c1)},\\; C_2 = ${Fmt.latexNum(c2)}"))
        }
        val particular = { x: Double -> c1 * y1(x) + c2 * y2(x) }
        val samples = listOf(0.2, 0.4, 0.6, 0.8, 1.0).map { x0 + (xEnd - x0) * it }
        steps.add(
            Step(
                "Particular solution values",
                samples.joinToString(",\\quad ") { "y(${Fmt.num(it, 3)}) = ${Fmt.num(particular(it), 6)}" }
            )
        )
        steps.add(Step("Note", "This closed form is exact; no numerical approximation is involved."))
        return SolveResult(
            title = "Second order ODE",
            summary = if (sol != null)
                "y(x) = ${Fmt.num(c1, 6)}·y₁(x) + ${Fmt.num(c2, 6)}·y₂(x), with the basis from the characteristic roots"
            else generalSolution,
            latex = generalSolution,
            steps = steps,
            exact = sol != null
        )
    }

    private fun stepSym(zero: Expr, sym: String): String {
        val d = Simplify.simplify(Diff.d(zero, sym))
        return if (d is Expr.Num) Fmt.latexNum(d.value) else d.toLatex()
    }

    // ------------------------------------------------------------------
    // First order
    // ------------------------------------------------------------------

    private fun solveFirstOrder(norm: String, original: String, x0: Double, y0: Double, xEnd: Double): SolveResult {
        val steps = mutableListOf<Step>()
        val eq = Parser.parseEquation(norm)
        val f: Expr = when {
            eq.lhs == Expr.Sym("Y1") -> eq.rhs
            eq.rhs == Expr.Sym("Y1") -> eq.lhs
            else -> Simplify.simplify(neg(subst(eq.zeroForm, "Y1", Expr.ZERO)))
        }
        steps.add(Step("Differential equation", original))
        steps.add(Step("Normal form", "y' = ${f.toLatex()}"))
        val x = "x"
        val y = "y"
        var exactForm: String? = null

        val hasY = f.hasVar(y)
        val hasX = f.hasVar(x)
        when {
            !hasY -> {
                steps.add(Step("Type", "Direct integration (the right side depends only on $x)"))
                val anti = Integrate.integrate(f, x)
                if (anti != null) {
                    steps.add(Step("Integrate", "y = \\int ${f.toLatex()}\\,dx = ${anti.toLatex()} + C"))
                    exactForm = "y = ${anti.toText()} + C"
                } else {
                    steps.add(Step("Note", "The integral has no elementary form; only the numerical solution is available."))
                }
            }
            !hasX -> {
                steps.add(Step("Type", "Autonomous equation y' = f(y) → separation of variables"))
                val inv = Simplify.simplify(Simplify.pow(f, Expr.n(-1)))
                val anti = Integrate.integrate(inv, y)
                steps.add(Step("Separate", "\\frac{dy}{${f.toLatex()}} = dx"))
                if (anti != null) {
                    steps.add(Step("Integrate", "${anti.toLatex()} = x + C"))
                    exactForm = "${anti.toText()} = x + C"
                } else {
                    steps.add(Step("Note", "∫dy/f(y) is not elementary; numerical solution only."))
                }
            }
            else -> {
                val separable = trySeparable(f, x, y, steps)
                if (separable != null) exactForm = separable
                else {
                    val linearForm = tryLinear(f, x, y, steps)
                    if (linearForm != null) exactForm = linearForm
                }
            }
        }

        val rhs = { xx: Double, yy: Double -> Eval.eval(f, mapOf(x to xx, y to yy)) }
        val points = Numerics.rk4(rhs, x0, y0, xEnd, 400)
        val table = listOf(0.2, 0.4, 0.6, 0.8, 1.0).map { t -> x0 + (xEnd - x0) * t }
            .mapNotNull { t -> points.minByOrNull { abs(it.first - t) } }
            .joinToString(",\\quad ") { "(x=${Fmt.num(it.first, 3)},\\; y=${Fmt.num(it.second, 6)})" }
        steps.add(Step("Initial condition", "y(${Fmt.latexNum(x0)}) = ${Fmt.latexNum(y0)}"))
        steps.add(Step("Numerical solution (Runge–Kutta 4, 400 steps)", table))
        steps.add(Step("Accuracy note", "RK4 has local error O(h⁵) and global error O(h⁴); values are approximate."))

        return SolveResult(
            title = "First order ODE",
            summary = exactForm ?: "Numerical solution: y(${Fmt.num(xEnd, 4)}) ≈ ${Fmt.num(points.last().second, 8)}",
            latex = exactForm ?: "y(${Fmt.num(xEnd, 4)}) \\approx ${Fmt.latexNum(points.last().second)}",
            steps = steps,
            exact = exactForm != null
        )
    }

    /** f = g(x)·h(y) detected by factor analysis, then integrated exactly. */
    private fun trySeparable(f: Expr, x: String, y: String, steps: MutableList<Step>): String? {
        val factors = if (f is Expr.Mul) f.args else return null
        val gFactors = factors.filter { !it.hasVar(y) }
        val hFactors = factors.filter { !it.hasVar(x) }
        if (gFactors.size + hFactors.size != factors.size) return null
        if (gFactors.isEmpty() || hFactors.isEmpty()) return null
        val g = Simplify.mul(gFactors)
        val h = Simplify.mul(hFactors)
        steps.add(Step("Type", "Separable equation: y' = g(x)·h(y)"))
        steps.add(Step("Factors", "g(x) = ${g.toLatex()},\\; h(y) = ${h.toLatex()}"))
        steps.add(Step("Separate", "\\frac{dy}{h(y)} = g(x)\\,dx"))
        val lhsIntegral = Integrate.integrate(Simplify.pow(h, Expr.n(-1)), y)
        val rhsIntegral = Integrate.integrate(g, x)
        if (lhsIntegral == null || rhsIntegral == null) {
            steps.add(Step("Note", "One of the separated integrals is not elementary — numerical solution only."))
            return null
        }
        steps.add(Step("Integrate both sides", "${lhsIntegral.toLatex()} = ${rhsIntegral.toLatex()} + C"))
        return "${lhsIntegral.toText()} = ${rhsIntegral.toText()} + C"
    }

    /** y' + P(x)y = Q(x) via an integrating factor. */
    private fun tryLinear(f: Expr, x: String, y: String, steps: MutableList<Step>): String? {
        val fy = Simplify.simplify(Diff.d(f, y))
        if (fy.hasVar(y)) {
            steps.add(Step("Type", "Nonlinear first order equation — numerical solution"))
            return null
        }
        val q = Simplify.simplify(subst(f, y, Expr.ZERO))
        val p = Simplify.simplify(neg(fy))
        steps.add(Step("Type", "Linear first order equation"))
        steps.add(Step("Standard form", "y' + P(x)y = Q(x) with P = ${p.toLatex()},\\; Q = ${q.toLatex()}"))
        val muIntegral = Integrate.integrate(p, x)
        if (muIntegral == null) {
            steps.add(Step("Note", "∫P dx is not elementary — numerical solution only."))
            return null
        }
        val mu = Simplify.simplify(fn("exp", muIntegral))
        steps.add(Step("Integrating factor", "\\mu(x) = e^{\\int P\\,dx} = ${mu.toLatex()}"))
        val muQ = Simplify.simplify(Simplify.mul(listOf(mu, q)))
        val integral = Integrate.integrate(muQ, x)
        if (integral == null) {
            steps.add(Step("Note", "∫μQ dx is not elementary — numerical solution only."))
            return null
        }
        steps.add(
            Step(
                "Multiply by μ and integrate",
                "\\frac{d}{dx}\\left(\\mu y\\right) = \\mu Q \\Rightarrow \\mu y = \\int \\mu Q\\,dx + C"
            )
        )
        steps.add(
            Step(
                "Solution",
                "y = \\frac{${integral.toLatex()} + C}{${mu.toLatex()}}"
            )
        )
        return "y = (${integral.toText()} + C)/(${mu.toText()})"
    }

    /** Slope field for the graphing engine. */
    fun slopeField(
        input: String,
        xRange: Pair<Double, Double>,
        yRange: Pair<Double, Double>,
        grid: Int = 15
    ): List<Triple<Double, Double, Double>> {
        val norm = normalise(input)
        val eq = Parser.parseEquation(norm)
        val f = if (eq.lhs == Expr.Sym("Y1")) eq.rhs else neg(subst(eq.zeroForm, "Y1", Expr.ZERO))
        val out = mutableListOf<Triple<Double, Double, Double>>()
        for (i in 0..grid) for (j in 0..grid) {
            val xv = xRange.first + (xRange.second - xRange.first) * i / grid
            val yv = yRange.first + (yRange.second - yRange.first) * j / grid
            val slope = try { Eval.eval(f, mapOf("x" to xv, "y" to yv)) } catch (_: Exception) { Double.NaN }
            if (slope.isFinite()) out.add(Triple(xv, yv, slope))
        }
        return out
    }
}
