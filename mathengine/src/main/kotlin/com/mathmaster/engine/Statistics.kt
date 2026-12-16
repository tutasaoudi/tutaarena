package com.mathmaster.engine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** Descriptive statistics, probability distributions and inference. */
object Statistics {

    fun parseData(text: String): DoubleArray {
        val cleaned = Parser.normalize(text)
        return cleaned.split(',', ' ', '\n', ';', '\t')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map {
                it.toDoubleOrNull() ?: Eval.eval(Parser.parse(it), emptyMap())
            }
            .toDoubleArray()
    }

    fun describe(data: DoubleArray): SolveResult {
        if (data.isEmpty()) return SolveResult.fail("Statistics", "لا توجد بيانات / no data")
        val n = data.size
        val sorted = data.sortedArray()
        val mean = data.average()
        val median = if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2
        val mode: Double? = data.toList().groupingBy { it }.eachCount().maxByOrNull { it.value }
            ?.let { if (it.value > 1) it.key else null }
        val varSample = if (n > 1) data.sumOf { (it - mean) * (it - mean) } / (n - 1) else 0.0
        val varPop = data.sumOf { (it - mean) * (it - mean) } / n
        val sdSample = sqrt(varSample)
        val sdPop = sqrt(varPop)
        fun percentile(p: Double): Double {
            if (n == 1) return sorted[0]
            val idx = p * (n - 1)
            val lo = Math.floor(idx).toInt()
            val hi = Math.ceil(idx).toInt()
            return if (lo == hi) sorted[lo] else sorted[lo] + (idx - lo) * (sorted[hi] - sorted[lo])
        }
        val q1 = percentile(0.25)
        val q3 = percentile(0.75)
        val iqr = q3 - q1
        val skew = if (sdSample > 0) data.sumOf { Math.pow((it - mean) / sdSample, 3.0) } * n / ((n - 1.0) * (n - 2.0)) else Double.NaN
        val kurt = if (n > 3 && varSample > 0) {
            data.sumOf { Math.pow((it - mean) / sdSample, 4.0) } * n * (n + 1) / ((n - 1.0) * (n - 2.0) * (n - 3.0)) -
                3.0 * (n - 1.0) * (n - 1.0) / ((n - 2.0) * (n - 3.0))
        } else Double.NaN

        val steps = listOf(
            Step("Number of values", "$n"),
            Step("Sum", Fmt.num(data.sum(), 10)),
            Step("Mean", "\\bar x = \\frac{\\sum x_i}{n} = ${Fmt.latexNum(mean)}"),
            Step("Median", Fmt.latexNum(median)),
            Step("Mode", mode?.let { Fmt.latexNum(it) } ?: "no mode"),
            Step("Sample variance", "s^{2} = \\frac{\\sum (x_i-\\bar x)^{2}}{n-1} = ${Fmt.latexNum(varSample)}"),
            Step("Population variance", "\\sigma^{2} = ${Fmt.latexNum(varPop)}"),
            Step("Standard deviation (sample)", "s = ${Fmt.latexNum(sdSample)}"),
            Step("Standard deviation (population)", "\\sigma = ${Fmt.latexNum(sdPop)}"),
            Step("Quartiles", "Q_1 = ${Fmt.latexNum(q1)},\\; Q_2 = ${Fmt.latexNum(median)},\\; Q_3 = ${Fmt.latexNum(q3)}"),
            Step("IQR", "${Fmt.latexNum(iqr)}"),
            Step("Range", "${Fmt.latexNum(sorted.first())} … ${Fmt.latexNum(sorted.last())}"),
            Step("Skewness / excess kurtosis", "${Fmt.num(skew, 6)} / ${Fmt.num(kurt, 6)}")
        )
        return SolveResult(
            title = "Descriptive statistics",
            summary = "x̄ = ${Fmt.num(mean, 8)}, s = ${Fmt.num(sdSample, 8)}, median = ${Fmt.num(median, 8)}, n = $n",
            latex = "\\bar x = ${Fmt.latexNum(mean)},\\; s = ${Fmt.latexNum(sdSample)},\\; \\tilde x = ${Fmt.latexNum(median)}",
            steps = steps
        )
    }

    data class Regression(val slope: Double, val intercept: Double, val r: Double, val r2: Double)

    /** Slope/intercept/correlation only, used by the graphing screen. */
    fun regressionParams(x: DoubleArray, y: DoubleArray): Regression? {
        if (x.size != y.size || x.size < 2) return null
        val mx = x.average()
        val my = y.average()
        val sxx = x.sumOf { (it - mx) * (it - mx) }
        val syy = y.sumOf { (it - my) * (it - my) }
        val sxy = x.indices.sumOf { (x[it] - mx) * (y[it] - my) }
        if (abs(sxx) < 1e-14) return null
        val slope = sxy / sxx
        val intercept = my - slope * mx
        val r = if (syy > 1e-14) sxy / sqrt(sxx * syy) else 0.0
        return Regression(slope, intercept, r, r * r)
    }

    fun linearRegression(x: DoubleArray, y: DoubleArray): SolveResult {
        if (x.size != y.size || x.size < 2) return SolveResult.fail("Regression", "عدد القيم غير متساوٍ أو أقل من 2")
        val n = x.size
        val mx = x.average()
        val my = y.average()
        val sxx = x.sumOf { (it - mx) * (it - mx) }
        val syy = y.sumOf { (it - my) * (it - my) }
        val sxy = x.indices.sumOf { (x[it] - mx) * (y[it] - my) }
        if (abs(sxx) < 1e-14) return SolveResult.fail("Regression", "قيم x ثابتة — لا يمكن حساب الميل")
        val slope = sxy / sxx
        val intercept = my - slope * mx
        val r = sxy / sqrt(sxx * syy)
        val r2 = r * r
        val residuals = x.indices.map { y[it] - (slope * x[it] + intercept) }
        val sse = residuals.sumOf { it * it }
        return SolveResult(
            title = "Linear regression",
            summary = "y = ${Fmt.num(slope, 8)}x + ${Fmt.num(intercept, 8)}, r = ${Fmt.num(r, 8)}, R² = ${Fmt.num(r2, 8)}",
            latex = "\\hat y = ${Fmt.latexNum(slope)}\\,x + ${Fmt.latexNum(intercept)},\\; r = ${Fmt.latexNum(r)}",
            steps = listOf(
                Step("Means", "\\bar x = ${Fmt.latexNum(mx)},\\; \\bar y = ${Fmt.latexNum(my)}"),
                Step("Slope", "m = \\frac{S_{xy}}{S_{xx}} = ${Fmt.latexNum(slope)}"),
                Step("Intercept", "b = \\bar y - m\\bar x = ${Fmt.latexNum(intercept)}"),
                Step("Correlation", "r = \\frac{S_{xy}}{\\sqrt{S_{xx}S_{yy}}} = ${Fmt.latexNum(r)}"),
                Step("Coefficient of determination", "R^{2} = ${Fmt.latexNum(r2)}"),
                Step("Sum of squared residuals", Fmt.latexNum(sse)),
                Step("Interpretation", when {
                    abs(r) < 0.3 -> "weak linear relation"
                    abs(r) < 0.7 -> "moderate linear relation"
                    else -> "strong linear relation"
                } + if (r < 0) " (negative)" else " (positive)")
            )
        )
    }

    fun normalCdf(x: Double, mean: Double = 0.0, sd: Double = 1.0): Double {
        if (sd <= 0) return Double.NaN
        return 0.5 * (1 + Eval.erf((x - mean) / (sd * sqrt(2.0))))
    }

    fun normalPdf(x: Double, mean: Double = 0.0, sd: Double = 1.0): Double =
        if (sd <= 0) Double.NaN else exp(-0.5 * Math.pow((x - mean) / sd, 2.0)) / (sd * sqrt(2 * Math.PI))

    fun normal(mean: Double, sd: Double, x: Double, lower: Double? = null, upper: Double? = null): SolveResult {
        if (sd <= 0) return SolveResult.fail("Normal distribution", "الانحراف المعياري يجب أن يكون موجباً")
        val z = (x - mean) / sd
        val pdf = normalPdf(x, mean, sd)
        val cdf = normalCdf(x, mean, sd)
        val interval = if (lower != null && upper != null)
            normalCdf(upper, mean, sd) - normalCdf(lower, mean, sd) else null
        val steps = mutableListOf(
            Step("Parameters", "\\mu = ${Fmt.latexNum(mean)},\\; \\sigma = ${Fmt.latexNum(sd)}"),
            Step("z-score", "z = \\frac{x-\\mu}{\\sigma} = ${Fmt.latexNum(z)}"),
            Step("Density", "f(x) = \\frac{1}{\\sigma\\sqrt{2\\pi}} e^{-z^{2}/2} = ${Fmt.latexNum(pdf)}"),
            Step("Cumulative", "P(X \\le ${Fmt.latexNum(x)}) = ${Fmt.latexNum(cdf)}")
        )
        if (interval != null) {
            steps.add(Step("Interval probability", "P(${Fmt.latexNum(lower!!)} \\le X \\le ${Fmt.latexNum(upper!!)}) = ${Fmt.latexNum(interval)}"))
        }
        return SolveResult(
            title = "Normal distribution",
            summary = "z = ${Fmt.num(z, 6)}, f(x) = ${Fmt.num(pdf, 8)}, P(X≤x) = ${Fmt.num(cdf, 8)}" +
                (interval?.let { ", P(a≤X≤b) = ${Fmt.num(it, 8)}" } ?: ""),
            steps = steps,
            exact = false
        )
    }

    fun binomial(n: Int, p: Double, k: Int): SolveResult {
        if (n < 0 || k < 0 || k > n || p < 0 || p > 1) return SolveResult.fail("Binomial", "معاملات غير صالحة")
        val pmf = combination(n, k) * Math.pow(p, k.toDouble()) * Math.pow(1 - p, (n - k).toDouble())
        val cdf = (0..k).sumOf { combination(n, it) * Math.pow(p, it.toDouble()) * Math.pow(1 - p, (n - it).toDouble()) }
        return SolveResult(
            title = "Binomial distribution",
            summary = "P(X = $k) = ${Fmt.num(pmf, 10)}, P(X ≤ $k) = ${Fmt.num(cdf, 10)}",
            latex = "P(X=k) = \\binom{n}{k}p^{k}(1-p)^{n-k} = ${Fmt.latexNum(pmf)}",
            steps = listOf(
                Step("Parameters", "n = $n,\\; p = ${Fmt.latexNum(p)},\\; k = $k"),
                Step("Binomial coefficient", "\\binom{$n}{$k} = ${Fmt.latexNum(combination(n, k))}"),
                Step("PMF", Fmt.latexNum(pmf)),
                Step("CDF", Fmt.latexNum(cdf)),
                Step("Mean / variance", "np = ${Fmt.latexNum(n * p)},\\; np(1-p) = ${Fmt.latexNum(n * p * (1 - p))}")
            )
        )
    }

    fun combination(n: Int, k: Int): Double {
        if (k < 0 || k > n) return 0.0
        var result = 1.0
        for (i in 1..minOf(k, n - k)) result = result * (n - k + i) / i
        return Math.rint(result).let { if (abs(result - it) < 1e-9) it else result }
    }

    fun uniform(a: Double, b: Double, x: Double): SolveResult {
        if (b <= a) return SolveResult.fail("Uniform", "يجب أن يكون a < b")
        val pdf = if (x in a..b) 1.0 / (b - a) else 0.0
        val cdf = ((x - a) / (b - a)).coerceIn(0.0, 1.0)
        return SolveResult(
            title = "Uniform distribution",
            summary = "f(x) = ${Fmt.num(pdf, 8)}, F(x) = ${Fmt.num(cdf, 8)}, mean = ${Fmt.num((a + b) / 2)}",
            steps = listOf(
                Step("Support", "[${Fmt.latexNum(a)}, ${Fmt.latexNum(b)}]"),
                Step("Density", "f(x) = \\frac{1}{b-a} = ${Fmt.latexNum(1.0 / (b - a))}"),
                Step("CDF", "F(${Fmt.latexNum(x)}) = ${Fmt.latexNum(cdf)}"),
                Step("Mean / variance", "\\frac{a+b}{2} = ${Fmt.latexNum((a + b) / 2)},\\; \\frac{(b-a)^{2}}{12} = ${Fmt.latexNum((b - a) * (b - a) / 12)}")
            )
        )
    }

    fun confidenceInterval(mean: Double, sd: Double, n: Int, level: Double = 0.95): SolveResult {
        if (n <= 1) return SolveResult.fail("Confidence interval", "حجم العينة يجب أن يكون أكبر من 1")
        val z = inverseNormal((1 + level) / 2)
        val se = sd / sqrt(n.toDouble())
        val margin = z * se
        return SolveResult(
            title = "Confidence interval for the mean",
            summary = "[${Fmt.num(mean - margin, 8)}, ${Fmt.num(mean + margin, 8)}] at ${Fmt.num(level * 100, 4)}%",
            latex = "\\bar x \\pm z_{${Fmt.num((1 + level) / 2, 4)}} \\frac{s}{\\sqrt n} = ${Fmt.latexNum(mean)} \\pm ${Fmt.latexNum(margin)}",
            steps = listOf(
                Step("Inputs", "\\bar x = ${Fmt.latexNum(mean)},\\; s = ${Fmt.latexNum(sd)},\\; n = $n"),
                Step("Critical value", "z = ${Fmt.latexNum(z)}"),
                Step("Standard error", "SE = s/\\sqrt n = ${Fmt.latexNum(se)}"),
                Step("Margin of error", "${Fmt.latexNum(margin)}"),
                Step("Note", "Large-sample (z) interval; for small samples with unknown σ use the t distribution.")
            ),
            exact = false
        )
    }

    /** Inverse standard normal CDF (Acklam's rational approximation + one Newton step). */
    fun inverseNormal(p: Double): Double {
        if (p <= 0.0 || p >= 1.0) return Double.NaN
        val a = doubleArrayOf(
            -3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02,
            1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00
        )
        val b = doubleArrayOf(
            -5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02,
            6.680131188771972e+01, -1.328068155288572e+01
        )
        val c = doubleArrayOf(
            -7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00,
            -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00
        )
        val d = doubleArrayOf(
            7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00, 3.754408661907416e+00
        )
        val plow = 0.02425
        var x: Double
        if (p < plow) {
            val q = sqrt(-2 * ln(p))
            x = (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1)
        } else if (p > 1 - plow) {
            val q = sqrt(-2 * ln(1 - p))
            x = -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5]) /
                ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1)
        } else {
            val q = p - 0.5
            val r = q * q
            x = (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q /
                (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1)
        }
        // one refinement step
        val e = normalCdf(x) - p
        x -= e / normalPdf(x)
        return x
    }

    fun zTest(sampleMean: Double, sd: Double, n: Int, mu0: Double, alpha: Double = 0.05, twoTailed: Boolean = true): SolveResult {
        if (n <= 1 || sd <= 0) return SolveResult.fail("Hypothesis test", "معاملات غير صالحة")
        val se = sd / sqrt(n.toDouble())
        val z = (sampleMean - mu0) / se
        val pValue = if (twoTailed) 2 * (1 - normalCdf(abs(z))) else 1 - normalCdf(z)
        val zCrit = inverseNormal(if (twoTailed) 1 - alpha / 2 else 1 - alpha)
        val reject = pValue < alpha
        return SolveResult(
            title = "One-sample z-test",
            summary = "z = ${Fmt.num(z, 6)}, p = ${Fmt.num(pValue, 6)} → ${if (reject) "reject H₀" else "fail to reject H₀"}",
            latex = "z = \\frac{\\bar x - \\mu_0}{s/\\sqrt n} = ${Fmt.latexNum(z)},\\; p = ${Fmt.latexNum(pValue)}",
            steps = listOf(
                Step("Hypotheses", if (twoTailed) "H_0: \\mu = ${Fmt.latexNum(mu0)},\\; H_1: \\mu \\ne ${Fmt.latexNum(mu0)}" else "H_0: \\mu = ${Fmt.latexNum(mu0)},\\; H_1: \\mu > ${Fmt.latexNum(mu0)}"),
                Step("Test statistic", "z = ${Fmt.latexNum(z)}"),
                Step("Critical value", "z_{crit} = ${Fmt.latexNum(zCrit)}"),
                Step("p-value", Fmt.latexNum(pValue)),
                Step("Decision", if (reject) "p < α → reject H₀" else "p ≥ α → fail to reject H₀")
            ),
            exact = false
        )
    }

    fun tCdf(t: Double, df: Int): Double {
        if (df <= 0) return Double.NaN
        val c = Math.exp(lgamma((df + 1) / 2.0) - lgamma(df / 2.0)) / sqrt(df * Math.PI)
        val integrand = { x: Double -> c * Math.pow(1 + x * x / df, -(df + 1) / 2.0) }
        val area = Numerics.adaptiveSimpson(integrand, -60.0, t.coerceIn(-60.0, 60.0), 1e-11)
        return (0.5 + area).coerceIn(0.0, 1.0)
    }

    fun tTest(sampleMean: Double, sd: Double, n: Int, mu0: Double, alpha: Double = 0.05, twoTailed: Boolean = true): SolveResult {
        if (n <= 1 || sd <= 0) return SolveResult.fail("t-test", "معاملات غير صالحة")
        val df = n - 1
        val se = sd / sqrt(n.toDouble())
        val t = (sampleMean - mu0) / se
        val pValue = if (twoTailed) 2 * (1 - tCdf(abs(t), df)) else 1 - tCdf(t, df)
        val reject = pValue < alpha
        return SolveResult(
            title = "One-sample t-test",
            summary = "t = ${Fmt.num(t, 6)}, df = $df, p = ${Fmt.num(pValue, 6)} → ${if (reject) "reject H₀" else "fail to reject H₀"}",
            latex = "t = \\frac{\\bar x - \\mu_0}{s/\\sqrt n} = ${Fmt.latexNum(t)},\\; df = $df",
            steps = listOf(
                Step("Hypotheses", if (twoTailed) "H_0: \\mu = ${Fmt.latexNum(mu0)},\\; H_1: \\mu \\ne ${Fmt.latexNum(mu0)}" else "H_0: \\mu = ${Fmt.latexNum(mu0)},\\; H_1: \\mu > ${Fmt.latexNum(mu0)}"),
                Step("Degrees of freedom", "$df"),
                Step("Statistic", "t = ${Fmt.latexNum(t)}"),
                Step("p-value", "p = ${Fmt.latexNum(pValue)} (t distribution, numerical integration)"),
                Step("Decision", if (reject) "reject H₀ at α = $alpha" else "fail to reject H₀ at α = $alpha")
            ),
            exact = false
        )
    }

    fun lgamma(x: Double): Double {
        // Lanczos
        val g = doubleArrayOf(
            676.5203681218851, -1259.1392167224028, 771.32342877765313,
            -176.61502916214059, 12.507343278686905, -0.13857109526572012,
            9.9843695780195716e-6, 1.5056327351493116e-7
        )
        if (x < 0.5) return ln(Math.abs(Math.PI / Math.sin(Math.PI * x))) - lgamma(1 - x)
        val z = x - 1
        var a = 0.99999999999980993
        val t = z + 7.5
        for (i in g.indices) a += g[i] / (z + i + 1)
        return 0.5 * ln(2 * Math.PI) + (z + 0.5) * ln(t) - t + ln(a)
    }

    fun conditionalProbability(pIntersection: Double, pCondition: Double): SolveResult {
        if (pCondition <= 0) return SolveResult.fail("Conditional probability", "P(B) يجب أن يكون موجباً")
        val p = pIntersection / pCondition
        return SolveResult(
            title = "Conditional probability",
            summary = "P(A|B) = ${Fmt.num(p, 10)}",
            latex = "P(A\\mid B) = \\frac{P(A \\cap B)}{P(B)} = ${Fmt.latexNum(p)}",
            steps = listOf(
                Step("Formula", "P(A\\mid B) = \\frac{P(A \\cap B)}{P(B)}"),
                Step("Substitution", "\\frac{${Fmt.latexNum(pIntersection)}}{${Fmt.latexNum(pCondition)}}"),
                Step("Independence check", if (abs(p - pIntersection / pCondition) < 1e-12) "computed directly from the definition" else "")
            )
        )
    }
}
