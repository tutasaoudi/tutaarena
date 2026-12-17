package com.mathmaster.engine

import java.math.BigInteger

/**
 * Two independent methods must agree before a value is presented as verified
 * (see `skills/proof-two-methods/SKILL.md`).
 *
 * Method 1: direct modular exponentiation, c^d mod N.
 * Method 2: the CRT path, c^(d mod p−1) mod p and c^(d mod q−1) mod q, recombined
 * with Garner.  If the two paths disagree, the RSA constants are wrong — no matter
 * how convincing the displayed digits look.
 */
object CrossCheck {

    data class Result(
        val ok: Boolean,
        val samples: Int,
        val compared: Int,
        val millis: Long,
        val detail: String
    )

    fun crtAgreesWithDirect(
        n: BigInteger,
        p: BigInteger,
        q: BigInteger,
        d: BigInteger,
        dp: BigInteger,
        dq: BigInteger,
        qInv: BigInteger,
        samples: Int = 8,
        seed: Long = 2026L
    ): Result {
        val started = System.currentTimeMillis()
        var state = seed
        var compared = 0
        var mismatches = 0
        for (i in 0 until samples.coerceIn(1, 64)) {
            state = state * 6364136223846793005L + 1442695040888963407L
            val raw = BigInteger.valueOf(state ushr 12).mod(n).max(BigInteger.TWO)
            // Method 1 — one exponentiation modulo n
            val direct = raw.modPow(d, n)
            // Method 2 — two half-size exponentiations plus Garner recombination
            val m1 = raw.modPow(dp, p)
            val m2 = raw.modPow(dq, q)
            // Garner: m = m2 + q·t with t = (m1 − m2)·q⁻¹ mod p
            val t = qInv.multiply(m1.subtract(m2)).mod(p)
            val recombined = m2.add(t.multiply(q)).mod(n)
            compared++
            if (direct != recombined) mismatches++
        }
        val millis = System.currentTimeMillis() - started
        val ok = mismatches == 0 && compared > 0
        return Result(
            ok, samples, compared, millis,
            if (ok) "CRT ≡ المسار المباشر في $compared رسالة (${millis} ms)"
            else "اختلاف في $mismatches من $compared رسالة — الثوابت غير متسقة"
        )
    }

    /** Encrypt-then-decrypt round trip, using two independent exponent paths. */
    fun roundTrip(n: BigInteger, e: BigInteger, d: BigInteger, samples: Int = 4): Result {
        val started = System.currentTimeMillis()
        var state = 8191L
        var compared = 0
        var failures = 0
        for (i in 0 until samples.coerceIn(1, 32)) {
            state = state * 6364136223846793005L + 1442695040888963407L
            val m = BigInteger.valueOf(state ushr 16).mod(n).max(BigInteger.TWO)
            val c = m.modPow(e, n)
            if (c.modPow(d, n).mod(n) != m.mod(n)) failures++
            compared++
        }
        val millis = System.currentTimeMillis() - started
        return Result(
            failures == 0, samples, compared, millis,
            if (failures == 0) "m → m^e → m^(ed) = m في $compared رسالة"
            else "فشل عكسي في $failures رسالة"
        )
    }
}
