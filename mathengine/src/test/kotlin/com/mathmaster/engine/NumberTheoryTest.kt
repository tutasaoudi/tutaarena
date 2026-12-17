package com.mathmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class NumberTheoryTest {

    private fun f(n: Long) = NumberTheory.factorize(BigInteger.valueOf(n))

    private fun text(n: Long) = NumberTheory.pretty(f(n).factors)

    @Test
    fun smallFactorisations() {
        assertEquals("2³ × 3² × 5", text(360))
        assertEquals("9973", "9973", text(9973))
        assertEquals("1234567890", NumberTheory.product(f(1234567890).factors).toString(), "1234567890")
        assertTrue(f(1_000_003L * 1_000_033L).complete)
        assertEquals("1000003 × 1000033", text(1_000_003L * 1_000_033L))
    }

    @Test
    fun primalityIsCorrectAtBoundaries() {
        assertFalse(NumberTheory.isPrime(BigInteger.ONE))
        assertTrue(NumberTheory.isPrime(BigInteger.valueOf(2)))
        assertTrue(NumberTheory.isPrime(BigInteger.valueOf(97)))
        assertFalse(NumberTheory.isPrime(BigInteger.valueOf(10201)))   // 101²
        assertFalse(NumberTheory.isPrime(BigInteger.valueOf(1000003L * 1000033L)))
        // Mersenne prime 2^61 - 1
        assertTrue(NumberTheory.isPrime(BigInteger.valueOf(2305843009213693951L)))
        // 2^67 - 1 is composite (193707721 × 761838257287)
        val m67 = BigInteger.valueOf(2).pow(67).subtract(BigInteger.ONE)
        assertFalse(NumberTheory.isPrime(m67))
    }

    @Test
    fun balancedSemiprimeIsFactored() {
        val p = BigInteger("1000000007")
        val q = BigInteger("1000000009")
        val n = p.multiply(q)
        val dec = NumberTheory.factorize(n, 4000)
        assertTrue("complete factorization", dec.complete)
        assertEquals(2, dec.factors.size)
        assertEquals(n, NumberTheory.product(dec.factors))
        val primes = dec.factors.map { it.prime }.toSet()
        assertEquals(setOf(p, q), primes)
    }

    @Test
    fun arithmeticFunctions() {
        val factors = f(360).factors
        assertEquals("24", NumberTheory.divisorCount(factors).toString())
        assertEquals("1170", NumberTheory.divisorSum(factors).toString())
        assertEquals("96", NumberTheory.eulerPhi(factors).toString())
        assertEquals("30", NumberTheory.radical(factors).toString())
        assertEquals(0, NumberTheory.mobius(factors))
        assertEquals(1, NumberTheory.mobius(f(6).factors))
        assertEquals(-1, NumberTheory.mobius(f(30).factors))

        val divs = NumberTheory.divisors(factors)
        assertNotNull(divs)
        assertEquals(24, divs!!.size)
        assertEquals(BigInteger.ONE, divs.first())
        assertEquals(BigInteger.valueOf(360), divs.last())
    }

    @Test
    fun perfectAndDeficientNumbers() {
        val sum496 = NumberTheory.divisorSum(f(496).factors).toLong()
        assertEquals(992L, sum496)          // 496 is perfect: sigma = 2n
        val sum12 = NumberTheory.divisorSum(f(12).factors).toLong()
        assertEquals(28L, sum12)            // abundant
        val perfect = NumberTheory.analyze("496")
        assertTrue(perfect.summary.contains("496"))
        assertTrue(perfect.steps.any { it.title.contains("Classification") && it.latex.contains("perfect") })
    }

    @Test
    fun analysisOfPrimeAndOne() {
        val prime = NumberTheory.analyze("97")
        assertTrue(prime.ok)
        assertTrue(prime.summary.startsWith("97"))
        val one = NumberTheory.analyze("1")
        assertTrue(one.summary.contains("neither prime nor composite"))
        val bad = NumberTheory.analyze("abc")
        assertFalse(bad.ok)
    }

    @Test
    fun gcdLcmReport() {
        val r = NumberTheory.gcdLcmReport("12, 18")
        assertTrue(r.summary.contains("gcd = 6"))
        assertTrue(r.summary.contains("lcm = 36"))
        val r2 = NumberTheory.gcdLcmReport("7, 13")
        assertTrue(r2.summary.contains("gcd = 1"))
    }

    @Test
    fun neighboursAndPrimeCount() {
        val r = NumberTheory.neighboursReport("100")
        assertTrue(r.summary.contains("next = 101"))
        assertTrue(r.summary.contains("prev = 97"))
        assertEquals(25, NumberTheory.primeCount(BigInteger.valueOf(100)))
        assertEquals(168, NumberTheory.primeCount(BigInteger.valueOf(1000)))
        assertEquals("1000000007".toBigInteger(), NumberTheory.nextPrime("1000000000".toBigInteger()))
    }

    @Test
    fun perfectPowerAndSquareRoots() {
        val big = BigInteger.valueOf(3).pow(20)
        val dec = NumberTheory.factorize(big, 2000)
        assertTrue(dec.complete)
        assertEquals("3", dec.factors.first().prime.toString())
        assertEquals(20, dec.factors.first().exponent)
        assertEquals(BigInteger.valueOf(144), NumberTheory.isqrt(BigInteger.valueOf(20736)))
        assertEquals(null, NumberTheory.isPerfectSquare(BigInteger.valueOf(20737)))
    }

    private fun String.toBigInteger(): BigInteger = BigInteger(this)
}
