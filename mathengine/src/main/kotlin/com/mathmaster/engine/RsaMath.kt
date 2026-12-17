package com.mathmaster.engine

import java.math.BigInteger

/**
 * The RSA constants that follow once the two primes are known: φ(N), λ(N),
 * d = e⁻¹ mod λ(N), the CRT exponents and the smallest admissible public
 * exponent.  Every value is recomputed from p and q and checked with
 * a^λ(N) ≡ 1 (mod N) on eight bases.
 */
object RsaMath {

    data class Constants(
        val n: BigInteger,
        val p: BigInteger,
        val q: BigInteger,
        val phi: BigInteger,
        val lambda: BigInteger,
        val ratio: Double,
        val e: BigInteger,
        val eMin: BigInteger,
        val d: BigInteger,
        val dp: BigInteger,
        val dq: BigInteger,
        val qInv: BigInteger,
        val basesTested: Int,
        val basesPassed: Int,
        val pCert: Certify.Cert,
        val qCert: Certify.Cert
    ) {
        val verified: Boolean get() = basesTested == basesPassed && basesPassed > 0
    }

    private val SMALL_PRIMES = intArrayOf(2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37, 41, 43, 47, 53)

    fun derive(
        p: BigInteger,
        q: BigInteger,
        e: BigInteger = BigInteger.valueOf(65537),
        certBudgetMs: Long = 3_000
    ): Constants? {
        if (p < BigInteger.TWO || q < BigInteger.TWO) return null
        if (p.multiply(q).bitLength() < 8) return null
        val n = p.multiply(q)
        val pMinus = p.subtract(BigInteger.ONE)
        val qMinus = q.subtract(BigInteger.ONE)
        val phi = pMinus.multiply(qMinus)
        val lambda = pMinus.divide(pMinus.gcd(qMinus)).multiply(qMinus)
        if (e.gcd(lambda) != BigInteger.ONE) return null
        val d = e.modInverse(lambda)
        val dp = d.mod(pMinus)
        val dq = d.mod(qMinus)
        val qInv = try {
            q.modInverse(p)
        } catch (_: ArithmeticException) {
            BigInteger.ZERO
        }
        var eMin = BigInteger.ZERO
        for (candidate in SMALL_PRIMES) {
            val big = BigInteger.valueOf(candidate.toLong())
            if (big.gcd(lambda) == BigInteger.ONE) {
                eMin = big
                break
            }
        }
        var passed = 0
        var tested = 0
        for (base in SMALL_PRIMES) {
            tested++
            if (BigInteger.valueOf(base.toLong()).modPow(lambda, n) == BigInteger.ONE) passed++
        }
        return Constants(
            n = n,
            p = p,
            q = q,
            phi = phi,
            lambda = lambda,
            ratio = phi.toDouble() / lambda.toDouble(),
            e = e,
            eMin = eMin,
            d = d,
            dp = dp,
            dq = dq,
            qInv = qInv,
            basesTested = tested,
            basesPassed = passed,
            pCert = Certify.certify(p, certBudgetMs),
            qCert = Certify.certify(q, certBudgetMs)
        )
    }
}
