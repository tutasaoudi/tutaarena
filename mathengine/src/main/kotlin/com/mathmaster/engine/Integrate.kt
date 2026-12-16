package com.mathmaster.engine

import kotlin.math.abs

/**
 * Symbolic integration with a table of standard forms plus
 * linear substitution and limited integration by parts.
 * Returns null when no closed form is found (callers then fall back
 * to a clearly labelled numerical answer).
 */
object Integrate {

    data class Anti(val expr: Expr, val method: String)

    fun integrate(e: Expr, v: String): Expr? = integrateImpl(Simplify.simplify(e), v, 0)?.expr

    fun integrateMethod(e: Expr, v: String): Anti? = integrateImpl(Simplify.simplify(e), v, 0)

    private fun integrateImpl(e0: Expr, v: String, depth: Int): Anti? {
        val e = Simplify.simplify(e0)
        if (!e.hasVar(v)) {
            return Anti(Simplify.mul(listOf(e, Expr.Sym(v))), "constant rule")
        }
        return when (e) {
            is Expr.Num -> Anti(Simplify.mul(listOf(e, Expr.Sym(v))), "constant rule")
            is Expr.Sym -> when (e.name) {
                v -> Anti(Simplify.mul(listOf(Expr.Num(0.5), Simplify.pow(e, Expr.n(2)))), "power rule")
                else -> Anti(Simplify.mul(listOf(e, Expr.Sym(v))), "constant rule")
            }
            is Expr.Add -> {
                val parts = e.args.map { integrateImpl(it, v, depth) }
                if (parts.any { it == null }) null
                else Anti(Simplify.add(parts.map { it!!.expr }), "sum rule")
            }
            is Expr.Mul -> integrateMul(e, v, depth)
            is Expr.Pow -> integratePow(e, v, depth)
            is Expr.Fn -> integrateFnCall(e, v)
        }
    }

    private fun integrateMul(e: Expr.Mul, v: String, depth: Int): Anti? {
        val factors = e.args
        val constFactors = factors.filter { !it.hasVar(v) }
        val varFactors = factors.filter { it.hasVar(v) }
        val c = if (constFactors.isEmpty()) Expr.ONE else Simplify.mul(constFactors)
        if (varFactors.isEmpty()) return Anti(Simplify.mul(listOf(c, Expr.Sym(v))), "constant rule")
        if (varFactors.size == 1) {
            val inner = integrateImpl(varFactors[0], v, depth) ?: return null
            return Anti(Simplify.mul(listOf(c, inner.expr)), inner.method)
        }
        substitution(varFactors, v, depth)?.let { return Anti(Simplify.mul(listOf(c, it.expr)), "substitution") }
        if (depth < 3) {
            byParts(varFactors, v, depth)?.let { return Anti(Simplify.mul(listOf(c, it)), "integration by parts") }
        }
        return null
    }

    /** ∫ F(u(x))·R(x) dx with R(x) = k·u'(x). */
    private fun substitution(varFactors: List<Expr>, v: String, depth: Int): Anti? {
        for ((i, f) in varFactors.withIndex()) {
            val u = when (f) {
                is Expr.Fn -> f.args[0]
                is Expr.Pow -> f.base
                else -> continue
            }
            if (!u.hasVar(v)) continue
            val du = Diff.d(u, v)
            if (du == Expr.ZERO) continue
            val rest = Simplify.mul(varFactors.filterIndexed { j, _ -> j != i })
            val ratioRaw = Simplify.simplify(rest.div(du))
            val ratio: Expr = if (!ratioRaw.hasVar(v)) ratioRaw
            else Expr.n(constantFactor(ratioRaw, v) ?: continue)
            // ∫ F(u) du  (treat u as the variable)
            val uv = "__u"
            // Outer function written in the new variable: F(u) becomes F(__u).
            val fOfU: Expr = when (f) {
                is Expr.Fn -> Expr.Fn(f.name, listOf(Expr.Sym(uv)))
                is Expr.Pow -> Expr.Pow(Expr.Sym(uv), f.exp)
                else -> continue
            }
            val antiOfU = integrateImpl(fOfU, uv, depth + 1) ?: continue
            val back = replace(antiOfU.expr, uv, u)
            return Anti(Simplify.mul(listOf(ratio, back)), "substitution")
        }
        return null
    }

    /** Value of an expression that should not depend on [v], or null when it does. */
    private fun constantFactor(e: Expr, v: String): Double? {
        val samples = listOf(1.13, 2.37, 3.71)
        val values = samples.map { x ->
            val value = try {
                Eval.eval(e, mapOf(v to x))
            } catch (_: Exception) {
                return null
            }
            if (!value.isFinite()) return null
            value
        }
        val first = values[0]
        val stable = values.all { abs(it - first) <= 1e-8 * (1.0 + abs(first)) }
        return if (stable) first else null
    }

    private fun replace(e: Expr, name: String, by: Expr): Expr = when (e) {
        is Expr.Num -> e
        is Expr.Sym -> if (e.name == name) by else e
        is Expr.Add -> Expr.Add(e.args.map { replace(it, name, by) })
        is Expr.Mul -> Expr.Mul(e.args.map { replace(it, name, by) })
        is Expr.Pow -> Expr.Pow(replace(e.base, name, by), replace(e.exp, name, by))
        is Expr.Fn -> Expr.Fn(e.name, e.args.map { replace(it, name, by) })
    }

    private fun byParts(varFactors: List<Expr>, v: String, depth: Int): Expr? {
        // choose u: prefer ln/atan/asin or plain power of x
        val candidates = varFactors.sortedByDescending { f ->
            when {
                f is Expr.Fn && f.name in setOf("ln", "log", "log2", "asin", "acos", "atan") -> 3
                f is Expr.Pow && f.base == Expr.Sym(v) -> 2
                f == Expr.Sym(v) -> 2
                else -> 0
            }
        }
        for (u in candidates) {
            if (u is Expr.Add) continue
            val rest = varFactors.toMutableList()
            rest.remove(u)
            if (rest.isEmpty()) continue
            val dvProduct = Simplify.mul(rest)
            val bigV = integrateImpl(dvProduct, v, depth + 1)?.expr ?: continue
            val du = Diff.d(u, v)
            if (du == Expr.ZERO) continue
            val secondIntegrand = Simplify.simplify(Simplify.mul(listOf(bigV, du)))
            // stop if it is not simpler
            if (Simplify.expand(secondIntegrand).toText().length > Simplify.expand(Simplify.mul(listOf(u, dvProduct))).toText().length + 20) continue
            val second = integrateImpl(secondIntegrand, v, depth + 1) ?: continue
            return Simplify.simplify(Simplify.add(listOf(Simplify.mul(listOf(u, bigV)), neg(second.expr))))
        }
        return null
    }

    /** Coefficient a when u = a·v + b, else null. */
    fun linearCoeff(u: Expr, v: String): Double? {
        val d = Simplify.simplify(Diff.d(u, v))
        if (d is Expr.Num) return d.value.takeIf { it != 0.0 }
        return null
    }

    private fun integratePow(e: Expr.Pow, v: String, depth: Int): Anti? {
        val base = e.base
        val exp = e.exp
        if (!exp.hasVar(v) && exp is Expr.Num) {
            val n = exp.value
            if (n == -1.0) {
                if (base == Expr.Sym(v)) return Anti(fn("ln", fn("abs", base)), "log rule")
                val a = linearCoeff(base, v)
                if (a != null) {
                    return Anti(Simplify.mul(listOf(Expr.Num(1.0 / a), fn("ln", fn("abs", base)))), "log rule")
                }
            }
            if (base == Expr.Sym(v)) {
                return Anti(
                    Simplify.mul(listOf(Expr.Num(1.0 / (n + 1)), Simplify.pow(base, Expr.Num(n + 1)))),
                    "power rule"
                )
            }
            val a = linearCoeff(base, v)
            if (a != null) {
                return Anti(
                    Simplify.mul(
                        listOf(
                            Expr.Num(1.0 / (a * (n + 1))),
                            Simplify.pow(base, Expr.Num(n + 1))
                        )
                    ),
                    "power rule (linear substitution)"
                )
            }
            // 1/(1+(ax)^2) -> atan(ax)/a ; 1/sqrt(1-(ax)^2) -> asin(ax)/a
            onePlusMinusSquare(base, v)?.let { (sign, a, arg) ->
                if (n == -1.0 && sign > 0) {
                    return Anti(
                        Simplify.mul(listOf(Expr.n(1.0 / abs(a)), fn("atan", arg))),
                        "arctan rule"
                    )
                }
                if (abs(n + 0.5) < 1e-12 && sign < 0) {
                    return Anti(
                        Simplify.mul(listOf(Expr.n(1.0 / abs(a)), fn("asin", arg))),
                        "arcsin rule"
                    )
                }
            }
        }
        // f^g with variable exponent: a^x
        if (!base.hasVar(v) && exp.hasVar(v)) {
            val a = linearCoeff(exp, v)
            val lnBase = try { Math.log(Eval.eval(base, emptyMap())) } catch (_: Exception) { Double.NaN }
            if (a != null && lnBase.isFinite() && lnBase != 0.0) {
                return Anti(Simplify.mul(listOf(Simplify.pow(base, exp), Expr.Num(1.0 / (a * lnBase)))), "exponential rule")
            }
        }
        return null
    }

    /**
     * Recognises `1 ± (a·v)^2` and returns (sign, a, a·v) where sign is +1 for
     * `1 + (a·v)^2` and -1 for `1 - (a·v)^2`.
     */
    private fun onePlusMinusSquare(base: Expr, v: String): Triple<Int, Double, Expr>? {
        if (base !is Expr.Add) return null
        if (base.args.none { it is Expr.Num && it.value == 1.0 }) return null
        for (arg in base.args) {
            if (arg is Expr.Num) continue
            var sign = 1.0
            var rest: Expr = arg
            if (arg is Expr.Mul) {
                val nums = arg.args.filterIsInstance<Expr.Num>()
                if (nums.size != 1) continue
                sign = nums[0].value
                val others = arg.args.filterNot { it is Expr.Num }
                if (others.size != 1) continue
                rest = others[0]
            }
            if (rest !is Expr.Pow || rest.exp != Expr.n(2.0)) continue
            val a = linearCoeff(rest.base, v) ?: continue
            return Triple(if (sign > 0) 1 else -1, a, rest.base)
        }
        return null
    }

    /** ∫ f(u) du for a single-variable inner expression u. */
    private fun integrateFnCall(e: Expr.Fn, v: String): Anti? {
        val name = e.name
        val u = e.args[0]
        val a = linearCoeff(u, v) ?: return null
        val scale = Expr.Num(1.0 / a)
        fun res(primitive: Expr, method: String) = Anti(Simplify.mul(listOf(scale, primitive)), method)
        return when (name) {
            "sin" -> res(neg(fn("cos", u)), "standard integral")
            "cos" -> res(fn("sin", u), "standard integral")
            "tan" -> res(neg(fn("ln", fn("abs", fn("cos", u)))), "standard integral")
            "cot" -> res(fn("ln", fn("abs", fn("sin", u))), "standard integral")
            "sec" -> res(fn("ln", fn("abs", Simplify.add(listOf(fn("sec", u), fn("tan", u))))), "standard integral")
            "csc" -> res(neg(fn("ln", fn("abs", Simplify.add(listOf(fn("csc", u), fn("cot", u)))))), "standard integral")
            "exp" -> res(fn("exp", u), "standard integral")
            "sinh" -> res(fn("cosh", u), "standard integral")
            "cosh" -> res(fn("sinh", u), "standard integral")
            "tanh" -> res(fn("ln", fn("cosh", u)), "standard integral")
            "ln" -> res(Simplify.add(listOf(Simplify.mul(listOf(u, fn("ln", u))), neg(u))), "integration by parts")
            "log", "log10" -> res(
                Simplify.mul(
                    listOf(
                        Expr.Num(1.0 / Math.log(10.0)),
                        Simplify.add(listOf(Simplify.mul(listOf(u, fn("ln", u))), neg(u)))
                    )
                ), "integration by parts"
            )
            "sqrt" -> res(
                Simplify.mul(listOf(Expr.Num(2.0 / 3.0), Simplify.pow(u, Expr.Num(1.5)))),
                "power rule"
            )
            "cbrt" -> res(
                Simplify.mul(listOf(Expr.Num(3.0 / 4.0), Simplify.pow(u, Expr.Num(4.0 / 3.0)))),
                "power rule"
            )
            "abs" -> res(Simplify.mul(listOf(Expr.Num(0.5), u, fn("abs", u))), "piecewise rule")
            else -> null
        }
    }

    // -----------------------------------------------------------------
    // Definite integrals
    // -----------------------------------------------------------------

    data class DefiniteResult(
        val value: Double?,
        val exactExpr: Expr?,
        val exact: Boolean,
        val note: String = ""
    )

    fun definite(e: Expr, v: String, a: Double, b: Double): DefiniteResult {
        val anti = integrateImpl(e, v, 0)
        if (anti != null) {
            val f = { x: Double -> Eval.eval(anti.expr, mapOf(v to x)) }
            val fa = try { f(a) } catch (_: Exception) { Double.NaN }
            val fb = try { f(b) } catch (_: Exception) { Double.NaN }
            if (fa.isFinite() && fb.isFinite()) {
                return DefiniteResult(fb - fa, anti.expr, true, anti.method)
            }
        }
        // numeric fallback
        val g = { x: Double -> Eval.eval(e, mapOf(v to x)) }
        val numeric = try {
            Numerics.simpsonHandleSingularity(g, a, b)
        } catch (_: Exception) {
            null
        }
        return if (numeric != null && numeric.isFinite())
            DefiniteResult(numeric, null, false, "numeric (adaptive Simpson)")
        else DefiniteResult(null, null, false, "no convergent value found")
    }

    /** Improper integral over (-inf, inf) mapped onto a finite interval. */
    fun improperInfinite(e: Expr, v: String, a: Double, b: Double): DefiniteResult {
        val g = { t: Double ->
            // x = tan(pi t/2) covers the whole real line
            val x = Math.tan(Math.PI * (t - 0.5))
            val jac = Math.PI / 2 / (Math.cos(Math.PI * (t - 0.5)) * Math.cos(Math.PI * (t - 0.5)))
            Eval.eval(e, mapOf(v to x)) * jac
        }
        val tOf = { x: Double -> Math.atan(x) / Math.PI + 0.5 }
        val ta = if (a.isInfinite()) (if (a > 0) 1.0 else 0.0) else tOf(a)
        val tb = if (b.isInfinite()) (if (b > 0) 1.0 else 0.0) else tOf(b)
        val value = Numerics.adaptiveSimpson(g, ta, tb, 1e-8)
        return if (value.isFinite()) DefiniteResult(value, null, false, "improper integral (numerical)")
        else DefiniteResult(null, null, false, "divergent or undefined")
    }

    fun checkByDifferentiation(anti: Expr, integrand: Expr, v: String): Boolean {
        val d = Diff.d(anti, v)
        val samples = listOf(0.37, 1.21, 2.03, 0.66)
        var allGood = true
        var checked = 0
        for (x in samples) {
            val lhs = try { Eval.eval(d, mapOf(v to x)) } catch (_: Exception) { continue }
            val rhs = try { Eval.eval(integrand, mapOf(v to x)) } catch (_: Exception) { continue }
            val scale = 1.0 + abs(rhs)
            if (abs(lhs - rhs) / scale > 1e-4) allGood = false
            checked++
        }
        return allGood && checked > 0
    }
}
