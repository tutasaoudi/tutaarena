package com.mathmaster.engine

/**
 * Linear algebra over GF(2) on packed bit rows.
 *
 * The relation matrix produced by the sieve has one row per relation and one
 * column per prime of the factor base; a dependency is a subset of rows whose
 * sum is the zero vector.  Dependencies are found by Gaussian elimination with
 * the combination vector carried along (each pivot row also XORs the matching
 * combination row), which is exact and fast enough for the sizes a phone can
 * sieve.  Block Wiedemann is the asymptotically better algorithm for very
 * large matrices — the lab reports which method it actually used.
 */
object Gf2 {

    data class Dependency(val combinations: List<BooleanArray>, val method: String)

    /**
     * @param rows parity rows (each `LongArray` holds `cols` bits, little endian per word)
     * @return up to [maxDependencies] dependency vectors over the original rows
     */
    fun dependencies(
        rows: List<LongArray>,
        cols: Int,
        maxDependencies: Int = 12
    ): Dependency {
        val n = rows.size
        if (n == 0) return Dependency(emptyList(), "none")
        val width = (cols + 63) / 64
        val mat = Array(n) { rows[it].copyOf(width) }
        val comb = Array(n) { i -> BooleanArray(n).also { it[i] = true } }
        val out = mutableListOf<BooleanArray>()
        var pivotRow = 0
        var col = 0
        while (col < cols && pivotRow < n) {
            var pivot = -1
            for (r in pivotRow until n) {
                if (bit(mat[r], col)) {
                    pivot = r
                    break
                }
            }
            if (pivot < 0) {
                col++
                continue
            }
            if (pivot != pivotRow) {
                val t = mat[pivot]; mat[pivot] = mat[pivotRow]; mat[pivotRow] = t
                val c = comb[pivot]; comb[pivot] = comb[pivotRow]; comb[pivotRow] = c
            }
            for (r in 0 until n) {
                if (r == pivotRow) continue
                if (bit(mat[r], col)) {
                    for (k in 0 until width) mat[r][k] = mat[r][k] xor mat[pivotRow][k]
                    for (k in 0 until n) comb[r][k] = comb[r][k] xor comb[pivotRow][k]
                }
            }
            pivotRow++
            col++
        }
        for (r in 0 until n) {
            if (mat[r].all { it == 0L } && comb[r].any { it }) {
                out.add(comb[r])
                if (out.size >= maxDependencies) break
            }
        }
        return Dependency(out, "Gaussian elimination over GF(2)")
    }

    fun bit(row: LongArray, col: Int): Boolean =
        (row[col ushr 6] ushr (col and 63)) and 1L == 1L

    fun setBit(row: LongArray, col: Int) {
        row[col ushr 6] = row[col ushr 6] xor (1L shl (col and 63))
    }

    fun newRow(cols: Int): LongArray = LongArray((cols + 63) / 64)
}
