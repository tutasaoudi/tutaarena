package com.mathmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalculusTest {

    private fun num(expr: Expr, v: String, x: Double): Double = Eval.eval(expr, mapOf(v to x))

    @Test
    fun derivativeOfPolynomial() {
        val d = Diff.d(Parser.parse("x^4 - 3x^2 + 7x - 5"), "x")
        assertEquals(4.0 - 6.0 + 7.0, num(d, "x", 1.0), 1e-9)
        assertEquals(32.0 - 12.0 + 7.0, num(d, "x", 2.0), 1e-9)
    }

    @Test
    fun derivativeRules() {
        val cases = listOf(
            "sin(x)" to "cos(x)",
            "cos(x)" to "-sin(x)",
            "e^x" to "e^x",
            "ln(x)" to "1/x",
            "tan(x)" to "1/cos(x)^2",
            "sqrt(x)" to "1/(2sqrt(x))"
        )
        for ((f, expected) in cases) {
            val d = Diff.d(Parser.parse(f), "x")
            for (x in listOf(0.7, 1.3, 2.1)) {
                assertEquals(
                    "derivative of $f at $x",
                    Eval.eval(Parser.parse(expected), mapOf("x" to x)),
                    num(d, "x", x),
                    1e-7
                )
            }
        }
    }

    @Test
    fun productAndChainRule() {
        val d = Diff.d(Parser.parse("x^2*sin(3x)"), "x")
        // 2x sin(3x) + 3x^2 cos(3x)
        val expected = { x: Double -> 2 * x * Math.sin(3 * x) + 3 * x * x * Math.cos(3 * x) }
        for (x in listOf(0.4, 1.1, 2.4)) assertEquals(expected(x), num(d, "x", x), 1e-6)
    }

    @Test
    fun higherOrderDerivative() {
        val d3 = Diff.nth(Parser.parse("x^5"), "x", 3)
        assertEquals(60.0 * 4.0, Eval.eval(d3, mapOf("x" to 2.0)), 1e-6)
    }

    @Test
    fun partialDerivativesAndGradient() {
        val f = Parser.parse("x^2*y + y^3")
        assertEquals(2.0 * 3.0 * 2.0, Eval.eval(Diff.d(f, "x"), mapOf("x" to 3.0, "y" to 2.0)), 1e-9)
        assertEquals(9.0 + 12.0, Eval.eval(Diff.d(f, "y"), mapOf("x" to 3.0, "y" to 2.0)), 1e-9)
        val g = Calculus.gradient("x^2+y^2", listOf("x", "y"))
        assertTrue(g.ok)
    }

    @Test
    fun implicitAndParametricDerivatives() {
        // x^2 + y^2 = 25 -> dy/dx = -x/y
        val dy = Diff.implicitD(Parser.parse("x^2+y^2-25"), "x", "y")
        assertEquals(-0.75, Eval.eval(dy, mapOf("x" to 3.0, "y" to 4.0)), 1e-9)
        // parametric x=t^2, y=t^3 -> dy/dx = 3t/2
        val p = Diff.parametric(Parser.parse("t^2"), Parser.parse("t^3"), "t")
        assertEquals(3.0, Eval.eval(p, mapOf("t" to 2.0)), 1e-9)
    }

    @Test
    fun indefiniteIntegrals() {
        val cases = listOf("x^2", "1/x", "sin(x)", "cos(x)", "e^x", "3x^2 + 2x", "2x*cos(x^2)", "1/(1+x^2)")
        for (f in cases) {
            val integrand = Parser.parse(f)
            val anti = Integrate.integrate(integrand, "x")
            assertNotNull("antiderivative of $f", anti)
            assertTrue("check of $f", Integrate.checkByDifferentiation(anti!!, integrand, "x"))
        }
    }

    @Test
    fun definiteIntegrals() {
        val r1 = Calculus.definiteIntegral("sin(x)", "x", "0", "pi")
        assertTrue(r1.ok)
        assertEquals(2.0, r1.summary.substringAfter("=").trim().toDouble(), 1e-6)

        val r2 = Calculus.definiteIntegral("x^2", "x", "0", "1")
        assertTrue(r2.ok)

        val r3 = Calculus.definiteIntegral("1/x", "x", "1", "e")
        assertTrue(r3.ok)
        assertTrue(r3.exact)
    }

    @Test
    fun nonElementaryIntegralIsReportedHonestly() {
        val r = Calculus.indefiniteIntegral("e^(-x^2)", "x")
        assertFalse(r.ok)
        assertTrue(r.summary.contains("closed form", ignoreCase = true))
    }

    @Test
    fun limits() {
        val l1 = Calculus.limit("sin(x)/x", "x", "0")
        assertTrue(l1.summary.startsWith("1"))

        val l2 = Calculus.limit("(1-cos(x))/x^2", "x", "0")
        assertTrue(l2.summary.replace(" ", "").startsWith("0.5") || l2.summary.replace(" ", "").startsWith("1/2"))

        val l3 = Calculus.limit("1/x", "x", "0")
        assertTrue(l3.summary.contains("does not exist", ignoreCase = true) || l3.summary.contains("∞"))
    }

    @Test
    fun taylorSeries() {
        val r = Calculus.taylor("e^x", "x", 0.0, 5)
        assertTrue(r.ok)
        assertTrue(r.steps.isNotEmpty())
        val r2 = Calculus.taylor("sin(x)", "x", 0.0, 7)
        assertTrue(r2.ok)
    }

    @Test
    fun functionAnalysisFindsExtremum() {
        val r = Calculus.analyze("x^2", "x", -5.0, 5.0)
        assertTrue(r.ok)
        assertTrue(r.summary.contains("Critical"))
    }

    @Test
    fun areaBetweenCurves() {
        val r = Calculus.areaBetween("x", "x^2", "x", 0.0, 1.0)
        assertTrue(r.ok)
        val value = r.summary.substringAfter("A =").trim().toDouble()
        assertEquals(1.0 / 6.0, value, 1e-4)
    }
}
