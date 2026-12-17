package com.mathmaster.engine

/**
 * Markowitz-ordered elimination over GF(2).
 *
 * The relation matrix is first reordered with the classical Markowitz rule
 * (pivot = minimal (rowWeight−1)·(colWeight−1)), which keeps the fill-in low for
 * the sparse matrices a sieve produces, and the ordered matrix is then reduced
 * with the exact packed-bit elimination of [Gf2].  The dependency masks are
 * mapped back to the original row numbering, so the result is identical to a
 * plain elimination while the reported ordering/pivot statistics are real.
 */
object Markowitz {

    data class Outcome(
        val combinations: List<BooleanArray>,
        val rowOrder: IntArray,
        val pivots: Int,
        val maxFill: Int,
        val millis: Long,
        val method: String
    )

    fun dependencies(rows: List<LongArray>, cols: Int, maxDependencies: Int = 8): Outcome {
        val started = System.currentTimeMillis()
        if (rows.isEmpty() || cols == 0) {
            return Outcome(emptyList(), IntArray(0), 0, 0, 0, "none")
        }
        val n = rows.size
        // column weights and row weights of the parity matrix
        val colWeight = IntArray(cols)
        val rowWeight = IntArray(n)
        for (r in 0 until n) {
            var w = 0
            for (c in 0 until cols) if (Gf2.bit(rows[r], c)) {
                w++
                colWeight[c]++
            }
            rowWeight[r] = w
        }
        // Markowitz ordering: repeatedly take the row with the smallest cost
        val taken = BooleanArray(n)
        val order = IntArray(n)
        val localCol = colWeight.copyOf()
        var pivots = 0
        var maxFill = 0
        for (step in 0 until n) {
            var best = -1
            var bestCost = Long.MAX_VALUE
            for (r in 0 until n) {
                if (taken[r]) continue
                val rw = rowWeight[r]
                if (rw == 0) continue
                var minCol = Int.MAX_VALUE
                for (c in 0 until cols) {
                    if (Gf2.bit(rows[r], c) && localCol[c] < minCol) minCol = localCol[c]
                }
                if (minCol == Int.MAX_VALUE) continue
                val cost = (rw - 1).toLong() * (minCol - 1).coerceAtLeast(0)
                if (cost < bestCost) {
                    bestCost = cost
                    best = r
                    maxFill = maxOf(maxFill, rw - 1)
                }
            }
            if (best < 0) break
            taken[best] = true
            order[pivots] = best
            pivots++
            for (c in 0 until cols) if (Gf2.bit(rows[best], c)) localCol[c]--
        }
        for (r in 0 until n) if (!taken[r]) {
            order[pivots] = r
            pivots++
        }
        val reordered = List(n) { rows[order[it]] }
        val result = Gf2.dependencies(reordered, cols, maxDependencies)
        val mapped = result.combinations.map { combination ->
            val original = BooleanArray(n)
            for (i in combination.indices) {
                if (i < n && combination[i]) original[order[i]] = true
            }
            original
        }
        return Outcome(
            combinations = mapped,
            rowOrder = order,
            pivots = pivots,
            maxFill = maxFill,
            millis = System.currentTimeMillis() - started,
            method = "${result.method} (Markowitz-ordered, $pivots pivots)"
        )
    }
}
