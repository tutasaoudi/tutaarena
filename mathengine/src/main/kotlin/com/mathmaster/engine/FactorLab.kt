package com.mathmaster.engine

import java.math.BigInteger

/**
 * The factorisation orchestrator: a real strategy ladder, not a single method.
 *
 *  • small part / even  → trial division (in [NumberTheory])
 *  • ≤ 52 bits          → Fermat, Pollard p−1, Brent's rho
 *  • larger cofactors   → ECM curves (parallel workers) and then the
 *                         quadratic sieve with the single-large-prime variant
 *
 * Every step is timed and reported.  When the device budget runs out the run
 * reports the partial factorisation and the remaining cofactor — it never
 * fabricates a factor.
 */
object FactorLab {

    enum class Strategy { QUICK, BALANCED, DEEP }

    data class LogEntry(val method: String, val message: String, val millis: Long)

    data class Progress(val stage: String, val detail: String, val elapsedMs: Long)

    data class Outcome(
        val n: BigInteger,
        val factors: List<NumberTheory.Factor>,
        val complete: Boolean,
        val log: List<LogEntry>,
        val millis: Long,
        val spectral: Spectral.Summary?,
        val linearAlgebra: String,
        val qs: QuadraticSieve.Result?,
        val ecm: Ecm.CurveOutcome?,
        val special: Snfs.SpecialForm?,
        val usedWorkers: Int
    )

    fun run(
        n: BigInteger,
        strategy: Strategy = Strategy.BALANCED,
        workers: Int = 4,
        budgetMs: Long = 12_000,
        onProgress: (Progress) -> Unit = {}
    ): Outcome {
        val started = System.currentTimeMillis()
        val deadline = started + budgetMs
        val log = mutableListOf<LogEntry>()
        val values = LinkedHashMap<BigInteger, Int>()
        var complete = true
        var spectral: Spectral.Summary? = null
        var linearAlgebra = "not used"
        var qsResult: QuadraticSieve.Result? = null
        var ecmResult: Ecm.CurveOutcome? = null
        val special = Snfs.detect(n)
        val usedWorkers = workers.coerceIn(1, 16)

        fun note(method: String, message: String, since: Long) {
            log.add(LogEntry(method, message, System.currentTimeMillis() - since))
        }

        fun emit(stage: String, detail: String) {
            onProgress(Progress(stage, detail, System.currentTimeMillis() - started))
        }

        fun addFactor(value: BigInteger) {
            values[value] = (values[value] ?: 0) + 1
        }

        fun split(value: BigInteger, depth: Int) {
            if (value <= BigInteger.ONE) return
            if (values.keys.any { it == value }) {
                addFactor(value)
                return
            }
            if (NumberTheory.isPrime(value)) {
                addFactor(value)
                note("Miller–Rabin", "$value أولي / prime (${value.bitLength()} bits)", System.currentTimeMillis())
                return
            }
            val bits = value.bitLength()
            if (System.currentTimeMillis() > deadline) {
                complete = false
                addFactor(value)
                note("Budget", "الميزانية انتهت، الباقي / remainder: ${value.bitLength()} bits", System.currentTimeMillis())
                return
            }
            emit("split", "$bits-bit cofactor")

            // 1. fast pipeline for small cofactors
            if (bits <= 52) {
                val t0 = System.currentTimeMillis()
                val dec = NumberTheory.factorize(value, minOf(1_500L, maxOf(200L, deadline - System.currentTimeMillis())))
                if (dec.complete && dec.factors.isNotEmpty()) {
                    dec.factors.forEach { f -> repeat(f.exponent) { addFactor(f.prime) } }
                    note("Fermat · p−1 · Rho", "$value = ${NumberTheory.pretty(dec.factors)}", t0)
                    return
                }
                note("Fermat · p−1 · Rho", "لم ينجح على $value", t0)
            }

            // 2. ECM with parallel curves
            val ecmCurves = when (strategy) {
                Strategy.QUICK -> 3
                Strategy.BALANCED -> 10
                Strategy.DEEP -> 30
            }
            val b1 = Ecm.recommendedB1(bits)
            if (depth <= 3) {
                val t0 = System.currentTimeMillis()
                emit("ECM", "$ecmCurves curves · B1=$b1")
                val ecm = Ecm.factor(
                    value, ecmCurves, b1, usedWorkers,
                    minOf(deadline, System.currentTimeMillis() + 4_000)
                ) { done -> emit("ECM", "curve $done/$ecmCurves · B1=$b1") }
                ecmResult = ecm
                if (ecm.factor != null) {
                    note("ECM", "عامل ${ecm.factor} بعد ${ecm.curves} منحنيات (B1=${ecm.b1})", t0)
                    split(ecm.factor, depth + 1)
                    split(value.divide(ecm.factor), depth + 1)
                    return
                }
                note("ECM", "لا عامل بعد ${ecm.curves} منحنيات · ${ecm.millis} ms", t0)
            }

            // 3. quadratic sieve with 1LP
            if (strategy != Strategy.QUICK && bits <= 120) {
                val t0 = System.currentTimeMillis()
                val budget = when (strategy) {
                    Strategy.DEEP -> 12_000L
                    Strategy.BALANCED -> 6_000L
                    else -> 2_000L
                }
                emit("QS", "quadratic sieve · ${bits} bits")
                val qs = QuadraticSieve.factor(
                    value,
                    minOf(budget, maxOf(300L, deadline - System.currentTimeMillis())),
                    targetRelations = if (strategy == Strategy.DEEP) 260 else 160
                )
                qsResult = qs
                spectral = qs.spectral
                linearAlgebra = qs.linearAlgebra
                if (qs.factor != null) {
                    note(
                        "Quadratic sieve + 1LP",
                        "عامل ${qs.factor} · ${qs.fullRelations} علاقة كاملة + ${qs.combinedRelations} مدمجة · ${qs.dependencies} اعتمادية",
                        t0
                    )
                    split(qs.factor, depth + 1)
                    split(value.divide(qs.factor), depth + 1)
                    return
                }
                note("Quadratic sieve + 1LP", qs.note, t0)
            }

            complete = false
            addFactor(value)
            note(
                "Escalate",
                "المتبقي ${bits} بت خارج ميزانية الجهاز — استخدم ملف Cado-NFS المرفق على حاسوب/عنقود",
                System.currentTimeMillis()
            )
        }

        emit("start", "${n.bitLength()} bits")
        split(n, 0)

        val factors = values.entries
            .sortedBy { it.key }
            .map { (prime, count) ->
                NumberTheory.Factor(
                    prime, count,
                    if (NumberTheory.primalityIsDeterministic(prime)) "Miller–Rabin (deterministic)"
                    else "Miller–Rabin (probabilistic)"
                )
            }
        emit("done", if (complete) "complete" else "partial")
        return Outcome(
            n = n,
            factors = factors,
            complete = complete,
            log = log,
            millis = System.currentTimeMillis() - started,
            spectral = spectral,
            linearAlgebra = linearAlgebra,
            qs = qsResult,
            ecm = ecmResult,
            special = special,
            usedWorkers = usedWorkers
        )
    }
}
