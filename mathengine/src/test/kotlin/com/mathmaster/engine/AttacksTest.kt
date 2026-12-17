package com.mathmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class AttacksTest {

    private val p63 = BigInteger("9223372036854775783")   // largest prime below 2^63
    private val q63 = BigInteger("9223372036854775643")

    @Test
    fun everyFixturePrimeIsProvenPrime() {
        assertTrue(Certify.isPrime64(p63.toLong()))
        assertTrue(Certify.isPrime64(q63.toLong()))
    }

    @Test
    fun wienerRecoversASmallPrivateExponent() {
        val n = p63.multiply(q63)
        val lambda = NumberTheory.lcm(p63.subtract(BigInteger.ONE), q63.subtract(BigInteger.ONE))
        var d = BigInteger.valueOf(5)
        while (lambda.mod(d).signum() == 0) d = d.add(BigInteger.TWO)
        val e = d.modInverse(lambda)
        val result = Wiener.attack(n, e)
        assertTrue("Wiener must succeed: ${result.detail}", result.verified)
        assertEquals(d, result.d)
        assertNotNull(result.p)
        assertEquals(n, result.p!!.multiply(result.q!!))
    }

    @Test
    fun batchGcdFindsTheSharedPrime() {
        val shared = BigInteger.valueOf(1_000_003L)
        val first = shared.multiply(BigInteger.valueOf(1_000_033L))
        val second = shared.multiply(BigInteger.valueOf(1_000_037L))
        val result = BatchGcd.scan(listOf(first, second))
        assertEquals(1, result.hits.size)
        assertEquals(shared, result.hits[0].factor)
    }

    @Test
    fun batchGcdReportsNothingForCoprimeModuli() {
        val a = BigInteger.valueOf(1_000_033L).multiply(BigInteger.valueOf(1_000_037L))
        val b = BigInteger.valueOf(1_000_039L).multiply(BigInteger.valueOf(1_000_081L))
        assertTrue(BatchGcd.scan(listOf(a, b)).hits.isEmpty())
    }

    @Test
    fun lehmanSplitsAFortyBitSemiprime() {
        val n = BigInteger.valueOf(1_000_003L).multiply(BigInteger.valueOf(1_000_033L))
        val result = Lehman.factor(n, 20_000)
        assertNotNull("Lehman must split $n", result.factor)
        assertEquals(BigInteger.ZERO, n.mod(result.factor!!))
    }

    @Test
    fun pollardPm1SplitsASmoothMinusOne() {
        val n = BigInteger.valueOf(65_537L).multiply(BigInteger.valueOf(1_000_003L))
        val result = Pm1.factor(n, 100_000, 20_000)
        assertNotNull("p−1 of 65537 is 2^16, so B1 = 1e5 must find it", result.factor)
        assertEquals(BigInteger.ZERO, n.mod(result.factor!!))
    }

    @Test
    fun lllReducesWithoutChangingTheLattice() {
        val basis = listOf(
            arrayOf(BigInteger.ONE, BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO),
            arrayOf(BigInteger.ZERO, BigInteger.ONE, BigInteger.ZERO, BigInteger.ZERO),
            arrayOf(BigInteger.valueOf(1_234_567), BigInteger.valueOf(7_654_321), BigInteger.ONE, BigInteger.ZERO)
        )
        val reduced = Lll.reduce(basis)
        assertTrue(reduced.converged)
        assertEquals(gramDet(basis), gramDet(reduced.basis))
        // the reduced basis must not be longer than the input on its shortest vector
        val bestIn = basis.minOf { Lll.normSquared(it) }
        val bestOut = reduced.basis.minOf { Lll.normSquared(it) }
        assertTrue("LLL must not lengthen the shortest vector", bestOut <= bestIn)
    }

    @Test
    fun integerRootsHandleSimpleAndRepeatedRoots() {
        val cubic = listOf(
            BigInteger.valueOf(-6), BigInteger.valueOf(11), BigInteger.valueOf(-6), BigInteger.ONE
        ) // x^3 - 6x^2 + 11x - 6
        assertEquals(
            listOf(BigInteger.ONE, BigInteger.valueOf(2), BigInteger.valueOf(3)),
            PolyRoots.integerRoots(cubic, BigInteger.valueOf(-10), BigInteger.TEN).roots
        )
        val square = listOf(BigInteger.ZERO, BigInteger.ZERO, BigInteger.ONE) // x^2, a double root
        assertEquals(listOf(BigInteger.ZERO), PolyRoots.integerRoots(square, BigInteger.valueOf(-5), BigInteger.valueOf(5)).roots)
        val none = listOf(BigInteger.ONE, BigInteger.ZERO, BigInteger.ONE) // x^2 + 1
        assertTrue(PolyRoots.integerRoots(none, BigInteger.valueOf(-9), BigInteger.valueOf(9)).roots.isEmpty())
    }

    @Test
    fun coppersmithRecoversAFactorFromItsHighBits() {
        val n = p63.multiply(q63)
        val unknownBits = 20
        val p0 = p63.shiftRight(unknownBits).shiftLeft(unknownBits)
        val result = Coppersmith.knownHighBits(n, p0, unknownBits, 30_000)
        assertTrue("Coppersmith must recover p: ${result.detail}", result.success)
        assertNotNull(result.p)
        assertEquals(n, result.p!!.multiply(result.q!!))
        assertTrue(n.mod(result.p!!).signum() == 0)
    }

    @Test
    fun coppersmithFailsHonestlyWhenTooManyBitsAreUnknown() {
        val n = p63.multiply(q63)
        val unknownBits = 55 // far beyond the N^(1/4) bound for a 126-bit modulus
        val p0 = p63.shiftRight(unknownBits).shiftLeft(unknownBits)
        val result = Coppersmith.knownHighBits(n, p0, unknownBits, 6_000)
        assertTrue("must not claim success outside the bound", !result.success)
        assertNull(result.p)
    }

    /** Integer determinant of the Gram matrix, by the Bareiss fraction-free algorithm. */
    private fun gramDet(basis: List<Array<BigInteger>>): BigInteger {
        val k = basis.size
        val m = Array(k) { i -> Array(k) { j -> Lll.dot(basis[i], basis[j]) } }
        var sign = BigInteger.ONE
        for (i in 0 until k - 1) {
            if (m[i][i].signum() == 0) {
                var pivot = -1
                for (r in i + 1 until k) if (m[r][i].signum() != 0) { pivot = r; break }
                if (pivot < 0) return BigInteger.ZERO
                val tmp = m[i]
                m[i] = m[pivot]
                m[pivot] = tmp
                sign = sign.negate()
            }
            for (r in i + 1 until k) {
                for (c in i + 1 until k) {
                    val num = m[r][c].multiply(m[i][i]).subtract(m[r][i].multiply(m[i][c]))
                    m[r][c] = if (i == 0) num else num.divide(m[i - 1][i - 1])
                }
            }
        }
        return m[k - 1][k - 1].multiply(sign)
    }
}
