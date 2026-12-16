package com.mathmaster.engine

/** Algebraic simplification: flattens, collects constants and like terms. */
object Simplify {

    fun simplify(e: Expr): Expr = when (e) {
        is Expr.Num, is Expr.Sym -> e
        is Expr.Add -> add(e.args.map { simplify(it) })
        is Expr.Mul -> mul(e.args.map { simplify(it) })
        is Expr.Pow -> pow(simplify(e.base), simplify(e.exp))
        is Expr.Fn -> fnNode(e.name, e.args.map { simplify(it) })
    }

    private fun flattenAdd(list: List<Expr>): List<Expr> = list.flatMap {
        if (it is Expr.Add) flattenAdd(it.args) else listOf(it)
    }

    private fun flattenMul(list: List<Expr>): List<Expr> = list.flatMap {
        if (it is Expr.Mul) flattenMul(it.args) else listOf(it)
    }

    private fun splitCoeff(t: Expr): Pair<Double, Expr> = when (t) {
        is Expr.Num -> t.value to Expr.ONE
        is Expr.Mul -> {
            var c = 1.0
            val rest = mutableListOf<Expr>()
            for (f in t.args) {
                if (f is Expr.Num) c *= f.value else rest.add(f)
            }
            if (rest.isEmpty()) c to Expr.ONE
            else c to (if (rest.size == 1) rest[0] else Expr.Mul(rest))
        }
        else -> 1.0 to t
    }

    fun add(rawArgs: List<Expr>): Expr {
        val args = flattenAdd(rawArgs).filter { !(it is Expr.Num && it.value == 0.0) }
        if (args.isEmpty()) return Expr.ZERO
        var constant = 0.0
        val groups = LinkedHashMap<Expr, Double>()
        val keyOrder = mutableListOf<Expr>()
        for (a in args) {
            val (c, rest) = splitCoeff(a)
            if (rest is Expr.Num) { // constant folded by splitCoeff as ONE
                constant += c
                continue
            }
            if (groups.containsKey(rest)) groups[rest] = groups[rest]!! + c
            else { groups[rest] = c; keyOrder.add(rest) }
        }
        val out = mutableListOf<Expr>()
        for (k in keyOrder) {
            val c = groups[k] ?: 0.0
            if (kotlin.math.abs(c) < 1e-15) continue
            out.add(if (c == 1.0) k else mul(listOf(Expr.Num(c), k)))
        }
        if (constant != 0.0 || out.isEmpty()) out.add(Expr.Num(constant))
        if (out.size == 1) return out[0]
        return Expr.Add(out)
    }

    fun mul(rawArgs: List<Expr>): Expr {
        val args = flattenMul(rawArgs)
        if (args.any { it is Expr.Num && it.value == 0.0 }) return Expr.ZERO
        var coeff = 1.0
        val other = mutableListOf<Expr>()
        for (a in args) {
            if (a is Expr.Num) coeff *= a.value else other.add(a)
        }
        if (other.isEmpty()) return Expr.Num(coeff)
        // combine equal bases into powers
        val expByBase = LinkedHashMap<Expr, Expr>()
        val baseOrder = mutableListOf<Expr>()
        for (f in other) {
            val (b, ex) = if (f is Expr.Pow) f.base to f.exp else f to Expr.ONE
            if (expByBase.containsKey(b)) expByBase[b] = Simplify.simplify(add(listOf(expByBase[b]!!, ex)))
            else { expByBase[b] = ex; baseOrder.add(b) }
        }
        val factors = mutableListOf<Expr>()
        if (coeff != 1.0) factors.add(Expr.Num(coeff))
        for (b in baseOrder) {
            val ex = expByBase[b]!!
            if (ex is Expr.Num && ex.value == 1.0) factors.add(b)
            else factors.add(pow(b, ex))
        }
        if (factors.isEmpty()) return Expr.ONE
        if (factors.size == 1) return factors[0]
        return Expr.Mul(factors)
    }

    fun pow(base: Expr, exp: Expr): Expr {
        if (exp is Expr.Num) {
            if (exp.value == 0.0) return Expr.ONE
            if (exp.value == 1.0) return base
        }
        if (base is Expr.Num) {
            if (base.value == 1.0) return Expr.ONE
            if (base.value == 0.0 && exp is Expr.Num && exp.value > 0) return Expr.ZERO
            if (exp is Expr.Num) {
                val v = Math.pow(base.value, exp.value)
                if (v.isFinite()) return Expr.Num(v)
            }
        }
        if (base is Expr.Pow && exp is Expr.Num && base.exp is Expr.Num && exp.value == 2.0 && base.exp.value == 0.5 &&
            base.base is Expr.Num && base.base.value >= 0
        ) return base.base
        if (base is Expr.Pow && exp is Expr.Num && base.exp is Expr.Num) {
            return pow(base.base, Expr.Num(base.exp.value * exp.value))
        }
        if (base is Expr.Mul && exp is Expr.Num && nearInt(exp.value) && exp.value > 0 && exp.value <= 12) {
            // (2x)^2 -> 4x^2
            return mul(base.args.map { pow(it, exp) })
        }
        return Expr.Pow(base, exp)
    }

    fun fnNode(name: String, args: List<Expr>): Expr {
        if (args.all { it is Expr.Num }) {
            try {
                val v = Eval.evalCx(Expr.Fn(name, args), emptyMap())
                if (v.isReal(1e-12) && v.re.isFinite()) {
                    val r = v.re
                    if (kotlin.math.abs(r - Math.rint(r)) < 1e-12 && kotlin.math.abs(r) < 1e15) {
                        return Expr.Num(Math.rint(r))
                    }
                    return Expr.Num(r)
                }
            } catch (_: Exception) {
                // keep symbolic
            }
        }
        return when (name) {
            "sqrt" -> {
                val a = args[0]
                if (a is Expr.Pow && a.exp == Expr.n(2)) fn("abs", a.base) else Expr.Fn(name, args)
            }
            "ln" -> if (args[0] == Expr.v("e")) Expr.ONE else Expr.Fn(name, args)
            "exp" -> {
                val a0 = args[0]
                if (a0 is Expr.Num && a0.value == 0.0) Expr.ONE else Expr.Fn(name, args)
            }
            else -> Expr.Fn(name, args)
        }
    }

    /** Expands products of sums and small integer powers. */
    fun expand(e: Expr, depth: Int = 0): Expr {
        if (depth > 8) return e
        return when (e) {
            is Expr.Num, is Expr.Sym -> e
            is Expr.Add -> add(e.args.map { expand(it, depth + 1) })
            is Expr.Mul -> {
                var acc: Expr = Expr.ONE
                for (f in e.args.map { expand(it, depth + 1) }) {
                    acc = multiplyOut(acc, f)
                }
                simplify(acc)
            }
            is Expr.Pow -> {
                val b = expand(e.base, depth + 1)
                val p = e.exp
                if (p is Expr.Num && nearInt(p.value) && p.value > 1 && p.value <= 8 && b is Expr.Add) {
                    var acc: Expr = b
                    var k = 1
                    while (k < p.value.toInt()) { acc = multiplyOut(acc, b); k++ }
                    return simplify(expand(acc, depth + 1))
                }
                pow(b, p)
            }
            is Expr.Fn -> Expr.Fn(e.name, e.args.map { expand(it, depth + 1) })
        }
    }

    private fun multiplyOut(a: Expr, b: Expr): Expr {
        val aTerms = if (a is Expr.Add) a.args else listOf(a)
        val bTerms = if (b is Expr.Add) b.args else listOf(b)
        if (aTerms.size * bTerms.size > 4000) return mul(listOf(a, b))
        val products = ArrayList<Expr>(aTerms.size * bTerms.size)
        for (x in aTerms) for (y in bTerms) products.add(mul(listOf(x, y)))
        return add(products)
    }
}
