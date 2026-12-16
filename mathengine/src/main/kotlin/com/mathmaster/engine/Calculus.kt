package com.mathmaster.engine

import kotlin.math.abs
import kotlin.math.max

/** Differential and integral calculus facade with step-by-step output. */
object Calculus {

    fun parseOrFail(input: String, title: String): Pair<Expr, SolveResult?> = try {
        Parser.parse(input) to null
    } catch (e: Exception) {
        Expr.ZERO to SolveResult.fail(title, e.message ?: "invalid expression")
    }

    // ------------------------------------------------------------------
    // Derivatives
    // ------------------------------------------------------------------

    fun derivative(input: String, v: String = "x", order: Int = 1): SolveResult {
        val title = "Derivative"
        val (f, err) = parseOrFail(input, title)
        if (err != null) return err
        return try {
            val steps = mutableListOf<Step>()
            steps.add(Step("Function", "f($v) = ${f.toLatex()}"))
            steps.add(Step("Order", "n = $order"))
            var current = f
            val chain = mutableListOf<String>()
            for (i in 1..order) {
                current = Diff.d(current, v)
                chain.add(current.toLatex())
                if (current == Expr.ZERO) break
            }
            chain.forEachIndexed { i, s ->
                steps.add(Step("Derivative of order ${i + 1}", "\\frac{d^{${i + 1}}}{d${v}^{${i + 1}}} = $s"))
            }
            steps.add(Step("Rules used", ruleDescription(f, v)))
            val verification = verifyDerivative(f, current, v)
            if (verification.isNotEmpty()) steps.addAll(verification)
            val notation = if (order == 1) "f'($v)" else "f^{($order)}($v)"
            SolveResult(
                title = title,
                summary = "$notation = ${current.toText()}",
                latex = "$notation = ${current.toLatex()}",
                steps = steps,
                exact = true
            )
        } catch (e: MathException) {
            SolveResult.fail(title, e.message ?: "cannot differentiate")
        }
    }

    private fun ruleDescription(f: Expr, v: String): String {
        val rules = mutableSetOf<String>()
        fun walk(e: Expr) {
            when (e) {
                is Expr.Num, is Expr.Sym -> {}
                is Expr.Add -> { rules.add("sum rule"); e.args.forEach { walk(it) } }
                is Expr.Mul -> { rules.add("product rule"); e.args.forEach { walk(it) } }
                is Expr.Pow -> {
                    if (e.exp.hasVar(v) && e.base.hasVar(v)) rules.add("logarithmic differentiation")
                    else if (e.exp.hasVar(v)) rules.add("exponential rule")
                    else rules.add("power rule")
                    walk(e.base); walk(e.exp)
                }
                is Expr.Fn -> { rules.add("chain rule (${e.name})"); e.args.forEach { walk(it) } }
            }
        }
        walk(f)
        return if (rules.isEmpty()) "constant rule" else rules.joinToString(", ")
    }

    /** Checks the symbolic derivative against a central finite difference. */
    private fun verifyDerivative(f: Expr, d: Expr, v: String): List<Step> {
        val points = listOf(0.31, 0.87, 1.42, 2.17)
        val parts = mutableListOf<String>()
        for (x in points) {
            val h = 1e-6
            val num = try {
                (Eval.eval(f, mapOf(v to x + h)) - Eval.eval(f, mapOf(v to x - h))) / (2 * h)
            } catch (_: Exception) { continue }
            val sym = try { Eval.eval(d, mapOf(v to x)) } catch (_: Exception) { continue }
            if (!num.isFinite() || !sym.isFinite()) continue
            val ok = abs(num - sym) <= 1e-3 * max(1.0, abs(num))
            parts.add("$v=${Fmt.num(x, 3)}: ${if (ok) "ok" else "mismatch"} (${Fmt.num(sym, 6)} vs ${Fmt.num(num, 6)})")
        }
        if (parts.isEmpty()) return emptyList()
        return listOf(Step("Numerical verification (finite differences)", parts.joinToString(",\\quad ")))
    }

    fun partialDerivative(input: String, vars: List<String>, index: Int, order: Int = 1): SolveResult {
        val v = vars[index]
        val r = derivative(input, v, order)
        return r.copy(title = "Partial derivative ∂/∂$v")
    }

    fun gradient(input: String, vars: List<String>): SolveResult {
        val title = "Gradient"
        val (f, err) = parseOrFail(input, title)
        if (err != null) return err
        if (vars.isEmpty()) return SolveResult.fail(title, "أدخل المتغيرات / provide variables")
        return try {
            val grads = vars.map { Diff.d(f, it) }
            val steps = grads.mapIndexed { i, g ->
                Step("∂f/∂${vars[i]}", g.toLatex())
            }
            SolveResult(
                title = title,
                summary = "∇f = (" + grads.joinToString(", ") { it.toText() } + ")",
                latex = "\\nabla f = \\left( ${grads.joinToString(",\\; ") { it.toLatex() }} \\right)",
                steps = listOf(Step("Scalar field", "f = ${f.toLatex()}")) + steps
            )
        } catch (e: MathException) {
            SolveResult.fail(title, e.message ?: "error")
        }
    }

    fun divergence(components: List<String>, vars: List<String>): SolveResult {
        val title = "Divergence"
        return try {
            val exprs = components.map { Parser.parse(it) }
            if (exprs.size != vars.size) return SolveResult.fail(title, "عدد المركبات يجب أن يساوي عدد المتغيرات")
            val div = Diff.divergence(exprs, vars)
            SolveResult(
                title = title,
                summary = "div F = ${div.toText()}",
                latex = "\\nabla \\cdot \\vec F = ${div.toLatex()}",
                steps = exprs.mapIndexed { i, e -> Step("F" + "xyz"[i], e.toLatex()) } +
                    Step("Sum of partials", div.toLatex())
            )
        } catch (e: Exception) {
            SolveResult.fail(title, e.message ?: "error")
        }
    }

    fun curl(components: List<String>, vars: List<String>): SolveResult {
        val title = "Curl"
        return try {
            val exprs = components.map { Parser.parse(it) }
            if (exprs.size != 3 || vars.size != 3) return SolveResult.fail(title, "الضربة الاتجاهية تتطلب 3 مركبات و3 متغيرات")
            val c = Diff.curl(exprs, vars)
            SolveResult(
                title = title,
                summary = "curl F = (" + c.joinToString(", ") { it.toText() } + ")",
                latex = "\\nabla \\times \\vec F = \\left( ${c.joinToString(",\\; ") { it.toLatex() }} \\right)",
                steps = listOf(
                    Step("Vector field", "\\vec F = \\left( ${exprs.joinToString(",\\; ") { it.toLatex() }} \\right)"),
                    Step("Determinant expansion", "\\nabla \\times \\vec F = \\begin{vmatrix} \\hat i & \\hat j & \\hat k \\\\ \\partial_x & \\partial_y & \\partial_z \\\\ P & Q & R \\end{vmatrix}"),
                    Step("Result", c.joinToString(",\\; ") { it.toLatex() })
                )
            )
        } catch (e: Exception) {
            SolveResult.fail(title, e.message ?: "error")
        }
    }

    fun jacobian(components: List<String>, vars: List<String>): SolveResult {
        val title = "Jacobian matrix"
        return try {
            val exprs = components.map { Parser.parse(it) }
            val j = Diff.jacobian(exprs, vars)
            val m = Matrix.of(j.map { row -> row.map { e -> Eval.eval(e, vars.associateWith { 1.0 }) }.toDoubleArray() }.toTypedArray())
            SolveResult(
                title = title,
                summary = "J (numeric at 1) = ${m.toText().replace("\n", " | ")}",
                latex = "J = ${m.toLatex()}",
                steps = listOf(
                    Step("Map", "F = \\left( ${exprs.joinToString(",\\; ") { it.toLatex() }} \\right)"),
                    Step("Matrix of partials", "J_{ij} = \\frac{\\partial F_i}{\\partial x_j}"),
                    Step("Symbolic entries", j.joinToString(" \\\\ ") { row -> row.joinToString(" & ") { it.toLatex() } }),
                    Step("Numeric evaluation at (1,…,1)", m.toLatex())
                ),
                exact = false
            )
        } catch (e: Exception) {
            SolveResult.fail(title, e.message ?: "error")
        }
    }

    fun hessian(input: String, vars: List<String>): SolveResult {
        val title = "Hessian matrix"
        return try {
            val f = Parser.parse(input)
            val h = Diff.hessian(f, vars)
            val at = vars.associateWith { 0.0 }
            val m = Matrix.of(h.map { row -> row.map { e -> Eval.eval(e, at) }.toDoubleArray() }.toTypedArray())
            SolveResult(
                title = title,
                summary = "H (at origin) = ${m.toText().replace("\n", " | ")}",
                latex = "H = ${m.toLatex()}",
                steps = listOf(
                    Step("Function", "f = ${f.toLatex()}"),
                    Step("Second partials", h.joinToString(" \\\\ ") { row -> row.joinToString(" & ") { it.toLatex() } }),
                    Step("Determinant (2D)", if (vars.size == 2) "\\det H = ${Fmt.latexNum(m.det())}" else "") ,
                    Step("Classification at origin", if (vars.size == 2) secondDerivativeTest(m.det(), m[0, 0]) else "")
                ),
                exact = false
            )
        } catch (e: Exception) {
            SolveResult.fail(title, e.message ?: "error")
        }
    }

    private fun secondDerivativeTest(det: Double, fxx: Double): String = when {
        det > 0 && fxx > 0 -> "local minimum"
        det > 0 && fxx < 0 -> "local maximum"
        det < 0 -> "saddle point"
        else -> "inconclusive"
    }

    fun implicitDerivative(input: String, x: String = "x", y: String = "y"): SolveResult {
        val title = "Implicit differentiation"
        return try {
            val f = Parser.parse(input)
            val dy = Diff.implicitD(f, x, y)
            val fx = Diff.d(f, x)
            val fy = Diff.d(f, y)
            SolveResult(
                title = title,
                summary = "dy/dx = ${dy.toText()}",
                latex = "\\frac{dy}{dx} = -\\frac{F_x}{F_y} = ${dy.toLatex()}",
                steps = listOf(
                    Step("Implicit equation", "F($x,$y) = ${f.toLatex()} = 0"),
                    Step("Partial in $x", "F_x = ${fx.toLatex()}"),
                    Step("Partial in $y", "F_y = ${fy.toLatex()}"),
                    Step("Formula", "\\frac{dy}{dx} = -\\frac{F_x}{F_y}"),
                    Step("Result", dy.toLatex())
                )
            )
        } catch (e: Exception) {
            SolveResult.fail(title, e.message ?: "error")
        }
    }

    fun parametricDerivative(xExpr: String, yExpr: String, t: String = "t"): SolveResult {
        val title = "Parametric derivative"
        return try {
            val x = Parser.parse(xExpr)
            val y = Parser.parse(yExpr)
            val dy = Diff.parametric(x, y, t)
            SolveResult(
                title = title,
                summary = "dy/dx = ${dy.toText()}",
                latex = "\\frac{dy}{dx} = \\frac{y'($t)}{x'($t)} = ${dy.toLatex()}",
                steps = listOf(
                    Step("x($t)", x.toLatex()),
                    Step("y($t)", y.toLatex()),
                    Step("x'($t)", Diff.d(x, t).toLatex()),
                    Step("y'($t)", Diff.d(y, t).toLatex()),
                    Step("dy/dx = y'/x'", dy.toLatex())
                )
            )
        } catch (e: Exception) {
            SolveResult.fail(title, e.message ?: "error")
        }
    }

    // ------------------------------------------------------------------
    // Integrals
    // ------------------------------------------------------------------

    fun indefiniteIntegral(input: String, v: String = "x"): SolveResult {
        val title = "Indefinite integral"
        val (f, err) = parseOrFail(input, title)
        if (err != null) return err
        return try {
            val anti = Integrate.integrateMethod(f, v)
            val steps = mutableListOf<Step>()
            steps.add(Step("Integrand", "\\int ${f.toLatex()} \\, d$v"))
            if (anti == null) {
                steps.add(
                    Step(
                        "No elementary antiderivative found",
                        "The engine could not produce a closed form. Use a definite integral for a numerical answer."
                    )
                )
                return SolveResult(
                    title = title,
                    summary = "No closed form found in the supported integration rules",
                    steps = steps,
                    exact = false,
                    ok = false,
                    error = "no closed form"
                )
            }
            steps.add(Step("Method", anti.method))
            steps.add(Step("Antiderivative", "\\int ${f.toLatex()} \\, d$v = ${anti.expr.toLatex()} + C"))
            val check = Integrate.checkByDifferentiation(anti.expr, f, v)
            steps.add(
                Step(
                    "Verification (differentiate the result)",
                    if (check) "d/d$v of the antiderivative reproduces the integrand at the test points"
                    else "Warning: differentiation check did not match at some test points"
                )
            )
            SolveResult(
                title = title,
                summary = "∫ ${f.toText()} d$v = ${anti.expr.toText()} + C",
                latex = "\\int ${f.toLatex()} \\, d$v = ${anti.expr.toLatex()} + C",
                steps = steps,
                exact = true
            )
        } catch (e: MathException) {
            SolveResult.fail(title, e.message ?: "cannot integrate")
        }
    }

    fun definiteIntegral(input: String, v: String, aRaw: String, bRaw: String): SolveResult {
        val title = "Definite integral"
        val (f, err) = parseOrFail(input, title)
        if (err != null) return err
        val a = parseBound(aRaw)
        val b = parseBound(bRaw)
        return try {
            val steps = mutableListOf<Step>()
            steps.add(Step("Integral", "\\int_{${Fmt.latexNum(a)}}^{${Fmt.latexNum(b)}} ${f.toLatex()} \\, d$v"))
            val infinite = !a.isFinite() || !b.isFinite() ||
                aRaw.contains("inf", true) || bRaw.contains("inf", true)
            val result = if (infinite || !a.isFinite() || !b.isFinite())
                Integrate.improperInfinite(f, v, a, b)
            else Integrate.definite(f, v, a, b)

            if (result.exactExpr != null && result.exact) {
                steps.add(Step("Antiderivative", "F($v) = ${result.exactExpr.toLatex()}"))
                steps.add(
                    Step(
                        "Fundamental theorem of calculus",
                        "F(${Fmt.latexNum(b)}) - F(${Fmt.latexNum(a)}) = ${Fmt.latexNum(result.value ?: Double.NaN)}"
                    )
                )
            } else if (result.exactExpr != null) {
                steps.add(Step("Antiderivative", "F($v) = ${result.exactExpr.toLatex()}"))
                steps.add(Step("Numerical evaluation", result.note))
            } else {
                steps.add(Step("Numerical method", result.note))
            }
            val value = result.value
            if (value == null || !value.isFinite()) {
                return SolveResult(
                    title = title,
                    summary = "The integral does not converge (or could not be evaluated)",
                    steps = steps,
                    exact = false
                )
            }
            SolveResult(
                title = title,
                summary = "∫ = ${Fmt.smart(value)}",
                latex = "\\int_{${Fmt.latexNum(a)}}^{${Fmt.latexNum(b)}} ${f.toLatex()} \\, d$v = ${Fmt.latexNum(value)}",
                steps = steps,
                exact = result.exact
            )
        } catch (e: Exception) {
            SolveResult.fail(title, e.message ?: "cannot integrate")
        }
    }

    fun parseBound(raw: String): Double {
        val s = raw.trim().lowercase()
        return when {
            s.isEmpty() -> 0.0
            s.contains("inf") && s.startsWith("-") -> Double.NEGATIVE_INFINITY
            s.contains("inf") || s.contains("∞") -> Double.POSITIVE_INFINITY
            else -> Eval.eval(Parser.parse(raw), emptyMap())
        }
    }

    fun doubleIntegral(input: String, xVar: String, yVar: String, xa: Double, xb: Double, ya: Double, yb: Double): SolveResult {
        val title = "Double integral"
        val (f, err) = parseOrFail(input, title)
        if (err != null) return err
        val inner = { x: Double ->
            Numerics.simpson({ y -> Eval.eval(f, mapOf(xVar to x, yVar to y)) }, ya, yb, 400)
        }
        val value = Numerics.simpson(inner, xa, xb, 200)
        return SolveResult(
            title = title,
            summary = "∬ = ${Fmt.num(value, 8)}",
            latex = "\\iint_{[${Fmt.latexNum(xa)},${Fmt.latexNum(xb)}]\\times[${Fmt.latexNum(ya)},${Fmt.latexNum(yb)}]} ${f.toLatex()} \\, dA \\approx ${Fmt.latexNum(value)}",
            steps = listOf(
                Step("Integrand", "f($xVar,$yVar) = ${f.toLatex()}"),
                Step("Region", "$xVar \\in [${Fmt.latexNum(xa)},${Fmt.latexNum(xb)}],\\; $yVar \\in [${Fmt.latexNum(ya)},${Fmt.latexNum(yb)}]"),
                Step("Method", "Composite Simpson in both variables (400 × 200 panels)"),
                Step("Result", Fmt.num(value, 8))
            ),
            exact = false
        )
    }

    // ------------------------------------------------------------------
    // Limits
    // ------------------------------------------------------------------

    fun limit(input: String, v: String = "x", targetRaw: String = "0"): SolveResult {
        val title = "Limit"
        val (f, err) = parseOrFail(input, title)
        if (err != null) return err
        val target = parseBound(targetRaw)
        val steps = mutableListOf<Step>()
        steps.add(Step("Expression", "\\lim_{$v \\to ${if (target.isInfinite()) "\\infty" else Fmt.latexNum(target)}} ${f.toLatex()}"))
        try {
            if (target.isFinite()) {
                val direct = try { Eval.eval(f, mapOf(v to target)) } catch (_: Exception) { Double.NaN }
                if (direct.isFinite()) {
                    steps.add(Step("Direct substitution", "${f.toLatex()}\\big|_{$v=${Fmt.latexNum(target)}} = ${Fmt.latexNum(direct)}"))
                    return SolveResult(
                        title = title,
                        summary = Fmt.smart(direct),
                        latex = "\\lim_{$v \\to ${Fmt.latexNum(target)}} ${f.toLatex()} = ${Fmt.latexNum(direct)}",
                        steps = steps,
                        exact = true
                    )
                }
                // 0/0 or ∞/∞ : apply L'Hôpital symbolically
                val frac = asFraction(f)
                var num = frac?.first ?: f
                var den = frac?.second ?: Expr.ONE
                var applied = 0
                var lastValue: Double = Double.NaN
                while (applied < 6) {
                    val at = try { Eval.eval(num, mapOf(v to target)) } catch (_: Exception) { Double.NaN }
                    val bt = try { Eval.eval(den, mapOf(v to target)) } catch (_: Exception) { Double.NaN }
                    if (at.isFinite() && bt.isFinite() && abs(bt) > 1e-12) {
                        lastValue = at / bt
                        break
                    }
                    val dn = Diff.d(num, v)
                    val dd = Diff.d(den, v)
                    if (dd == Expr.ZERO) break
                    steps.add(Step("L'Hôpital step ${applied + 1}", "\\frac{${num.toLatex()}}{${den.toLatex()}} \\rightarrow \\frac{${dn.toLatex()}}{${dd.toLatex()}}"))
                    num = dn; den = dd; applied++
                }
                if (lastValue.isFinite()) {
                    return SolveResult(
                        title = title,
                        summary = Fmt.smart(lastValue),
                        latex = "\\lim_{$v \\to ${Fmt.latexNum(target)}} ${f.toLatex()} = ${Fmt.latexNum(lastValue)}",
                        steps = steps + Step("Value", Fmt.num(lastValue, 10)),
                        exact = true
                    )
                }
            }
            val numeric = Numerics.limitNumeric({ x -> Eval.eval(f, mapOf(v to x)) }, target, true, target.isFinite())
            if (numeric != null && numeric.isFinite()) {
                steps.add(Step("Numerical evaluation (adaptive, both sides)", "→ ${Fmt.num(numeric, 9)}"))
                return SolveResult(
                    title = title,
                    summary = "${Fmt.num(numeric, 9)} (numerical)",
                    latex = "\\lim_{$v \\to ${if (target.isInfinite()) "\\infty" else Fmt.latexNum(target)}} ${f.toLatex()} \\approx ${Fmt.latexNum(numeric)}",
                    steps = steps,
                    exact = false
                )
            }
            return SolveResult(
                title = title,
                summary = "The limit does not exist (or could not be determined)",
                steps = steps,
                exact = false
            )
        } catch (e: Exception) {
            return SolveResult.fail(title, e.message ?: "error")
        }
    }

    /** Splits an expression into numerator/denominator when it is a quotient. */
    private fun asFraction(e: Expr): Pair<Expr, Expr>? {
        if (e !is Expr.Mul) return null
        val negatives = e.args.filter { it is Expr.Pow && it.exp is Expr.Num && (it.exp as Expr.Num).value < 0 }
        if (negatives.isEmpty()) return null
        val positives = e.args.filter { it !is Expr.Pow || it.exp !is Expr.Num || (it.exp as Expr.Num).value >= 0 }
        val num = if (positives.isEmpty()) Expr.ONE else Simplify.mul(positives)
        val den = Simplify.mul(negatives.map {
            val p = it as Expr.Pow
            Expr.Pow(p.base, Expr.Num(-(p.exp as Expr.Num).value))
        })
        return num to den
    }

    // ------------------------------------------------------------------
    // Taylor / Maclaurin series
    // ------------------------------------------------------------------

    fun taylor(input: String, v: String = "x", center: Double = 0.0, order: Int = 5): SolveResult {
        val title = "Taylor series"
        val (f, err) = parseOrFail(input, title)
        if (err != null) return err
        return try {
            val steps = mutableListOf<Step>()
            steps.add(Step("Function", "f($v) = ${f.toLatex()}"))
            steps.add(Step("Expansion point", "${v}_0 = ${Fmt.latexNum(center)}"))
            val terms = mutableListOf<String>()
            val latexTerms = mutableListOf<String>()
            var derivative = f
            val rows = mutableListOf<Step>()
            for (k in 0..order) {
                val value = Eval.eval(derivative, mapOf(v to center))
                val fact = factorial(k)
                val coeff = value / fact
                rows.add(
                    Step(
                        "Term $k",
                        "\\frac{f^{($k)}(${Fmt.latexNum(center)})}{$k!} = \\frac{${Fmt.latexNum(value)}}{${Fmt.latexNum(fact)}} = ${Fmt.latexNum(coeff)}"
                    )
                )
                if (abs(coeff) > 1e-14) {
                    val powerText = when {
                        k == 0 -> ""
                        k == 1 -> "($v - ${Fmt.num(center)})"
                        else -> "($v - ${Fmt.num(center)})^$k"
                    }
                    val coefText = if (abs(coeff - 1.0) < 1e-12) "" else "${Fmt.num(coeff, 8)}*"
                    terms.add("$coefText$powerText")
                    val powerLatex = if (k == 0) "" else "\\left($v - ${Fmt.latexNum(center)}\\right)^{$k}"
                    latexTerms.add("${Fmt.latexNum(coeff)}$powerLatex")
                }
                derivative = Diff.d(derivative, v)
            }
            steps.addAll(rows)
            val series = latexTerms.joinToString(" + ").replace("+ -", "- ")
            steps.add(Step("Series", "P_{$order}($v) = $series"))
            val testPoint = center + 0.5
            val exactValue = try { Eval.eval(f, mapOf(v to testPoint)) } catch (_: Exception) { Double.NaN }
            var approx = 0.0
            var power = 1.0
            var d2 = f
            for (k in 0..order) {
                val cv = try { Eval.eval(d2, mapOf(v to center)) } catch (_: Exception) { Double.NaN }
                approx += cv / factorial(k) * power
                power *= (testPoint - center)
                d2 = Diff.d(d2, v)
            }
            if (exactValue.isFinite() && approx.isFinite()) {
                steps.add(
                    Step(
                        "Accuracy check at $v = ${Fmt.num(testPoint, 3)}",
                        "f = ${Fmt.num(exactValue, 8)},\\; P_{$order} = ${Fmt.num(approx, 8)},\\; |error| = ${Fmt.num(abs(exactValue - approx), 3)}"
                    )
                )
            }
            SolveResult(
                title = title,
                summary = "P($order) = " + terms.joinToString(" + ").ifEmpty { "0" },
                latex = "P_{$order}($v) = $series",
                steps = steps,
                exact = true
            )
        } catch (e: Exception) {
            SolveResult.fail(title, e.message ?: "error")
        }
    }

    fun factorial(k: Int): Double {
        var r = 1.0
        for (i in 2..k) r *= i
        return r
    }

    // ------------------------------------------------------------------
    // Function analysis
    // ------------------------------------------------------------------

    fun analyze(input: String, v: String = "x", from: Double = -10.0, to: Double = 10.0): SolveResult {
        val title = "Function analysis"
        val (f, err) = parseOrFail(input, title)
        if (err != null) return err
        return try {
            val steps = mutableListOf<Step>()
            steps.add(Step("Function", "f($v) = ${f.toLatex()}"))
            steps.add(Step("Interval", "[${Fmt.num(from)}, ${Fmt.num(to)}]"))
            val d1 = Diff.d(f, v)
            val d2 = Diff.d(d1, v)
            steps.add(Step("First derivative", "f'($v) = ${d1.toLatex()}"))
            steps.add(Step("Second derivative", "f''($v) = ${d2.toLatex()}"))

            val fn = { x: Double -> try { Eval.eval(f, mapOf(v to x)) } catch (_: Exception) { Double.NaN } }
            val g1 = { x: Double -> try { Eval.eval(d1, mapOf(v to x)) } catch (_: Exception) { Double.NaN } }
            val g2 = { x: Double -> try { Eval.eval(d2, mapOf(v to x)) } catch (_: Exception) { Double.NaN } }

            val critical = Numerics.findRoots(g1, from, to, 4000)
            val extrema = critical.mapNotNull { x ->
                val y = fn(x)
                val second = g2(x)
                if (!y.isFinite() || !second.isFinite()) null
                else {
                    val kind = when {
                        second > 1e-7 -> "local minimum"
                        second < -1e-7 -> "local maximum"
                        else -> "stationary (test inconclusive)"
                    }
                    Triple(x, y, kind)
                }
            }
            val inflections = Numerics.findRoots(g2, from, to, 4000).filter {
                val left = g2(it - 1e-3)
                val right = g2(it + 1e-3)
                left.isFinite() && right.isFinite() && left * right < 0
            }
            val zeros = Numerics.findRoots(fn, from, to, 4000)

            if (critical.isNotEmpty()) {
                steps.add(
                    Step(
                        "Critical points (f' = 0)",
                        critical.joinToString(",\\; ") { Fmt.latexNum(it) }
                    )
                )
                extrema.forEach { (x, y, kind) ->
                    steps.add(Step(kind.replaceFirstChar { it.uppercase() }, "x = ${Fmt.num(x)}, \\; f(x) = ${Fmt.num(y)}"))
                }
            } else steps.add(Step("Critical points", "none in the interval"))
            steps.add(Step("Roots (zeros)", if (zeros.isEmpty()) "none" else zeros.joinToString(",\\; ") { Fmt.latexNum(it) }))
            steps.add(Step("Inflection points", if (inflections.isEmpty()) "none" else inflections.joinToString(",\\; ") { Fmt.latexNum(it) }))

            val asymptotes = verticalAsymptotes(f, v, from, to)
            steps.add(Step("Vertical asymptotes", if (asymptotes.isEmpty()) "none detected" else asymptotes.joinToString(",\\; ") { "${v} \\to ${Fmt.latexNum(it)}" }))

            val summary = buildString {
                append("Critical: ").append(if (critical.isEmpty()) "—" else critical.joinToString(", ") { Fmt.num(it) })
                append(" | Roots: ").append(if (zeros.isEmpty()) "—" else zeros.joinToString(", ") { Fmt.num(it) })
                append(" | Inflection: ").append(if (inflections.isEmpty()) "—" else inflections.joinToString(", ") { Fmt.num(it) })
            }
            SolveResult(title = title, summary = summary, steps = steps, exact = false)
        } catch (e: Exception) {
            SolveResult.fail(title, e.message ?: "error")
        }
    }

    fun verticalAsymptotes(f: Expr, v: String, from: Double, to: Double): List<Double> {
        val candidates = mutableListOf<Double>()
        val n = 4000
        var prev = Double.NaN
        for (i in 0..n) {
            val x = from + (to - from) * i / n
            val y = try { Eval.eval(f, mapOf(v to x)) } catch (_: Exception) { Double.NaN }
            if (y.isNaN() || !y.isFinite()) {
                candidates.add(x)
            } else if (prev.isFinite() && abs(y) > 1e6 && abs(y) > abs(prev) * 10) {
                candidates.add(x)
            }
            prev = y
        }
        return candidates.distinctBy { Math.round(it * 100) }.take(10)
    }

    /** Area between two curves on [a,b]. */
    fun areaBetween(fInput: String, gInput: String, v: String, a: Double, b: Double): SolveResult {
        val title = "Area between curves"
        return try {
            val f = Parser.parse(fInput)
            val g = Parser.parse(gInput)
            val diff = Simplify.simplify(f.minus(g))
            val value = Numerics.adaptiveSimpson({ x -> abs(Eval.eval(diff, mapOf(v to x))) }, a, b, 1e-9)
            val intersections = Numerics.findRoots({ x -> Eval.eval(diff, mapOf(v to x)) }, a, b, 2000)
            SolveResult(
                title = title,
                summary = "A = ${Fmt.num(value, 8)}",
                latex = "A = \\int_{${Fmt.latexNum(a)}}^{${Fmt.latexNum(b)}} |f - g| \\, d$v = ${Fmt.latexNum(value)}",
                steps = listOf(
                    Step("Curves", "f = ${f.toLatex()},\\; g = ${g.toLatex()}"),
                    Step("Difference", "f - g = ${diff.toLatex()}"),
                    Step("Intersections in the interval", if (intersections.isEmpty()) "none" else intersections.joinToString(",\\; ") { Fmt.latexNum(it) }),
                    Step("Integral (Simpson, |f−g|)", Fmt.num(value, 10))
                ),
                exact = false
            )
        } catch (e: Exception) {
            SolveResult.fail(title, e.message ?: "error")
        }
    }
}
