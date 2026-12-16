package com.mathmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {

    private fun evalAt(expr: String, x: Double): Double =
        Eval.eval(Parser.parse(expr), mapOf("x" to x))

    @Test
    fun arithmeticAndPrecedence() {
        assertEquals(14.0, evalAt("2+3*4", 0.0), 1e-12)
        assertEquals(20.0, evalAt("(2+3)*4", 0.0), 1e-12)
        assertEquals(512.0, evalAt("2^3^2", 0.0), 1e-9) // right associative
        assertEquals(-8.0, evalAt("-2^3", 0.0), 1e-9)
    }

    @Test
    fun implicitMultiplication() {
        assertEquals(10.0, evalAt("2x", 5.0), 1e-12)
        assertEquals(15.0, evalAt("3(x+2)", 3.0), 1e-12)
        assertEquals(0.0, evalAt("2sin(0)x", 4.0), 1e-12)
        assertEquals(6.0, evalAt("2|x|", 3.0), 1e-12)
    }

    @Test
    fun functionsAndConstants() {
        assertEquals(Math.PI, Eval.eval(Parser.parse("pi"), emptyMap()), 1e-12)
        assertEquals(1.0, Eval.eval(Parser.parse("sin(pi/2)"), emptyMap()), 1e-12)
        assertEquals(2.0, Eval.eval(Parser.parse("log(100)"), emptyMap()), 1e-12)
        assertEquals(3.0, Eval.eval(Parser.parse("log(2,8)"), emptyMap()), 1e-9)
        assertEquals(1.0, Eval.eval(Parser.parse("ln(e)"), emptyMap()), 1e-12)
        assertEquals(120.0, Eval.eval(Parser.parse("5!"), emptyMap()), 1e-9)
    }

    @Test
    fun unicodeInputIsNormalised() {
        assertEquals(6.0, Eval.eval(Parser.parse("2×3"), emptyMap()), 1e-12)
        assertEquals(8.0, Eval.eval(Parser.parse("2³"), emptyMap()), 1e-12)
        assertEquals(3.0, Eval.eval(Parser.parse("√9"), emptyMap()), 1e-12)
    }

    @Test
    fun simplificationCollectsLikeTerms() {
        val e = Simplify.simplify(Parser.parse("2x + 3x - x + 4 - 4"))
        assertEquals(4.0, Eval.eval(e, mapOf("x" to 1.0)), 1e-12)
        val e2 = Simplify.expand(Parser.parse("(x+1)^2"))
        assertEquals(9.0, Eval.eval(e2, mapOf("x" to 2.0)), 1e-12)
        assertTrue(e2.freeVars().contains("x"))
    }

    @Test
    fun complexArithmetic() {
        val z = Cx(3.0, 4.0)
        assertEquals(5.0, z.abs(), 1e-12)
        assertEquals(-7.0, (z * z).re, 1e-9)
        assertEquals(24.0, (z * z).im, 1e-9)
        assertEquals(25.0, (z * z.conj()).re, 1e-9)
        val roots = Cx.roots(Cx.ONE, 3)
        assertEquals(3, roots.size)
        roots.forEach { assertEquals(1.0, it.pow(3).abs(), 1e-9) }
        val sqrtMinus4 = Cx(-4.0, 0.0).sqrt()
        assertEquals(2.0, sqrtMinus4.im, 1e-9)
    }

    @Test
    fun deMoivreAndEuler() {
        val z = Cx.polar(1.0, Math.PI / 3)
        val z3 = z.pow(3)
        assertEquals(-1.0, z3.re, 1e-9)
        assertEquals(0.0, z3.im, 1e-9)
        val euler = Cx(0.0, Math.PI).exp()
        assertEquals(-1.0, euler.re, 1e-9)
    }

    @Test
    fun polynomials() {
        val p = Poly(doubleArrayOf(-6.0, 11.0, -6.0, 1.0)) // x^3-6x^2+11x-6
        assertEquals(3, p.degree)
        val roots = p.realRoots()
        assertEquals(3, roots.size)
        assertEquals(1.0, roots[0], 1e-9)
        assertEquals(3.0, roots[2], 1e-9)
        assertEquals(0.0, p.eval(1.0), 1e-9)
        assertEquals(0.0, p.eval(2.0), 1e-9)
    }

    @Test
    fun polynomialExtraction() {
        val p = Poly.fromExpr(Parser.parse("(x+1)(x-2)"), "x")
        assertNotNull(p)
        assertEquals(2, p!!.degree)
        assertEquals(-2.0, p.coeff(0), 1e-12)
        assertEquals(-1.0, p.coeff(1), 1e-12)
    }

    @Test
    fun formattingIsHonest() {
        assertEquals("1/2", Fmt.rational(0.5))
        assertEquals("0.333333", Fmt.num(1.0 / 3, 6))
        assertEquals("π/6", Fmt.piForm(Math.PI / 6))
    }
}
