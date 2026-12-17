package com.mathmaster.engine

/**
 * "Heartbeat" view of the relation matrix: 19 row buckets × 6 column bands.
 *
 * Each cell is the measured density of set bits — the fraction of relations in
 * bucket i that contain a prime from band j.  Nothing here is a constant: the
 * table, the rank-1 energy and the reliability diagnostics are recomputed from
 * the relations of the current run, and the panel reports that no table exists
 * when the run produced no relations.
 */
object Heartbeat {

    data class Table(
        val rowLabels: Int,
        val bands: Int,
        val weights: List<DoubleArray>,
        val rank1Energy: Double,
        val splitHalf: Double,
        val leaveOneOut: Double,
        val reconstructionError: Double,
        val note: String
    )

    fun fromRelations(
        rows: List<LongArray>,
        cols: Int,
        bands: Int = 6,
        buckets: Int = 19
    ): Table? {
        if (rows.isEmpty() || cols == 0) return null
        val bandCount = bands.coerceAtLeast(1)
        val rowBuckets = buckets.coerceIn(1, rows.size)
        val bandEdges = IntArray(bandCount + 1) { k -> (k.toLong() * cols / bandCount).toInt() }
        val table = List(rowBuckets) { DoubleArray(bandCount) }

        for (b in 0 until rowBuckets) {
            val from = (b.toLong() * rows.size / rowBuckets).toInt()
            val to = ((b + 1).toLong() * rows.size / rowBuckets).toInt().coerceAtMost(rows.size)
            val slice = if (to > from) rows.subList(from, to) else rows.subList(from, (from + 1).coerceAtMost(rows.size))
            for (band in 0 until bandCount) {
                val start = bandEdges[band]
                val end = bandEdges[band + 1]
                var hits = 0
                var total = 0
                for (row in slice) {
                    for (c in start until end) {
                        if (Gf2.bit(row, c)) hits++
                        total++
                    }
                }
                table[b][band] = if (total == 0) 0.0 else hits.toDouble() / total
            }
        }

        val energy = rank1Energy(table)
        return Table(
            rowLabels = rowBuckets,
            bands = bandCount,
            weights = table,
            rank1Energy = energy,
            splitHalf = splitHalf(rows, cols, bandCount),
            leaveOneOut = leaveOneOut(table),
            reconstructionError = reconstructionError(table),
            note = "measured from ${rows.size} relations × $cols columns"
        )
    }

    /** σ₁² / ‖W‖²_F for the density table (power iteration on WᵀW). */
    private fun rank1Energy(w: List<DoubleArray>): Double {
        val r = w.size
        val c = w[0].size
        var frobenius = 0.0
        for (row in w) for (x in row) frobenius += x * x
        if (frobenius <= 0.0) return 0.0
        val gram = Array(c) { DoubleArray(c) }
        for (i in 0 until c) {
            for (j in 0 until c) {
                var acc = 0.0
                for (k in 0 until r) acc += w[k][i] * w[k][j]
                gram[i][j] = acc
            }
        }
        var v = DoubleArray(c) { 1.0 }
        var lambda = 0.0
        repeat(100) {
            val nv = DoubleArray(c)
            for (i in 0 until c) {
                var acc = 0.0
                for (j in 0 until c) acc += gram[i][j] * v[j]
                nv[i] = acc
            }
            var norm = 0.0
            for (x in nv) norm += x * x
            norm = Math.sqrt(norm)
            if (norm == 0.0) return@repeat
            for (i in 0 until c) v[i] = nv[i] / norm
            lambda = norm
        }
        return (lambda / frobenius).coerceIn(0.0, 1.0)
    }

    /** Pearson correlation of the band profile built from each half of the relations. */
    private fun splitHalf(rows: List<LongArray>, cols: Int, bands: Int): Double {
        if (rows.size < 4) return 0.0
        val half = rows.size / 2
        fun profile(slice: List<LongArray>): DoubleArray {
            val out = DoubleArray(bands)
            val edges = IntArray(bands + 1) { k -> (k.toLong() * cols / bands).toInt() }
            for (band in 0 until bands) {
                var hits = 0
                var total = 0
                for (row in slice) {
                    for (c in edges[band] until edges[band + 1]) {
                        if (Gf2.bit(row, c)) hits++
                        total++
                    }
                }
                out[band] = if (total == 0) 0.0 else hits.toDouble() / total
            }
            return out
        }
        return pearson(profile(rows.subList(0, half)), profile(rows.subList(half, rows.size)))
    }

    /** Worst change of the mean profile when a single bucket is dropped (1 − r). */
    private fun leaveOneOut(w: List<DoubleArray>): Double {
        if (w.size < 2) return 0.0
        val c = w[0].size
        val mean = DoubleArray(c)
        for (row in w) for (i in 0 until c) mean[i] += row[i]
        for (i in 0 until c) mean[i] /= w.size
        var worst = 0.0
        for (drop in w.indices) {
            val rest = DoubleArray(c)
            for (k in w.indices) if (k != drop) for (i in 0 until c) rest[i] += w[k][i]
            val divisor = (w.size - 1).toDouble()
            for (i in 0 until c) rest[i] /= divisor
            val r = pearson(mean, rest)
            val change = 1.0 - r
            if (change > worst) worst = change
        }
        return worst.coerceIn(0.0, 1.0)
    }

    /** Relative residual of the best rank-1 approximation. */
    private fun reconstructionError(w: List<DoubleArray>): Double {
        val r = w.size
        val c = w[0].size
        var frobenius = 0.0
        for (row in w) for (x in row) frobenius += x * x
        if (frobenius <= 0.0) return 0.0
        // power iteration for the dominant left/right singular pair
        val gram = Array(c) { DoubleArray(c) }
        for (i in 0 until c) for (j in 0 until c) {
            var acc = 0.0
            for (k in 0 until r) acc += w[k][i] * w[k][j]
            gram[i][j] = acc
        }
        var v = DoubleArray(c) { 1.0 / Math.sqrt(c.toDouble()) }
        repeat(100) {
            val nv = DoubleArray(c)
            for (i in 0 until c) {
                var acc = 0.0
                for (j in 0 until c) acc += gram[i][j] * v[j]
                nv[i] = acc
            }
            var norm = 0.0
            for (x in nv) norm += x * x
            norm = Math.sqrt(norm)
            if (norm == 0.0) return 0.0
            for (i in 0 until c) v[i] = nv[i] / norm
        }
        val u = DoubleArray(r)
        for (i in 0 until r) {
            var acc = 0.0
            for (j in 0 until c) acc += w[i][j] * v[j]
            u[i] = acc
        }
        var sigma = 0.0
        for (x in u) sigma += x * x
        sigma = Math.sqrt(sigma)
        if (sigma <= 0.0) return 1.0
        for (i in 0 until r) u[i] /= sigma
        var residual = 0.0
        for (i in 0 until r) for (j in 0 until c) {
            val approx = sigma * u[i] * v[j]
            val d = w[i][j] - approx
            residual += d * d
        }
        return Math.sqrt(residual / frobenius).coerceIn(0.0, 1.0)
    }

    private fun pearson(a: DoubleArray, b: DoubleArray): Double {
        val n = minOf(a.size, b.size)
        if (n < 2) return 0.0
        var ma = 0.0
        var mb = 0.0
        for (i in 0 until n) {
            ma += a[i]
            mb += b[i]
        }
        ma /= n
        mb /= n
        var num = 0.0
        var da = 0.0
        var db = 0.0
        for (i in 0 until n) {
            val x = a[i] - ma
            val y = b[i] - mb
            num += x * y
            da += x * x
            db += y * y
        }
        if (da <= 0.0 || db <= 0.0) return 0.0
        return num / Math.sqrt(da * db)
    }
}
