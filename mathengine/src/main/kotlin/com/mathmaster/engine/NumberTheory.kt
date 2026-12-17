package com.mathmaster.engine

import java.math.BigInteger

/**
 * Integer factorisation and arithmetic-function lab.
 *
 * The algorithm pipeline follows the strategy set of the Dudhhddhdh
 * factorisation lab (github.com/drsaoudimo/Dudhhddhdh):
 *
 *  1. small-prime trial division (sieve),
 *  2. deterministic Miller–Rabin with the bases 2,3,5,…,37 (exact below 2^64,
 *     probabilistic above — which is reported honestly),
 *  3. perfect-power reduction,
 *  4. Fermat's difference-of-squares method (good for close factors),
 *  5. Pollard's p−1 (stage 1),
 *  6. CFRAC-style continued-fraction congruence search,
 *  7. Brent's variant of Pollard's rho (seed x0 = 2, c = 1) under a time budget.
 *
 * Everything runs locally with java.math.BigInteger; no network, no CAS.
 */
object NumberTheory {

    private val ZERO: BigInteger = BigInteger.ZERO
    private val ONE: BigInteger = BigInteger.ONE
    private val TWO: BigInteger = BigInteger.valueOf(2)
    private val THREE: BigInteger = BigInteger.valueOf(3)

    /** Deterministic Miller–Rabin bases for every n < 2^64. */
    private val MR_BASES: List<BigInteger> = listOf(2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37)
        .map { BigInteger.valueOf(it.toLong()) }

    /** Extra bases used only for n >= 2^64 (probabilistic, reported as such). */
    private val EXTRA_BASES: List<BigInteger> = listOf(41, 43, 47, 53, 59, 61, 67, 71, 73, 79, 83, 89, 97)
        .map { BigInteger.valueOf(it.toLong()) }

    val SIEVE_LIMIT = 100_000
    private val smallPrimes: List<Int> by lazy { sieve(SIEVE_LIMIT) }

    data class Factor(val prime: BigInteger, val exponent: Int, val method: String)

    data class Decomposition(
        val factors: List<Factor>,
        val complete: Boolean,
        val steps: List<Step>,
        val millis: Long,
        val probableOnly: Boolean
    )

    // ------------------------------------------------------------------
    // primitives
    // ------------------------------------------------------------------

    fun sieve(limit: Int): List<Int> {
        if (limit < 2) return emptyList()
        val flags = BooleanArray(limit + 1) { true }
        flags[0] = false
        flags[1] = false
        var i = 2
        while (i * i <= limit) {
            if (flags[i]) {
                var j = i * i
                while (j <= limit) {
                    flags[j] = false
                    j += i
                }
            }
            i++
        }
        val out = ArrayList<Int>()
        for (k in 2..limit) if (flags[k]) out.add(k)
        return out
    }

    /** Integer square root (Newton), safe on every Android API level. */
    fun isqrt(n: BigInteger): BigInteger {
        if (n.signum() < 0) throw MathException("الجذر التربيعي لعدد سالب / square root of a negative number")
        if (n < TWO) return n
        var x = ONE.shiftLeft((n.bitLength() + 1) / 2)
        while (true) {
            val y = x.add(n.divide(x)).shiftRight(1)
            if (y >= x) break
            x = y
        }
        while (x.multiply(x) > n) x = x.subtract(ONE)
        while (x.add(ONE).multiply(x.add(ONE)) <= n) x = x.add(ONE)
        return x
    }

    fun isPerfectSquare(n: BigInteger): BigInteger? {
        if (n.signum() < 0) return null
        val r = isqrt(n)
        return if (r.multiply(r) == n) r else null
    }

    fun modPow(base: BigInteger, exp: BigInteger, mod: BigInteger): BigInteger =
        base.mod(mod).modPow(exp, mod)

    fun gcd(a: BigInteger, b: BigInteger): BigInteger = a.abs().gcd(b.abs())

    fun lcm(a: BigInteger, b: BigInteger): BigInteger {
        if (a.signum() == 0 || b.signum() == 0) return ZERO
        return (a.divide(gcd(a, b))).multiply(b).abs()
    }

    /** Deterministic for n < 2^64; probabilistic (13 extra bases) above. */
    fun isPrime(n: BigInteger): Boolean {
        if (n < TWO) return false
        for (p in smallPrimes.take(25)) {
            val bp = BigInteger.valueOf(p.toLong())
            if (n == bp) return true
            if (n.mod(bp) == ZERO) return false
        }
        var d = n.subtract(ONE)
        var s = 0
        while (!d.testBit(0)) {
            d = d.shiftRight(1)
            s++
        }
        val bases = if (n.bitLength() <= 64) MR_BASES else MR_BASES + EXTRA_BASES
        for (a in bases) {
            if (a >= n) continue
            var x = modPow(a, d, n)
            if (x == ONE || x == n.subtract(ONE)) continue
            var composite = true
            for (r in 1 until s) {
                x = x.multiply(x).mod(n)
                if (x == n.subtract(ONE)) {
                    composite = false
                    break
                }
            }
            if (composite) return false
        }
        return true
    }

    /** True when the proof is unconditional (n < 2^64, deterministic bases). */
    fun primalityIsDeterministic(n: BigInteger): Boolean = n.bitLength() <= 64

    // ------------------------------------------------------------------
    // factorisation methods
    // ------------------------------------------------------------------

    private fun fermat(n: BigInteger, maxIterations: Int = 60_000): BigInteger? {
        if (n.mod(TWO) == ZERO) return TWO
        var a = isqrt(n)
        if (a.multiply(a) == n) return a
        a = a.add(ONE)
        var i = 0
        while (i < maxIterations) {
            val b2 = a.multiply(a).subtract(n)
            val b = isPerfectSquare(b2)
            if (b != null) {
                val p = a.subtract(b)
                if (p > ONE && p < n) return p
            }
            a = a.add(ONE)
            i++
        }
        return null
    }

    private fun pollardPm1(n: BigInteger, bound: Int = 20_000): BigInteger? {
        var a = TWO
        for (p in smallPrimes) {
            if (p > bound) break
            var power = p.toLong()
            while (power * p <= bound) power *= p
            a = modPow(a, BigInteger.valueOf(power), n)
            val g = a.subtract(ONE).gcd(n)
            if (g > ONE && g < n) return g
            if (g == n) return null
        }
        return null
    }

    /** CFRAC: convergent numerators h_k and Q_{k+1}; a square Q gives a congruence. */
    private fun cfrac(n: BigInteger, maxSteps: Int = 4000): BigInteger? {
        val a0 = isqrt(n)
        if (a0.multiply(a0) == n) return a0
        var p = ZERO
        var q = ONE
        var a = a0
        var hPrev = ONE       // h_{-1}
        var h = a0            // h_0
        var k = 0
        while (k < maxSteps) {
            p = a.multiply(q).subtract(p)
            val qNext = n.subtract(p.multiply(p)).divide(q)
            if (qNext.signum() == 0) return null
            q = qNext
            a = a0.add(p).divide(q)
            val hNew = a.multiply(h).add(hPrev)
            hPrev = h
            h = hNew
            k++
            if (q.signum() > 0 && k % 2 == 1) {
                val s = isPerfectSquare(q)
                if (s != null) {
                    val g = h.subtract(s).abs().gcd(n)
                    if (g > ONE && g < n) return g
                }
            }
        }
        return null
    }

    /** Brent's cycle-finding variant of Pollard's rho (seed y = 2, c = 1). */
    private fun pollardRho(n: BigInteger, deadline: Long): BigInteger? {
        if (n.mod(TWO) == ZERO) return TWO
        if (n.mod(THREE) == ZERO) return THREE
        var c = ONE
        while (true) {
            var y = TWO
            var r = 1L
            var g = ONE
            var x = ZERO
            var ys = ZERO
            val m = BigInteger.valueOf(128)
            var q = ONE
            while (g == ONE) {
                x = y
                var i = 0L
                while (i < r) {
                    y = y.multiply(y).add(c).mod(n)
                    i++
                }
                var k = ZERO
                while (k < BigInteger.valueOf(r) && g == ONE) {
                    ys = y
                    val limit = minOf(m, BigInteger.valueOf(r).subtract(k)).toInt()
                    var j = 0
                    while (j < limit) {
                        y = y.multiply(y).add(c).mod(n)
                        q = q.multiply(x.subtract(y).abs()).mod(n)
                        j++
                    }
                    g = q.gcd(n)
                    k = k.add(m)
                }
                r *= 2
                if (System.currentTimeMillis() > deadline) return null
            }
            if (g == n) {
                do {
                    ys = ys.multiply(ys).add(c).mod(n)
                    g = x.subtract(ys).abs().gcd(n)
                } while (g == ONE)
            }
            if (g > ONE && g < n) return g
            c = c.add(ONE)
            if (System.currentTimeMillis() > deadline) return null
        }
    }

    private fun perfectPowerRoot(n: BigInteger): Pair<BigInteger, Int>? {
        val maxK = minOf(63, n.bitLength())
        for (k in 2..maxK) {
            val root = kthRoot(n, k)
            if (root.pow(k) == n) return root to k
        }
        return null
    }

    private fun kthRoot(n: BigInteger, k: Int): BigInteger {
        if (n.signum() == 0) return ZERO
        var x = ONE.shiftLeft((n.bitLength() + k - 1) / k)
        val kBig = BigInteger.valueOf(k.toLong())
        while (true) {
            val y = x.multiply(kBig.subtract(ONE)).add(n.divide(x.pow(k - 1))).divide(kBig)
            if (y >= x) break
            x = y
        }
        while (x.pow(k) > n) x = x.subtract(ONE)
        while (x.add(ONE).pow(k) <= n) x = x.add(ONE)
        return x
    }

    // ------------------------------------------------------------------
    // main factorisation
    // ------------------------------------------------------------------

    fun factorize(input: BigInteger, budgetMs: Long = 2500): Decomposition {
        val started = System.currentTimeMillis()
        val deadline = started + budgetMs
        val n = input.abs()
        val steps = mutableListOf<Step>()
        if (n < TWO) {
            return Decomposition(
                emptyList(), true,
                listOf(Step("Special case", "$n ليس أولياً ولا مركباً / neither prime nor composite")),
                0, false
            )
        }
        val factors = ArrayList<Factor>()
        if (isPrime(n)) {
            factors.add(Factor(n, 1, "Miller–Rabin"))
            steps.add(Step("Primality test", "$n أولي / prime (Miller–Rabin)"))
            return Decomposition(factors, true, steps, System.currentTimeMillis() - started,
                !primalityIsDeterministic(n))
        }
        steps.add(Step("Primality test", "$n مركّب / composite (Miller–Rabin)"))
        val remaining = ArrayList<BigInteger>()
        val methodOf = LinkedHashMap<BigInteger, String>()
        remaining.add(n)
        var complete = true

        // 1. trial division
        var trial = n
        for (p in smallPrimes) {
            val bp = BigInteger.valueOf(p.toLong())
            if (bp.multiply(bp) > trial) break
            if (trial.mod(bp) != ZERO) continue
            var count = 0
            while (trial.mod(bp) == ZERO) {
                trial = trial.divide(bp)
                count++
            }
            methodOf[bp] = "trial division"
            factors.add(Factor(bp, count, "trial division"))
        }
        remaining.clear()
        if (trial > ONE) remaining.add(trial)
        if (factors.isNotEmpty()) {
            steps.add(
                Step(
                    "Trial division",
                    "عوامل صغيرة / small factors: " +
                        factors.joinToString(", ") { "${it.prime}^${it.exponent}" }
                )
            )
        }

        // 2. hard part
        val stack = ArrayDeque<BigInteger>()
        remaining.sortedDescending().forEach { stack.addLast(it) }
        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()
            if (cur == ONE) continue
            if (isPrime(cur)) {
                val method = methodOf[cur] ?: "Miller–Rabin"
                val idx = factors.indexOfFirst { it.prime == cur }
                if (idx >= 0) factors[idx] = factors[idx].copy(exponent = factors[idx].exponent + 1)
                else factors.add(Factor(cur, 1, method))
                continue
            }
            if (System.currentTimeMillis() > deadline) {
                complete = false
                factors.add(Factor(cur, 1, "unfactored remainder"))
                steps.add(Step("Time budget reached", "المتبقي / remainder: $cur"))
                break
            }
            val pp = perfectPowerRoot(cur)
            val divisor = when {
                pp != null -> pp.first
                else -> fermat(cur, 20_000)
                    ?: pollardPm1(cur)
                    ?: cfrac(cur)
                    ?: pollardRho(cur, deadline)
            }
            if (divisor == null || divisor <= ONE || divisor >= cur) {
                complete = false
                factors.add(Factor(cur, 1, "unfactored remainder"))
                steps.add(Step("No factor found", "المتبقي / remainder: $cur"))
                continue
            }
            val method = when {
                pp != null -> "perfect power"
                else -> "Fermat / p−1 / CFRAC / Pollard rho"
            }
            methodOf[divisor] = method
            methodOf[cur.divide(divisor)] = method
            steps.add(
                Step(
                    "Factor found",
                    "$cur = $divisor × ${cur.divide(divisor)}  ($method)"
                )
            )
            stack.addLast(divisor)
            stack.addLast(cur.divide(divisor))
        }

        val merged = LinkedHashMap<BigInteger, Factor>()
        for (f in factors) {
            val prev = merged[f.prime]
            merged[f.prime] = if (prev == null) f
            else prev.copy(exponent = prev.exponent + f.exponent)
        }
        val sorted = merged.values.sortedBy { it.prime }
        val probable = sorted.any { !primalityIsDeterministic(it.prime) }
        steps.add(Step("Verification", "الجداء / product = " + product(sorted).toString()))
        return Decomposition(sorted, complete, steps, System.currentTimeMillis() - started, probable)
    }

    fun product(factors: List<Factor>): BigInteger =
        factors.fold(ONE) { acc, f -> acc.multiply(f.prime.pow(f.exponent)) }

    // ------------------------------------------------------------------
    // arithmetic functions
    // ------------------------------------------------------------------

    fun divisorCount(factors: List<Factor>): BigInteger =
        factors.fold(ONE) { acc, f -> acc.multiply(BigInteger.valueOf((f.exponent + 1).toLong())) }

    fun divisorSum(factors: List<Factor>): BigInteger =
        factors.fold(ONE) { acc, f ->
            val p = f.prime
            val numerator = p.pow(f.exponent + 1).subtract(ONE)
            acc.multiply(numerator.divide(p.subtract(ONE)))
        }

    fun eulerPhi(factors: List<Factor>): BigInteger =
        factors.fold(ONE) { acc, f -> acc.multiply(f.prime.pow(f.exponent - 1)).multiply(f.prime.subtract(ONE)) }

    fun mobius(factors: List<Factor>): Int {
        if (factors.any { it.exponent > 1 }) return 0
        return if (factors.size % 2 == 0) 1 else -1
    }

    fun radical(factors: List<Factor>): BigInteger =
        factors.fold(ONE) { acc, f -> acc.multiply(f.prime) }

    fun divisors(factors: List<Factor>, limit: Int = 4096): List<BigInteger>? {
        val total = divisorCount(factors)
        if (total > BigInteger.valueOf(limit.toLong())) return null
        var acc = listOf(ONE)
        for (f in factors) {
            val next = ArrayList<BigInteger>(acc.size * (f.exponent + 1))
            for (d in acc) {
                var power = ONE
                for (e in 0..f.exponent) {
                    next.add(d.multiply(power))
                    power = power.multiply(f.prime)
                }
            }
            acc = next
        }
        return acc.sorted()
    }

    /** π(n) exactly for n <= SIEVE_LIMIT, else null. */
    fun primeCount(n: BigInteger): Int? {
        if (n > BigInteger.valueOf(SIEVE_LIMIT.toLong())) return null
        val limit = n.toInt()
        var count = 0
        for (p in smallPrimes) {
            if (p > limit) break
            count++
        }
        return count
    }

    fun nextPrime(n: BigInteger): BigInteger {
        var candidate = if (n < TWO) TWO else n.add(ONE)
        while (!isPrime(candidate)) candidate = candidate.add(ONE)
        return candidate
    }

    fun previousPrime(n: BigInteger): BigInteger? {
        var candidate = n.subtract(ONE)
        while (candidate >= TWO) {
            if (isPrime(candidate)) return candidate
            candidate = candidate.subtract(ONE)
        }
        return null
    }

    // ------------------------------------------------------------------
    // formatting helpers
    // ------------------------------------------------------------------

    private val SUPERSCRIPTS = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹'
    )

    fun superscript(value: Int): String =
        value.toString().map { SUPERSCRIPTS[it] ?: it }.joinToString("")

    fun pretty(factors: List<Factor>): String =
        if (factors.isEmpty()) "1"
        else factors.joinToString(" × ") {
            if (it.exponent == 1) it.prime.toString()
            else "${it.prime}${superscript(it.exponent)}"
        }

    fun latex(factors: List<Factor>): String =
        if (factors.isEmpty()) "1"
        else factors.joinToString(" \\cdot ") {
            if (it.exponent == 1) it.prime.toString() else "${it.prime}^{${it.exponent}}"
        }

    // ------------------------------------------------------------------
    // public reports
    // ------------------------------------------------------------------

    fun parse(input: String): BigInteger {
        val cleaned = input.trim()
            .replace("٬", "").replace(",", "").replace(" ", "").replace("_", "")
        if (cleaned.isEmpty()) throw MathException("أدخل عدداً صحيحاً / enter an integer")
        if (!cleaned.matches(Regex("[-+]?\\d+"))) {
            throw MathException("الرجاء إدخال عدد صحيح / please enter a whole number")
        }
        return BigInteger(cleaned)
    }

    fun analyze(input: String): SolveResult = try {
        analyse(parse(input))
    } catch (e: MathException) {
        SolveResult.fail("Number analysis", e.message ?: "invalid input")
    } catch (e: Exception) {
        SolveResult.fail("Number analysis", e.message ?: e.javaClass.simpleName)
    }

    private fun analyse(raw: BigInteger): SolveResult {
        val n = raw.abs()
        val steps = mutableListOf<Step>()
        steps.add(Step("العدد / Number", raw.toString()))
        if (n < TWO) {
            return SolveResult(
                title = "Number analysis",
                summary = "$n ليس أولياً ولا مركّباً / neither prime nor composite",
                latex = n.toString(),
                steps = steps,
                exact = true
            )
        }
        val prime = isPrime(n)
        val deterministic = primalityIsDeterministic(n)
        steps.add(
            Step(
                "اختبار الأولية / Primality",
                "Miller–Rabin: " + (if (prime) "أولي / prime" else "مركّب / composite") +
                    (if (deterministic) " (قاطع / deterministic)" else " (احتمالي / probabilistic)")
            )
        )
        val dec = factorize(n)
        val factors = dec.factors
        val exact = dec.complete && !dec.probableOnly
        steps.addAll(dec.steps)

        val sumDigits = n.toString().sumOf { it - '0' }
        steps.add(Step("الأرقام / Digits", "عدد الأرقام ${n.toString().length}، مجموعها $sumDigits"))

        if (!dec.complete) {
            return SolveResult(
                title = "Number analysis",
                summary = "لم يكتمل التحليل ضمن الميزانية الزمنية / partial factorisation: ${pretty(factors)}",
                latex = "${n} = ${latex(factors)}",
                steps = steps,
                exact = false
            )
        }

        val tau = divisorCount(factors)
        val sigma = divisorSum(factors)
        val phi = eulerPhi(factors)
        val mu = mobius(factors)
        val rad = radical(factors)
        steps.add(Step("عدد القواسم / τ(n)", tau.toString()))
        steps.add(Step("مجموع القواسم / σ(n)", sigma.toString()))
        steps.add(Step("دالة أويلر / φ(n)", phi.toString()))
        steps.add(Step("دالة موبيوس / μ(n)", mu.toString()))
        steps.add(Step("الجذر الجذري / radical", rad.toString()))

        val properSum = sigma.subtract(n)
        val classification = when {
            n == ONE -> "وحدة / unit"
            prime -> "أولي / prime"
            properSum == n -> "عدد تام / perfect number"
            properSum > n -> "عدد زائد / abundant"
            else -> "عدد ناقص / deficient"
        }
        steps.add(Step("التصنيف / Classification", classification))
        if (factors.all { it.exponent == 1 }) {
            steps.add(Step("Square-free", "لا يوجد عامل مكرر / no repeated prime factor"))
        }
        if (factors.size == 2 && factors.all { it.exponent == 1 }) {
            steps.add(Step("Semiprime", "حاصل ضرب عددين أوليين / product of two primes"))
        }

        val divs = divisors(factors)
        if (divs != null) {
            steps.add(Step("القواسم / Divisors", divs.joinToString(", ")))
        } else {
            steps.add(Step("القواسم / Divisors", "عددها كبير (τ = $tau) لذا لم تُعرض كاملة"))
        }

        val pi = primeCount(n)
        if (pi != null) {
            steps.add(Step("π(n)", "يوجد $pi عدداً أولياً ≤ $n"))
        } else {
            val estimate = n.toDouble() / Math.log(n.toDouble())
            steps.add(Step("π(n)", "تقدير تقريبي ≈ ${Fmt.num(estimate, 0)} (خارج نطاق الغربال الدقيق)"))
        }

        steps.add(Step("تحقق / Verification", "الجداء = ${product(factors)}"))
        return SolveResult(
            title = "Number analysis",
            summary = if (prime) "$n = $n  ·  عدد أولي / prime"
            else "$n = ${pretty(factors)}   ·   τ = $tau, φ = $phi",
            latex = "${n} = ${latex(factors)}",
            steps = steps,
            exact = exact
        )
    }


    fun checkPrimality(input: String): SolveResult = try {
        val n = parse(input).abs()
        if (n < TWO) {
            SolveResult(
                title = "Primality",
                summary = "$n ليس أولياً / not prime",
                steps = listOf(Step("Result", "$n < 2")),
                exact = true
            )
        } else {
            val prime = isPrime(n)
            val deterministic = primalityIsDeterministic(n)
            val steps = mutableListOf<Step>()
            steps.add(Step("العدد / n", n.toString()))
            steps.add(
                Step(
                    "Miller–Rabin",
                    "الأساسات / bases: " + MR_BASES.joinToString(", ") + "…" +
                        if (deterministic) " (نتيجة قاطعة / deterministic)" else " (احتمالية / probabilistic)"
                )
            )
            if (!prime) {
                val d = factorize(n, 1200)
                if (d.factors.isNotEmpty()) steps.add(Step("أصغر تحليل / a factor", pretty(d.factors)))
            } else {
                val prev = previousPrime(n)
                val next = nextPrime(n)
                steps.add(Step("الجاران الأوليان / neighbours", "السابق ${prev ?: "-"} · التالي $next"))
            }
            SolveResult(
                title = "Primality",
                summary = if (prime) "$n عدد أولي ✓" else "$n عدد مركّب ✗",
                latex = if (prime) "$n \\in \\mathbb{P}" else "$n \\notin \\mathbb{P}",
                steps = steps,
                exact = deterministic
            )
        }
    } catch (e: Exception) {
        SolveResult.fail("Primality", e.message ?: "invalid input")
    }

    fun divisorsReport(input: String): SolveResult = try {
        val n = parse(input).abs()
        if (n < ONE) throw MathException("العدد يجب أن يكون ≥ 1")
        val dec = factorize(n)
        val divs = if (dec.complete) divisors(dec.factors) else null
        val steps = mutableListOf<Step>()
        dec.steps.forEach { steps.add(it) }
        steps.add(Step("τ(n)", if (dec.complete) divisorCount(dec.factors).toString() else "—"))
        if (divs != null) {
            steps.add(Step("σ(n)", divisorSum(dec.factors).toString()))
            steps.add(Step("القواسم / Divisors", divs.joinToString(", ")))
        } else {
            steps.add(Step("القواسم", "لم يُحسب التحليل كاملاً أو العدد كبير جداً"))
        }
        SolveResult(
            title = "Divisors",
            summary = if (divs != null) "القواسم (${divs.size}): " + divs.joinToString(", ")
            else "تعذّر سرد القواسم",
            latex = if (divs != null) divs.joinToString(", ") else "",
            steps = steps,
            exact = dec.complete
        )
    } catch (e: Exception) {
        SolveResult.fail("Divisors", e.message ?: "invalid input")
    }

    fun gcdLcmReport(input: String): SolveResult = try {
        val numbers = input.split(",", "،", ";", " ").filter { it.isNotBlank() }.map { parse(it).abs() }
        if (numbers.size < 2) throw MathException("أدخل عددين أو أكثر مفصولة بفاصلة / enter at least two numbers")
        var g = numbers[0]
        var l = numbers[0]
        for (i in 1 until numbers.size) {
            g = gcd(g, numbers[i])
            l = lcm(l, numbers[i])
        }
        val steps = mutableListOf<Step>()
        steps.add(Step("الأعداد / Numbers", numbers.joinToString(", ")))
        steps.add(Step("القاسم المشترك الأكبر / gcd", g.toString()))
        steps.add(Step("المضاعف المشترك الأصغر / lcm", l.toString()))
        numbers.forEach { value ->
            val dec = factorize(value, 800)
            if (dec.complete) steps.add(Step("$value =", latex(dec.factors)))
        }
        SolveResult(
            title = "GCD / LCM",
            summary = "gcd = $g   ·   lcm = $l",
            latex = "\\gcd = $g, \\quad \\mathrm{lcm} = $l",
            steps = steps,
            exact = true
        )
    } catch (e: Exception) {
        SolveResult.fail("GCD / LCM", e.message ?: "invalid input")
    }

    fun neighboursReport(input: String): SolveResult = try {
        val n = parse(input).abs()
        val next = nextPrime(n)
        val prev = previousPrime(n)
        val steps = mutableListOf<Step>()
        steps.add(Step("n", n.toString()))
        steps.add(Step("السابق / previous prime", prev?.toString() ?: "لا يوجد"))
        steps.add(Step("التالي / next prime", next.toString()))
        steps.add(Step("الفجوة / gap", (next.subtract(n)).toString()))
        if (prev != null) steps.add(Step("فجوة الجار / local prime gap", (next.subtract(prev)).toString()))
        SolveResult(
            title = "Prime neighbours",
            summary = "prev = ${prev ?: "-"}   ·   next = $next   ·   π-gap = ${next.subtract(n)}",
            latex = "${prev ?: "-"} < $n < $next",
            steps = steps,
            exact = primalityIsDeterministic(next)
        )
    } catch (e: Exception) {
        SolveResult.fail("Prime neighbours", e.message ?: "invalid input")
    }
}
