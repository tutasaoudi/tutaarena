package com.mathmaster.engine

/** Symbolic differentiation. */
object Diff {

    fun d(e: Expr, v: String): Expr = Simplify.simplify(deriv(Simplify.simplify(e), v))

    fun nth(e: Expr, v: String, n: Int): Expr {
        var r = e
        repeat(n) { r = d(r, v) }
        return r
    }

    private fun deriv(e: Expr, v: String): Expr = when (e) {
        is Expr.Num -> Expr.ZERO
        is Expr.Sym -> if (e.name == v) Expr.ONE else Expr.ZERO
        is Expr.Add -> Simplify.add(e.args.map { deriv(it, v) })
        is Expr.Mul -> {
            val terms = e.args.indices.map { i ->
                Simplify.mul(e.args.mapIndexed { j, a -> if (i == j) deriv(a, v) else a })
            }
            Simplify.add(terms)
        }
        is Expr.Pow -> derivPow(e, v)
        is Expr.Fn -> derivFn(e, v)
    }

    private fun derivPow(e: Expr.Pow, v: String): Expr {
        val base = e.base
        val exp = e.exp
        val baseHasV = base.hasVar(v)
        val expHasV = exp.hasVar(v)
        return when {
            !expHasV && !baseHasV -> Expr.ZERO
            !expHasV -> {
                // exp * base^(exp-1) * base'
                val db = deriv(base, v)
                Simplify.mul(
                    listOf(
                        exp,
                        Simplify.pow(base, Simplify.add(listOf(exp, Expr.n(-1)))),
                        db
                    )
                )
            }
            !baseHasV -> {
                // base^exp * ln(base) * exp'
                Simplify.mul(
                    listOf(Simplify.pow(base, exp), fn("ln", base), deriv(exp, v))
                )
            }
            else -> {
                // general: base^exp * (exp' ln base + exp * base'/base)
                val inner = Simplify.add(
                    listOf(
                        Simplify.mul(listOf(deriv(exp, v), fn("ln", base))),
                        Simplify.mul(listOf(exp, deriv(base, v), Simplify.pow(base, Expr.n(-1))))
                    )
                )
                Simplify.mul(listOf(Simplify.pow(base, exp), inner))
            }
        }
    }

    private fun derivFn(e: Expr.Fn, v: String): Expr {
        val u = e.args[0]
        val du = deriv(u, v)
        fun nu(x: Expr) = fn("ln", x)
        val outer: Expr = when (e.name) {
            "sin" -> fn("cos", u)
            "cos" -> neg(fn("sin", u))
            "tan" -> Simplify.pow(fn("cos", u), Expr.n(-2))
            "cot" -> neg(Simplify.pow(fn("sin", u), Expr.n(-2)))
            "sec" -> Simplify.mul(listOf(fn("sec", u), fn("tan", u)))
            "csc" -> neg(Simplify.mul(listOf(fn("csc", u), fn("cot", u))))
            "asin", "arcsin" -> Simplify.pow(Simplify.add(listOf(Expr.ONE, neg(Simplify.pow(u, Expr.n(2))))), Expr.Num(-0.5))
            "acos", "arccos" -> neg(Simplify.pow(Simplify.add(listOf(Expr.ONE, neg(Simplify.pow(u, Expr.n(2))))), Expr.Num(-0.5)))
            "atan", "arctan" -> Simplify.pow(Simplify.add(listOf(Expr.ONE, Simplify.pow(u, Expr.n(2)))), Expr.n(-1))
            "sinh" -> fn("cosh", u)
            "cosh" -> fn("sinh", u)
            "tanh" -> Simplify.pow(fn("cosh", u), Expr.n(-2))
            "asinh" -> Simplify.pow(Simplify.add(listOf(Expr.ONE, Simplify.pow(u, Expr.n(2)))), Expr.Num(-0.5))
            "acosh" -> Simplify.pow(Simplify.add(listOf(Simplify.pow(u, Expr.n(2)), Expr.n(-1))), Expr.Num(-0.5))
            "atanh" -> Simplify.pow(Simplify.add(listOf(Expr.ONE, neg(Simplify.pow(u, Expr.n(2))))), Expr.n(-1))
            "ln" -> Simplify.pow(u, Expr.n(-1))
            "log", "log10" -> Simplify.mul(listOf(Simplify.pow(u, Expr.n(-1)), Expr.Num(1.0 / Math.log(10.0))))
            "log2" -> Simplify.mul(listOf(Simplify.pow(u, Expr.n(-1)), Expr.Num(1.0 / Math.log(2.0))))
            "logb" -> {
                val b = e.args[0]
                val x = e.args[1]
                return Simplify.mul(listOf(Simplify.pow(Simplify.mul(listOf(x, nu(b))), Expr.n(-1)), deriv(x, v)))
            }
            "exp" -> fn("exp", u)
            "sqrt" -> Simplify.mul(listOf(Expr.Num(0.5), Simplify.pow(u, Expr.Num(-0.5))))
            "cbrt" -> Simplify.mul(listOf(Expr.Num(1.0 / 3.0), Simplify.pow(u, Expr.Num(-2.0 / 3.0))))
            "abs" -> fn("sign", u)
            "sign" -> Expr.ZERO
            else -> throw MathException("لا يمكن اشتقاق الدالة ${e.name} رمزياً")
        }
        return Simplify.mul(listOf(outer, du))
    }

    /** Gradient of a scalar field. */
    fun gradient(f: Expr, vars: List<String>): List<Expr> = vars.map { d(f, it) }

    /** Divergence of a vector field F = (P,Q,R) w.r.t. (x,y,z). */
    fun divergence(components: List<Expr>, vars: List<String>): Expr =
        Simplify.add(components.mapIndexed { i, c -> d(c, vars[i]) })

    /** Curl of a 3D vector field. */
    fun curl(components: List<Expr>, vars: List<String>): List<Expr> {
        require(components.size == 3 && vars.size == 3)
        val (p, q, r) = components
        val (x, y, z) = vars
        return listOf(
            Simplify.add(listOf(d(r, y), neg(d(q, z)))),
            Simplify.add(listOf(d(p, z), neg(d(r, x)))),
            Simplify.add(listOf(d(q, x), neg(d(p, y))))
        )
    }

    /** Jacobian matrix of a vector-valued map. */
    fun jacobian(components: List<Expr>, vars: List<String>): List<List<Expr>> =
        components.map { c -> vars.map { v -> d(c, v) } }

    /** Hessian matrix of a scalar field. */
    fun hessian(f: Expr, vars: List<String>): List<List<Expr>> =
        vars.map { a -> vars.map { b -> d(d(f, a), b) } }

    /** Implicit differentiation: for F(x,y)=0 returns dy/dx = -F_x / F_y. */
    fun implicitD(f: Expr, x: String, y: String): Expr {
        val fx = d(f, x)
        val fy = d(f, y)
        return Simplify.simplify(neg(fx).div(fy))
    }

    /** Parametric derivative dy/dx from x(t), y(t). */
    fun parametric(xOfT: Expr, yOfT: Expr, t: String): Expr {
        val dx = d(xOfT, t)
        val dy = d(yOfT, t)
        return Simplify.simplify(dy.div(dx))
    }
}
