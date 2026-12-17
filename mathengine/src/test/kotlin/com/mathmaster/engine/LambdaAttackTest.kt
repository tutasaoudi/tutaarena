package com.mathmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/**
 * The "194-bit number that falls in seconds" is λ(N) = lcm(p−1, q−1), not N.
 * λ is even and smooth, so it factorises in milliseconds; N (195 bits) does not.
 * These tests pin down both halves of that statement.
 */
class LambdaAttackTest {

    private val p = BigInteger("159129371546638582179743517923")
    private val q = BigInteger("159278732114318224236124748923")
    private val n = p.multiply(q)

    /** λ(N) exactly as printed in the manuscript / repository. */
    private val lambda = BigInteger("12672962271048429705444791203533724339312606085844628590042")

    private val lambdaFactors = listOf(
        BigInteger("2"), BigInteger("3"), BigInteger("239"), BigInteger("2011"),
        BigInteger("5237"), BigInteger("14879"), BigInteger("24989"), BigInteger("257489"),
        BigInteger("1359937"), BigInteger.valueOf(332_509_843L),
        BigInteger.valueOf(1_736_246_689L), BigInteger.valueOf(11_163_961_199L)
    )

    @Test
    fun lambdaIsTheCarmichaelFunctionOfThePublishedFactors() {
        val phi = p.subtract(BigInteger.ONE).multiply(q.subtract(BigInteger.ONE))
        assertEquals(phi.shiftRight(1), lambda)
        assertEquals(BigInteger.ZERO, phi.mod(lambda))
        // p − 1 and q − 1 both divide λ, which is what makes λ ⇒ p, q possible.
        assertEquals(BigInteger.ZERO, lambda.mod(p.subtract(BigInteger.ONE)))
        assertEquals(BigInteger.ZERO, lambda.mod(q.subtract(BigInteger.ONE)))
    }

    @Test
    fun lambdaIsFullySmoothAndFactorsInMilliseconds() {
        val started = System.currentTimeMillis()
        val fit = LambdaAttack.factorSmooth(lambda, 8_000)
        val millis = System.currentTimeMillis() - started
        assertTrue("factorisation must verify", fit.verified)
        assertTrue(fit.complete)
        assertEquals(lambdaFactors.size, fit.distinctPrimes)
        assertEquals(lambdaFactors.toSet(), fit.factors.map { it.prime }.toSet())
        assertEquals(34, fit.largestBits) // 11 163 961 199 < 2^34
        assertTrue("λ must fall well under the budget, took $millis ms", millis < 8_000)
        // every reported prime is proven prime, not merely "probably prime"
        assertTrue(fit.factors.all { it.proven })
    }

    @Test
    fun lambdaRecoversBothFactors() {
        val rec = LambdaAttack.fromLambda(n, lambda, 6_000)
        assertTrue("λ must yield p and q: ${rec.detail}", rec.success)
        assertNotNull(rec.p)
        assertNotNull(rec.q)
        assertEquals(n, rec.p!!.multiply(rec.q!!))
        assertEquals(minOf(p, q), minOf(rec.p!!, rec.q!!))
        assertEquals(maxOf(p, q), maxOf(rec.p!!, rec.q!!))
        assertTrue("recovery must take a fraction of a second, took ${rec.millis} ms", rec.millis < 6_000)
    }

    @Test
    fun phiRecoversBothFactorsByTheQuadratic() {
        val phi = p.subtract(BigInteger.ONE).multiply(q.subtract(BigInteger.ONE))
        val rec = LambdaAttack.fromPhi(n, phi)
        assertTrue(rec.success)
        assertEquals(n, rec.p!!.multiply(rec.q!!))
        assertEquals(minOf(p, q), minOf(rec.p!!, rec.q!!))
    }

    @Test
    fun aWrongPhiIsRejected() {
        val bad = p.subtract(BigInteger.ONE).multiply(q.subtract(BigInteger.ONE)).add(BigInteger.TWO)
        val rec = LambdaAttack.fromPhi(n, bad)
        assertFalse("an inconsistent φ must not produce factors", rec.success)
        assertNull(rec.p)
    }

    @Test
    fun nItselfIsNotSmooth() {
        // The whole point: N has two 98-bit prime factors, so no smoothness trick applies.
        val fit = LambdaAttack.factorSmooth(n, 1_200)
        assertFalse("N must not be reported as fully factored", fit.complete)
        assertTrue("N keeps a ≥ 90-bit factor: ${fit.detail}", fit.largestBits >= 90)
    }
}
