package com.mathmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConicsTest {

    @Test
    fun circle() {
        val r = Conics.analyzeInput("x^2 + y^2 = 25")
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", r.summary.contains("Circle"))
        assertTrue("summary ${r.summary}", r.summary.contains("r = 5"))
    }

    @Test
    fun circleWithShiftedCentre() {
        val r = Conics.analyzeInput("x^2 + y^2 - 4x + 6y - 3 = 0")
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", r.summary.contains("r = 4"))
    }

    @Test
    fun ellipse() {
        val r = Conics.analyzeInput("4x^2 + 9y^2 = 36")
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", r.summary.contains("Ellipse"))
    }

    @Test
    fun parabola() {
        val r = Conics.analyzeInput("y^2 = 8x")
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", r.summary.contains("Parabola"))
        assertTrue("summary ${r.summary}", r.summary.contains("p = 2"))
    }

    @Test
    fun hyperbola() {
        val r = Conics.analyzeInput("x^2 - y^2 = 9")
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", r.summary.contains("Hyperbola"))
    }

    @Test
    fun coefficientExtraction() {
        val c = Conics.coefficients(Parser.parse("x^2 - 4y^2 + 2x - 8y - 7"), "x", "y")
        assertTrue(c != null)
        assertEquals(1.0, c!!.a, 1e-12)
        assertEquals(-4.0, c.c, 1e-12)
        assertEquals(2.0, c.d, 1e-12)
    }
}

class GeometryTest {

    @Test
    fun distanceAndMidpoint() {
        val d = Geometry.distance2D(0.0, 0.0, 3.0, 4.0)
        assertTrue(d.summary.startsWith("5"))
        val m = Geometry.midpoint2D(2.0, 4.0, 6.0, 8.0)
        assertTrue(m.summary.contains("4"))
        assertTrue(m.summary.contains("6"))
    }

    @Test
    fun lineThroughPoints() {
        val r = Geometry.lineThroughPoints(1.0, 2.0, 3.0, 6.0)
        assertTrue(r.summary.contains("2"))  // slope 2
    }

    @Test
    fun pointToLineDistance() {
        // 3x + 4y - 10 = 0, point (0,0) -> 2
        val r = Geometry.distancePointToLine2D(0.0, 0.0, 3.0, 4.0, -10.0)
        assertTrue(r.summary.startsWith("2"))
    }

    @Test
    fun lineIntersection() {
        // x + y - 3 = 0 and x - y - 1 = 0 -> (2,1)
        val r = Geometry.lineIntersection(1.0, 1.0, -3.0, 1.0, -1.0, -1.0)
        assertTrue(r.summary.contains("2"))
        assertTrue(r.summary.contains("1"))
    }

    @Test
    fun vectorOperations() {
        val r = Geometry.vectorOps(doubleArrayOf(1.0, 2.0, 3.0), doubleArrayOf(4.0, 5.0, 6.0))
        assertTrue(r.summary.contains("32"))       // dot product
        assertTrue(r.summary.contains("-3"))       // cross product component
    }

    @Test
    fun planeAndDistances() {
        val plane = Geometry.planeThroughPoints(
            doubleArrayOf(0.0, 0.0, 0.0),
            doubleArrayOf(1.0, 0.0, 0.0),
            doubleArrayOf(0.0, 1.0, 0.0)
        )
        assertTrue(plane.ok)   // z = 0
        val dist = Geometry.distancePointToPlane(0.0, 0.0, 5.0, 0.0, 0.0, 1.0, 0.0)
        assertTrue(dist.summary.startsWith("5"))
    }

    @Test
    fun linePlaneIntersection() {
        val r = Geometry.lineIntersectsPlane(
            doubleArrayOf(0.0, 0.0, 5.0), doubleArrayOf(0.0, 0.0, -1.0),
            0.0, 0.0, 1.0, 0.0
        )
        assertTrue(r.ok)
        assertTrue(r.summary.contains("0"))
    }
}

class StatisticsTest {

    @Test
    fun descriptiveStatistics() {
        val r = Statistics.describe(doubleArrayOf(2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0))
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", r.summary.contains("5"))   // mean = 5
    }

    @Test
    fun linearRegression() {
        val x = doubleArrayOf(1.0, 2.0, 3.0, 4.0)
        val y = doubleArrayOf(2.0, 4.0, 6.0, 8.0)
        val r = Statistics.linearRegression(x, y)
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", r.summary.contains("r = 1"))
    }

    @Test
    fun normalDistribution() {
        assertEquals(0.5, Statistics.normalCdf(0.0), 1e-6)
        assertEquals(0.975, Statistics.normalCdf(1.959964), 1e-4)
        val r = Statistics.normal(0.0, 1.0, 1.96)
        assertTrue(r.ok)
    }

    @Test
    fun binomial() {
        // P(X=5) for n=10,p=0.5 = 252/1024
        val r = Statistics.binomial(10, 0.5, 5)
        assertTrue(r.summary.contains("0.246"))
    }

    @Test
    fun confidenceIntervalAndTests() {
        val ci = Statistics.confidenceInterval(10.0, 2.0, 100, 0.95)
        assertTrue(ci.ok)
        val z = Statistics.zTest(10.5, 2.0, 100, 10.0)
        assertTrue(z.ok)
        assertTrue(z.summary.contains("z ="))
        val t = Statistics.tTest(10.5, 2.0, 20, 10.0)
        assertTrue(t.ok)
    }

    @Test
    fun combination() {
        assertEquals(10.0, Statistics.combination(5, 2), 1e-9)
        assertEquals(1.0, Statistics.combination(5, 0), 1e-9)
    }
}

class OdeTest {

    @Test
    fun directIntegration() {
        val r = Odes.solve("y' = 2x", 0.0, 0.0, 0.0, 2.0)
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", r.summary.contains("x^2") || r.summary.contains("C"))
    }

    @Test
    fun autonomousEquation() {
        val r = Odes.solve("y' = y", 0.0, 1.0, 0.0, 2.0)
        assertTrue(r.ok)
        assertTrue(r.steps.any { it.title.contains("Runge") })
    }

    @Test
    fun linearFirstOrder() {
        val r = Odes.solve("y' = x + y", 0.0, 0.0, 0.0, 1.0)
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", r.summary.contains("y ="))
    }

    @Test
    fun secondOrderOscillator() {
        val r = Odes.solve("y'' + y = 0", 0.0, 1.0, 0.0, 3.0)
        assertTrue(r.ok)
        assertTrue(r.exact)
        assertTrue(r.steps.any { it.title.contains("Characteristic") })
    }

    @Test
    fun secondOrderDistinctRoots() {
        val r = Odes.solve("y'' + 3y' + 2y = 0", 0.0, 1.0, 0.0, 2.0)
        assertTrue(r.ok)
        assertTrue(r.exact)
    }
}

class TransformsTest {

    @Test
    fun laplaceOfConstant() {
        val r = Transforms.laplace(Parser.parse("1"), "t", "s")
        assertTrue(r.ok)
        assertTrue(r.summary.contains("1/s") || r.summary.contains("s^(-1)"))
    }

    @Test
    fun laplaceOfPower() {
        val r = Transforms.laplace(Parser.parse("t^2"), "t", "s")
        assertTrue(r.ok)
        assertTrue("summary ${r.summary}", r.summary.contains("2"))
    }

    @Test
    fun laplaceOfSine() {
        val r = Transforms.laplace(Parser.parse("sin(2t)"), "t", "s")
        assertTrue(r.ok)
        assertTrue(r.summary.contains("+ 4") || r.summary.contains("4"))
    }

    @Test
    fun inverseLaplace() {
        val r = Transforms.inverseLaplace("1/(s-2)", "s", "t")
        assertTrue(r.ok)
        assertTrue(r.summary.contains("e^{2"))
    }

    @Test
    fun fourierSeriesOfX() {
        val r = Transforms.fourierSeries("x", "x", 3)
        assertTrue(r.ok)
        assertTrue(r.summary.contains("a0/2"))
    }
}

class SequencesTest {

    @Test
    fun arithmeticDetection() {
        val r = Sequences.analyzeList(doubleArrayOf(2.0, 5.0, 8.0, 11.0))
        assertTrue(r.summary.contains("Arithmetic"))
    }

    @Test
    fun geometricDetection() {
        val r = Sequences.analyzeList(doubleArrayOf(3.0, 6.0, 12.0, 24.0))
        assertTrue(r.summary.contains("Geometric"))
        assertTrue("summary ${r.summary}", r.summary.contains("diverges"))
    }

    @Test
    fun convergentGeometric() {
        val r = Sequences.analyzeList(doubleArrayOf(1.0, 0.5, 0.25, 0.125))
        assertTrue("summary ${r.summary}", r.summary.contains("S∞") || r.summary.contains("2"))
    }

    @Test
    fun nthTermsAndSeries() {
        val r = Sequences.nthTerm("1/n", "n", 6)
        assertTrue(r.ok)
        val s = Sequences.series("1/n^2", "n", 1, 2000)
        assertTrue(s.ok)
        assertTrue(s.summary.contains("1.6"))
    }
}

class NumericsTest {

    @Test
    fun newtonFindsSqrt2() {
        val root = Numerics.newton({ x -> x * x - 2 }, 1.0)
        assertTrue(root != null)
        assertEquals(Math.sqrt(2.0), root!!, 1e-9)
    }

    @Test
    fun bisectionAndSecant() {
        val b = Numerics.bisection({ x -> x * x - 2 }, 0.0, 2.0)
        assertEquals(Math.sqrt(2.0), b!!, 1e-9)
        val s = Numerics.secant({ x -> x * x - 2 }, 1.0, 2.0)
        assertEquals(Math.sqrt(2.0), s!!, 1e-6)
    }

    @Test
    fun simpsonIntegratesQuadraticExactly() {
        val v = Numerics.simpson({ x -> 3 * x * x }, 0.0, 2.0, 100)
        assertEquals(8.0, v, 1e-9)
    }

    @Test
    fun rk4SolvesExponential() {
        val pts = Numerics.rk4({ _, y -> y }, 0.0, 1.0, 3.0, 200)
        assertEquals(Math.exp(3.0), pts.last().second, 1e-6)
    }

    @Test
    fun edgeCases() {
        assertEquals(0.0, Numerics.simpson({ x -> x }, 0.0, 0.0), 1e-12)
        val roots = Numerics.findRoots({ x -> Math.sin(x) }, 0.0, 10.0, 4000)
        assertTrue(roots.size >= 3)
        roots.forEach { assertEquals(0.0, Math.sin(it), 1e-6) }
    }
}

class GraphTest {

    @Test
    fun rootsOfSine() {
        val roots = GraphAnalysis.roots(Parser.parse("sin(x)"), "x", 0.1, 10.0)
        assertTrue(roots.isNotEmpty())
        roots.forEach { assertEquals(0.0, Math.sin(it), 1e-6) }
    }

    @Test
    fun extremaOfParabola() {
        val ext = GraphAnalysis.extrema(Parser.parse("x^2"), "x", -5.0, 5.0)
        assertTrue(ext.isNotEmpty())
        val minimum = ext.first { it.kind == "minimum" }
        assertEquals(0.0, minimum.x, 1e-6)
    }

    @Test
    fun tangentLine() {
        val r = GraphAnalysis.tangent(Parser.parse("x^2"), "x", 2.0)
        assertTrue(r.ok)
        assertTrue(r.summary.contains("4"))   // slope 4
    }

    @Test
    fun arcLengthOfLine() {
        // y = 2x on [0,1] has length sqrt(5)
        val len = GraphAnalysis.arcLength(Parser.parse("2x"), "x", 0.0, 1.0)
        assertEquals(Math.sqrt(5.0), len, 1e-6)
    }

    @Test
    fun intersections() {
        val pts = GraphAnalysis.intersections(Parser.parse("x^2"), Parser.parse("x"), "x", -2.0, 2.0)
        assertTrue(pts.isNotEmpty())
        assertTrue(pts.any { Math.abs(it.first) < 1e-6 })
    }
}
