package com.mathmaster.engine

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Conic sections from the general second degree equation
 * A x² + B xy + C y² + D x + E y + F = 0.
 */
object Conics {

    data class Coeffs(
        val a: Double, val b: Double, val c: Double,
        val d: Double, val e: Double, val f: Double
    ) {
        fun toLatex(x: String = "x", y: String = "y"): String {
            val parts = mutableListOf<String>()
            fun add(coef: Double, body: String) {
                if (abs(coef) < 1e-12) return
                val sign = if (coef < 0) "-" else "+"
                val mag = Fmt.latexNum(abs(coef))
                val str = if (body.isEmpty()) mag else "$mag\\,$body"
                parts.add(if (parts.isEmpty()) (if (coef < 0) "-$str" else str) else " $sign $str")
            }
            add(a, "$x^{2}")
            add(b, "$x$y")
            add(c, "$y^{2}")
            add(d, x)
            add(e, y)
            add(f, "")
            return (if (parts.isEmpty()) "0" else parts.joinToString("")) + " = 0"
        }

        val isDegenerateMaybe: Boolean get() = abs(a) < 1e-12 && abs(b) < 1e-12 && abs(c) < 1e-12
    }

    enum class Kind { CIRCLE, ELLIPSE, HYPERBOLA, PARABOLA, POINT, LINE, TWO_LINES, EMPTY, UNKNOWN }

    data class Conic(
        val kind: Kind,
        val center: Pair<Double, Double>? = null,
        val radius: Double? = null,
        val semiMajor: Double? = null,
        val semiMinor: Double? = null,
        val focalDistance: Double? = null,
        val eccentricity: Double? = null,
        val rotation: Double = 0.0,
        val vertex: Pair<Double, Double>? = null,
        val focus: Pair<Double, Double>? = null,
        val directrix: String? = null,
        val axis: String? = null,
        val asymptotes: List<String> = emptyList(),
        val notes: List<String> = emptyList()
    )

    /** Extracts the six coefficients of a general conic from an expression. */
    fun coefficients(expr: Expr, x: String = "x", y: String = "y"): Coeffs? {
        val basis = basisTable(x, y) ?: return null
        val vec = extract(expr, x, y, basis) ?: return null
        return Coeffs(vec[3], vec[4], vec[5], vec[1], vec[2], vec[0])
    }

    private fun basisTable(x: String, y: String): Map<String, Int> =
        mapOf("1" to 0, x to 1, y to 2, "$x^2" to 3, "$x$y" to 4, "$y^2" to 5)

    private fun termIndex(e: Expr, x: String, y: String): Int? = when {
        e is Expr.Num -> 0
        e is Expr.Sym -> when (e.name) {
            x -> 1
            y -> 2
            else -> null
        }
        e is Expr.Pow && e.base is Expr.Sym && e.exp is Expr.Num && e.exp.value == 2.0 -> {
            when ((e.base as Expr.Sym).name) {
                x -> 3
                y -> 5
                else -> null
            }
        }
        e is Expr.Mul -> {
            val syms = e.args.filterIsInstance<Expr.Sym>().map { it.name }.sorted()
            if (syms == listOf(x, y).sorted()) 4 else null
        }
        else -> null
    }

    private fun mulBasis(i: Int, j: Int): Int? {
        // 0:1, 1:x, 2:y, 3:x^2, 4:xy, 5:y^2
        if (i == 0) return j
        if (j == 0) return i
        fun deg(k: Int): Pair<Int, Int> = when (k) {
            1 -> 1 to 0
            2 -> 0 to 1
            3 -> 2 to 0
            4 -> 1 to 1
            5 -> 0 to 2
            else -> 0 to 0
        }
        val (dx1, dy1) = deg(i)
        val (dx2, dy2) = deg(j)
        val dx = dx1 + dx2
        val dy = dy1 + dy2
        return when {
            dx == 0 && dy == 0 -> 0
            dx == 1 && dy == 0 -> 1
            dx == 0 && dy == 1 -> 2
            dx == 2 && dy == 0 -> 3
            dx == 1 && dy == 1 -> 4
            dx == 0 && dy == 2 -> 5
            else -> null
        }
    }

    private fun extract(e: Expr, x: String, y: String, basis: Map<String, Int>): DoubleArray? = when (e) {
        is Expr.Num -> DoubleArray(6).also { it[0] = e.value }
        is Expr.Sym -> {
            val idx = termIndex(e, x, y)
            if (idx == null) {
                when (e.name) {
                    "pi" -> DoubleArray(6).also { it[0] = Math.PI }
                    "e" -> DoubleArray(6).also { it[0] = Math.E }
                    else -> null
                }
            } else DoubleArray(6).also { it[idx] = 1.0 }
        }
        is Expr.Add -> {
            val out = DoubleArray(6)
            for (t in e.args) {
                val v = extract(t, x, y, basis) ?: return null
                for (i in 0..5) out[i] += v[i]
            }
            out
        }
        is Expr.Mul -> {
            var acc = DoubleArray(6).also { it[0] = 1.0 }
            for (t in e.args) {
                val v = extract(t, x, y, basis) ?: return null
                val next = DoubleArray(6)
                for (i in 0..5) {
                    if (abs(acc[i]) < 1e-15) continue
                    for (j in 0..5) {
                        if (abs(v[j]) < 1e-15) continue
                        val k = mulBasis(i, j) ?: return null
                        next[k] += acc[i] * v[j]
                    }
                }
                acc = next
            }
            acc
        }
        is Expr.Pow -> {
            if (e.exp is Expr.Num && e.exp.value == 2.0) {
                val inner = extract(e.base, x, y, basis) ?: return null
                val out = DoubleArray(6)
                for (i in 0..5) {
                    if (abs(inner[i]) < 1e-15) continue
                    for (j in 0..5) {
                        if (abs(inner[j]) < 1e-15) continue
                        val k = mulBasis(i, j) ?: return null
                        out[k] += inner[i] * inner[j]
                    }
                }
                out
            } else null
        }
        is Expr.Fn -> null
    }

    fun analyze(coeffs: Coeffs, x: String = "x", y: String = "y"): SolveResult {
        val steps = mutableListOf<Step>()
        steps.add(Step("General equation", coeffs.toLatex(x, y)))
        val (a, b, c, d, e, f) = coeffs

        if (coeffs.isDegenerateMaybe) {
            // Dx + Ey + F = 0
            return if (abs(d) < 1e-12 && abs(e) < 1e-12) {
                if (abs(f) < 1e-12) SolveResult(
                    title = "Conic", summary = "The whole plane satisfies the equation",
                    steps = steps, exact = true
                ) else SolveResult(
                    title = "Conic", summary = "Empty set (no points)",
                    steps = steps, exact = true
                )
            } else SolveResult(
                title = "Conic", summary = "A straight line",
                latex = "${Fmt.latexNum(d)}$x + ${Fmt.latexNum(e)}$y + ${Fmt.latexNum(f)} = 0",
                steps = steps, exact = true
            )
        }

        val disc = b * b - 4 * a * c
        steps.add(Step("Discriminant B² − 4AC", "\\Delta = ${Fmt.latexNum(disc)}"))

        // rotation to eliminate the cross term
        var theta = 0.0
        if (abs(b) > 1e-12) {
            theta = if (abs(a - c) < 1e-12) Math.PI / 4 else 0.5 * atan(b / (a - c))
            steps.add(
                Step(
                    "Rotate the axes to remove the xy term",
                    "\\theta = \\frac{1}{2}\\arctan\\frac{B}{A-C} = ${Fmt.latexNum(theta)}\\ \\text{rad}\\ (${Fmt.num(Math.toDegrees(theta), 4)}^{\\circ})"
                )
            )
        }
        val cs = cos(theta)
        val sn = sin(theta)
        val a2 = a * cs * cs + b * cs * sn + c * sn * sn
        val c2 = a * sn * sn - b * cs * sn + c * cs * cs
        val d2 = d * cs + e * sn
        val e2 = -d * sn + e * cs
        val f2 = f
        if (abs(b) > 1e-12) {
            steps.add(
                Step(
                    "Equation in the rotated frame",
                    "${Fmt.latexNum(a2)}X^{2} + ${Fmt.latexNum(c2)}Y^{2} + ${Fmt.latexNum(d2)}X + ${Fmt.latexNum(e2)}Y + ${Fmt.latexNum(f2)} = 0"
                )
            )
        }

        // complete the square
        val h = if (abs(a2) > 1e-12) -d2 / (2 * a2) else 0.0
        val k = if (abs(c2) > 1e-12) -e2 / (2 * c2) else 0.0
        val const = f2 - a2 * h * h - c2 * k * k

        // convert the rotated-centre back to the original frame
        val cx = h * cs - k * sn
        val cy = h * sn + k * cs

        val notes = mutableListOf<String>()
        if (abs(theta) > 1e-12) {
            notes.add("Geometric elements are given in the rotated frame (angle ${Fmt.num(Math.toDegrees(theta), 3)}°).")
        }

        fun kindOf(): Kind = when {
            abs(disc) < 1e-9 -> Kind.PARABOLA
            disc < 0 -> if (abs(a - c) < 1e-9 && abs(b) < 1e-12) Kind.CIRCLE else Kind.ELLIPSE
            else -> Kind.HYPERBOLA
        }

        val kind = kindOf()
        steps.add(Step("Classification", kind.name.lowercase().replaceFirstChar { it.uppercase() }))

        return when (kind) {
            Kind.CIRCLE, Kind.ELLIPSE -> {
                // a2 X^2 + c2 Y^2 = -const
                val aa = -const / a2
                val bb = -const / c2
                if (aa <= 0 || bb <= 0) {
                    val summary = if (abs(aa) < 1e-12 && abs(bb) < 1e-12) "Degenerate ellipse: a single point"
                    else "Empty set: no real points"
                    steps.add(Step("Conclusion", summary))
                    SolveResult(title = "Conic", summary = summary, steps = steps, exact = true)
                } else {
                    val semiX = sqrt(aa)
                    val semiY = sqrt(bb)
                    val major = maxOf(semiX, semiY)
                    val minor = minOf(semiX, semiY)
                    val focal = sqrt(abs(major * major - minor * minor))
                    val ecc = focal / major
                    steps.add(
                        Step(
                            "Standard form",
                            "\\frac{(X)^{2}}{${Fmt.latexNum(aa)}} + \\frac{(Y)^{2}}{${Fmt.latexNum(bb)}} = 1"
                        )
                    )
                    steps.add(Step("Centre", "(X,Y) = (${Fmt.latexNum(h)},\\, ${Fmt.latexNum(k)})"))
                    steps.add(Step("Semi-axes", "a = ${Fmt.latexNum(semiX)},\\; b = ${Fmt.latexNum(semiY)}"))
                    if (kind == Kind.ELLIPSE) {
                        steps.add(Step("Focal distance", "c = \\sqrt{a^{2}-b^{2}} = ${Fmt.latexNum(focal)}"))
                        steps.add(Step("Eccentricity", "e = c/a = ${Fmt.latexNum(ecc)}"))
                        steps.add(Step("Vertices", "(\\pm a, 0),\\; (0, \\pm b) \\text{ in the rotated frame}"))
                    }
                    val summary = if (kind == Kind.CIRCLE)
                        "Circle: centre (${Fmt.num(cx)}, ${Fmt.num(cy)}), r = ${Fmt.num(semiX, 8)}"
                    else "Ellipse: centre (${Fmt.num(cx)}, ${Fmt.num(cy)}), a = ${Fmt.num(major, 8)}, b = ${Fmt.num(minor, 8)}, e = ${Fmt.num(ecc, 6)}"
                    SolveResult(
                        title = "Conic",
                        summary = summary,
                        latex = if (kind == Kind.CIRCLE)
                            "($x - ${Fmt.latexNum(cx)})^{2} + ($y - ${Fmt.latexNum(cy)})^{2} = ${Fmt.latexNum(semiX * semiX)}"
                        else "\\frac{X^{2}}{${Fmt.latexNum(aa)}} + \\frac{Y^{2}}{${Fmt.latexNum(bb)}} = 1",
                        steps = steps,
                        exact = true
                    )
                }
            }
            Kind.HYPERBOLA -> {
                val aa = -const / a2
                val bb = -const / c2
                val (posA, posB) = if (aa > 0) aa to -bb else -aa to bb
                if (posA <= 0 || posB <= 0) {
                    steps.add(Step("Conclusion", "Degenerate hyperbola (two intersecting lines or a point)"))
                    return SolveResult(title = "Conic", summary = "Degenerate hyperbola", steps = steps, exact = true)
                }
                val semiT = sqrt(posA)
                val semiC = sqrt(posB)
                val focal = sqrt(posA + posB)
                val ecc = focal / semiT
                val slope = semiC / semiT
                steps.add(
                    Step(
                        "Standard form",
                        "\\frac{X^{2}}{${Fmt.latexNum(posA)}} - \\frac{Y^{2}}{${Fmt.latexNum(posB)}} = 1"
                    )
                )
                steps.add(Step("Centre", "(X,Y) = (${Fmt.latexNum(h)},\\, ${Fmt.latexNum(k)})"))
                steps.add(Step("Semi-transverse / conjugate axes", "a = ${Fmt.latexNum(semiT)},\\; b = ${Fmt.latexNum(semiC)}"))
                steps.add(Step("Focal distance", "c = ${Fmt.latexNum(focal)}"))
                steps.add(Step("Eccentricity", "e = ${Fmt.latexNum(ecc)}"))
                steps.add(
                    Step(
                        "Asymptotes",
                        "Y = \\pm ${Fmt.latexNum(slope)}\\,(X - (${Fmt.latexNum(h)})) + ${Fmt.latexNum(k)}"
                    )
                )
                SolveResult(
                    title = "Conic",
                    summary = "Hyperbola: centre (${Fmt.num(cx)}, ${Fmt.num(cy)}), a = ${Fmt.num(semiT, 8)}, b = ${Fmt.num(semiC, 8)}, e = ${Fmt.num(ecc, 6)}, asymptote slope ±${Fmt.num(slope, 6)}",
                    latex = "\\frac{X^{2}}{${Fmt.latexNum(posA)}} - \\frac{Y^{2}}{${Fmt.latexNum(posB)}} = 1",
                    steps = steps,
                    exact = true
                )
            }
            else -> {
                // Parabola: exactly one quadratic coefficient is zero
                val horizontal = abs(a2) < 1e-12
                val quad = if (horizontal) c2 else a2
                val lin = if (horizontal) e2 else d2
                val shift = -lin / (2 * quad)
                var vx: Double
                var vy: Double
                val p: Double
                if (horizontal) {
                    vy = shift
                    if (abs(d2) < 1e-12) {
                        return SolveResult(
                            title = "Conic",
                            summary = "Degenerate parabola (the equation describes a line or a point)",
                            steps = steps,
                            exact = true
                        )
                    }
                    val g = f2 - c2 * vy * vy
                    vx = -g / d2
                    p = -d2 / (4 * c2)
                } else {
                    vx = shift
                    if (abs(e2) < 1e-12) {
                        return SolveResult(
                            title = "Conic",
                            summary = "Degenerate parabola (the equation describes a line or a point)",
                            steps = steps,
                            exact = true
                        )
                    }
                    val g = f2 - a2 * vx * vx
                    vy = -g / e2
                    p = -e2 / (4 * a2)
                }
                val xv = vx * cs - vy * sn
                val yv = vx * sn + vy * cs
                val focusX: Double
                val focusY: Double
                val directrix: String
                val axis: String
                if (horizontal) {
                    focusX = vx + p; focusY = vy
                    directrix = "X = ${Fmt.num(vx - p, 8)} (rotated frame)"
                    axis = "Y = ${Fmt.num(vy, 8)} (rotated frame)"
                } else {
                    focusX = vx; focusY = vy + p
                    directrix = "Y = ${Fmt.num(vy - p, 8)} (rotated frame)"
                    axis = "X = ${Fmt.num(vx, 8)} (rotated frame)"
                }
                steps.add(Step("Completed square", "\\left(${if (horizontal) "Y" else "X"} - ${Fmt.latexNum(shift)}\\right)^{2} = ${Fmt.latexNum(-4 * p)}\\,${if (horizontal) "\\left(X - ${Fmt.latexNum(vx)}\\right)" else "\\left(Y - ${Fmt.latexNum(vy)}\\right)"}"))
                steps.add(Step("Vertex (rotated frame)", "(${Fmt.latexNum(vx)},\\, ${Fmt.latexNum(vy)})"))
                steps.add(Step("Vertex (original frame)", "(${Fmt.latexNum(xv)},\\, ${Fmt.latexNum(yv)})"))
                steps.add(Step("Focal parameter", "p = ${Fmt.latexNum(p)}"))
                steps.add(Step("Focus (rotated frame)", "(${Fmt.latexNum(focusX)},\\, ${Fmt.latexNum(focusY)})"))
                steps.add(Step("Directrix", directrix))
                steps.add(Step("Axis of symmetry", axis))
                steps.add(Step("Opening direction", if (p > 0) (if (horizontal) "towards +X" else "towards +Y") else (if (horizontal) "towards −X" else "towards −Y")))
                notes.forEach { steps.add(Step("Note", it)) }
                SolveResult(
                    title = "Conic",
                    summary = "Parabola: vertex (${Fmt.num(xv, 8)}, ${Fmt.num(yv, 8)}), p = ${Fmt.num(p, 8)}, focus (${Fmt.num(focusX, 8)}, ${Fmt.num(focusY, 8)})",
                    latex = "\\left(${if (horizontal) "Y" else "X"} - ${Fmt.latexNum(shift)}\\right)^{2} = ${Fmt.latexNum(-4 * p)}\\,${if (horizontal) "\\left(X - ${Fmt.latexNum(vx)}\\right)" else "\\left(Y - ${Fmt.latexNum(vy)}\\right)"}",
                    steps = steps,
                    exact = true
                )
            }
        }
    }

    fun analyzeInput(input: String, x: String = "x", y: String = "y"): SolveResult {
        return try {
            val text = input.trim()
            val expr = if (text.contains('=')) {
                val eq = Parser.parseEquation(text)
                eq.zeroForm
            } else Parser.parse(text)
            val coeffs = coefficients(expr, x, y)
                ?: return SolveResult.fail(
                    "Conic",
                    "التعبير ليس معادلة من الدرجة الثانية في $x و$y / not a second degree equation in $x and $y"
                )
            analyze(coeffs, x, y)
        } catch (e: Exception) {
            SolveResult.fail("Conic", e.message ?: "error")
        }
    }
}
