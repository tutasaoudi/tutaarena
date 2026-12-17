package com.mathmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class HgsCertifyTest {

    private val p = BigInteger.valueOf(1_000_003L)
    private val q = BigInteger.valueOf(1_000_033L)
    private val semiprime = p.multiply(q)

    @Test
    fun squfofSplitsSixtyThreeBitNumbers() {
        for (n in listOf(
            p.multiply(q),
            BigInteger.valueOf(999_999_937L).multiply(BigInteger.valueOf(1_000_000_007L)),
            BigInteger.valueOf(2_147_483_647L).multiply(BigInteger.valueOf(2_147_483_629L))
        )) {
            if (n.bitLength() > 63) continue
            val factor = Squfof.factor(n.toLong())
            assertNotNull("SQUFOF should split $n", factor)
            assertEquals(0L, n.toLong() % factor!!)
            assertTrue(factor > 1L)
        }
    }

    @Test
    fun squfofReturnsNothingForPrimes() {
        assertEquals(null, Squfof.factor(1_000_003L))
        assertEquals(null, Squfof.factor(2_147_483_647L))
    }

    @Test
    fun deterministicPrimalityBelowSixtyFourBits() {
        assertTrue(Certify.isPrime64(2_147_483_647L))
        assertTrue(Certify.isPrime64(1_000_000_007L))
        assertFalse(Certify.isPrime64(1_000_003L * 1_000_033L))
        assertFalse(Certify.isPrime64(1L))
        assertTrue(Certify.isPrime64(97L))
    }

    @Test
    fun pocklingtonProvesASmoothMinusOnePrime() {
        val smooth = BigInteger("203138463688908635724051021561857")
        val cert = Certify.certify(smooth, 10_000)
        assertTrue("should be verified: ${cert.method}", cert.verified)
        assertTrue("Pocklington expected, got ${cert.method}", cert.proven)
        assertTrue(cert.method.contains("Pocklington"))
    }

    @Test
    fun bailliePswRejectsComposites() {
        assertFalse(Certify.bailliePsw(BigInteger("25345924542096859410889582407385856782286168978105125446929")))
        assertFalse(Certify.bailliePsw(BigInteger("1000036000099")))
        assertTrue(Certify.bailliePsw(BigInteger.valueOf(1_000_000_007L)))
        assertTrue(Certify.bailliePsw(BigInteger("203138463688908635724051021561857")))
    }

    @Test
    fun markowitzOrderingProducesValidDependencies() {
        val cols = 6
        val flags = listOf(
            intArrayOf(0, 1), intArrayOf(1, 2), intArrayOf(2, 3),
            intArrayOf(0, 3), intArrayOf(4, 5), intArrayOf(0, 1)
        )
        val rows = flags.map { indexes ->
            val row = Gf2.newRow(cols)
            indexes.forEach { Gf2.setBit(row, it) }
            row
        }
        val outcome = Markowitz.dependencies(rows, cols, 4)
        assertTrue("a dependency is expected", outcome.combinations.isNotEmpty())
        for (combination in outcome.combinations) {
            val acc = Gf2.newRow(cols)
            combination.forEachIndexed { index, chosen ->
                if (chosen) for (k in acc.indices) acc[k] = acc[k] xor rows[index][k]
            }
            assertTrue("dependency must vanish over GF(2)", acc.all { it == 0L })
        }
        assertTrue(outcome.method.contains("GF(2)"))
        assertEquals(6, outcome.rowOrder.size)
    }

    @Test
    fun rsaConstantsMatchThePublishedNumbers() {
        val modulus = BigInteger("25345924542096859410889582407385856782286168978105125446929")
        val first = BigInteger("159129371546638582179743517923")
        val second = BigInteger("159278732114318224236124748923")
        val constants = RsaMath.derive(first, second, BigInteger.valueOf(65537), 12_000)
        assertNotNull(constants)
        val c = constants!!
        assertEquals(modulus, c.n)
        assertEquals(BigInteger("25345924542096859410889582407067448678625212171689257180084"), c.phi)
        assertEquals(BigInteger("12672962271048429705444791203533724339312606085844628590042"), c.lambda)
        assertEquals(BigInteger("6687739752265284363989930936329307967638532149456589099083"), c.d)
        assertEquals(BigInteger("63955744793604532624539485513"), c.dp)
        assertEquals(BigInteger("61874624119175849837915986127"), c.dq)
        assertEquals(BigInteger("17202408818391480701321851070"), c.qInv)
        assertEquals(BigInteger.valueOf(5), c.eMin)
        assertTrue("a^λ ≡ 1 on every base", c.verified)
        assertEquals(16, c.basesTested)
    }

    @Test
    fun hgsFactorsADeviceSizedSemiprime() {
        val result = Hgs.factor(semiprime, budgetMs = 25_000, workers = 4, bias = 128)
        assertNotNull("HGS should factor: ${result.note}", result.factor)
        val found = result.factor!!
        assertEquals(BigInteger.ZERO, semiprime.mod(found))
        assertTrue(found == p || found == q)
        assertTrue(result.workers.isNotEmpty())
        assertTrue(result.factorBaseSize > 0)
        assertTrue(result.note.isNotEmpty())
    }
}
