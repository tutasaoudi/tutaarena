package com.mathmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class FactorLabTest {

    private val p = BigInteger.valueOf(1_000_003L)
    private val q = BigInteger.valueOf(1_000_033L)
    private val semiprime = p.multiply(q)

    @Test
    fun gf2FindsZeroSumCombination() {
        val rows = listOf(
            booleanArrayOf(true, true, false),
            booleanArrayOf(false, true, true),
            booleanArrayOf(true, false, true)
        ).map { flags ->
            val row = Gf2.newRow(3)
            flags.forEachIndexed { i, set -> if (set) Gf2.setBit(row, i) }
            row
        }
        val dep = Gf2.dependencies(rows, 3, 4)
        assertTrue("dependency expected", dep.combinations.isNotEmpty())
        for (combination in dep.combinations) {
            val acc = Gf2.newRow(3)
            combination.forEachIndexed { i, chosen ->
                if (chosen) for (k in acc.indices) acc[k] = acc[k] xor rows[i][k]
            }
            assertTrue("combination must sum to zero", acc.all { it == 0L })
        }
        assertTrue(dep.method.contains("GF(2)"))
    }

    @Test
    fun spectralEnergyIsAFraction() {
        val rows = listOf(
            booleanArrayOf(true, true, false),
            booleanArrayOf(true, false, true),
            booleanArrayOf(false, true, true)
        ).map { flags ->
            val row = Gf2.newRow(3)
            flags.forEachIndexed { i, set -> if (set) Gf2.setBit(row, i) }
            row
        }
        val summary = Spectral.analyse(rows, 3)
        assertNotNull(summary)
        val s = summary!!
        assertEquals(3, s.rows)
        assertEquals(3, s.columns)
        assertTrue(s.rank1Energy in 0.0..1.0)
        assertEquals(2.0, s.meanRowWeight, 1e-9)
        assertEquals(2, s.maxRowWeight)
        assertTrue(s.topEigenvalue > 0.0)
    }

    @Test
    fun ecmFindsASmallFactorSequentially() {
        val outcome = Ecm.factor(
            semiprime,
            curves = 20,
            b1 = 11_000,
            workers = 1,
            deadline = System.currentTimeMillis() + 30_000
        )
        assertNotNull("ECM should find the 20-bit factor", outcome.factor)
        val found = outcome.factor!!
        assertTrue(found == p || found == q)
        assertEquals(BigInteger.ZERO, semiprime.mod(found))
    }

    @Test
    fun ecmPoolFindsASmallFactor() {
        val outcome = Ecm.factor(
            semiprime,
            curves = 20,
            b1 = 11_000,
            workers = 4,
            deadline = System.currentTimeMillis() + 30_000
        )
        assertNotNull("parallel ECM should find the 20-bit factor", outcome.factor)
        val found = outcome.factor!!
        assertEquals(BigInteger.ZERO, semiprime.mod(found))
    }

    @Test
    fun quadraticSieveFactorsASemiprime() {
        val result = QuadraticSieve.factor(semiprime, budgetMs = 15_000, targetRelations = 160)
        assertNotNull("QS should produce a factor: ${result.note}", result.factor)
        val found = result.factor!!
        assertEquals(BigInteger.ZERO, semiprime.mod(found))
        assertTrue(found == p || found == q)
        assertEquals(BigInteger.ZERO, semiprime.mod(found))
        assertTrue(result.factorBaseSize > 0)
        assertNotNull(result.spectral)
    }

    @Test
    fun snfsDetectsFermatLikeNumber() {
        val n = BigInteger.ONE.shiftLeft(128).add(BigInteger.ONE)
        val form = Snfs.detect(n)
        assertNotNull(form)
        assertTrue(form!!.isSpecial)
        assertEquals(n, form.base.pow(form.exponent).add(form.offset))
        assertTrue(form.offset.abs() <= BigInteger.valueOf(1000))
    }

    @Test
    fun gnfsParametersFollowBitSize() {
        val n = BigInteger.ONE.shiftLeft(195).add(BigInteger.valueOf(12345))
        val params = Snfs.params(n)
        assertEquals(196, params.bits)
        assertEquals(600_000, params.lim0)
        assertEquals(1_200_000, params.lim1)
        assertEquals(24, params.lpb0)
        assertEquals(25, params.lpb1)
        assertTrue(params.degree in 4..6)
        val text = Snfs.cadoParamsText(n, 4)
        assertTrue(text.contains("tasks.sieve.lim0 = 600000"))
        assertTrue(text.contains("tasks.sieve.lpb1 = 25"))
        assertTrue(text.contains("degree"))
    }

    @Test
    fun rsaChallengesAreDeterministic() {
        for (challenge in RsaChallenges.ALL) {
            val a = RsaChallenges.generate(challenge)
            val b = RsaChallenges.generate(challenge)
            assertEquals(a, b)
            assertEquals(challenge.bits, a.bitLength())
            assertFalse(NumberTheory.isPrime(a))
        }
    }

    @Test
    fun factorLabCompletesOnADeviceSizedSemiprime() {
        val outcome = FactorLab.run(semiprime, FactorLab.Strategy.BALANCED, workers = 2, budgetMs = 20_000)
        assertTrue("expected a complete factorisation, log=${outcome.log}", outcome.complete)
        assertEquals(semiprime, NumberTheory.product(outcome.factors))
        assertTrue(outcome.factors.all { NumberTheory.isPrime(it.prime) })
        assertTrue(outcome.log.isNotEmpty())
    }

    @Test
    fun factorLabReportsPartialResultsHonestly() {
        val challenge = RsaChallenges.ALL.first { it.id == "rsa116" }
        val n = RsaChallenges.generate(challenge)
        val outcome = FactorLab.run(n, FactorLab.Strategy.QUICK, workers = 2, budgetMs = 1_500)
        // A 116-bit modulus cannot be split by a phone in 1.5 s; the run must say so.
        assertFalse(outcome.complete)
        assertEquals(n, NumberTheory.product(outcome.factors))
        assertTrue(outcome.log.isNotEmpty())
    }
}
