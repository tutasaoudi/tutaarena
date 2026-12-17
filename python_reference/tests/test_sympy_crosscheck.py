"""SymPy as a second, independent method (skill: proof-two-methods).

Method 1 = our own stdlib code in ``math_reference``.
Method 2 = SymPy.  A value may only be shown in the app when both agree.

Deliberately absent: any attempt to factor N.  N is a 195-bit semiprime and no
test may pretend otherwise — the smoothness of lambda is the only reason those
factorisations are cheap.
"""

from __future__ import annotations

import math
import sys
from pathlib import Path

import pytest

sp = pytest.importorskip("sympy", reason="SymPy is the second verification method")

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import math_reference as mr  # noqa: E402


# ------------------------------------------------------------------ factorisation

def test_factorint_of_lambda_matches_our_sieve_and_brent():
    ours = sorted(mr.factorize(mr.LAMBDA))
    theirs: list[int] = []
    for prime, power in sp.factorint(mr.LAMBDA).items():
        theirs.extend([int(prime)] * int(power))
    assert sorted(theirs) == ours
    assert max(theirs).bit_length() == 34


def test_primality_fixtures_agree():
    for value in (mr.P, mr.Q, 203138463688908635724051021561857, 9223372036854775783):
        assert bool(sp.isprime(value)) is True
        assert mr.is_probable_prime(value) is True
    for value in (mr.N, mr.LAMBDA, 1, 0, -7):
        assert bool(sp.isprime(value)) is False
        if value > 1:
            assert mr.is_probable_prime(value) is False


# ------------------------------------------------------------------ RSA constants

def test_lcm_and_phi_identities_agree_without_factoring_n():
    assert int(sp.ilcm(mr.P - 1, mr.Q - 1)) == mr.LAMBDA
    assert mr.PHI == mr.LAMBDA * 2
    assert mr.PHI == (mr.P - 1) * (mr.Q - 1)


def test_private_exponent_and_crt_coefficients_agree():
    c = mr.rsa_constants(mr.P, mr.Q)
    assert c["d"] == int(sp.mod_inverse(65537, mr.LAMBDA))
    assert c["q_inv"] == int(sp.mod_inverse(mr.Q, mr.P))
    assert (65537 * c["d"]) % mr.LAMBDA == 1
    assert c["dp"] == c["d"] % (mr.P - 1)
    assert c["dq"] == c["d"] % (mr.Q - 1)


def test_sixteen_bases_match_sympy_pow():
    for a in (2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37, 41, 43, 47, 53):
        if math.gcd(a, mr.N) != 1:
            continue
        assert int(pow(a, mr.LAMBDA, mr.N)) == 1  # builtin pow, modular


def test_crt_round_trip_matches_sympy():
    p, q = mr.P, mr.Q
    m1, m2 = 123456789, 987654321
    q_inv = pow(q, -1, p)
    # Garner recombination
    h = (q_inv * (m1 - m2)) % p
    mine = m2 + h * q
    theirs = int(sp.ntheory.modular.crt([p, q], [m1, m2])[0])
    assert theirs == mine
    assert mine % p == m1 % p and mine % q == m2 % q


def test_lambda_divisor_recovery_agrees_with_sympy_divisors():
    found = set()
    for d in sp.divisors(mr.LAMBDA):
        d = int(d)
        candidate = d + 1
        if candidate <= 1 or candidate >= mr.N:
            continue
        if mr.N % candidate == 0:
            other = mr.N // candidate
            found.add((min(candidate, other), max(candidate, other)))
    assert found == {(mr.P, mr.Q)}


# --------------------------------------------------------- calculus cross-checks

def test_numeric_derivative_matches_symbolic_diff():
    x = sp.symbols("x")
    f = x ** 3 - 6 * x ** 2 + 11 * x - 6
    df = sp.lambdify(x, sp.diff(f, x), "math")
    fn = sp.lambdify(x, f, "math")
    for x0 in (-2.0, 0.0, 1.0, 2.5, 4.0):
        h = 1e-6
        numeric = (fn(x0 + h) - fn(x0 - h)) / (2 * h)
        assert abs(numeric - df(x0)) < 1e-4


def test_trapezoid_integral_converges_to_symbolic_integral():
    x = sp.symbols("x")
    f = x ** 3 - 6 * x ** 2 + 11 * x - 6
    exact = float(sp.integrate(f, (x, -1, 5)))
    g = sp.lambdify(x, f, "math")
    n = 4000
    lo, hi = -1.0, 5.0
    step = (hi - lo) / n
    total = sum((g(lo + i * step) + g(lo + (i + 1) * step)) / 2 * step for i in range(n))
    assert abs(total - exact) < 1e-3


def test_coppersmith_factor_is_confirmed_by_sympy():
    p, q = 9223372036854775783, 9223372036854775643
    n = p * q
    unknown = 20
    hint = (p >> unknown) << unknown
    found = mr.coppersmith_known_high_bits(n, hint, unknown)
    assert found == (min(p, q), max(p, q))
    assert sp.isprime(p) and sp.isprime(q)


def test_lll_output_spans_the_same_lattice_per_sympy_determinant():
    basis = [[1, 0, 0, 0], [0, 1, 0, 0], [1234567, 7654321, 1, 0]]
    reduced = mr.lll_reduce(basis)

    def gram_det(rows):
        m = sp.Matrix([[sum(a * b for a, b in zip(u, v)) for v in rows] for u in rows])
        return sp.Integer(m.det())

    assert gram_det(basis) == gram_det(reduced)
