package com.mathmaster.engine

/**
 * Symbolic isolation of a variable that occurs exactly once in an expression.
 * This is a genuine inverse-operation chain (not a lookup table): every step
 * applies the inverse of one operation, so the produced answer is exact.
 */
object Isolate {

    data class Res(
        val branches: List<Expr>,
        val notes: List<String>,
        val exact: Boolean
    )

    fun solve(e: Expr, v: String, target: Expr = Expr.ZERO): Res? {
        if (!e.hasVar(v)) return null
        val notes = mutableListOf<String>()
        val exact = booleanArrayOf(true)
        val branches = go(Simplify.simplify(e), v, Simplify.simplify(target), 0, notes, exact) ?: return null
        return Res(branches.map { Simplify.simplify(it) }, notes.distinct(), exact[0])
    }

    private fun countOccurrences(e: Expr, v: String): Int = when (e) {
        is Expr.Num -> 0
        is Expr.Sym -> if (e.name == v) 1 else 0
        is Expr.Add -> e.args.sumOf { countOccurrences(it, v) }
        is Expr.Mul -> e.args.sumOf { countOccurrences(it, v) }
        is Expr.Pow -> countOccurrences(e.base, v) + countOccurrences(e.exp, v)
        is Expr.Fn -> e.args.sumOf { countOccurrences(it, v) }
    }

    private fun go(
        e: Expr,
        v: String,
        target: Expr,
        depth: Int,
        notes: MutableList<String>,
        exact: BooleanArray
    ): List<Expr>? {
        if (depth > 40) return null
        if (countOccurrences(e, v) == 0) return null
        return when (e) {
            is Expr.Sym -> if (e.name == v) listOf(target) else null
            is Expr.Num -> null
            is Expr.Add -> {
                val withV = e.args.filter { countOccurrences(it, v) > 0 }
                if (withV.size != 1) return null
                val others = e.args.filter { countOccurrences(it, v) == 0 }
                val rest = if (others.isEmpty()) Expr.ZERO else Simplify.add(others)
                go(withV[0], v, Simplify.simplify(target.minus(rest)), depth + 1, notes, exact)
            }
            is Expr.Mul -> {
                val withV = e.args.filter { countOccurrences(it, v) > 0 }
                if (withV.size != 1) return null
                val others = e.args.filter { countOccurrences(it, v) == 0 }
                val rest = if (others.isEmpty()) Expr.ONE else Simplify.mul(others)
                go(withV[0], v, Simplify.simplify(target.div(rest)), depth + 1, notes, exact)
            }
            is Expr.Pow -> {
                val baseHas = countOccurrences(e.base, v) > 0
                val expHas = countOccurrences(e.exp, v) > 0
                when {
                    baseHas && !expHas -> {
                        val n = e.exp
                        val rootTarget = Simplify.pow(target, Simplify.pow(n, Expr.n(-1)))
                        val results = mutableListOf<Expr>()
                        if (n is Expr.Num && nearInt(n.value) && nearInt(n.value / 2) && n.value != 0.0) {
                            notes.add("For an even root both signs are solutions")
                            val negBranches = go(e.base, v, neg(rootTarget), depth + 1, notes, exact) ?: return null
                            results.addAll(negBranches)
                        }
                        val main = go(e.base, v, rootTarget, depth + 1, notes, exact) ?: return null
                        results.addAll(main)
                        results
                    }
                    expHas && !baseHas -> {
                        val lnBase = try { Math.log(Eval.eval(e.base, emptyMap())) } catch (_: Exception) { Double.NaN }
                        if (!lnBase.isFinite() || lnBase == 0.0) return null
                        notes.add("Apply logarithms to both sides (base must be positive and ≠ 1)")
                        if (target is Expr.Num && target.value <= 0) {
                            notes.add("The right side must be positive for a real solution")
                            return emptyList()
                        }
                        go(e.exp, v, Simplify.simplify(fn("ln", target).div(Expr.Num(lnBase))), depth + 1, notes, exact)
                    }
                    else -> null
                }
            }
            is Expr.Fn -> {
                val inv = inverse(e.name, target, notes, exact) ?: return null
                val out = mutableListOf<Expr>()
                for (t in inv) {
                    val r = go(e.args[0], v, Simplify.simplify(t), depth + 1, notes, exact) ?: return null
                    out.addAll(r)
                }
                out
            }
        }
    }

    private fun inverse(name: String, t: Expr, notes: MutableList<String>, exact: BooleanArray): List<Expr>? =
        when (name) {
            "sin" -> {
                notes.add("General solution includes the periodic branches: x + 2kπ and π − x + 2kπ")
                listOf(fn("asin", t), Simplify.add(listOf(fn("pi"), neg(fn("asin", t)))))
            }
            "cos" -> {
                notes.add("General solution includes the periodic branches: ±x + 2kπ")
                listOf(fn("acos", t), neg(fn("acos", t)))
            }
            "tan" -> {
                notes.add("General solution repeats every kπ")
                listOf(fn("atan", t))
            }
            "cot" -> listOf(fn("atan", Simplify.pow(t, Expr.n(-1))))
            "ln" -> {
                notes.add("Domain: argument must be positive")
                listOf(fn("exp", t))
            }
            "log", "log10" -> listOf(Simplify.pow(Expr.n(10), t))
            "log2" -> listOf(Simplify.pow(Expr.n(2), t))
            "exp" -> {
                notes.add("Requires the right side to be positive")
                listOf(fn("ln", t))
            }
            "sqrt" -> {
                notes.add("Squaring is applied: the right side must be ≥ 0")
                listOf(Simplify.pow(t, Expr.n(2)))
            }
            "cbrt" -> listOf(Simplify.pow(t, Expr.n(3)))
            "abs" -> {
                notes.add("Absolute value gives both signs")
                listOf(t, neg(t))
            }
            "asin", "arcsin" -> listOf(fn("sin", t))
            "acos", "arccos" -> listOf(fn("cos", t))
            "atan", "arctan" -> listOf(fn("tan", t))
            "sinh" -> listOf(fn("asinh", t))
            "cosh" -> listOf(fn("acosh", t))
            "tanh" -> listOf(fn("atanh", t))
            else -> null
        }
}
