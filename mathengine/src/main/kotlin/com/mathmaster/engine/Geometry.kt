package com.mathmaster.engine

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/** Analytic geometry in 2D and 3D. */
object Geometry {

    fun distance2D(x1: Double, y1: Double, x2: Double, y2: Double): SolveResult {
        val d = hypot(x2 - x1, y2 - y1)
        return SolveResult(
            title = "Distance between points",
            summary = Fmt.num(d, 10),
            latex = "d = \\sqrt{(x_2-x_1)^2+(y_2-y_1)^2} = ${Fmt.latexNum(d)}",
            steps = listOf(
                Step("Points", "P_1 = (${Fmt.latexNum(x1)}, ${Fmt.latexNum(y1)}),\\; P_2 = (${Fmt.latexNum(x2)}, ${Fmt.latexNum(y2)})"),
                Step("Differences", "\\Delta x = ${Fmt.latexNum(x2 - x1)},\\; \\Delta y = ${Fmt.latexNum(y2 - y1)}"),
                Step("Result", Fmt.num(d, 10))
            )
        )
    }

    fun midpoint2D(x1: Double, y1: Double, x2: Double, y2: Double): SolveResult {
        val mx = (x1 + x2) / 2
        val my = (y1 + y2) / 2
        return SolveResult(
            title = "Midpoint",
            summary = "(${Fmt.num(mx)}, ${Fmt.num(my)})",
            latex = "M = \\left(\\frac{x_1+x_2}{2}, \\frac{y_1+y_2}{2}\\right) = (${Fmt.latexNum(mx)}, ${Fmt.latexNum(my)})",
            steps = listOf(Step("Formula", "M = \\left(\\frac{x_1+x_2}{2},\\frac{y_1+y_2}{2}\\right)")),
            exact = Fmt.rational(mx) != null && Fmt.rational(my) != null
        )
    }

    fun lineThroughPoints(x1: Double, y1: Double, x2: Double, y2: Double): SolveResult {
        if (abs(x2 - x1) < 1e-12) {
            return SolveResult(
                title = "Line equation",
                summary = "x = ${Fmt.num(x1)}",
                latex = "x = ${Fmt.latexNum(x1)}",
                steps = listOf(Step("Vertical line (Δx = 0)", "x = ${Fmt.latexNum(x1)}"))
            )
        }
        val m = (y2 - y1) / (x2 - x1)
        val b = y1 - m * x1
        return SolveResult(
            title = "Line equation",
            summary = "y = ${Fmt.num(m, 10)}x ${if (b < 0) "-" else "+"} ${Fmt.num(abs(b), 10)}",
            latex = "y = ${Fmt.latexNum(m)}x ${if (b < 0) "-" else "+"} ${Fmt.latexNum(abs(b))}",
            steps = listOf(
                Step("Slope", "m = \\frac{y_2-y_1}{x_2-x_1} = ${Fmt.latexNum(m)}"),
                Step("Point-slope form", "y - ${Fmt.latexNum(y1)} = ${Fmt.latexNum(m)}(x - ${Fmt.latexNum(x1)})"),
                Step("Slope-intercept form", "y = ${Fmt.latexNum(m)}x ${if (b < 0) "-" else "+"} ${Fmt.latexNum(abs(b))}")
            )
        )
    }

    fun distancePointToLine2D(px: Double, py: Double, a: Double, b: Double, c: Double): SolveResult {
        val den = hypot(a, b)
        val dist = abs(a * px + b * py + c) / den
        return SolveResult(
            title = "Distance point → line",
            summary = Fmt.num(dist, 10),
            latex = "d = \\frac{|ax_0+by_0+c|}{\\sqrt{a^2+b^2}} = ${Fmt.latexNum(dist)}",
            steps = listOf(
                Step("Line", "${Fmt.latexNum(a)}x + ${Fmt.latexNum(b)}y + ${Fmt.latexNum(c)} = 0"),
                Step("Point", "(${Fmt.latexNum(px)}, ${Fmt.latexNum(py)})"),
                Step("Result", Fmt.num(dist, 10))
            )
        )
    }

    fun lineIntersection(a1: Double, b1: Double, c1: Double, a2: Double, b2: Double, c2: Double): SolveResult {
        val det = a1 * b2 - a2 * b1
        if (abs(det) < 1e-12) {
            val parallel = abs(a1 * c2 - a2 * c1) < 1e-9 && abs(b1 * c2 - b2 * c1) < 1e-9
            return SolveResult(
                title = "Line intersection",
                summary = if (parallel) "The lines coincide (infinitely many points)" else "The lines are parallel (no intersection)",
                exact = true
            )
        }
        val x = (b1 * c2 - b2 * c1) / det
        val y = (c1 * a2 - c2 * a1) / det
        return SolveResult(
            title = "Line intersection",
            summary = "(${Fmt.num(x, 10)}, ${Fmt.num(y, 10)})",
            latex = "P = (${Fmt.latexNum(x)}, ${Fmt.latexNum(y)})",
            steps = listOf(
                Step("Determinant", "D = ${Fmt.latexNum(det)}"),
                Step("Cramer's rule", "x = \\frac{D_x}{D},\\; y = \\frac{D_y}{D}"),
                Step("Result", "(\\,${Fmt.latexNum(x)}, ${Fmt.latexNum(y)}\\,)")
            )
        )
    }

    fun angleBetweenLines(m1: Double, m2: Double): SolveResult {
        val tanTheta = abs((m2 - m1) / (1 + m1 * m2))
        val theta = atan2(tanTheta, 1.0)
        val deg = Math.toDegrees(theta)
        return SolveResult(
            title = "Angle between lines",
            summary = "${Fmt.num(deg, 6)}° = ${Fmt.num(theta, 6)} rad",
            latex = "\\tan\\theta = \\left|\\frac{m_2-m_1}{1+m_1m_2}\\right| \\Rightarrow \\theta = ${Fmt.latexNum(theta)}",
            steps = listOf(
                Step("Slopes", "m_1 = ${Fmt.latexNum(m1)},\\; m_2 = ${Fmt.latexNum(m2)}"),
                Step("Result", "${Fmt.num(deg, 6)}^\\circ")
            )
        )
    }

    // ------------------------------------------------------------------
    // 3D
    // ------------------------------------------------------------------

    fun dot(u: DoubleArray, v: DoubleArray): Double = u.indices.sumOf { u[it] * v[it] }

    fun cross(u: DoubleArray, v: DoubleArray): DoubleArray = doubleArrayOf(
        u[1] * v[2] - u[2] * v[1],
        u[2] * v[0] - u[0] * v[2],
        u[0] * v[1] - u[1] * v[0]
    )

    fun norm(u: DoubleArray): Double = sqrt(dot(u, u))

    fun vectorOps(u: DoubleArray, v: DoubleArray): SolveResult {
        val d = dot(u, v)
        val nu = norm(u)
        val nv = norm(v)
        val angle = if (nu > 1e-12 && nv > 1e-12) acos((d / (nu * nv)).coerceIn(-1.0, 1.0)) else Double.NaN
        val cx = if (u.size == 3) cross(u, v) else null
        return SolveResult(
            title = "Vector operations",
            summary = "u·v = ${Fmt.num(d, 8)}" + (cx?.let { ", u×v = (${it.joinToString(", ") { x -> Fmt.num(x, 8) }})" } ?: "") +
                (if (angle.isFinite()) ", angle = ${Fmt.num(Math.toDegrees(angle), 6)}°" else ""),
            latex = "\\vec u \\cdot \\vec v = ${Fmt.latexNum(d)}" +
                (cx?.let { ",\\; \\vec u \\times \\vec v = ${Matrix.row(it).toLatex()}" } ?: "") +
                (if (angle.isFinite()) ",\\; \\theta = ${Fmt.latexNum(angle)}" else ""),
            steps = buildList {
                add(Step("u", Matrix.row(u).toLatex()))
                add(Step("v", Matrix.row(v).toLatex()))
                add(Step("‖u‖", Fmt.num(nu, 8)))
                add(Step("‖v‖", Fmt.num(nv, 8)))
                add(Step("Dot product", "\\vec u \\cdot \\vec v = ${Fmt.latexNum(d)}"))
                if (cx != null) add(Step("Cross product", Matrix.row(cx).toLatex()))
                if (angle.isFinite()) add(Step("Angle", "${Fmt.num(Math.toDegrees(angle), 6)}^\\circ"))
            }
        )
    }

    fun planeThroughPoints(p1: DoubleArray, p2: DoubleArray, p3: DoubleArray): SolveResult {
        val u = DoubleArray(3) { p2[it] - p1[it] }
        val v = DoubleArray(3) { p3[it] - p1[it] }
        val n = cross(u, v)
        if (norm(n) < 1e-12) return SolveResult.fail("Plane", "النقاط على استقامة واحدة / the points are collinear")
        val d = -dot(n, p1)
        return SolveResult(
            title = "Plane equation",
            summary = "${Fmt.num(n[0])}x + ${Fmt.num(n[1])}y + ${Fmt.num(n[2])}z ${if (d < 0) "-" else "+"} ${Fmt.num(abs(d))} = 0",
            latex = "${Fmt.latexNum(n[0])}x + ${Fmt.latexNum(n[1])}y + ${Fmt.latexNum(n[2])}z + ${Fmt.latexNum(d)} = 0",
            steps = listOf(
                Step("Two direction vectors", "\\vec u = ${Matrix.row(u).toLatex()},\\; \\vec v = ${Matrix.row(v).toLatex()}"),
                Step("Normal = u × v", Matrix.row(n).toLatex()),
                Step("Plane", "n \\cdot (P - P_1) = 0")
            )
        )
    }

    fun distancePointToPlane(px: Double, py: Double, pz: Double, a: Double, b: Double, c: Double, d: Double): SolveResult =
        LinearAlgebraOps.distancePointToPlane(doubleArrayOf(px, py, pz), doubleArrayOf(a, b, c), d)

    fun lineIntersectsPlane(
        point: DoubleArray, direction: DoubleArray,
        na: Double, nb: Double, nc: Double, nd: Double
    ): SolveResult {
        val n = doubleArrayOf(na, nb, nc)
        val denom = dot(n, direction)
        val num = -(dot(n, point) + nd)
        if (abs(denom) < 1e-12) {
            val onPlane = abs(dot(n, point) + nd) < 1e-9
            return SolveResult(
                title = "Line ∩ plane",
                summary = if (onPlane) "The line lies inside the plane" else "The line is parallel to the plane (no intersection)",
                exact = true
            )
        }
        val t = num / denom
        val p = DoubleArray(3) { point[it] + t * direction[it] }
        return SolveResult(
            title = "Line ∩ plane",
            summary = "(${p.joinToString(", ") { Fmt.num(it, 8) }})",
            latex = "P = ${Matrix.row(p).toLatex()},\\; t = ${Fmt.latexNum(t)}",
            steps = listOf(
                Step("Line", "P = ${Matrix.row(point).toLatex()} + t\\,${Matrix.row(direction).toLatex()}"),
                Step("Plane", "${Fmt.latexNum(na)}x + ${Fmt.latexNum(nb)}y + ${Fmt.latexNum(nc)}z + ${Fmt.latexNum(nd)} = 0"),
                Step("Parameter", "t = ${Fmt.latexNum(t)}"),
                Step("Intersection", Matrix.row(p).toLatex())
            )
        )
    }

    fun planesIntersection(
        a1: Double, b1: Double, c1: Double, d1: Double,
        a2: Double, b2: Double, c2: Double, d2: Double
    ): SolveResult {
        val n1 = doubleArrayOf(a1, b1, c1)
        val n2 = doubleArrayOf(a2, b2, c2)
        val dir = cross(n1, n2)
        if (norm(dir) < 1e-12) {
            val same = abs(a1 * d2 - a2 * d1) < 1e-9 && abs(b1 * d2 - b2 * d1) < 1e-9 && abs(c1 * d2 - c2 * d1) < 1e-9
            return SolveResult(
                title = "Plane ∩ plane",
                summary = if (same) "The planes are identical" else "The planes are parallel (no intersection)",
                exact = true
            )
        }
        // point on the line: solve the 2x2 system with z = 0
        val det = a1 * b2 - a2 * b1
        val p = if (abs(det) > 1e-12) {
            doubleArrayOf((b1 * (-d2) - b2 * (-d1)) / det, (a2 * (-d1) - a1 * (-d2)) / det, 0.0)
        } else {
            val detXZ = a1 * c2 - a2 * c1
            val detYZ = b1 * c2 - b2 * c1
            if (abs(detXZ) > 1e-12) doubleArrayOf((c1 * (-d2) - c2 * (-d1)) / detXZ, 0.0, (a2 * (-d1) - a1 * (-d2)) / detXZ)
            else doubleArrayOf(0.0, (c1 * (-d2) - c2 * (-d1)) / detYZ, (b2 * (-d1) - b1 * (-d2)) / detYZ)
        }
        return SolveResult(
            title = "Plane ∩ plane",
            summary = "Line through (${p.joinToString(", ") { Fmt.num(it, 8) }}) with direction (${dir.joinToString(", ") { Fmt.num(it, 8) }})",
            latex = "\\vec r = ${Matrix.row(p).toLatex()} + t\\,${Matrix.row(dir).toLatex()}",
            steps = listOf(
                Step("Normals", "\\vec n_1 = ${Matrix.row(n1).toLatex()},\\; \\vec n_2 = ${Matrix.row(n2).toLatex()}"),
                Step("Direction = n₁ × n₂", Matrix.row(dir).toLatex()),
                Step("Point on the line", Matrix.row(p).toLatex())
            )
        )
    }

    fun angleBetweenPlanes(a1: Double, b1: Double, c1: Double, a2: Double, b2: Double, c2: Double): SolveResult {
        val n1 = doubleArrayOf(a1, b1, c1)
        val n2 = doubleArrayOf(a2, b2, c2)
        val cosT = (dot(n1, n2) / (norm(n1) * norm(n2))).coerceIn(-1.0, 1.0)
        val theta = acos(abs(cosT))
        return SolveResult(
            title = "Angle between planes",
            summary = "${Fmt.num(Math.toDegrees(theta), 6)}°",
            latex = "\\cos\\theta = \\frac{|\\vec n_1 \\cdot \\vec n_2|}{\\|\\vec n_1\\|\\,\\|\\vec n_2\\|} \\Rightarrow \\theta = ${Fmt.latexNum(theta)}",
            steps = listOf(
                Step("Normals", "\\vec n_1 = ${Matrix.row(n1).toLatex()},\\; \\vec n_2 = ${Matrix.row(n2).toLatex()}"),
                Step("Result", "${Fmt.num(Math.toDegrees(theta), 6)}^\\circ")
            )
        )
    }

    fun lineLineDistance(p1: DoubleArray, d1: DoubleArray, p2: DoubleArray, d2: DoubleArray): SolveResult {
        val n = cross(d1, d2)
        val nn = norm(n)
        if (nn < 1e-12) {
            // parallel lines
            val w = DoubleArray(3) { p2[it] - p1[it] }
            val dist = norm(cross(w, d1)) / norm(d1)
            return SolveResult(
                title = "Distance line ↔ line",
                summary = "parallel lines, d = ${Fmt.num(dist, 10)}",
                steps = listOf(Step("Parallel", "d = ‖w × u‖ / ‖u‖ = ${Fmt.num(dist, 10)}"), Step("Result", Fmt.num(dist, 10)))
            )
        }
        val w = DoubleArray(3) { p2[it] - p1[it] }
        val dist = abs(dot(w, n)) / nn
        return SolveResult(
            title = "Distance line ↔ line",
            summary = Fmt.num(dist, 10),
            latex = "d = \\frac{|(P_2-P_1)\\cdot(\\vec u \\times \\vec v)|}{\\|\\vec u \\times \\vec v\\|} = ${Fmt.latexNum(dist)}",
            steps = listOf(
                Step("Direction vectors", "\\vec u = ${Matrix.row(d1).toLatex()},\\; \\vec v = ${Matrix.row(d2).toLatex()}"),
                Step("Normal", Matrix.row(n).toLatex()),
                Step("Result", Fmt.num(dist, 10))
            )
        )
    }
}
