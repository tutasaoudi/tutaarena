package com.mathmaster.engine

import kotlin.math.abs
import kotlin.math.hypot

/** Dense real matrix with the standard decompositions. */
class Matrix(val rows: Int, val cols: Int, val data: Array<DoubleArray>) {

    init {
        require(rows > 0 && cols > 0) { "matrix must be non-empty" }
        require(data.size == rows) { "row count mismatch" }
        require(data.all { it.size == cols }) { "column count mismatch" }
    }

    operator fun get(i: Int, j: Int): Double = data[i][j]
    operator fun set(i: Int, j: Int, v: Double) { data[i][j] = v }

    val isSquare: Boolean get() = rows == cols

    fun copy(): Matrix = Matrix(rows, cols, Array(rows) { data[it].copyOf() })

    operator fun plus(o: Matrix): Matrix {
        require(rows == o.rows && cols == o.cols) { "matrix dimensions must match" }
        return Matrix(rows, cols, Array(rows) { i -> DoubleArray(cols) { j -> data[i][j] + o.data[i][j] } })
    }

    operator fun minus(o: Matrix): Matrix {
        require(rows == o.rows && cols == o.cols) { "matrix dimensions must match" }
        return Matrix(rows, cols, Array(rows) { i -> DoubleArray(cols) { j -> data[i][j] - o.data[i][j] } })
    }

    operator fun times(o: Matrix): Matrix {
        require(cols == o.rows) { "inner dimensions must match" }
        val out = Array(rows) { DoubleArray(o.cols) }
        for (i in 0 until rows) for (k in 0 until cols) {
            val a = data[i][k]
            if (a == 0.0) continue
            for (j in 0 until o.cols) out[i][j] += a * o.data[k][j]
        }
        return Matrix(rows, o.cols, out)
    }

    operator fun times(s: Double): Matrix =
        Matrix(rows, cols, Array(rows) { i -> DoubleArray(cols) { j -> data[i][j] * s } })

    fun transpose(): Matrix = Matrix(cols, rows, Array(cols) { j -> DoubleArray(rows) { i -> data[i][j] } })

    fun trace(): Double = if (!isSquare) Double.NaN else (0 until rows).sumOf { data[it][it] }

    fun norm(): Double = Math.sqrt(data.sumOf { row -> row.sumOf { it * it } })

    fun isSymmetric(eps: Double = 1e-10): Boolean {
        if (!isSquare) return false
        for (i in 0 until rows) for (j in i + 1 until cols) {
            if (abs(data[i][j] - data[j][i]) > eps) return false
        }
        return true
    }

    /** Determinant via LU with partial pivoting. */
    fun det(): Double {
        require(isSquare) { "determinant needs a square matrix" }
        val n = rows
        val a = Array(n) { data[it].copyOf() }
        var sign = 1.0
        var result = 1.0
        for (col in 0 until n) {
            var pivot = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
            if (abs(a[pivot][col]) < 1e-14) return 0.0
            if (pivot != col) {
                val t = a[pivot]; a[pivot] = a[col]; a[col] = t
                sign = -sign
            }
            val p = a[col][col]
            result *= p
            for (r in col + 1 until n) {
                val f = a[r][col] / p
                for (c in col until n) a[r][c] -= f * a[col][c]
            }
        }
        return sign * result
    }

    /** Reduced row echelon form (returns RREF and the pivot columns). */
    fun rref(eps: Double = 1e-10): Pair<Matrix, List<Int>> {
        val a = Array(rows) { data[it].copyOf() }
        val pivots = mutableListOf<Int>()
        var r = 0
        for (c in 0 until cols) {
            if (r >= rows) break
            var pivot = r
            for (i in r until rows) if (abs(a[i][c]) > abs(a[pivot][c])) pivot = i
            if (abs(a[pivot][c]) < eps) continue
            val t = a[pivot]; a[pivot] = a[r]; a[r] = t
            val p = a[r][c]
            for (j in 0 until cols) a[r][j] /= p
            for (i in 0 until rows) {
                if (i == r) continue
                val f = a[i][c]
                if (abs(f) < 1e-15) continue
                for (j in 0 until cols) a[i][j] -= f * a[r][j]
            }
            pivots.add(c)
            r++
        }
        return Matrix(rows, cols, a) to pivots
    }

    fun rank(eps: Double = 1e-10): Int = rref(eps).second.size

    fun inverse(): Matrix? {
        require(isSquare) { "inverse needs a square matrix" }
        val n = rows
        val a = Array(n) { i -> DoubleArray(2 * n) { j -> if (j < n) data[i][j] else if (j - n == i) 1.0 else 0.0 } }
        for (col in 0 until n) {
            var pivot = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
            if (abs(a[pivot][col]) < 1e-12) return null
            if (pivot != col) { val t = a[pivot]; a[pivot] = a[col]; a[col] = t }
            val p = a[col][col]
            for (j in 0 until 2 * n) a[col][j] /= p
            for (r in 0 until n) {
                if (r == col) continue
                val f = a[r][col]
                if (abs(f) < 1e-15) continue
                for (j in 0 until 2 * n) a[r][j] -= f * a[col][j]
            }
        }
        return Matrix(n, n, Array(n) { i -> DoubleArray(n) { j -> a[i][j + n] } })
    }

    /** Solves A·x = b for square A. */
    fun solve(b: Matrix): Matrix? {
        require(isSquare) { "solve needs a square matrix" }
        val n = rows
        if (b.rows != n) return null
        val a = Array(n) { i -> DoubleArray(n + b.cols) { j -> if (j < n) data[i][j] else b.data[i][j - n] } }
        for (col in 0 until n) {
            var pivot = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
            if (abs(a[pivot][col]) < 1e-12) return null
            if (pivot != col) { val t = a[pivot]; a[pivot] = a[col]; a[col] = t }
            val p = a[col][col]
            for (j in col until n + b.cols) a[col][j] /= p
            for (r in 0 until n) {
                if (r == col) continue
                val f = a[r][col]
                if (abs(f) < 1e-15) continue
                for (j in col until n + b.cols) a[r][j] -= f * a[col][j]
            }
        }
        return Matrix(n, b.cols, Array(n) { i -> DoubleArray(b.cols) { j -> a[i][j + n] } })
    }

    /** Doolittle LU with partial pivoting: P·A = L·U. */
    fun lu(): Triple<Matrix, Matrix, Matrix> {
        require(isSquare) { "LU needs a square matrix" }
        val n = rows
        val a = Array(n) { data[it].copyOf() }
        val l = Array(n) { DoubleArray(n) }
        val perm = IntArray(n) { it }
        for (i in 0 until n) l[i][i] = 1.0
        for (col in 0 until n) {
            var pivot = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
            if (pivot != col) {
                val t = a[pivot]; a[pivot] = a[col]; a[col] = t
                val tp = perm[pivot]; perm[pivot] = perm[col]; perm[col] = tp
                for (j in 0 until col) { val tl = l[pivot][j]; l[pivot][j] = l[col][j]; l[col][j] = tl }
            }
            if (abs(a[col][col]) > 1e-15) {
                for (r in col + 1 until n) {
                    val f = a[r][col] / a[col][col]
                    l[r][col] = f
                    for (c in col until n) a[r][c] -= f * a[col][c]
                }
            }
        }
        val p = Matrix(n, n, Array(n) { i -> DoubleArray(n) { j -> if (perm[i] == j) 1.0 else 0.0 } })
        return Triple(p, Matrix(n, n, l), Matrix(n, n, Array(n) { i -> DoubleArray(n) { j -> if (j >= i) a[i][j] else 0.0 } }))
    }

    /** Householder QR: A = Q·R. */
    fun qr(): Pair<Matrix, Matrix> {
        val m = rows
        val n = cols
        var r = Array(m) { data[it].copyOf() }
        val q = Array(m) { i -> DoubleArray(m) { j -> if (i == j) 1.0 else 0.0 } }
        val steps = minOf(m - 1, n)
        for (k in 0 until steps) {
            val x = DoubleArray(m - k) { r[it + k][k] }
            val normX = Math.sqrt(x.sumOf { it * it })
            if (normX < 1e-14) continue
            val alpha = if (x[0] >= 0) -normX else normX
            val v = DoubleArray(m - k)
            v[0] = x[0] - alpha
            for (i in 1 until x.size) v[i] = x[i]
            val vNorm = Math.sqrt(v.sumOf { it * it })
            if (vNorm < 1e-14) continue
            for (i in v.indices) v[i] /= vNorm
            // R = H·R
            for (j in k until n) {
                var s = 0.0
                for (i in k until m) s += v[i - k] * r[i][j]
                for (i in k until m) r[i][j] -= 2 * s * v[i - k]
            }
            // Q = Q·H
            for (i in 0 until m) {
                var s = 0.0
                for (j in k until m) s += q[i][j] * v[j - k]
                for (j in k until m) q[i][j] -= 2 * s * v[j - k]
            }
        }
        val rr = Matrix(m, n, Array(m) { i -> DoubleArray(n) { j -> if (j >= i) r[i][j] else 0.0 } })
        return Matrix(m, m, q) to rr
    }

    /** Jacobi eigen-decomposition for symmetric matrices. */
    fun eigenSymmetric(maxSweeps: Int = 100): Pair<DoubleArray, Matrix> {
        require(isSquare && isSymmetric(1e-7)) { "Jacobi method needs a symmetric matrix" }
        val n = rows
        val a = Array(n) { data[it].copyOf() }
        val v = Array(n) { i -> DoubleArray(n) { j -> if (i == j) 1.0 else 0.0 } }
        var converged = false
        var sweep = 0
        while (sweep < maxSweeps && !converged) {
            var off = 0.0
            for (i in 0 until n) for (j in i + 1 until n) off += abs(a[i][j])
            if (off < 1e-13) { converged = true; break }
            for (p in 0 until n) for (q in p + 1 until n) {
                if (abs(a[p][q]) < 1e-14) continue
                val theta = (a[q][q] - a[p][p]) / (2 * a[p][q])
                val t = if (theta >= 0) 1.0 / (theta + Math.sqrt(1 + theta * theta))
                else -1.0 / (-theta + Math.sqrt(1 + theta * theta))
                val c = 1 / Math.sqrt(1 + t * t)
                val s = t * c
                for (k in 0 until n) {
                    val akp = a[k][p]
                    val akq = a[k][q]
                    a[k][p] = c * akp - s * akq
                    a[k][q] = s * akp + c * akq
                }
                for (k in 0 until n) {
                    val apk = a[p][k]
                    val aqk = a[q][k]
                    a[p][k] = c * apk - s * aqk
                    a[q][k] = s * apk + c * aqk
                }
                for (k in 0 until n) {
                    val vkp = v[k][p]
                    val vkq = v[k][q]
                    v[k][p] = c * vkp - s * vkq
                    v[k][q] = s * vkp + c * vkq
                }
            }
            sweep++
        }
        return DoubleArray(n) { a[it][it] } to Matrix(n, n, v)
    }

    /** Eigenvalues (possibly complex) via Faddeev–LeVerrier + polynomial roots. */
    fun eigenvalues(): List<Cx> {
        require(isSquare) { "eigenvalues need a square matrix" }
        val n = rows
        val coeffs = charPolyCoeffs()
        return Poly(coeffs).roots()
    }

    /** Coefficients of det(λI - A): coeffs[i] multiplies λ^i. */
    fun charPolyCoeffs(): DoubleArray {
        val n = rows
        // Faddeev–LeVerrier: c_k = -1/k * tr(A^k) with Newton's identities for elementary symmetric
        val a = this
        val coeff = DoubleArray(n + 1)
        coeff[n] = 1.0
        var mk = Array(n) { DoubleArray(n) { j -> if (it == j) 1.0 else 0.0 } }
        for (k in 1..n) {
            val amk = a * Matrix(n, n, mk)
            val ck = -traceOf(amk) / k
            coeff[n - k] = ck
            // M_k = A·M_{k-1} + c_k·I
            mk = Array(n) { i -> DoubleArray(n) { j -> amk.data[i][j] + if (i == j) ck else 0.0 } }
        }
        return coeff
    }

    private fun traceOf(m: Matrix): Double = (0 until m.rows).sumOf { m.data[it][it] }

    /** Eigenvectors for a real eigenvalue, via the null space of (A - λI). */
    fun eigenvectorFor(lambda: Double): DoubleArray? {
        val n = rows
        val shifted = Matrix(n, n, Array(n) { i -> DoubleArray(n) { j -> data[i][j] - if (i == j) lambda else 0.0 } })
        return shifted.nullVector()
    }

    /** A non-zero null vector, or null when the null space is trivial. */
    fun nullVector(eps: Double = 1e-9): DoubleArray? {
        val (r, pivots) = rref(1e-12)
        if (pivots.size == cols) return null
        val freeCol = (0 until cols).firstOrNull { it !in pivots } ?: return null
        val x = DoubleArray(cols)
        x[freeCol] = 1.0
        for (i in pivots.indices.reversed()) {
            val pc = pivots[i]
            var sum = 0.0
            for (j in pc + 1 until cols) if (j != pc) sum += r.data[i][j] * x[j]
            x[pc] = -sum
        }
        val norm = Math.sqrt(x.sumOf { it * it })
        if (norm < eps) return null
        for (i in x.indices) x[i] /= norm
        return x
    }

    /** Singular value decomposition A = U·Σ·Vᵀ (real singular values). */
    fun svd(): Triple<Matrix, Matrix, Matrix> {
        val ata = transpose() * this
        val (vals, vMat) = ata.copy().eigenSymmetric()
        val order = vals.indices.sortedByDescending { vals[it] }
        val n = cols
        val m = rows
        val sig = DoubleArray(minOf(m, n)) { 0.0 }
        val v = Matrix(n, n, Array(n) { i -> DoubleArray(n) { j -> vMat.data[i][order[j]] } })
        val u = Array(m) { DoubleArray(n) }
        for (j in 0 until n) {
            val sigma = Math.sqrt(kotlin.math.max(0.0, vals[order[j]]))
            if (j < sig.size) sig[j] = sigma
            if (sigma > 1e-10) {
                for (i in 0 until m) {
                    var s = 0.0
                    for (k in 0 until n) s += data[i][k] * v.data[k][j]
                    u[i][j] = s / sigma
                }
            } else {
                // complete the basis with a unit vector orthogonal to previous ones
                var best: DoubleArray? = null
                var bestNorm = -1.0
                for (cand in 0 until m) {
                    val e = DoubleArray(m) { if (it == cand) 1.0 else 0.0 }
                    // Gram-Schmidt against columns 0..j-1
                    for (jj in 0 until j) {
                        var dot = 0.0
                        for (ii in 0 until m) dot += e[ii] * u[ii][jj]
                        for (ii in 0 until m) e[ii] -= dot * u[ii][jj]
                    }
                    val nrm = Math.sqrt(e.sumOf { it * it })
                    if (nrm > bestNorm) { bestNorm = nrm; best = e }
                }
                if (best != null && bestNorm > 1e-9) {
                    for (ii in 0 until m) u[ii][j] = best[ii] / bestNorm
                }
            }
        }
        val sigmaMatrix = Matrix(m, n, Array(m) { i -> DoubleArray(n) { j -> if (i == j && i < sig.size) sig[i] else 0.0 } })
        return Triple(Matrix(m, n, u), sigmaMatrix, v)
    }

    fun toLatex(): String {
        val body = (0 until rows).joinToString(" \\\\ ") { i ->
            (0 until cols).joinToString(" & ") { j -> Fmt.latexNum(data[i][j]) }
        }
        return "\\begin{pmatrix} $body \\end{pmatrix}"
    }

    fun toText(): String = (0 until rows).joinToString("\n") { i ->
        (0 until cols).joinToString("\t") { j -> Fmt.num(data[i][j], 6) }
    }

    override fun toString(): String = toText()

    companion object {
        fun of(d: Array<DoubleArray>): Matrix {
            require(d.isNotEmpty())
            val cols = d[0].size
            require(d.all { it.size == cols }) { "rows must have equal length" }
            return Matrix(d.size, cols, Array(d.size) { d[it].copyOf() })
        }

        fun identity(n: Int): Matrix = Matrix(n, n, Array(n) { i -> DoubleArray(n) { j -> if (i == j) 1.0 else 0.0 } })

        fun zeros(r: Int, c: Int): Matrix = Matrix(r, c, Array(r) { DoubleArray(c) })

        fun column(v: DoubleArray): Matrix = Matrix(v.size, 1, Array(v.size) { doubleArrayOf(v[it]) })

        fun row(v: DoubleArray): Matrix = Matrix(1, v.size, arrayOf(v.copyOf()))

        fun fromRows(list: List<List<Double>>): Matrix =
            of(list.map { it.toDoubleArray() }.toTypedArray())

        /** Accepts "1,2;3,4", "[[1,2],[3,4]]", newline separated rows. */
        fun parse(text: String): Matrix {
            var s = text.trim()
            s = s.replace("],[", ";").replace("], [", ";").replace("] , [", ";")
                .replace("[", "").replace("]", "").replace("(", "").replace(")", "")
            val rowsRaw = s.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (rowsRaw.isEmpty()) throw MathException("مصفوفة فارغة")
            val parsed = rowsRaw.map { row ->
                row.split(',', ' ', '\t').map { it.trim() }.filter { it.isNotEmpty() }
                    .map { cell ->
                        val v = cell.toDoubleOrNull()
                            ?: Eval.eval(Parser.parse(cell), emptyMap())
                        v
                    }
            }
            val cols = parsed[0].size
            if (parsed.any { it.size != cols }) throw MathException("صفوف المصفوفة بأطوال مختلفة")
            return Matrix(parsed.size, cols, Array(parsed.size) { i -> parsed[i].toDoubleArray() })
        }
    }
}

/** Result of a linear-algebra operation, ready for display. */
data class LaResult(
    val matrix: Matrix,
    val scalar: Double? = null,
    val notes: List<String> = emptyList()
)

object LinearAlgebraOps {

    fun determinant(m: Matrix): SolveResult {
        val d = m.det()
        val exactVal = Fmt.rational(d)
        return SolveResult(
            title = "Determinant",
            summary = exactVal ?: Fmt.num(d, 10),
            latex = "\\det(A) = ${Fmt.latexNum(d)}",
            steps = listOf(
                Step("Matrix A", m.toLatex()),
                Step("Apply LU decomposition with partial pivoting", "\\det(A) = \\prod \\text{diagonal}(U)"),
                Step("Result", "\\det(A) = ${Fmt.latexNum(d)}")
            ),
            exact = exactVal != null
        )
    }

    fun inverse(m: Matrix): SolveResult {
        val inv = m.inverse()
            ?: return SolveResult.fail("Inverse", "المصفوفة غير قابلة للعكس (المحدد = 0) / matrix is singular")
        val isExact = inv.data.all { r -> r.all { abs(it - Math.rint(it)) < 1e-12 || Fmt.rational(it) != null } }
        return SolveResult(
            title = "Inverse",
            summary = inv.toText(),
            latex = "A^{-1} = ${inv.toLatex()}",
            steps = listOf(
                Step("Matrix A", m.toLatex()),
                Step("Determinant", "\\det(A) = ${Fmt.latexNum(m.det())}"),
                Step("Gauss–Jordan on [A | I]", "\\left[ A \\mid I \\right] \\rightarrow \\left[ I \\mid A^{-1} \\right]"),
                Step("Result", "A^{-1} = ${inv.toLatex()}")
            ),
            exact = isExact
        )
    }

    fun rank(m: Matrix): SolveResult {
        val (r, pivots) = m.rref()
        return SolveResult(
            title = "Rank",
            summary = "${pivots.size}",
            latex = "\\operatorname{rank}(A) = ${pivots.size}",
            steps = listOf(
                Step("Matrix A", m.toLatex()),
                Step("Reduced row echelon form", r.toLatex()),
                Step("Number of pivots", "${pivots.size}")
            )
        )
    }

    fun eigen(m: Matrix): SolveResult {
        val values = m.eigenvalues()
        val exact = values.all { nearInt(it.re, 1e-9) && abs(it.im) < 1e-9 }
        val steps = mutableListOf<Step>()
        steps.add(Step("Matrix A", m.toLatex()))
        val coeffs = m.charPolyCoeffs()
        steps.add(Step("Characteristic polynomial", Poly(coeffs).toLatex("\\lambda")))
        steps.add(Step("Solve det(A − λI) = 0", values.joinToString(", ") { it.toLatex() }))
        values.forEachIndexed { i, v ->
            if (abs(v.im) < 1e-8) {
                val vec = m.eigenvectorFor(v.re)
                if (vec != null) {
                    steps.add(
                        Step(
                            "Eigenvector for λ${i + 1} = ${Fmt.num(v.re)}",
                            "v_{${i + 1}} = \\begin{pmatrix} ${vec.joinToString(" \\\\ ") { Fmt.latexNum(it) }} \\end{pmatrix}"
                        )
                    )
                }
            }
        }
        return SolveResult(
            title = "Eigenvalues",
            summary = values.joinToString(", ") { it.toString() },
            latex = values.joinToString(",\\; ") { it.toLatex() },
            steps = steps,
            exact = exact
        )
    }

    fun lu(m: Matrix): SolveResult {
        val (p, l, u) = m.lu()
        return SolveResult(
            title = "LU decomposition",
            summary = "P·A = L·U",
            latex = "PA = LU",
            steps = listOf(
                Step("Matrix A", m.toLatex()),
                Step("Permutation P", p.toLatex()),
                Step("Lower L", l.toLatex()),
                Step("Upper U", u.toLatex()),
                Step("Verification", "P \\cdot A = ${(p * m).toLatex()} , L \\cdot U = ${(l * u).toLatex()}")
            )
        )
    }

    fun qr(m: Matrix): SolveResult {
        val (q, r) = m.qr()
        return SolveResult(
            title = "QR decomposition",
            summary = "A = Q·R",
            latex = "A = QR",
            steps = listOf(
                Step("Matrix A", m.toLatex()),
                Step("Orthogonal Q", q.toLatex()),
                Step("Upper triangular R", r.toLatex()),
                Step("Verification", "Q \\cdot R = ${(q * r).toLatex()}")
            )
        )
    }

    fun svd(m: Matrix): SolveResult {
        val (u, s, v) = m.svd()
        return SolveResult(
            title = "SVD",
            summary = "A = U·Σ·Vᵀ",
            latex = "A = U \\Sigma V^{T}",
            steps = listOf(
                Step("Matrix A", m.toLatex()),
                Step("U", u.toLatex()),
                Step("Σ", s.toLatex()),
                Step("V", v.toLatex()),
                Step("Verification", "U \\Sigma V^{T} = ${(u * s * v.transpose()).toLatex()}")
            ),
            exact = false
        )
    }

    fun binary(a: Matrix, b: Matrix, op: String): SolveResult {
        val result = when (op) {
            "+" -> a + b
            "-" -> a - b
            "*" -> a * b
            else -> throw MathException("عملية غير معروفة")
        }
        return SolveResult(
            title = "Matrix $op",
            summary = result.toText(),
            latex = result.toLatex(),
            steps = listOf(Step("A", a.toLatex()), Step("B", b.toLatex()), Step("A $op B", result.toLatex()))
        )
    }

    fun solveSystem(a: Matrix, b: Matrix): SolveResult {
        if (!a.isSquare) return SolveResult.fail("Solve Ax=b", "المصفوفة يجب أن تكون مربعة")
        val x = a.solve(b) ?: return SolveResult.fail(
            "Solve Ax=b",
            if (abs(a.det()) < 1e-12) "النظام إما بلا حل أو له عدد لا نهائي من الحلول (المحدد = 0)"
            else "فشل الحل العددي"
        )
        return SolveResult(
            title = "Solve Ax = b",
            summary = x.toText(),
            latex = "x = ${x.toLatex()}",
            steps = listOf(
                Step("A", a.toLatex()),
                Step("b", b.toLatex()),
                Step("Gauss elimination with partial pivoting", "x = A^{-1}b"),
                Step("Solution", "x = ${x.toLatex()}"),
                Step("Verification", "A x = ${(a * x).toLatex()}")
            )
        )
    }

    /** Gram–Schmidt orthonormalisation of the columns. */
    fun gramSchmidt(m: Matrix): SolveResult {
        val cols = m.cols
        val basis = mutableListOf<DoubleArray>()
        for (j in 0 until cols) {
            var v = DoubleArray(m.rows) { i -> m.data[i][j] }
            for (q in basis) {
                var dot = 0.0
                for (i in v.indices) dot += v[i] * q[i]
                for (i in v.indices) v[i] -= dot * q[i]
            }
            val nrm = Math.sqrt(v.sumOf { it * it })
            if (nrm < 1e-10) continue
            v = DoubleArray(v.size) { v[it] / nrm }
            basis.add(v)
        }
        if (basis.isEmpty()) return SolveResult.fail("Gram–Schmidt", "الأعمدة تابعة خطياً بالكامل")
        val q = Matrix(m.rows, basis.size, Array(m.rows) { i -> DoubleArray(basis.size) { j -> basis[j][i] } })
        return SolveResult(
            title = "Orthonormal basis",
            summary = q.toText(),
            latex = q.toLatex(),
            steps = listOf(
                Step("Original columns", m.toLatex()),
                Step("Gram–Schmidt orthonormalisation", "q_j = \\frac{v_j}{\\lVert v_j \\rVert}"),
                Step("Orthonormal basis", q.toLatex())
            )
        )
    }

    fun projectionOfVector(v: DoubleArray, onto: List<DoubleArray>): SolveResult {
        var proj = DoubleArray(v.size)
        val steps = mutableListOf<Step>()
        for (u in onto) {
            val uu = u.sumOf { it * it }
            if (uu < 1e-14) continue
            val dot = v.indices.sumOf { v[it] * u[it] }
            val coef = dot / uu
            for (i in proj.indices) proj[i] += coef * u[i]
            steps.add(
                Step(
                    "Projection on ${u.joinToString(",", "(", ")") { Fmt.num(it) }}",
                    "\\operatorname{proj}_u v = \\frac{u \\cdot v}{u \\cdot u} u = ${Fmt.latexNum(coef)} u"
                )
            )
        }
        steps.add(Step("Result", Matrix.column(proj).transpose().toLatex()))
        return SolveResult(title = "Vector projection", summary = proj.joinToString(", ") { Fmt.num(it) }, steps = steps)
    }

    fun distancePointToPlane(p: DoubleArray, normal: DoubleArray, d: Double): SolveResult {
        val nNorm = Math.sqrt(normal.sumOf { it * it })
        val num = p.indices.sumOf { normal[it] * p[it] } + d
        val dist = abs(num) / nNorm
        return SolveResult(
            title = "Distance point → plane",
            summary = Fmt.num(dist, 8),
            latex = "d = \\frac{|n \\cdot P + d|}{\\|n\\|} = ${Fmt.latexNum(dist)}",
            steps = listOf(
                Step("Plane", "\\vec n = ${Matrix.row(normal).toLatex()}, \\; d = ${Fmt.latexNum(d)}"),
                Step("Point", Matrix.row(p).toLatex()),
                Step("Formula", "d = \\frac{|\\vec n \\cdot P + d|}{\\|\\vec n\\|}"),
                Step("Result", Fmt.num(dist, 8))
            )
        )
    }
}
