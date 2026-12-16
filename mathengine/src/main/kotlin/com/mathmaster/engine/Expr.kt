package com.mathmaster.engine

/** Symbolic expression tree. */
sealed class Expr {
    data class Num(val value: Double) : Expr()
    data class Sym(val name: String) : Expr()
    data class Add(val args: List<Expr>) : Expr()
    data class Mul(val args: List<Expr>) : Expr()
    data class Pow(val base: Expr, val exp: Expr) : Expr()
    data class Fn(val name: String, val args: List<Expr>) : Expr()

    val isNumber: Boolean get() = this is Num

    companion object {
        val ZERO: Expr = Num(0.0)
        val ONE: Expr = Num(1.0)
        fun n(v: Int) = Num(v.toDouble())
        fun n(v: Double) = Num(v)
        fun v(name: String) = Sym(name)
    }
}

fun Expr.plus(o: Expr): Expr = when {
    this is Expr.Num && o is Expr.Num -> Expr.Num(value + o.value)
    this is Expr.Num && value == 0.0 -> o
    o is Expr.Num && o.value == 0.0 -> this
    else -> Expr.Add(listOf(this, o))
}

fun Expr.minus(o: Expr): Expr = this.plus(neg(o))

fun neg(e: Expr): Expr = Expr.n(-1).times(e)

fun Expr.times(o: Expr): Expr = when {
    this is Expr.Num && o is Expr.Num -> Expr.Num(value * o.value)
    (this is Expr.Num && value == 0.0) || (o is Expr.Num && o.value == 0.0) -> Expr.ZERO
    this is Expr.Num && value == 1.0 -> o
    o is Expr.Num && o.value == 1.0 -> this
    o is Expr.Num && o.value == -1.0 -> neg(this)
        .let { if (it is Expr.Mul) it else Expr.Mul(listOf(Expr.n(-1), this)) }
    this is Expr.Num && value == -1.0 -> Expr.Mul(listOf(Expr.n(-1), o))
    else -> Expr.Mul(listOf(this, o))
}

fun Expr.div(o: Expr): Expr = when {
    o is Expr.Num && o.value == 1.0 -> this
    o is Expr.Num && o.value == 0.0 -> throw MathException("القسمة على صفر / division by zero")
    this is Expr.Num && o is Expr.Num -> Expr.Num(value / o.value)
    else -> Expr.Mul(listOf(this, Expr.Pow(o, Expr.n(-1))))
}

fun Expr.pow(o: Expr): Expr = when {
    o is Expr.Num && o.value == 1.0 -> this
    o is Expr.Num && o.value == 0.0 -> Expr.ONE
    this is Expr.Num && o is Expr.Num && value > 0 -> Expr.Num(Math.pow(value, o.value))
    else -> Expr.Pow(this, o)
}

fun fn(name: String, vararg args: Expr) = Expr.Fn(name, args.toList())

fun exprOf(v: Double) = Expr.Num(v)

// ---------------------------------------------------------------------------
// Free variables
// ---------------------------------------------------------------------------

fun Expr.freeVars(): Set<String> = when (this) {
    is Expr.Num -> emptySet()
    is Expr.Sym -> if (name == "pi" || name == "e") emptySet() else setOf(name)
    is Expr.Add -> args.flatMap { it.freeVars() }.toSet()
    is Expr.Mul -> args.flatMap { it.freeVars() }.toSet()
    is Expr.Pow -> base.freeVars() + exp.freeVars()
    is Expr.Fn -> args.flatMap { it.freeVars() }.toSet()
}

fun Expr.hasVar(name: String): Boolean = name in freeVars()

// ---------------------------------------------------------------------------
// Text / LaTeX rendering
// ---------------------------------------------------------------------------

fun latexName(name: String): String = when (name) {
    "pi" -> "\\pi"
    "e" -> "e"
    "inf" -> "\\infty"
    "alpha" -> "\\alpha"
    "beta" -> "\\beta"
    "gamma" -> "\\gamma"
    "delta" -> "\\delta"
    "theta" -> "\\theta"
    "phi" -> "\\varphi"
    "omega" -> "\\omega"
    "lambda" -> "\\lambda"
    else -> if (name.length > 1 && !name.matches(Regex("[a-zA-Z]\\d*"))) name else name
}

private val fnLatex = mapOf(
    "sin" to "\\sin", "cos" to "\\cos", "tan" to "\\tan", "cot" to "\\cot",
    "sec" to "\\sec", "csc" to "\\csc", "asin" to "\\arcsin", "acos" to "\\arccos",
    "atan" to "\\arctan", "sinh" to "\\sinh", "cosh" to "\\cosh", "tanh" to "\\tanh",
    "ln" to "\\ln", "log" to "\\log", "exp" to "\\exp", "max" to "\\max", "min" to "\\min",
    "asinh" to "\\operatorname{arsinh}", "acosh" to "\\operatorname{arcosh}", "atanh" to "\\operatorname{artanh}"
)

fun Expr.toLatex(): String = when (this) {
    is Expr.Num -> Fmt.latexNum(value)
    is Expr.Sym -> latexName(name)
    is Expr.Add -> {
        if (args.isEmpty()) "0" else buildString {
            args.forEachIndexed { i, term ->
                val s = term.toLatex()
                if (i == 0) append(s)
                else if (s.startsWith("-")) append(" - ").append(s.removePrefix("-"))
                else append(" + ").append(s)
            }
        }
    }
    is Expr.Mul -> {
        if (args.isEmpty()) "1" else buildString {
            args.forEachIndexed { i, f ->
                val s = f.toLatex()
                val prev = if (i > 0) args[i - 1].toLatex() else ""
                val needsCdot = i > 0 && s.first().isDigit() && prev.last().isDigit()
                if (needsCdot) append(" \\cdot ")
                val wrapped = if (f is Expr.Add) "\\left($s\\right)" else s
                append(wrapped)
            }
        }
    }
    is Expr.Pow -> {
        val b = base.toLatex().let {
            if (base is Expr.Add || base is Expr.Mul) "\\left($it\\right)" else it
        }
        val e = exp.toLatex()
        "$b^{$e}"
    }
    is Expr.Fn -> when (name) {
        "sqrt" -> "\\sqrt{${args[0].toLatex()}}"
        "cbrt" -> "\\sqrt[3]{${args[0].toLatex()}}"
        "abs" -> "\\left|${args[0].toLatex()}\\right|"
        "fact" -> "(${args[0].toLatex()})!"
        "logb" -> "\\log_{${args[0].toLatex()}}\\left(${args[1].toLatex()}\\right)"
        else -> {
            val f = fnLatex[name] ?: "\\operatorname{$name}"
            val body = args.joinToString(", ") {
                if (it is Expr.Add || it is Expr.Mul) "\\left(${it.toLatex()}\\right)" else it.toLatex()
            }
            "$f\\left($body\\right)"
        }
    }
}

fun Expr.toText(): String = when (this) {
    is Expr.Num -> Fmt.num(value)
    is Expr.Sym -> name
    is Expr.Add -> args.mapIndexed { i, t ->
        val s = t.toText()
        when {
            i == 0 -> s
            s.startsWith("-") -> " - " + s.removePrefix("-")
            else -> " + $s"
        }
    }.joinToString("")
    is Expr.Mul -> args.joinToString("*") { if (it is Expr.Add) "(${it.toText()})" else it.toText() }
    is Expr.Pow -> {
        val b = if (base is Expr.Add || base is Expr.Mul) "(${base.toText()})" else base.toText()
        "$b^(${exp.toText()})"
    }
    is Expr.Fn -> when (name) {
        "fact" -> "fact(${args[0].toText()})"
        else -> "$name(${args.joinToString(",") { it.toText() }})"
    }
}

// ---------------------------------------------------------------------------
// Numeric evaluation
// ---------------------------------------------------------------------------

private fun gammaFun(x: Double): Double {
    // Lanczos approximation
    if (x <= 0.0 && nearInt(x)) throw MathException("gamma غير معرفة عند الأعداد الصحيحة غير الموجبة")
    if (x < 0.5) return Math.PI / (Math.sin(Math.PI * x) * gammaFun(1.0 - x))
    val g = doubleArrayOf(
        676.5203681218851, -1259.1392167224028, 771.32342877765313,
        -176.61502916214059, 12.507343278686905, -0.13857109526572012,
        9.9843695780195716e-6, 1.5056327351493116e-7
    )
    val z = x - 1.0
    var a = 0.99999999999980993
    val t = z + 7.5
    for (i in g.indices) a += g[i] / (z + i + 1)
    return Math.sqrt(2 * Math.PI) * Math.pow(t, z + 0.5) * Math.exp(-t) * a
}

object Eval {

    fun eval(
        e: Expr,
        vars: Map<String, Double> = emptyMap(),
        degreeMode: Boolean = false
    ): Double = evalCx(e, vars.mapValues { Cx(it.value) }, degreeMode).also {
        if (kotlin.math.abs(it.im) > 1e-9) throw MathException("الناتج عدد مركب / complex result")
    }.re

    fun evalCx(
        e: Expr,
        vars: Map<String, Cx> = emptyMap(),
        degreeMode: Boolean = false
    ): Cx = when (e) {
        is Expr.Num -> Cx.of(e.value)
        is Expr.Sym -> when (e.name) {
            "pi" -> Cx.of(Math.PI)
            "e" -> Cx.of(Math.E)
            "i" -> Cx.I
            "inf" -> Cx.of(Double.POSITIVE_INFINITY)
            else -> vars[e.name] ?: throw MathException("المتغير ${e.name} غير معرّف / undefined variable")
        }
        is Expr.Add -> e.args.fold(Cx.ZERO) { acc, t -> acc + evalCx(t, vars, degreeMode) }
        is Expr.Mul -> e.args.fold(Cx.ONE) { acc, t -> acc * evalCx(t, vars, degreeMode) }
        is Expr.Pow -> {
            val b = evalCx(e.base, vars, degreeMode)
            val p = evalCx(e.exp, vars, degreeMode)
            if (p.isReal(1e-14) && nearInt(p.re)) b.pow(p.re.toInt()) else b.pow(p)
        }
        is Expr.Fn -> {
            val a = e.args.map { evalCx(it, vars, degreeMode) }
            val x = a[0]
            val toRad = if (degreeMode) Math.PI / 180.0 else 1.0
            val fromRad = if (degreeMode) 180.0 / Math.PI else 1.0
            when (e.name) {
                "sin" -> if (x.isReal(1e-14)) Cx.of(Math.sin(x.re * toRad)) else x.sin()
                "cos" -> if (x.isReal(1e-14)) Cx.of(Math.cos(x.re * toRad)) else x.cos()
                "tan" -> if (x.isReal(1e-14)) Cx.of(Math.tan(x.re * toRad)) else x.tan()
                "cot" -> if (x.isReal(1e-14)) Cx.of(1.0 / Math.tan(x.re * toRad)) else x.cos() / x.sin()
                "sec" -> Cx.ONE / (if (x.isReal(1e-14)) Cx.of(Math.cos(x.re * toRad)) else x.cos())
                "csc" -> Cx.ONE / (if (x.isReal(1e-14)) Cx.of(Math.sin(x.re * toRad)) else x.sin())
                "asin" -> Cx.of(Math.asin(x.re) * fromRad)
                "acos" -> Cx.of(Math.acos(x.re) * fromRad)
                "atan" -> Cx.of(Math.atan(x.re) * fromRad)
                "sinh" -> x.sinh()
                "cosh" -> x.cosh()
                "tanh" -> x.tanh()
                "asinh" -> Cx.of(Math.log(x.re + Math.sqrt(x.re * x.re + 1)))
                "acosh" -> Cx.of(Math.log(x.re + Math.sqrt(x.re * x.re - 1)))
                "atanh" -> Cx.of(0.5 * Math.log((1 + x.re) / (1 - x.re)))
                "ln" -> x.ln()
                "log" -> x.log10()
                "log2" -> x.ln().let { Cx(it.re / Math.log(2.0), it.im / Math.log(2.0)) }
                "logb" -> {
                    // logb(a, b) = log_a(b)
                    val value = if (a.size > 1) a[1] else x
                    value.ln() / x.ln()
                }
                "exp" -> x.exp()
                "sqrt" -> x.sqrt()
                "cbrt" -> Cx.of(Math.cbrt(x.re))
                "abs" -> Cx.of(x.abs())
                "sign" -> Cx.of(Math.signum(x.re))
                "floor" -> Cx.of(Math.floor(x.re))
                "ceil" -> Cx.of(Math.ceil(x.re))
                "round" -> Cx.of(Math.rint(x.re))
                "fact" -> Cx.of(gammaFun(x.re + 1.0))
                "gamma" -> Cx.of(gammaFun(x.re))
                "erf" -> Cx.of(erf(x.re))
                "min" -> Cx.of(a.minOf { it.re })
                "max" -> Cx.of(a.maxOf { it.re })
                "mod" -> Cx.of(x.re - a[1].re * Math.floor(x.re / a[1].re))
                "gcd" -> Cx.of(gcd(x.re.toLong(), a[1].re.toLong()).toDouble())
                "atan2" -> Cx.of(Math.atan2(a[0].re, a[1].re))
                else -> throw MathException("الدالة ${e.name} غير مدعومة / unsupported function")
            }
        }
    }

    fun erf(x: Double): Double {
        // Abramowitz & Stegun 7.1.26
        val sign = if (x < 0) -1.0 else 1.0
        val ax = Math.abs(x)
        val t = 1.0 / (1.0 + 0.3275911 * ax)
        val y = 1.0 - (((((1.061405429 * t - 1.453152027) * t) + 1.421413741) * t - 0.284496736) * t + 0.254829592) * t * Math.exp(-ax * ax)
        return sign * y
    }

    private fun gcd(a: Long, b: Long): Long {
        var x = Math.abs(a); var y = Math.abs(b)
        while (y != 0L) { val t = x % y; x = y; y = t }
        return x
    }
}

/** Replaces every occurrence of a symbol with an expression. */
fun subst(e: Expr, name: String, by: Expr): Expr = when (e) {
    is Expr.Num -> e
    is Expr.Sym -> if (e.name == name) by else e
    is Expr.Add -> Expr.Add(e.args.map { subst(it, name, by) })
    is Expr.Mul -> Expr.Mul(e.args.map { subst(it, name, by) })
    is Expr.Pow -> Expr.Pow(subst(e.base, name, by), subst(e.exp, name, by))
    is Expr.Fn -> Expr.Fn(e.name, e.args.map { subst(it, name, by) })
}
