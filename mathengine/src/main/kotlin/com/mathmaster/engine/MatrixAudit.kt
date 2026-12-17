package com.mathmaster.engine

import java.math.BigInteger

/**
 * The structural audit behind the "matrix classifier" chapter, plus the
 * block/Gram builder used for the M_∞ view.
 *
 * Every row is produced by factoring the number for real; the classification is
 * a structural label derived from the factorisation (balanced, unbalanced,
 * square, prime, perfect power …), not a stored verdict.
 */
object MatrixAudit {

    data class Sample(val value: BigInteger, val label: String, val hint: String)

    val SAMPLES = listOf(
        Sample(BigInteger.valueOf(371), "371", "7 × 53 (فرق المصفوفتين)"),
        Sample(BigInteger.valueOf(21_919), "21919", "23 × 953 (مجموع M)"),
        Sample(BigInteger.valueOf(6_236), "6236", "2² × 1559 (مركب عام)"),
        Sample(BigInteger.valueOf(7_919), "7919", "أولي في العمود c=1"),
        Sample(BigInteger.valueOf(90_601), "90601", "301² — 301 = 7 × 43")
    )

    data class Entry(
        val sample: Sample,
        val bits: Int,
        val prime: Boolean,
        val factors: String,
        val factorCount: Int,
        val balanced: Boolean,
        val square: Boolean,
        val perfectPower: Boolean,
        val classification: String,
        val millis: Long
    )

    fun audit(sample: Sample): Entry {
        val started = System.currentTimeMillis()
        val decomposition = NumberTheory.factorize(sample.value, 4_000L)
        val prime = decomposition.factors.size == 1 && decomposition.factors[0].exponent == 1
        val product = NumberTheory.product(decomposition.factors)
        val exact = product == sample.value
        val square = !prime && NumberTheory.isPerfectSquare(sample.value) != null
        var power = false
        if (!prime && !square) {
            for (k in 3..8) {
                val root = Snfs.kthRoot(sample.value, k)
                if (root > BigInteger.ONE && root.pow(k) == sample.value) {
                    power = true
                    break
                }
            }
        }
        val distinct = decomposition.factors.size
        val balanced = distinct == 2 && run {
            val a = decomposition.factors[0].prime.bitLength()
            val b = decomposition.factors[1].prime.bitLength()
            Math.abs(a - b) <= 2
        }
        val classification = when {
            prime -> "أولي / prime"
            square -> "مربع تام / perfect square"
            power -> "قوة تامة / perfect power"
            balanced -> "شبه أولي متوازن / balanced semiprime"
            distinct == 2 -> "شبه أولي غير متوازن / unbalanced semiprime"
            decomposition.factors.all { it.exponent == 1 } -> "مركب خالٍ من المربعات / square-free"
            else -> "مركب عام / composite"
        }
        return Entry(
            sample = sample,
            bits = sample.value.bitLength(),
            prime = prime,
            factors = if (exact) NumberTheory.pretty(decomposition.factors)
            else "${NumberTheory.pretty(decomposition.factors)} (جزئي)",
            factorCount = distinct,
            balanced = balanced,
            square = square,
            perfectPower = power,
            classification = classification,
            millis = System.currentTimeMillis() - started
        )
    }

    fun auditAll(): List<Entry> = SAMPLES.map { audit(it) }

    // ------------------------------------------------------------ Gram / M_∞

    data class Gram(
        val columns: Int,
        val rows: Int,
        val preview: Int,
        val density: Double,
        val diagonal: DoubleArray,
        val block: List<DoubleArray>,
        val rankEstimate: Int,
        val method: String
    )

    /**
     * Gram matrix G = AᵀA of the relation matrix (rows = relations, columns =
     * factor-base primes).  [preview] is the size of the heat-map block returned.
     */
    fun gram(rows: List<LongArray>, cols: Int, preview: Int = 12): Gram? {
        if (rows.isEmpty() || cols == 0) return null
        val size = minOf(preview, cols)
        val counts = Array(cols) { LongArray(cols) }
        for (row in rows) {
            val set = ArrayList<Int>(16)
            for (c in 0 until cols) if (Gf2.bit(row, c)) set.add(c)
            for (a in set) for (b in set) counts[a][b]++
        }
        val limit = rows.size.toDouble()
        val block = List(size) { i -> DoubleArray(size) { j -> counts[i][j] / limit } }
        val diagonal = DoubleArray(size) { counts[it][it] / limit }
        var occupied = 0L
        var total = 0L
        for (i in 0 until cols) for (j in 0 until cols) {
            total++
            if (counts[i][j] > 0) occupied++
        }
        // one elimination pass gives both the dependency count and the rank
        val dependencies = Gf2.dependencies(rows, cols, 2048)
        val rank = maxOf(0, rows.size - dependencies.combinations.size)
        return Gram(
            columns = cols,
            rows = rows.size,
            preview = size,
            density = if (total == 0L) 0.0 else occupied.toDouble() / total,
            diagonal = diagonal,
            block = block,
            rankEstimate = rank,
            method = "G = AᵀA · ${dependencies.method}"
        )
    }
}
