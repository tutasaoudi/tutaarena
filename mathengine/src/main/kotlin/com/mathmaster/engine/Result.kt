package com.mathmaster.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.floor

/** One line of a step-by-step solution. */
data class Step(
    val title: String,
    val latex: String = "",
    val note: String = ""
)

/**
 * Result of every engine operation.
 * [exact] is false whenever the answer is a numerical approximation,
 * [ok] is false when the problem could not be solved.
 */
data class SolveResult(
    val title: String,
    val steps: List<Step> = emptyList(),
    val summary: String = "",
    val latex: String = "",
    val exact: Boolean = true,
    val ok: Boolean = true,
    val error: String? = null
) {
    companion object {
        fun fail(title: String, message: String) =
            SolveResult(title = title, ok = false, exact = false, error = message, summary = message)

        fun ok(title: String, summary: String, latex: String = "", steps: List<Step> = emptyList(), exact: Boolean = true) =
            SolveResult(title = title, summary = summary, latex = latex, steps = steps, exact = exact)
    }
}

class MathException(message: String) : Exception(message)

object Fmt {

    fun num(x: Double, digits: Int = 6): String {
        if (x.isNaN()) return "NaN"
        if (x.isInfinite()) return if (x > 0) "∞" else "-∞"
        if (x == 0.0) return "0"
        val ax = abs(x)
        if (ax >= 1e7 || ax < 1e-5) {
            val s = String.format(java.util.Locale.US, "%.${(digits - 1).coerceAtLeast(1)}e", x)
            return s.replace("e+", "e").replace("E", "e")
        }
        val bd = BigDecimal.valueOf(x).round(MathContext(digits, RoundingMode.HALF_UP))
        var s = bd.stripTrailingZeros().toPlainString()
        if (s.contains('.')) s = s.trimEnd('0').trimEnd('.')
        return if (s == "-0") "0" else s
    }

    /** Exact-looking rational representation of a double, or null. */
    fun rational(x: Double, maxDen: Long = 100000): String? {
        if (!x.isFinite()) return null
        if (abs(x) < 1e-13) return "0"
        val sign = if (x < 0) -1L else 1L
        val v = abs(x)
        var h1 = 1L; var h0 = 0L; var k1 = 0L; var k0 = 1L
        var b = v
        for (i in 0 until 40) {
            val a = floor(b).toLong()
            val h2 = a * h1 + h0
            val k2 = a * k1 + k0
            h0 = h1; h1 = h2; k0 = k1; k1 = k2
            if (k1 > maxDen || h1 > 1_000_000_000_000L) break
            if (abs(v - h1.toDouble() / k1) < 1e-11) {
                val n = sign * h1
                return if (k1 == 1L) n.toString() else "$n/$k1"
            }
            val frac = b - a
            if (frac < 1e-12) break
            b = 1.0 / frac
        }
        return null
    }

    /** Human friendly number: prefers exact rationals, then decimals. */
    fun smart(x: Double): String {
        if (!x.isFinite()) return num(x)
        val r = rational(x)
        if (r != null && r.contains('/')) return r
        if (abs(x - Math.PI) < 1e-12) return "π"
        if (abs(x + Math.PI) < 1e-12) return "-π"
        if (abs(x - Math.E) < 1e-12) return "e"
        return num(x)
    }

    fun latexNum(x: Double): String {
        if (x.isNaN() || x.isInfinite()) return num(x)
        val r = rational(x)
        if (r != null && r.contains('/')) {
            val parts = r.split('/')
            return "\\frac{${parts[0]}}{${parts[1]}}"
        }
        return num(x)
    }

    fun latex(x: Double): String {
        val r = rational(x)
        if (r != null && r.contains('/')) {
            val (a, b) = r.split('/')
            return "\\frac{$a}{$b}"
        }
        return num(x)
    }

    /** Expresses a value as a rational multiple of π when possible. */
    fun piForm(x: Double): String? {
        if (!x.isFinite()) return null
        val r = rational(x / Math.PI, 5000) ?: return null
        return when {
            r == "0" -> "0"
            r == "1" -> "π"
            r == "-1" -> "-π"
            r.contains('/') -> {
                val parts = r.split('/')
                val num = if (parts[0] == "1") "" else if (parts[0] == "-1") "-" else parts[0]
                "${num}π/${parts[1]}"
            }
            else -> "$r π"
        }
    }

    fun signed(x: Double, digits: Int = 6): String = if (x < 0) num(x, digits) else "+" + num(x, digits)
}

/** Utility: is a value (nearly) an integer? */
fun nearInt(x: Double, eps: Double = 1e-9): Boolean = abs(x - Math.rint(x)) < eps
