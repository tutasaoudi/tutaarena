package com.mathmaster.engine

import org.junit.Test

class DiagTest {
    @Test
    fun diagnoseSubstitution() {
        val raw = Parser.parse("2x*cos(x^2)")
        println("DIAG parsed   = " + raw.toText())
        val s = Simplify.simplify(raw)
        println("DIAG simpl    = " + s.toText())
        val u = Simplify.pow(Expr.Sym("x"), Expr.n(2.0))
        val du = Diff.d(u, "x")
        println("DIAG du       = " + du.toText())
        println("DIAG du.simpl = " + Simplify.simplify(du).toText())
        val ratio = Simplify.simplify(Expr.Sym("x").div(du))
        println("DIAG ratio    = " + ratio.toText())
        val anti = Integrate.integrateMethod(s, "x")
        println("DIAG anti     = " + (anti?.expr?.toText() ?: "null") + " via " + (anti?.method ?: "-"))
        val inner = Integrate.integrateMethod(Expr.Fn("cos", listOf(Expr.Sym("__u"))), "__u")
        println("DIAG cos(u)   = " + (inner?.expr?.toText() ?: "null") + " via " + (inner?.method ?: "-"))
    }
}
