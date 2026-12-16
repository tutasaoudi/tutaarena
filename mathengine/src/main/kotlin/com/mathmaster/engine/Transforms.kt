package com.mathmaster.engine

import kotlin.math.abs

/** Laplace / Fourier transforms and DFT. */
object Transforms {

    // ------------------------------------------------------------------
    // Laplace transform (table driven, linearity applied)
    // ------------------------------------------------------------------

    fun laplace(e0: Expr, t: String = "t", s: String = "s"): SolveResult {
        val steps = mutableListOf<Step>()
        steps.add(Step("Function", "f($t) = ${e0.toLatex()}"))
        val result = transform(e0, t, s)
        return if (result == null) {
            SolveResult(
                title = "Laplace transform",
                summary = "No entry of the internal Laplace table matches this function",
                steps = steps + Step("Note", "Supported forms: c, t^n, e^{at}, sin(at), cos(at), sinh(at), cosh(at), t^n f(t), e^{at} f(t), sums and constant multiples."),
                exact = false,
                ok = false
            )
        } else {
            steps.add(Step("Using linearity and the standard pairs", "\\mathcal{L}\\{f\\}($s) = ${result.toLatex()}"))
            SolveResult(
                title = "Laplace transform",
                summary = "F(s) = ${result.toText()}",
                latex = "F($s) = ${result.toLatex()}",
                steps = steps
            )
        }
    }

    private fun transform(e: Expr, t: String, s: String): Expr? {
        val S = Expr.Sym(s)
        return when (e) {
            is Expr.Num -> if (e.value == 0.0) Expr.ZERO else Simplify.pow(S, Expr.n(-1)).times(Expr.Num(e.value))
            is Expr.Sym -> when (e.name) {
                t -> Simplify.pow(S, Expr.n(-2))
                "pi" -> Simplify.mul(listOf(Expr.v("pi"), Simplify.pow(S, Expr.n(-1))))
                "e" -> Simplify.mul(listOf(Expr.v("e"), Simplify.pow(S, Expr.n(-1))))
                else -> null
            }
            is Expr.Add -> {
                val parts = e.args.map { transform(it, t, s) }
                if (parts.any { it == null }) null else Simplify.add(parts.map { it!! })
            }
            is Expr.Mul -> {
                val constPart = e.args.filter { !it.hasVar(t) }
                val varPart = e.args.filter { it.hasVar(t) }
                if (constPart.isNotEmpty() && varPart.size == 1) {
                    val inner = transform(varPart[0], t, s) ?: return null
                    return Simplify.mul(listOf(Simplify.mul(constPart), inner))
                }
                if (varPart.isEmpty()) {
                    return Simplify.mul(listOf(Simplify.mul(constPart), Simplify.pow(S, Expr.n(-1))))
                }
                // t^n · f(t)  ->  (-1)^n d^n/ds^n F(s)
                val power = varPart.firstOrNull { it is Expr.Pow && it.base == Expr.Sym(t) && it.exp is Expr.Num }
                if (power != null && varPart.size == 2) {
                    val n = ((power as Expr.Pow).exp as Expr.Num).value
                    if (nearInt(n) && n >= 0) {
                        val rest = varPart.first { it !== power }
                        val inner = transform(rest, t, s) ?: return null
                        var d = inner
                        repeat(n.toInt()) { d = Simplify.simplify(Diff.d(d, s)) }
                        val sign = if (n.toInt() % 2 == 0) 1.0 else -1.0
                        return Simplify.mul(listOf(Expr.Num(sign), d))
                    }
                }
                // e^{at} · f(t)  ->  F(s - a)
                if (varPart.size == 2) {
                    val expFactor = varPart.firstOrNull {
                        it is Expr.Fn && it.name == "exp" && (it.args[0].hasVar(t))
                    }
                    if (expFactor != null) {
                        val rest = varPart.first { it !== expFactor }
                        val exponent = (expFactor as Expr.Fn).args[0]
                        val a = coefficientOfLinear(exponent, t) ?: return null
                        val shifted = Simplify.simplify(subst(rest, t, Expr.Sym(t)))
                        val inner = transform(shifted, t, s) ?: return null
                        return Simplify.simplify(subst(inner, s, Simplify.add(listOf(S, Expr.Num(-a)))))
                    }
                }
                null
            }
            is Expr.Pow -> {
                if (e.base == Expr.Sym(t) && e.exp is Expr.Num && nearInt(e.exp.value) && e.exp.value >= 0) {
                    val n = e.exp.value.toInt()
                    val fact = Calculus.factorial(n)
                    Simplify.mul(listOf(Expr.Num(fact), Simplify.pow(S, Expr.n(-(n + 1)))))
                } else null
            }
            is Expr.Fn -> {
                val arg = e.args[0]
                if (!arg.hasVar(t)) {
                    val value = try { Eval.eval(e, emptyMap()) } catch (_: Exception) { Double.NaN }
                    if (!value.isFinite()) return null
                    return Simplify.mul(listOf(Expr.Num(value), Simplify.pow(S, Expr.n(-1))))
                }
                val a = coefficientOfLinear(arg, t) ?: return null
                when (e.name) {
                    "sin" -> Simplify.pow(Simplify.add(listOf(Simplify.pow(S, Expr.n(2)), Expr.Num(a * a))), Expr.n(-1)).times(Expr.Num(a))
                    "cos" -> Simplify.mul(
                        listOf(S, Simplify.pow(Simplify.add(listOf(Simplify.pow(S, Expr.n(2)), Expr.Num(a * a))), Expr.n(-1)))
                    )
                    "sinh" -> Simplify.pow(Simplify.add(listOf(Simplify.pow(S, Expr.n(2)), Expr.Num(-a * a))), Expr.n(-1)).times(Expr.Num(a))
                    "cosh" -> Simplify.mul(
                        listOf(S, Simplify.pow(Simplify.add(listOf(Simplify.pow(S, Expr.n(2)), Expr.Num(-a * a))), Expr.n(-1)))
                    )
                    "exp" -> Simplify.pow(Simplify.add(listOf(S, Expr.Num(-a))), Expr.n(-1))
                    else -> null
                }
            }
        }
    }

    private fun coefficientOfLinear(e: Expr, t: String): Double? {
        val d = Simplify.simplify(Diff.d(e, t))
        return if (d is Expr.Num) d.value.takeIf { abs(it) > 1e-12 } else null
    }

    // ------------------------------------------------------------------
    // Inverse Laplace for rational functions
    // ------------------------------------------------------------------

    fun inverseLaplace(input: String, s: String = "s", t: String = "t"): SolveResult {
        val steps = mutableListOf<Step>()
        return try {
            val f = Parser.parse(input)
            steps.add(Step("F(s)", f.toLatex()))
            val num = numerator(f, s)
            val den = denominator(f, s)
            if (num == null || den == null) {
                return SolveResult(
                    title = "Inverse Laplace transform",
                    summary = "Only rational functions of $s are supported",
                    steps = steps,
                    exact = false,
                    ok = false
                )
            }
            if (den.degree != 2 && den.degree != 1) {
                return SolveResult(
                    title = "Inverse Laplace transform",
                    summary = "Denominator degree ${den.degree} is outside the supported table (degree 1 and 2)",
                    steps = steps,
                    exact = false
                )
            }
            if (den.degree == 1) {
                val a = den.coeff(1)
                val b = den.coeff(0)
                val const = num.coeff(0) / a
                val shift = b / a
                steps.add(Step("Partial form", "\\frac{${Fmt.latexNum(const)}}{$s ${if (shift < 0) "+" else "-"} ${Fmt.latexNum(abs(shift))}}"))
                return SolveResult(
                    title = "Inverse Laplace transform",
                    summary = "f($t) = ${Fmt.num(const, 8)}·e^{${Fmt.num(-shift, 8)}$t}",
                    latex = "f($t) = ${Fmt.latexNum(const)} e^{${Fmt.latexNum(-shift)}$t}",
                    steps = steps
                )
            }
            val a2 = den.coeff(2)
            val a1 = den.coeff(1)
            val a0 = den.coeff(0)
            val n2 = num.coeff(2)
            val n1 = num.coeff(1)
            val n0 = num.coeff(0)
            if (abs(n2) > 1e-12) {
                steps.add(Step("Polynomial division", "F(s) = \\frac{${Fmt.latexNum(n2)}}{${Fmt.latexNum(a2)}} + \\text{proper part (impulse term)}"))
                return SolveResult(
                    title = "Inverse Laplace transform",
                    summary = "Improper rational function: includes a Dirac delta term. Use partial fractions manually.",
                    steps = steps,
                    exact = false
                )
            }
            val alpha = -a1 / (2 * a2)
            val disc = a1 * a1 - 4 * a2 * a0
            if (disc < 0) {
                val betaSq = -disc / (4 * a2 * a2)
                if (betaSq <= 0) return SolveResult.fail("Inverse Laplace transform", "إشارة غير صالحة")
                val beta = Math.sqrt(betaSq)
                val const = n0 / a2
                val cosCoef = n1 / a2 - alpha * const
                steps.add(Step("Complete the square", "F(s) = \\frac{${Fmt.latexNum(const)}(s - ${Fmt.latexNum(alpha)}) + ${Fmt.latexNum(cosCoef)}}{(s - ${Fmt.latexNum(alpha)})^{2} + ${Fmt.latexNum(beta * beta)}}"))
                val latex = "f($t) = e^{${Fmt.latexNum(alpha)}$t}\\left(${Fmt.latexNum(const)} \\cos(${Fmt.latexNum(beta)}$t) + ${Fmt.latexNum(cosCoef / beta)} \\sin(${Fmt.latexNum(beta)}$t)\\right)"
                return SolveResult(
                    title = "Inverse Laplace transform",
                    summary = latex.replace("\\left(", "(").replace("\\right)", ")").replace("\\,", " "),
                    latex = latex,
                    steps = steps
                )
            }
            val r1 = (-a1 + Math.sqrt(disc)) / (2 * a2)
            val r2 = (-a1 - Math.sqrt(disc)) / (2 * a2)
            if (abs(r1 - r2) < 1e-9) {
                val r = r1
                val A = n1 / a2
                val B = (n1 * r + n0) / a2
                steps.add(Step("Repeated pole", "$s = ${Fmt.latexNum(r)}"))
                steps.add(Step("Partial fractions", "\\frac{${Fmt.latexNum(A)}}{s - ${Fmt.latexNum(r)}} + \\frac{${Fmt.latexNum(B)}}{(s - ${Fmt.latexNum(r)})^{2}}"))
                val latex = "f($t) = ${Fmt.latexNum(A)}e^{${Fmt.latexNum(r)}$t} + ${Fmt.latexNum(B)}\\,$t\\,e^{${Fmt.latexNum(r)}$t}"
                return SolveResult(
                    title = "Inverse Laplace transform",
                    summary = latex,
                    latex = latex,
                    steps = steps
                )
            }
            // distinct real poles: partial fractions
            val A = (n0 - r2 * n1) / (a2 * (r1 - r2)) * 1.0
            val B = (n0 - r1 * n1) / (a2 * (r2 - r1)) * 1.0
            steps.add(Step("Poles", "${s}_1 = ${Fmt.latexNum(r1)},\\; ${s}_2 = ${Fmt.latexNum(r2)}"))
            steps.add(Step("Partial fractions", "\\frac{${Fmt.latexNum(A)}}{s - ${Fmt.latexNum(r1)}} + \\frac{${Fmt.latexNum(B)}}{s - ${Fmt.latexNum(r2)}}"))
            SolveResult(
                title = "Inverse Laplace transform",
                summary = "f($t) = ${Fmt.num(A, 8)}·e^{${Fmt.num(r1, 8)}$t} + ${Fmt.num(B, 8)}·e^{${Fmt.num(r2, 8)}$t}",
                latex = "f($t) = ${Fmt.latexNum(A)}e^{${Fmt.latexNum(r1)}$t} + ${Fmt.latexNum(B)}e^{${Fmt.latexNum(r2)}$t}",
                steps = steps
            )
        } catch (e: Exception) {
            SolveResult.fail("Inverse Laplace transform", e.message ?: "error")
        }
    }

    private fun negativePowerBase(e: Expr): Expr? = when (e) {
        is Expr.Pow -> if (e.exp is Expr.Num && e.exp.value < 0) e.base else null
        else -> null
    }

    private fun denominator(f: Expr, s: String): Poly? = when (f) {
        is Expr.Mul -> {
            val inv = f.args.mapNotNull { negativePowerBase(it) }
            if (inv.isEmpty()) null
            else Poly.fromExpr(inv.reduce { a, b -> a.times(b) }, s)
        }
        is Expr.Pow -> negativePowerBase(f)?.let { Poly.fromExpr(it, s) }
        else -> null
    }

    private fun numerator(f: Expr, s: String): Poly? = when (f) {
        is Expr.Mul -> {
            val inv = f.args.mapNotNull { negativePowerBase(it) }
            if (inv.isEmpty()) Poly.fromExpr(f, s)
            else {
                val positive = f.args.filter { negativePowerBase(it) == null }
                if (positive.isEmpty()) Poly(doubleArrayOf(1.0))
                else Poly.fromExpr(Simplify.mul(positive), s)
            }
        }
        is Expr.Pow -> if (negativePowerBase(f) != null) Poly(doubleArrayOf(1.0)) else Poly.fromExpr(f, s)
        else -> Poly.fromExpr(f, s)
    }

    // ------------------------------------------------------------------
    // Fourier
    // ------------------------------------------------------------------

    fun fourierSeries(input: String, x: String = "x", terms: Int = 5): SolveResult {
        return try {
            val f = Parser.parse(input)
            val fn = { t: Double -> Eval.eval(f, mapOf(x to t)) }
            val a0 = Numerics.simpson(fn, -Math.PI, Math.PI, 2000) / Math.PI
            val an = (1..terms).map { n -> Numerics.simpson({ t -> fn(t) * Math.cos(n * t) }, -Math.PI, Math.PI, 2000) / Math.PI }
            val bn = (1..terms).map { n -> Numerics.simpson({ t -> fn(t) * Math.sin(n * t) }, -Math.PI, Math.PI, 2000) / Math.PI }
            val latexTerms = buildString {
                append(Fmt.latexNum(a0 / 2))
                an.forEachIndexed { i, a ->
                    if (abs(a) > 1e-9) append(" + ${Fmt.latexNum(a)}\\cos(${i + 1}$x)")
                }
                bn.forEachIndexed { i, b ->
                    if (abs(b) > 1e-9) append(" + ${Fmt.latexNum(b)}\\sin(${i + 1}$x)")
                }
            }
            SolveResult(
                title = "Fourier series",
                summary = "a0/2 = ${Fmt.num(a0 / 2, 6)}, " + an.indices.joinToString(", ") { "a${it + 1}=${Fmt.num(an[it], 4)}" } +
                    ", " + bn.indices.joinToString(", ") { "b${it + 1}=${Fmt.num(bn[it], 4)}" },
                latex = "f($x) \\approx $latexTerms",
                steps = listOf(
                    Step("Function on [-π, π]", "f($x) = ${f.toLatex()}"),
                    Step("Coefficients", "a_0 = \\frac{1}{\\pi}\\int_{-\\pi}^{\\pi} f\\,dx,\\; a_n = \\frac{1}{\\pi}\\int f\\cos(nx)\\,dx,\\; b_n = \\frac{1}{\\pi}\\int f\\sin(nx)\\,dx"),
                    Step("a₀", Fmt.num(a0, 8)),
                    Step("Numeric integration", "Composite Simpson with 2000 panels"),
                    Step("Series", latexTerms)
                ),
                exact = false
            )
        } catch (e: Exception) {
            SolveResult.fail("Fourier series", e.message ?: "error")
        }
    }

    fun dft(samples: DoubleArray): SolveResult {
        if (samples.isEmpty()) return SolveResult.fail("DFT", "لا توجد قيم")
        val n = samples.size
        val magnitudes = (0 until n).map { k ->
            var re = 0.0
            var im = 0.0
            for (i in 0 until n) {
                val angle = -2 * Math.PI * k * i / n
                re += samples[i] * Math.cos(angle)
                im += samples[i] * Math.sin(angle)
            }
            Cx(re, im)
        }
        val latex = magnitudes.take(minOf(n, 12)).joinToString(",\\; ") { it.toLatex() }
        return SolveResult(
            title = "Discrete Fourier transform",
            summary = "N = $n, first bins: " + magnitudes.take(minOf(n, 6)).joinToString(", ") { Fmt.num(it.abs(), 6) },
            latex = "X_k = \\sum_{n=0}^{N-1} x_n e^{-i2\\pi kn/N}",
            steps = listOf(
                Step("Input length", "$n"),
                Step("Transform", latex),
                Step("Note", "Direct O(N²) DFT — exact for the given samples.")
            )
        )
    }
}
