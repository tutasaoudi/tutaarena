"""pytest suite that re-derives everything the Android engine displays.

Run:  python -m pytest python_reference -q
"""

from __future__ import annotations

import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import math_reference as mr  # noqa: E402


# ---------------------------------------------------------------- RSA constants

def test_published_constants_are_reproducible():
    c = mr.rsa_constants(mr.P, mr.Q)
    assert c["n"] == mr.N
    assert c["phi"] == 25345924542096859410889582407067448678625212171689257180084
    assert c["lambda"] == 12672962271048429705444791203533724339312606085844628590042
    assert c["d"] == 6687739752265284363989930936329307967638532149456589099083
    assert c["dp"] == 63955744793604532624539485513
    assert c["dq"] == 61874624119175849837915986127
    assert c["q_inv"] == 17202408818391480701321851070
    assert c["e_min"] == 5


def test_lambda_is_carmichael_and_divides_phi():
    assert mr.LAMBDA % (mr.P - 1) == 0
    assert mr.LAMBDA % (mr.Q - 1) == 0
    assert mr.PHI % mr.LAMBDA == 0
    assert mr.PHI == 2 * mr.LAMBDA


def test_sixteen_bases_satisfy_a_lambda():
    bases = [2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37, 41, 43, 47, 53]
    for a in bases:
        if math.gcd(a, mr.N) != 1:
            continue
        assert pow(a, mr.LAMBDA, mr.N) == 1, a


# ------------------------------------------------------- smoothness of lambda

def test_lambda_is_smooth_and_small():
    factors = mr.factorize(mr.LAMBDA)
    assert factors == [2, 3, 239, 2011, 5237, 14879, 24989, 257489,
                       1359937, 332509843, 1736246689, 11163961199]
    assert max(factors).bit_length() == 34
    assert mr.LAMBDA % 2 == 0  # an even number: trial division finds 2 at once


def test_n_is_not_smooth_so_the_two_numbers_must_not_be_confused():
    # N keeps two 98-bit prime factors: no smoothness trick applies to it.
    assert mr.P.bit_length() == 98 and mr.Q.bit_length() == 98
    assert mr.N.bit_length() == 195
    small = [p for p in mr._sieve(100_000) if mr.N % p == 0]
    assert small == []


# ------------------------------------------------------ factor recovery routes

def test_lambda_recovers_the_factors():
    assert mr.divisors_of_lambda_recover_p(mr.N, mr.LAMBDA) == (mr.P, mr.Q)


def test_phi_recovers_the_factors():
    assert mr.phi_route(mr.N, mr.PHI) == (mr.P, mr.Q)


def test_inconsistent_phi_is_rejected():
    try:
        mr.phi_route(mr.N, mr.PHI + 2)
    except ValueError:
        return
    raise AssertionError("an inconsistent φ must not produce factors")


# -------------------------------------------------------------- certificates

def test_pocklington_witness_for_the_smooth_fixture():
    smooth_prime = 203138463688908635724051021561857
    assert mr.is_probable_prime(smooth_prime)
    part = mr.factorize(smooth_prime - 1)
    f = 1
    for p in sorted(set(part)):
        power = p
        while (smooth_prime - 1) % (power * p) == 0:
            power *= p
        f *= power
    assert f > mr.isqrt(smooth_prime)
    assert mr.pocklington_witness(smooth_prime, sorted(set(part))) == 3


# ------------------------------------------------------------- lattice attack

def test_lll_preserves_the_lattice():
    basis = [[1, 0, 0, 0], [0, 1, 0, 0], [1234567, 7654321, 1, 0]]
    reduced = mr.lll_reduce(basis)
    assert _gram_det(basis) == _gram_det(reduced)


def test_coppersmith_recovers_a_factor_from_high_bits():
    p = 9223372036854775783
    q = 9223372036854775643
    n = p * q
    unknown = 20
    p0 = (p >> unknown) << unknown
    found = mr.coppersmith_known_high_bits(n, p0, unknown)
    assert found is not None
    assert found == (min(p, q), max(p, q))


def test_coppersmith_refuses_out_of_bound_hints():
    p = 9223372036854775783
    q = 9223372036854775643
    n = p * q
    p0 = (p >> 55) << 55
    assert mr.coppersmith_known_high_bits(n, p0, 55) is None


# ----------------------------------------------------------- classical attacks

def test_wiener_attack():
    p, q = 9223372036854775783, 9223372036854775643
    n = p * q
    lam = mr.lcm(p - 1, q - 1)
    d = 5
    while math.gcd(d, lam) != 1:
        d += 2
    e = pow(d, -1, lam)
    assert mr.wiener_attack(n, e) == d


def test_batch_gcd_finds_shared_prime():
    shared = 1000003
    hits = mr.batch_gcd([shared * 1000033, shared * 1000037])
    assert hits and hits[0][2] == shared


def test_lehman_and_pm1():
    assert mr.lehman(1000003 * 1000033) in (1000003, 1000033)
    assert mr.pollard_pm1(65537 * 1000003) == 65537


def _gram_det(basis: list[list[int]]) -> int:
    k = len(basis)
    m = [[sum(a * b for a, b in zip(basis[i], basis[j])) for j in range(k)] for i in range(k)]
    sign = 1
    for i in range(k - 1):
        if m[i][i] == 0:
            for r in range(i + 1, k):
                if m[r][i] != 0:
                    m[i], m[r] = m[r], m[i]
                    sign = -sign
                    break
            else:
                return 0
        for r in range(i + 1, k):
            for c in range(i + 1, k):
                num = m[r][c] * m[i][i] - m[r][i] * m[i][c]
                m[r][c] = num if i == 0 else num // m[i - 1][i - 1]
    return m[k - 1][k - 1] * sign


# --------------------------------------------------- no drift between the two code bases

def test_kotlin_fixtures_match_the_reference():
    """The Kotlin tests must quote the same numbers this module derives."""
    root = Path(__file__).resolve().parents[2]
    kotlin_sources = [
        root / "mathengine/src/test/kotlin/com/mathmaster/engine/LambdaAttackTest.kt",
        root / "mathengine/src/test/kotlin/com/mathmaster/engine/HgsCertifyTest.kt",
        root / "mathengine/src/test/kotlin/com/mathmaster/engine/AttacksTest.kt",
    ]
    text = "\n".join(p.read_text(encoding="utf-8") for p in kotlin_sources if p.exists())
    assert text, "Kotlin test sources not found"
    c = mr.rsa_constants(mr.P, mr.Q)
    for key in ("phi", "lambda", "d", "dp", "dq", "q_inv"):
        assert str(c[key]) in text, f"{key} drifted between Kotlin and Python"
    assert str(mr.P) in text and str(mr.Q) in text
    assert "203138463688908635724051021561857" in text, "Pocklington fixture missing"
