package com.mathmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinearAlgebraTest {

    private val a = Matrix.of(
        arrayOf(
            doubleArrayOf(4.0, 3.0),
            doubleArrayOf(6.0, 3.0)
        )
    )

    @Test
    fun determinant() {
        assertEquals(-6.0, a.det(), 1e-9)
        val singular = Matrix.of(arrayOf(doubleArrayOf(1.0, 2.0), doubleArrayOf(2.0, 4.0)))
        assertEquals(0.0, singular.det(), 1e-9)
        val identity = Matrix.identity(5)
        assertEquals(1.0, identity.det(), 1e-9)
    }

    @Test
    fun inverseAndSingularCase() {
        val inv = a.inverse()
        assertNotNull(inv)
        val product = a * inv!!
        for (i in 0 until 2) for (j in 0 until 2) {
            assertEquals(if (i == j) 1.0 else 0.0, product[i, j], 1e-9)
        }
        val singular = Matrix.of(arrayOf(doubleArrayOf(1.0, 2.0), doubleArrayOf(2.0, 4.0)))
        assertNull(singular.inverse())
    }

    @Test
    fun rank() {
        assertEquals(2, a.rank())
        assertEquals(1, Matrix.of(arrayOf(doubleArrayOf(1.0, 2.0), doubleArrayOf(2.0, 4.0))).rank())
        assertEquals(2, Matrix.of(arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, 1.0, 0.0))).rank())
    }

    @Test
    fun multiplicationAndTranspose() {
        val b = Matrix.of(arrayOf(doubleArrayOf(1.0, 0.0), doubleArrayOf(0.0, 1.0)))
        val c = a * b
        assertEquals(a[0, 0], c[0, 0], 1e-12)
        val t = a.transpose()
        assertEquals(a[0, 1], t[1, 0], 1e-12)
    }

    @Test
    fun luDecompositionReconstructs() {
        val m = Matrix.of(
            arrayOf(
                doubleArrayOf(2.0, 1.0, 1.0),
                doubleArrayOf(4.0, -6.0, 0.0),
                doubleArrayOf(-2.0, 7.0, 2.0)
            )
        )
        val (p, l, u) = m.lu()
        val reconstructed = l * u
        val pa = p * m
        for (i in 0 until 3) for (j in 0 until 3) {
            assertEquals(pa[i, j], reconstructed[i, j], 1e-9)
        }
        // lower unit triangular, upper triangular
        assertEquals(1.0, l[0, 0], 1e-12)
        assertEquals(0.0, l[0, 1], 1e-12)
        assertEquals(0.0, u[1, 0], 1e-12)
    }

    @Test
    fun qrDecompositionReconstructs() {
        val m = Matrix.of(
            arrayOf(
                doubleArrayOf(1.0, 2.0),
                doubleArrayOf(3.0, 4.0),
                doubleArrayOf(5.0, 6.0)
            )
        )
        val (q, r) = m.qr()
        assertEquals(m.rows, q.rows)
        val recomposed = q * r
        for (i in 0 until m.rows) for (j in 0 until m.cols) {
            assertEquals(m[i, j], recomposed[i, j], 1e-9)
        }
        // Q must be orthogonal
        val qtq = q.transpose() * q
        for (i in 0 until q.cols) for (j in 0 until q.cols) {
            assertEquals(if (i == j) 1.0 else 0.0, qtq[i, j], 1e-9)
        }
    }

    @Test
    fun eigenValuesOfSymmetricMatrix() {
        val m = Matrix.of(
            arrayOf(
                doubleArrayOf(2.0, 1.0),
                doubleArrayOf(1.0, 2.0)
            )
        )
        val values = m.eigenvalues().map { it.re }.sorted()
        assertEquals(1.0, values[0], 1e-7)
        assertEquals(3.0, values[1], 1e-7)
        val vec = m.eigenvectorFor(3.0)
        assertNotNull(vec)
        // A·v = 3·v
        val v = vec!!
        val av0 = m[0, 0] * v[0] + m[0, 1] * v[1]
        assertEquals(3.0 * v[0], av0, 1e-6)
    }

    @Test
    fun complexEigenValues() {
        // rotation by 90°: eigenvalues ±i
        val m = Matrix.of(arrayOf(doubleArrayOf(0.0, -1.0), doubleArrayOf(1.0, 0.0)))
        val values = m.eigenvalues()
        assertTrue(values.any { Math.abs(it.im - 1.0) < 1e-6 })
        assertTrue(values.any { Math.abs(it.im + 1.0) < 1e-6 })
    }

    @Test
    fun svdReconstructsMatrix() {
        val m = Matrix.of(
            arrayOf(
                doubleArrayOf(3.0, 0.0),
                doubleArrayOf(0.0, -2.0)
            )
        )
        val (u, s, v) = m.svd()
        val recomposed = u * s * v.transpose()
        for (i in 0 until 2) for (j in 0 until 2) {
            assertEquals(m[i, j], recomposed[i, j], 1e-7)
        }
    }

    @Test
    fun solveLinearSystemWithMatrix() {
        val coeff = Matrix.of(
            arrayOf(
                doubleArrayOf(2.0, 1.0),
                doubleArrayOf(1.0, 3.0)
            )
        )
        val rhs = Matrix.column(doubleArrayOf(5.0, 10.0))
        val x = coeff.solve(rhs)
        assertNotNull(x)
        assertEquals(1.0, x!![0, 0], 1e-9)
        assertEquals(3.0, x[1, 0], 1e-9)
    }

    @Test
    fun gramSchmidtProducesOrthonormalBasis() {
        val m = Matrix.of(
            arrayOf(
                doubleArrayOf(1.0, 1.0),
                doubleArrayOf(1.0, 0.0),
                doubleArrayOf(0.0, 1.0)
            )
        )
        val r = LinearAlgebraOps.gramSchmidt(m)
        assertTrue(r.ok)
    }

    @Test
    fun opsProduceResultsWithSteps() {
        assertTrue(LinearAlgebraOps.determinant(a).ok)
        assertTrue(LinearAlgebraOps.inverse(a).ok)
        assertTrue(LinearAlgebraOps.rank(a).ok)
        assertTrue(LinearAlgebraOps.lu(a).ok)
        assertTrue(LinearAlgebraOps.qr(a).ok)
        assertTrue(LinearAlgebraOps.eigen(a).ok)
        assertTrue(LinearAlgebraOps.binary(a, a, "+").ok)
    }

    @Test
    fun matrixParsing() {
        val m = Matrix.parse("1,2;3,4")
        assertEquals(2, m.rows)
        assertEquals(4.0, m[1, 1], 1e-12)
        val m2 = Matrix.parse("[[1,2],[3,4]]")
        assertEquals(4.0, m2[1, 1], 1e-12)
    }
}
