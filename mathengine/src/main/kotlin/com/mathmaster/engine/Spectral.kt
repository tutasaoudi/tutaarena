package com.mathmaster.engine

/**
 * Spectral diagnostics of the relation matrix A (rows = relations, columns =
 * factor-base primes), following the "matrix mother U∞ / spectral" analysis of
 * the Dudhhddhdh lab.
 *
 *   G = AᵀA (Gram matrix, built sparsely from the set bits of every row),
 *   λ₁ and v₁ by power iteration,
 *   rank-1 energy = λ₁ / trace(G).
 *
 * All numbers are computed from the actual relations of the current run — when
 * the run collected no relations the summary is null rather than fabricated.
 */
object Spectral {

    data class Summary(
        val rows: Int,
        val columns: Int,
        val rank1Energy: Double,
        val topEigenvalue: Double,
        val trace: Double,
        val meanRowWeight: Double,
        val maxRowWeight: Int,
        val method: String
    )

    fun analyse(rows: List<LongArray>, cols: Int, iterations: Int = 120): Summary? {
        if (rows.isEmpty() || cols == 0) return null
        val g = Array(cols) { DoubleArray(cols) }
        var weightSum = 0.0
        var maxWeight = 0
        for (row in rows) {
            val set = ArrayList<Int>(16)
            for (c in 0 until cols) if (Gf2.bit(row, c)) set.add(c)
            weightSum += set.size
            if (set.size > maxWeight) maxWeight = set.size
            for (a in set) for (b in set) g[a][b] += 1.0
        }
        var trace = 0.0
        for (i in 0 until cols) trace += g[i][i]
        if (trace <= 0.0) return null
        var v = DoubleArray(cols)
        for (i in 0 until cols) v[i] = if (i % 3 == 0) 1.0 else 0.37 + (i % 7) * 0.03
        var norm = 0.0
        for (x in v) norm += x * x
        norm = Math.sqrt(norm)
        if (norm == 0.0) return null
        for (i in v.indices) v[i] /= norm
        var lambda = 0.0
        repeat(iterations) {
            val w = DoubleArray(cols)
            for (i in 0 until cols) {
                var acc = 0.0
                val gi = g[i]
                for (j in 0 until cols) acc += gi[j] * v[j]
                w[i] = acc
            }
            var sq = 0.0
            for (x in w) sq += x * x
            val wNorm = Math.sqrt(sq)
            if (wNorm == 0.0) return@repeat
            for (i in w.indices) v[i] = w[i] / wNorm
            lambda = wNorm
        }
        val energy = (lambda / trace).coerceIn(0.0, 1.0)
        return Summary(
            rows = rows.size,
            columns = cols,
            rank1Energy = energy,
            topEigenvalue = lambda,
            trace = trace,
            meanRowWeight = weightSum / rows.size,
            maxRowWeight = maxWeight,
            method = "Gram matrix + power iteration"
        )
    }
}
