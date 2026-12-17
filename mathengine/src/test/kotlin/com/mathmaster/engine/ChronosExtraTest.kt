package com.mathmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class ChronosExtraTest {

    private val publicPem = """
        -----BEGIN PUBLIC KEY-----
        MFwwDQYJKoZIhvcNAQEBBQADSwAwSAJBAJ0L5IXZGaQnHqD+x61TYuxEdgVbBLFi
        xEJtdv7UgJldO3r+AQrQ00of57P3bujO/rlUpmC+hC6uXKtdrQyNwNUCAwEAAQ==
        -----END PUBLIC KEY-----
    """.trimIndent()

    private val privatePem = """
        -----BEGIN PRIVATE KEY-----
        MIIBVQIBADANBgkqhkiG9w0BAQEFAASCAT8wggE7AgEAAkEAnQvkhdkZpCceoP7H
        rVNi7ER2BVsEsWLEQm12/tSAmV07ev4BCtDTSh/ns/du6M7+uVSmYL6ELq5cq12t
        DI3A1QIDAQABAkBWdzzL4Ps4IP3BIGXp7TZS5WKhkjpkO//YnxJcPb3MMebgvAWW
        btSbSIPI+8NXv6nwvnjTQ3O9Bq5xUtnDbyRBAiEA0Eg4ieq8IBGnHNCb9pdPpnRl
        TNjFw+uJmwFMsR+IFeUCIQDBBrE+NT3VzoSXMwU5TmPP8NEO5W3M3cN/j/20/2JQ
        MQIgOTIr/Iuuf6v5VStgOPZSVCaQjurUXDn5Psy7j8RV7ZUCIQC9dZom2w9Uep39
        4mAwPVcO1On92weI2+p1nJmDPF/9IQIhAJ6N1Ao2ky1/bu7SPZUWiEl1szmLjCQh
        Yh6B8lY0yAz0
        -----END PRIVATE KEY-----
    """.trimIndent()

    private val pkcs1Pem = """
        -----BEGIN RSA PRIVATE KEY-----
        MIIBOwIBAAJBAJ0L5IXZGaQnHqD+x61TYuxEdgVbBLFixEJtdv7UgJldO3r+AQrQ
        00of57P3bujO/rlUpmC+hC6uXKtdrQyNwNUCAwEAAQJAVnc8y+D7OCD9wSBl6e02
        UuVioZI6ZDv/2J8SXD29zDHm4LwFlm7Um0iDyPvDV7+p8L5400NzvQaucVLZw28k
        QQIhANBIOInqvCARpxzQm/aXT6Z0ZUzYxcPriZsBTLEfiBXlAiEAwQaxPjU91c6E
        lzMFOU5jz/DRDuVtzN3Df4/9tP9iUDECIDkyK/yLrn+r+VUrYDj2UlQmkI7q1Fw5
        +T7Mu4/EVe2VAiEAvXWaJtsPVHqd/eJgMD1XDtTp/dsHiNvqdZyZgzxf/SECIQCe
        jdQKNpMtf27u0j2VFohJdbM5i4wkIWIegfJWNMgM9A==
        -----END RSA PRIVATE KEY-----
    """.trimIndent()

    private val expectedModulus = BigInteger(
        "82251902911373700770706438870988233451838064698334002321377805418424250286712" +
            "16015721606997034259371193810986386908957694754787777417562812338571899158741"
    )

    @Test
    fun pemPublicKeyIsParsed() {
        val key = Pem.parse(publicPem)
        assertNotNull("SubjectPublicKeyInfo should parse", key)
        assertEquals(expectedModulus, key!!.modulus)
        assertEquals(BigInteger.valueOf(65537), key.exponent)
        assertTrue(key.container.contains("SubjectPublicKeyInfo"))
        assertEquals(512, key.modulus.bitLength())
    }

    @Test
    fun pemPrivateKeyYieldsTheSameModulus() {
        val key = Pem.parse(privatePem)
        assertNotNull("PKCS#8 should parse", key)
        assertEquals(expectedModulus, key!!.modulus)
        assertEquals(BigInteger.valueOf(65537), key.exponent)
        assertTrue(key.container.contains("PKCS#8"))
    }

    @Test
    fun pkcs1PrivateKeyIsParsed() {
        val key = Pem.parse(pkcs1Pem)
        assertNotNull("PKCS#1 RSAPrivateKey should parse", key)
        assertEquals(expectedModulus, key!!.modulus)
        assertEquals(BigInteger.valueOf(65537), key.exponent)
        assertTrue(key.container.contains("PKCS#1"))
    }

    @Test
    fun base64AndHeaderlessInputWork() {
        val lines = publicPem.lines().filter { !it.startsWith("-----") }
        val key = Pem.parse(lines.joinToString("\n"))
        assertNotNull(key)
        assertEquals(expectedModulus, key!!.modulus)
    }

    @Test
    fun zetaReproducesTheFirstRiemannZeros() {
        val zeros = Zeta.zeros(count = 4, limit = 40.0)
        assertEquals(4, zeros.size)
        val reference = doubleArrayOf(14.134725142, 21.022039639, 25.010857580, 30.424876126)
        zeros.forEachIndexed { index, zero ->
            assertEquals(
                "zero #${index + 1}",
                reference[index],
                zero.t,
                1e-4
            )
            assertTrue("residual should be small", zero.residual < 1e-3)
        }
    }

    @Test
    fun zetaAtZeroIsOne() {
        val value = Zeta.zeta(0.5, 0.0)
        assertTrue("ζ(1/2) ≈ −1.4603545", Math.abs(value.re + 1.4603545088) < 1e-6)
        assertEquals(0.0, value.im, 1e-9)
    }

    @Test
    fun structuralAuditOfTheManuscriptSamples() {
        val entries = MatrixAudit.auditAll()
        assertEquals(5, entries.size)
        val byValue = entries.associateBy { it.sample.value.toInt() }

        val e371 = byValue.getValue(371)
        assertEquals(false, e371.prime)
        assertEquals(2, e371.factorCount)
        assertEquals("7 × 53", e371.factors)

        val e21919 = byValue.getValue(21_919)
        assertEquals("23 × 953", e21919.factors)
        assertTrue(e21919.classification.contains("غير متوازن"))
        assertEquals(false, e21919.balanced)

        val e6236 = byValue.getValue(6_236)
        assertEquals("2² × 1559", e6236.factors)

        val e7919 = byValue.getValue(7_919)
        assertTrue(e7919.prime)

        val e90601 = byValue.getValue(90_601)
        assertTrue(e90601.square)
        assertEquals("7² × 43²", e90601.factors)
    }

    @Test
    fun gramBlockIsBuiltFromRelations() {
        val cols = 6
        val rows = listOf(
            intArrayOf(0, 1), intArrayOf(1, 2), intArrayOf(2, 3), intArrayOf(0, 5), intArrayOf(4, 5)
        ).map { indexes ->
            val row = Gf2.newRow(cols)
            indexes.forEach { Gf2.setBit(row, it) }
            row
        }
        val gram = MatrixAudit.gram(rows, cols, preview = 6)
        assertNotNull(gram)
        val g = gram!!
        assertEquals(6, g.columns)
        assertEquals(5, g.rows)
        assertEquals(6, g.preview)
        // G[0][1] = number of rows containing both 0 and 1 = 1
        assertEquals(1.0 / 5.0, g.block[0][1], 1e-12)
        // prime #0 appears in two of the five relations
        assertEquals(2.0 / 5.0, g.diagonal[0], 1e-12)
        assertTrue(g.density in 0.0..1.0)
    }
}
