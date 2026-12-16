package com.mathmaster.engine

import kotlin.math.abs

/**
 * Universal single-variable equation solver.
 *
 * Pipeline:
 *  1. move every term to one side,
 *  2. solve exactly when possible (linear / polynomial / inverse-operation
 *     isolation of a single occurrence),
 *  3. otherwise localise real roots numerically,
 *  4. always verify the answers by substitution.
 */
object EquationSolver {

    fun solve(input: String, variable: String? = null): SolveResult = try {
        val eq = Parser.parseEquation(input)
        solveEquation(eq, variable)
    } catch (e: MathException) {
        SolveResult.fail("Solve equation", e.message ?: "invalid input")
    } catch (e: Exception) {
        SolveResult.fail("Solve equation", "خطأ في التحليل: ${e.message ?: e.javaClass.simpleName}")
    }

    fun solveEquation(eq: Equation, variable: String? = null): SolveResult {
        solveAbsolute(eq, variable)?.let { return it }
        val title = "Solve equation"
        val zero = Simplify.simplify(Simplify.expand(eq.zeroForm))
        val steps = mutableListOf<Step>()
        steps.add(Step("Original equation", eq.toLatex()))
        steps.add(Step("Move all terms to one side", "${zero.toLatex()} = 0"))

        val vars = zero.freeVars().sorted()
        if (vars.isEmpty()) {
            val isIdentity = zero is Expr.Num && abs(zero.value) < 1e-12
            return SolveResult(
                title = title,
                summary = if (isIdentity) "Identity — infinitely many solutions" else "No solution (contradiction)",
                latex = "${zero.toLatex()} = 0",
                steps = steps + Step(
                    "Constant equation",
                    "${zero.toLatex()} = 0 \\Rightarrow \\text{${if (isIdentity) "always true" else "always false"}}"
                ),
                ok = true,
                exact = true
            )
        }

        val v = variable?.trim()?.takeIf { it.isNotEmpty() }
            ?: if ("x" in vars) "x" else vars.first()
        val params = vars.filter { it != v }
        if (params.isNotEmpty()) {
            steps.add(Step("Variable", "$v (treated as parameters: ${params.joinToString(", ")})"))
        }

        val kind = classify(zero, v)
        steps.add(Step("Equation type", kind))

        // ---- 1. constant zero expression ------------------------------
        if (zero is Expr.Num && abs(zero.value) < 1e-12) {
            return SolveResult(
                title = title,
                summary = "Identity — every value of $v is a solution",
                latex = "\\mathbb{R}",
                steps = steps + Step("Conclusion", "The two sides are identical for every $v"),
                exact = true
            )
        }

        // ---- 2. linear (also with symbolic coefficients) ---------------
        val linearRoot = tryLinear(zero, v)
        if (linearRoot.detected) {
            steps.addAll(linearRoot.steps)
            return linearRoot.result(title, steps)
        }

        // ---- 3. polynomial --------------------------------------------
        val poly = Poly.fromExpr(zero, v)
        if (poly != null && poly.degree >= 2) {
            val stepsPol = mutableListOf<Step>()
            val solved = solvePolynomial(poly, v, stepsPol)
            steps.addAll(stepsPol)
            steps.addAll(verifySteps(zero, v, solved.approxValues))
            return SolveResult(
                title = title,
                summary = solved.summary,
                latex = solved.latex,
                steps = steps,
                exact = solved.exact
            )
        }

        // ---- 4. exact isolation of a single occurrence ----------------
        val iso = Isolate.solve(zero, v, Expr.ZERO)
        if (iso != null && iso.branches.isNotEmpty()) {
            val branchSteps = mutableListOf<Step>()
            val values = mutableListOf<Double>()
            val expressions = mutableListOf<String>()
            var allNumeric = true
            for (b in iso.branches) {
                val simplified = Simplify.simplify(b)
                val fv = simplified.freeVars()
                if (fv.isEmpty()) {
                    val value = try { Eval.eval(simplified, emptyMap()) } catch (_: Exception) { Double.NaN }
                    if (value.isFinite()) {
                        values.add(value)
                        val piForm = Fmt.piForm(value)
                        expressions.add(if (piForm != null) "$piForm (≈ ${Fmt.num(value)})" else Fmt.num(value))
                    }
                } else {
                    allNumeric = false
                    expressions.add(simplified.toText())
                }
            }
            iso.notes.forEach { branchSteps.add(Step("Note", it)) }
            branchSteps.add(
                Step(
                    "Inverse-operation isolation",
                    "$v = " + expressions.joinToString(",\\; ")
                )
            )
            steps.addAll(branchSteps)
            val distinctValues = values.distinctBy { Math.round(it * 1e9) }.sorted()
            steps.addAll(verifySteps(zero, v, distinctValues))
            return SolveResult(
                title = title,
                summary = if (allNumeric) "$v = " + expressions.joinToString(", ") else "$v = " + expressions.joinToString(", "),
                latex = "$v = " + iso.branches.joinToString(",\\; ") { it.toLatex() },
                steps = steps,
                exact = iso.exact && allNumeric
            )
        }

        // ---- 5. numeric localisation ----------------------------------
        val f = { x: Double -> try { Eval.eval(zero, mapOf(v to x)) } catch (_: Exception) { Double.NaN } }
        val roots = (Numerics.findRoots(f, -20.0, 20.0, 8000) +
            Numerics.findRoots(f, -100.0, 100.0, 12000)).distinctBy { Math.round(it * 1e6) }.sorted()
        if (roots.isNotEmpty()) {
            steps.add(Step("No closed-form method detected", "Applying numerical root finding (bisection + Newton refinement)"))
            steps.add(Step("Real roots in [-100, 100]", roots.joinToString(",\\; ") { Fmt.latexNum(it) }))
            steps.addAll(verifySteps(zero, v, roots))
            return SolveResult(
                title = title,
                summary = "$v ≈ " + roots.joinToString(", ") { Fmt.num(it, 9) },
                latex = roots.joinToString(",\\; ") { "$v \\approx ${Fmt.latexNum(it)}" },
                steps = steps,
                exact = false
            )
        }

        return SolveResult(
            title = title,
            summary = "No real solution found in [-100, 100]. No closed form was detected either.",
            steps = steps + Step(
                "Conclusion",
                "No real root in the scanned interval; the equation may have none, or it needs methods outside the supported classes."
            ),
            exact = false,
            ok = true
        )
    }

    // ------------------------------------------------------------------
    // Linear equations (including symbolic coefficients)
    // ------------------------------------------------------------------

    private class LinearOutcome(
        val detected: Boolean,
        val steps: List<Step> = emptyList(),
        val summary: String = "",
        val latex: String = "",
        val exact: Boolean = true
    ) {
        fun result(title: String, prefix: List<Step>) = SolveResult(
            title = title,
            summary = summary,
            latex = latex,
            steps = prefix + steps,
            exact = exact
        )
    }

    private fun tryLinear(zero: Expr, v: String): LinearOutcome {
        val dv = Simplify.simplify(Diff.d(zero, v))
        if (dv.hasVar(v)) return LinearOutcome(false)
        val a = dv
        val b = Simplify.simplify(subst(zero, v, Expr.ZERO))
        if (a is Expr.Num && abs(a.value) < 1e-13) {
            return if (b is Expr.Num && abs(b.value) < 1e-12)
                LinearOutcome(
                    true,
                    listOf(Step("Degenerate identity", "Both sides reduce to the same expression")),
                    "Identity — infinitely many solutions",
                    "\\mathbb{R}",
                    true
                )
            else LinearOutcome(
                true,
                listOf(Step("Contradiction", "${b.toLatex()} = 0 \\;\\text{is false}")),
                "No solution",
                "\\varnothing",
                true
            )
        }
        val root = Simplify.simplify(neg(b).div(a))
        val steps = mutableListOf<Step>()
        steps.add(Step("Linear equation in $v", "${a.toLatex()} \\cdot $v + ${b.toLatex()} = 0"))
        steps.add(Step("Isolate $v", "$v = \\frac{-(${b.toLatex()})}{${a.toLatex()}} = ${root.toLatex()}"))
        var exact = true
        var value: Double? = null
        if (root.freeVars().isEmpty()) {
            val val0 = try { Eval.eval(root, emptyMap()) } catch (_: Exception) { Double.NaN }
            if (val0.isFinite()) {
                value = val0
                steps.add(Step("Numerical value", "$v = ${Fmt.num(val0, 12)}"))
                val residual = try { Eval.eval(zero, mapOf(v to val0)) } catch (_: Exception) { Double.NaN }
                steps.add(
                    Step(
                        "Verification by substitution",
                        "f(${Fmt.num(val0)}) = ${Fmt.num(residual)} \\approx 0"
                    )
                )
                if (abs(residual) > 1e-6 * (1 + abs(val0))) exact = false
            }
        }
        val summary = if (value != null) "$v = ${Fmt.smart(value)}" else "$v = ${root.toText()}"
        return LinearOutcome(true, steps, summary, "$v = ${root.toLatex()}", exact)
    }

    // ------------------------------------------------------------------
    // Polynomial equations
    // ------------------------------------------------------------------

    private data class PolyOutcome(
        val summary: String,
        val latex: String,
        val exact: Boolean,
        val approxValues: List<Double>
    )

    private fun deflate(p: Poly, root: Double): Poly {
        val n = p.degree
        val out = DoubleArray(n) { 0.0 }
        var carry = p.coeff(n)
        for (i in n - 1 downTo 0) {
            out[i] = carry
            carry = p.coeff(i) + carry * root
        }
        return Poly(out)
    }

    private fun perfectSquare(d: Int): Int? {
        if (d < 0) return null
        val r = Math.sqrt(d.toDouble()).toInt()
        return if (r * r == d) r else null
    }

    private fun solvePolynomial(poly0: Poly, v: String, steps: MutableList<Step>): PolyOutcome {
        var poly = poly0
        var exact = true
        val exactRoots = mutableListOf<Cx>()
        val approx = mutableListOf<Double>()
        val exactForms = mutableListOf<String>()

        steps.add(Step("Polynomial form", "${poly.toLatex(v)} = 0"))
        steps.add(Step("Degree", "${poly.degree}"))

        if (poly.degree >= 3) {
            val rational = poly.rationalRoots()
            if (rational.isNotEmpty()) {
                steps.add(
                    Step(
                        "Rational root theorem",
                        "Possible rational roots: " + rational.take(8).joinToString(",\\; ") { Fmt.latexNum(it) }
                    )
                )
            }
            var guard = 0
            while (poly.degree >= 3 && guard < 10) {
                val r = poly.rationalRoots().firstOrNull { abs(poly.eval(it)) < 1e-8 }
                if (r == null) break
                steps.add(
                    Step(
                        "Exact root found: $v = ${Fmt.smart(r)}",
                        "${poly.toLatex(v)}\\big|_{$v=${Fmt.latexNum(r)}} = 0"
                    )
                )
                exactRoots.add(Cx.of(r))
                approx.add(r)
                exactForms.add(Fmt.num(r))
                poly = deflate(poly, r)
                steps.add(Step("Deflate by ($v − ${Fmt.latexNum(r)})", "${poly.toLatex(v)} = 0"))
                guard++
            }
        }

        when (poly.degree) {
            0 -> { /* nothing left */ }
            1 -> {
                val root = -poly.coeff(0) / poly.coeff(1)
                exactRoots.add(Cx.of(root))
                approx.add(root)
                exactForms.add(Fmt.smart(root))
                steps.add(Step("Remaining linear factor", "$v = ${Fmt.num(root, 12)}"))
            }
            2 -> {
                val a = poly.coeff(2)
                val b = poly.coeff(1)
                val c = poly.coeff(0)
                val disc = b * b - 4 * a * c
                steps.add(
                    Step(
                        "Quadratic formula",
                        "$v = \\frac{-b \\pm \\sqrt{b^2-4ac}}{2a} = \\frac{${Fmt.latexNum(-b)} \\pm \\sqrt{${Fmt.latexNum(disc)}}}{${Fmt.latexNum(2 * a)}}"
                    )
                )
                steps.add(Step("Discriminant", "\\Delta = b^2 - 4ac = ${Fmt.latexNum(disc)}"))
                val roots = Poly.quadraticRoots(a, b, c)
                when {
                    disc > 1e-12 -> {
                        val sq = if (disc < 1e9) perfectSquare(Math.round(disc).toInt()) else null
                        if (sq != null && (nearInt(a) && nearInt(b) && nearInt(c))) {
                            val r1 = (-b + sq) / (2 * a)
                            val r2 = (-b - sq) / (2 * a)
                            exactForms.add(Fmt.smart(r1))
                            exactForms.add(Fmt.smart(r2))
                            steps.add(Step("Δ is a perfect square → rational roots", "$v = ${Fmt.num(r1)} , ${Fmt.num(r2)}"))
                        } else {
                            steps.add(
                                Step(
                                    "Two real irrational roots",
                                    "$v = \\frac{${Fmt.latexNum(-b)} \\pm \\sqrt{${Fmt.latexNum(disc)}}}{${Fmt.latexNum(2 * a)}} \\approx ${roots.joinToString(",\\; ") { Fmt.num(it.re, 10) }}"
                                )
                            )
                            exactForms.add("(${Fmt.num(-b)} ± √${Fmt.num(disc)})/(${Fmt.num(2 * a)})")
                        }
                        roots.forEach { approx.add(it.re) }
                        exactRoots.addAll(roots)
                    }
                    abs(disc) <= 1e-12 -> {
                        val r = -b / (2 * a)
                        steps.add(Step("Double root (Δ = 0)", "$v = ${Fmt.num(r, 12)}"))
                        exactForms.add(Fmt.num(r))
                        approx.add(r)
                        exactRoots.add(Cx.of(r))
                    }
                    else -> {
                        val rePart = -b / (2 * a)
                        val imPart = Math.sqrt(-disc) / (2 * a)
                        steps.add(
                            Step(
                                "Δ < 0 → two complex conjugate roots",
                                "$v = ${Fmt.latexNum(rePart)} \\pm ${Fmt.latexNum(abs(imPart))}i"
                            )
                        )
                        roots.forEach { exactForms.add(it.toString()) }
                        exactRoots.addAll(roots)
                        steps.add(Step("No real solution", "The equation has only complex roots"))
                        exact = false
                    }
                }
            }
            else -> {
                // degree ≥ 3 without further rational roots: numeric all-root finding
                val numericRoots = poly.roots()
                numericRoots.forEach {
                    exactRoots.add(it)
                    if (abs(it.im) < 1e-7) approx.add(it.re)
                    exactForms.add(it.toString())
                }
                steps.add(
                    Step(
                        "Numeric roots (Durand–Kerner)",
                        numericRoots.joinToString(",\\; ") { it.toLatex() }
                    )
                )
                steps.add(
                    Step(
                        "Note",
                        "Exact radicals (Cardano/Ferrari) are not expanded; the numerical values above are approximate."
                    )
                )
                exact = false
            }
        }

        val realRoots = exactRoots.filter { abs(it.im) < 1e-7 }.map { it.re }.distinctBy { Math.round(it * 1e7) }.sorted()
        val complexRoots = exactRoots.filter { abs(it.im) >= 1e-7 }
        val summaryParts = mutableListOf<String>()
        if (exactForms.isNotEmpty()) summaryParts.add("$v = " + exactForms.distinct().joinToString(", "))
        if (realRoots.isNotEmpty()) {
            val alreadyNumeric = exactForms.isNotEmpty() && exactForms.all { f ->
                realRoots.any { r -> f.contains(Fmt.num(r, 9)) || f == Fmt.smart(r) }
            }
            if (!alreadyNumeric || !exact) {
                summaryParts.add("≈ " + realRoots.joinToString(", ") { Fmt.num(it, 9) })
            }
        }
        if (complexRoots.isNotEmpty()) summaryParts.add("complex: " + complexRoots.joinToString(", ") { it.toString() })
        val summary = if (summaryParts.isEmpty()) "No solution" else summaryParts.joinToString(" | ")
        val latex = if (exactRoots.isEmpty()) "\\varnothing"
        else exactRoots.joinToString(",\\; ") { "$v = ${it.toLatex()}" }
        if (approx.isEmpty() && complexRoots.isNotEmpty()) exact = false
        return PolyOutcome(summary, latex, exact, realRoots)
    }

    private fun verifySteps(zero: Expr, v: String, values: List<Double>): List<Step> {
        if (values.isEmpty()) return emptyList()
        val parts = values.map { x ->
            val residual = try { Eval.eval(zero, mapOf(v to x)) } catch (_: Exception) { Double.NaN }
            "${v}=${Fmt.num(x, 8)} \\Rightarrow f=${Fmt.num(residual, 3)}"
        }
        return listOf(Step("Verification by substitution", parts.joinToString(",\\quad ")))
    }

    // ------------------------------------------------------------------
    // Classification
    // ------------------------------------------------------------------

    fun classify(e: Expr, v: String): String {
        val names = mutableSetOf<String>()
        fun walk(x: Expr) {
            when (x) {
                is Expr.Num, is Expr.Sym -> {}
                is Expr.Add -> x.args.forEach { walk(it) }
                is Expr.Mul -> x.args.forEach { walk(it) }
                is Expr.Pow -> { walk(x.base); walk(x.exp) }
                is Expr.Fn -> { names.add(x.name); x.args.forEach { walk(it) } }
            }
        }
        walk(e)
        val poly = Poly.fromExpr(e, v)
        val trig = names.any { it in setOf("sin", "cos", "tan", "cot", "sec", "csc", "asin", "acos", "atan") }
        val log = names.any { it in setOf("ln", "log", "log2", "log10") }
        val expFn = names.contains("exp") || hasVariableExponent(e, v)
        val radical = names.any { it in setOf("sqrt", "cbrt") } || hasFractionalPower(e, v)
        val absVal = names.contains("abs")
        val rational = hasVariableDenominator(e, v)
        return when {
            poly != null && poly.degree == 1 -> "Linear equation"
            poly != null && poly.degree == 2 -> "Quadratic equation"
            poly != null && poly.degree == 3 -> "Cubic equation"
            poly != null && poly.degree == 4 -> "Quartic equation"
            poly != null && poly.degree > 4 -> "Polynomial equation of degree ${poly.degree}"
            absVal -> "Equation with absolute value"
            radical -> "Radical equation"
            log && expFn -> "Transcendental (logarithmic + exponential) equation"
            log -> "Logarithmic equation"
            trig && expFn -> "Transcendental (trigonometric + exponential) equation"
            trig -> "Trigonometric equation"
            expFn -> "Exponential equation"
            rational -> "Rational equation"
            else -> "General equation"
        }
    }

    private fun hasVariableExponent(e: Expr, v: String): Boolean = when (e) {
        is Expr.Num, is Expr.Sym -> false
        is Expr.Add -> e.args.any { hasVariableExponent(it, v) }
        is Expr.Mul -> e.args.any { hasVariableExponent(it, v) }
        is Expr.Pow -> e.exp.hasVar(v) || hasVariableExponent(e.base, v)
        is Expr.Fn -> e.args.any { hasVariableExponent(it, v) }
    }

    private fun hasFractionalPower(e: Expr, v: String): Boolean = when (e) {
        is Expr.Num, is Expr.Sym -> false
        is Expr.Add -> e.args.any { hasFractionalPower(it, v) }
        is Expr.Mul -> e.args.any { hasFractionalPower(it, v) }
        is Expr.Pow -> (e.exp is Expr.Num && !nearInt(e.exp.value) && e.base.hasVar(v)) || hasFractionalPower(e.base, v) || hasFractionalPower(e.exp, v)
        is Expr.Fn -> e.args.any { hasFractionalPower(it, v) }
    }

    private fun hasVariableDenominator(e: Expr, v: String): Boolean = when (e) {
        is Expr.Num, is Expr.Sym -> false
        is Expr.Add -> e.args.any { hasVariableDenominator(it, v) }
        is Expr.Mul -> e.args.any { hasVariableDenominator(it, v) }
        is Expr.Pow -> (e.exp is Expr.Num && e.exp.value < 0 && e.base.hasVar(v)) ||
            hasVariableDenominator(e.base, v) || hasVariableDenominator(e.exp, v)
        is Expr.Fn -> e.args.any { hasVariableDenominator(it, v) }
    }
    /**
     * |u(x)| = C is equivalent to the two branch equations u(x) = C and
     * u(x) = -C.  Both branches are solved by the normal pipeline and every
     * candidate is substituted back into the original equation.
     */
    private fun solveAbsolute(eq: Equation, variable: String?): SolveResult? {
        val zero = Simplify.simplify(eq.zeroForm)
        val args = (zero as? Expr.Add)?.args ?: return null
        val absFn = args.filterIsInstance<Expr.Fn>()
            .firstOrNull { it.name == "abs" && it.args.size == 1 } ?: return null
        if (args.count { it is Expr.Fn && it.name == "abs" } != 1) return null
        val rest = args.filter { it !== absFn }
        if (rest.any { it.freeVars().isNotEmpty() }) return null
        val u = absFn.args[0]
        val offset = Simplify.add(rest)           // abs(u) + offset = 0
        val target = neg(offset)                  // abs(u) = target
        val vars = zero.freeVars().toList().sorted()
        val v = variable?.trim()?.takeIf { it.isNotEmpty() }
            ?: if ("x" in vars) "x" else vars.firstOrNull() ?: "x"
        if (!u.hasVar(v)) return null

        val steps = mutableListOf<Step>(
            Step("Original equation", eq.toLatex()),
            Step("Absolute value", "\\left|${u.toLatex()}\\right| = ${target.toLatex()}"),
            Step(
                "Split into two branches",
                "\\left|w\\right| = a \\iff w = a \\;\\text{or}\\; w = -a"
            )
        )
        val found = mutableListOf<Double>()
        var exactAll = true
        var branchesSolved = 0
        for (target2 in listOf(target, neg(target))) {
            val branch = try {
                solveEquation(Equation(u, target2), v)
            } catch (_: Exception) {
                null
            } ?: continue
            if (!branch.ok || branch.summary.contains("No solution")) continue
            branchesSolved++
            exactAll = exactAll && branch.exact
            branch.steps.take(3).forEach { steps.add(Step("Branch", it.latex.ifBlank { it.title })) }
            Regex("[-+]?\\d+(?:\\.\\d+)?(?:e[-+]?\\d+)?")
                .findAll(branch.summary)
                .forEach { m ->
                    val candidate = m.value.toDoubleOrNull() ?: return@forEach
                    val residual = try {
                        abs(Eval.eval(zero, mapOf(v to candidate)))
                    } catch (_: Exception) {
                        Double.NaN
                    }
                    if (residual.isFinite() && residual < 1e-6 && found.none { abs(it - candidate) < 1e-9 }) {
                        found.add(candidate)
                    }
                }
        }
        if (branchesSolved == 0) return null
        if (found.isEmpty()) {
            return SolveResult(
                title = "Solve equation",
                summary = "No real solution: the two branches are inconsistent",
                steps = steps,
                exact = exactAll
            )
        }
        steps.add(Step("Verification", "Each candidate is substituted back into the original equation"))
        return SolveResult(
            title = "Solve equation",
            summary = "Solutions: " + found.joinToString(" , ") { "$v = ${Fmt.num(it, 8)}" },
            latex = found.joinToString(" \\;\\text{or}\\; ") { "$v = ${Fmt.latexNum(it)}" },
            steps = steps,
            exact = exactAll
        )
    }

}
