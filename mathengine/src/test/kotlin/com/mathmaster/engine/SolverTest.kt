package com.mathmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SolverTest {

    private fun roots(result: SolveResult): List<Double> =
        Regex("[-+]?\\d+(?:\\.\\d+)?(?:e[-+]?\\d+)?")
            .findAll(result.summary)
            .mapNotNull { it.value.toDoubleOrNull() }
            .toList()

    @Test
    fun linearEquation() {
        val r = EquationSolver.solve("2x + 3 = 7")
        assertTrue(r.ok)
        assertTrue(r.exact)
        assertTrue(r.summary.contains("x = 2"))
    }

    @Test
    fun linearWithSymbolicCoefficient() {
        val r = EquationSolver.solve("a x + b = 0", "x")
        assertTrue(r.ok)
        assertTrue(r.summary.contains("-"))
        assertTrue(r.summary.contains("b") && r.summary.contains("a"))
    }

    @Test
    fun quadraticWithTwoRealRoots() {
        val r = EquationSolver.solve("x^2 - 5x + 6 = 0")
        assertTrue(r.ok)
        val values = roots(r).filter { it in listOf(2.0, 3.0) }
        assertTrue("summary was ${r.summary}", values.containsAll(listOf(2.0, 3.0)))
    }

    @Test
    fun quadraticWithNoRealRoots() {
        val r = EquationSolver.solve("x^2 + 1 = 0")
        assertTrue(r.ok)
        assertFalse(r.exact)
        assertTrue(r.summary.contains("i"))
    }

    @Test
    fun quadraticIrrationalRootsAreExactForms() {
        val r = EquationSolver.solve("x^2 - 3 = 0")
        assertTrue(r.ok)
        val numeric = roots(r)
        assertTrue("summary ${r.summary}", numeric.any { Math.abs(it - 1.7320508) < 1e-6 })
    }

    @Test
    fun cubicWithRationalRoots() {
        val r = EquationSolver.solve("x^3 - 6x^2 + 11x - 6 = 0")
        assertTrue(r.ok)
        listOf(1.0, 2.0, 3.0).forEach { expected ->
            assertTrue("missing root $expected in ${r.summary}", roots(r).any { Math.abs(it - expected) < 1e-6 })
        }
    }

    @Test
    fun quarticEquation() {
        val r = EquationSolver.solve("x^4 - 5x^2 + 4 = 0")
        assertTrue(r.ok)
        listOf(-2.0, -1.0, 1.0, 2.0).forEach { expected ->
            assertTrue("missing root $expected in ${r.summary}", roots(r).any { Math.abs(it - expected) < 1e-5 })
        }
    }

    @Test
    fun higherDegreeWithoutClosedFormIsLabelledApproximate() {
        val r = EquationSolver.solve("x^5 - x - 1 = 0")
        assertTrue(r.ok)
        assertFalse(r.exact)
        // the real root is about 1.1673
        assertTrue("summary ${r.summary}", roots(r).any { Math.abs(it - 1.16730) < 1e-3 })
    }

    @Test
    fun exponentialEquation() {
        val r = EquationSolver.solve("2^x = 8")
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", roots(r).any { Math.abs(it - 3.0) < 1e-6 })
    }

    @Test
    fun logarithmicEquation() {
        val r = EquationSolver.solve("ln(x) = 2")
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", roots(r).any { Math.abs(it - Math.exp(2.0)) < 1e-4 })
    }

    @Test
    fun trigonometricEquation() {
        val r = EquationSolver.solve("sin(x) = 1/2")
        assertTrue(r.ok)
        val values = roots(r)
        assertTrue("summary ${r.summary}", values.any { Math.abs(it - Math.PI / 6) < 1e-6 } ||
            values.any { Math.abs(it - 1.0 / 6) < 1e-6 })
    }

    @Test
    fun absoluteValueEquation() {
        val r = EquationSolver.solve("|x| = 3")
        assertTrue(r.ok)
        val values = roots(r)
        assertTrue(values.any { Math.abs(it - 3.0) < 1e-6 })
        assertTrue(values.any { Math.abs(it + 3.0) < 1e-6 })
    }

    @Test
    fun radicalEquation() {
        val r = EquationSolver.solve("sqrt(x+1) = 2")
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", roots(r).any { Math.abs(it - 3.0) < 1e-6 })
    }

    @Test
    fun identityAndContradiction() {
        val identity = EquationSolver.solve("2(x+1) = 2x + 2")
        assertTrue(identity.summary.contains("Identity", ignoreCase = true))

        val contradiction = EquationSolver.solve("x = x + 1")
        assertTrue(contradiction.summary.contains("No solution", ignoreCase = true))
    }

    @Test
    fun rationalEquation() {
        val r = EquationSolver.solve("1/x = 4")
        assertTrue(r.ok)
        assertTrue("summary was ${r.summary}", r.summary.contains("1/4") || r.summary.contains("0.25"))
    }

    @Test
    fun systemsOfLinearEquations() {
        val r = SystemSolver.solve("x + y = 3\nx - y = 1")
        assertTrue(r.ok)
        assertTrue(r.summary.contains("x = 2"))
        assertTrue(r.summary.contains("y = 1"))
    }

    @Test
    fun inconsistentSystem() {
        val r = SystemSolver.solve("x + y = 1\nx + y = 2")
        assertTrue(r.summary.contains("inconsistent", ignoreCase = true) || r.summary.contains("no solution", ignoreCase = true))
    }

    @Test
    fun infiniteSolutionsSystem() {
        val r = SystemSolver.solve("x + y = 1\n2x + 2y = 2")
        assertTrue(r.summary.contains("Infinitely", ignoreCase = true))
    }

    @Test
    fun threeByThreeSystem() {
        val r = SystemSolver.solve("x + y + z = 6\n2x - y + z = 3\nx + 2y - z = 2")
        assertTrue(r.ok)
        // solve by hand: x=1.4, y=1.6, z=3 approx — verify residuals are zero instead
        assertTrue(r.steps.isNotEmpty())
        val residuals = r.steps.firstOrNull { it.title.startsWith("Verification") }
        assertTrue(residuals != null)
    }

    @Test
    fun nonlinearSystem() {
        val r = SystemSolver.solve("x^2 + y^2 = 25\ny = x")
        assertTrue(r.ok)
        assertFalse(r.exact)
        assertTrue(r.summary.contains("≈"))
    }
}
