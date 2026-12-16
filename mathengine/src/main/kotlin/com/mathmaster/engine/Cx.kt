package com.mathmaster.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Immutable complex number with the usual algebraic operations. */
data class Cx(val re: Double, val im: Double = 0.0) {

    operator fun plus(o: Cx) = Cx(re + o.re, im + o.im)
    operator fun minus(o: Cx) = Cx(re - o.re, im - o.im)
    operator fun times(o: Cx) = Cx(re * o.re - im * o.im, re * o.im + im * o.re)

    operator fun div(o: Cx): Cx {
        val d = o.re * o.re + o.im * o.im
        if (d == 0.0) throw MathException("القسمة على صفر في الأعداد المركبة / division by zero")
        return Cx((re * o.re + im * o.im) / d, (im * o.re - re * o.im) / d)
    }

    operator fun unaryMinus() = Cx(-re, -im)

    fun abs(): Double = hypot(re, im)
    fun arg(): Double = atan2(im, re)
    fun conj() = Cx(re, -im)
    fun isReal(eps: Double = 1e-10) = abs(im) < eps

    fun sqrt(): Cx {
        val r = abs()
        if (r == 0.0) return Cx(0.0, 0.0)
        val rePart = sqrt((r + re) / 2.0)
        val imPart = sqrt((r - re) / 2.0)
        return if (im >= 0) Cx(rePart, imPart) else Cx(rePart, -imPart)
    }

    fun exp(): Cx = Cx(exp(re) * cos(im), exp(re) * sin(im))

    fun ln(): Cx {
        if (re == 0.0 && im == 0.0) throw MathException("ln(0) غير معرف / undefined")
        return Cx(ln(abs()), arg())
    }

    fun log10(): Cx = ln().let { Cx(it.re / ln(10.0), it.im / ln(10.0)) }

    fun pow(n: Int): Cx {
        if (n == 0) return Cx(1.0, 0.0)
        var base = this
        var e = n
        if (e < 0) { base = Cx(1.0, 0.0) / base; e = -e }
        var result = Cx(1.0, 0.0)
        var b = base
        var k = e
        while (k > 0) {
            if (k and 1 == 1) result *= b
            b *= b
            k = k shr 1
        }
        return result
    }

    fun pow(w: Cx): Cx = powCx(w)

    private fun powCx(w: Cx): Cx {
        if (this.re == 0.0 && this.im == 0.0) return if (w.re == 0.0 && w.im == 0.0) Cx(1.0) else Cx(0.0)
        val l = ln()
        val p = l * w
        return Cx(exp(p.re) * cos(p.im), exp(p.re) * sin(p.im))
    }

    fun sin(): Cx = Cx(sin(re) * cosh(im), cos(re) * sinh(im))
    fun cos(): Cx = Cx(cos(re) * cosh(im), -sin(re) * sinh(im))
    fun tan(): Cx = sin() / cos()
    fun sinh(): Cx = Cx(sinh(re) * cos(im), cosh(re) * sin(im))
    fun cosh(): Cx = Cx(cosh(re) * cos(im), sinh(re) * sin(im))
    fun tanh(): Cx = sinh() / cosh()

    fun toStringPolar(): String {
        val r = Fmt.num(abs())
        val deg = Math.toDegrees(arg())
        return "r = $r , θ = ${Fmt.num(deg, 5)}° (${Fmt.num(arg(), 5)} rad)"
    }

    override fun toString(): String {
        if (isReal()) return Fmt.num(re)
        if (abs(re) < 1e-12) return "${Fmt.num(im)}i"
        val sign = if (im < 0) "-" else "+"
        return "${Fmt.num(re)} $sign ${Fmt.num(abs(im))}i"
    }

    fun toLatex(): String {
        if (isReal()) return Fmt.latexNum(re)
        if (abs(re) < 1e-12) return "${Fmt.latexNum(im)}i"
        val sign = if (im < 0) "-" else "+"
        return "${Fmt.latexNum(re)} $sign ${Fmt.latexNum(abs(im))}i"
    }

    companion object {
        val ZERO = Cx(0.0, 0.0)
        val ONE = Cx(1.0, 0.0)
        val I = Cx(0.0, 1.0)
        fun of(re: Double) = Cx(re, 0.0)
        fun polar(r: Double, theta: Double) = Cx(r * cos(theta), r * sin(theta))

        /** All n distinct n-th roots of z. */
        fun roots(z: Cx, n: Int): List<Cx> {
            require(n >= 1)
            val r = z.abs()
            val t = z.arg()
            return (0 until n).map { k ->
                val ang = (t + 2.0 * Math.PI * k) / n
                Cx(Math.pow(r, 1.0 / n) * cos(ang), Math.pow(r, 1.0 / n) * sin(ang))
            }
        }
    }
}

private fun cosh(x: Double) = (exp(x) + exp(-x)) / 2.0
private fun sinh(x: Double) = (exp(x) - exp(-x)) / 2.0
