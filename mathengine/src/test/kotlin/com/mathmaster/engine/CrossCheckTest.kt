package com.mathmaster.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class CrossCheckTest {

    private val p = BigInteger("159129371546638582179743517923")
    private val q = BigInteger("159278732114318224236124748923")
    private val n = p.multiply(q)

    @Test
    fun crtPathAgreesWithTheDirectPathOnThePublishedKey() {
        val c = RsaMath.derive(p, q, BigInteger.valueOf(65537), 8_000)!!
        val verdict = CrossCheck.crtAgreesWithDirect(n, p, q, c.d, c.dp, c.dq, c.qInv, samples = 6)
        assertTrue(verdict.detail, verdict.ok)
        assertTrue(verdict.compared >= 6)
    }

    @Test
    fun aWrongCrtCoefficientIsDetected() {
        val c = RsaMath.derive(p, q, BigInteger.valueOf(65537), 8_000)!!
        val broken = CrossCheck.crtAgreesWithDirect(n, p, q, c.d, c.dp, c.dq, c.qInv.add(BigInteger.ONE), samples = 4)
        assertFalse("a wrong q⁻¹ must be caught", broken.ok)
    }

    @Test
    fun encryptDecryptRoundTripHolds() {
        val c = RsaMath.derive(p, q, BigInteger.valueOf(65537), 8_000)!!
        val verdict = CrossCheck.roundTrip(n, c.e, c.d, samples = 4)
        assertTrue(verdict.detail, verdict.ok)
    }
}
