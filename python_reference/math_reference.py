"""Independent reference implementation of the numbers the Android engine claims.

This module exists so that every constant the app displays can be re-derived by a
second, readable implementation — in CI, with pytest, on every push.  It is pure
standard library: no SymPy, no network, no Android.

Rule of the house: a value that cannot be recomputed here is not allowed to be
printed by the app.
"""

from __future__ import annotations

import math
import random
from fractions import Fraction
from typing import Iterable


# --------------------------------------------------------------------------
# integer helpers
# --------------------------------------------------------------------------

def isqrt(n: int) -> int:
    return math.isqrt(n)


def is_perfect_square(n: int) -> int | None:
    if n < 0:
        return None
    r = math.isqrt(n)
    return r if r * r == n else None


def gcd(a: int, b: int) -> int:
    return math.gcd(a, b)


def lcm(a: int, b: int) -> int:
    return a // math.gcd(a, b) * b


_MR_BASES_64 = (2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37)


def is_probable_prime(n: int, rounds: int = 40) -> bool:
    if n < 2:
        return False
    for p in _MR_BASES_64:
        if n % p == 0:
            return n == p
    d, s = n - 1, 0
    while d % 2 == 0:
        d //= 2
        s += 1
    for a in list(_MR_BASES_64) + [random.randrange(2, n - 1) for _ in range(rounds)]:
        if a % n == 0:
            continue
        x = pow(a, d, n)
        if x in (1, n - 1):
            continue
        for _ in range(s - 1):
            x = x * x % n
            if x == n - 1:
                break
        else:
            return False
    return True


def pollard_brent(n: int, seed: int = 1) -> int | None:
    if n % 2 == 0:
        return 2
    rng = random.Random(seed)
    while True:
        c = rng.randrange(1, n)
        y, m = rng.randrange(1, n), 128
        g = q = 1
        r = 1
        x = ys = 0
        while g == 1:
            x = y
            for _ in range(r):
                y = (y * y + c) % n
            k = 0
            while k < r and g == 1:
                ys = y
                for _ in range(min(m, r - k)):
                    y = (y * y + c) % n
                    q = q * abs(x - y) % n
                g = math.gcd(q, n)
                k += m
            r *= 2
            if r > 1 << 26:
                return None
        if g == n:
            while True:
                ys = (ys * ys + c) % n
                g = math.gcd(abs(x - ys), n)
                if g > 1:
                    break
        if g != n:
            return g


def factorize(n: int) -> list[int]:
    """Full factorisation with multiplicity, polished by trial division + Brent."""
    out: list[int] = []
    for p in range(2, 100_000):
        while n % p == 0:
            out.append(p)
            n //= p
    stack = [n] if n > 1 else []
    while stack:
        m = stack.pop()
        if m == 1:
            continue
        if is_probable_prime(m):
            out.append(m)
            continue
        sq = is_perfect_square(m)
        if sq:
            stack.append(sq)
            stack.append(sq)
            continue
        d = pollard_brent(m, seed=len(out) + 1)
        if d in (None, 1, m):
            raise ValueError(f"could not split {m}")
        stack.extend([d, m // d])
    return sorted(out)


# --------------------------------------------------------------------------
# the manuscript fixture (RSA constants, certificates, lambda attack)
# --------------------------------------------------------------------------

P = 159129371546638582179743517923
Q = 159278732114318224236124748923
N = P * Q
PHI = (P - 1) * (Q - 1)
LAMBDA = lcm(P - 1, Q - 1)


def rsa_constants(p: int, q: int, e: int = 65537) -> dict[str, int]:
    n = p * q
    phi = (p - 1) * (q - 1)
    lam = lcm(p - 1, q - 1)
    d = pow(e, -1, lam)
    return {
        "n": n,
        "phi": phi,
        "lambda": lam,
        "d": d,
        "dp": d % (p - 1),
        "dq": d % (q - 1),
        "q_inv": pow(q, -1, p),
        "e_min": min(k for k in range(3, 1 << 20, 2) if math.gcd(k, lam) == 1),
    }


def divisors_of_lambda_recover_p(n: int, lam: int) -> tuple[int, int]:
    """p−1 and q−1 divide λ; enumerate divisors d and test d + 1 | n."""
    primes = sorted(set(factorize(lam)))
    divisors = [1]
    for pr in primes:
        power = 1
        extra = []
        while lam % (power * pr) == 0:
            power *= pr
            extra.append(power)
        divisors = [d * e for d in divisors for e in ([1] + extra)]
    limit = isqrt(n) + 1
    for d in divisors:
        if d + 1 <= limit and n % (d + 1) == 0:
            other = n // (d + 1)
            if other > 1:
                return min(d + 1, other), max(d + 1, other)
    raise ValueError("λ did not yield the factors")


def phi_route(n: int, phi: int) -> tuple[int, int]:
    s = n - phi + 1
    disc = s * s - 4 * n
    if disc < 0:
        raise ValueError("negative discriminant")
    r = isqrt(disc)
    if r * r != disc:
        raise ValueError("φ is inconsistent with N")
    return (s - r) // 2, (s + r) // 2


def pocklington_witness(n: int, factors_of_n_minus_1: Iterable[int]) -> int | None:
    """Strict Pocklington witness test; returns the first a that proves n prime."""
    primes = [p for p in factors_of_n_minus_1 if is_probable_prime(p)]
    for a in range(2, 200):
        if math.gcd(a, n) != 1:
            continue
        if pow(a, n - 1, n) != 1:
            continue
        if all(math.gcd(pow(a, (n - 1) // q, n) - 1, n) == 1 for q in primes):
            return a
    return None


# --------------------------------------------------------------------------
# exact LLL + Coppersmith (mirrors the Kotlin implementation)
# --------------------------------------------------------------------------

def lll_reduce(basis: list[list[int]], delta_num: int = 99, delta_den: int = 100) -> list[list[int]]:
    """Cohen 2.6.3 integral LLL — identical algorithm to the Kotlin port."""
    B = [row[:] for row in basis]
    n = len(B)
    if n <= 1:
        return B
    cols = len(B[0])

    def dot(u, v):
        return sum(a * b for a, b in zip(u, v))

    D = [1] * (n + 1)
    lam = [[0] * n for _ in range(n)]
    for i in range(n):
        for j in range(i + 1):
            u = dot(B[i], B[j])
            for k in range(j):
                if D[k] == 0:
                    return B
                u = (D[k + 1] * u - lam[i][k] * lam[j][k]) // D[k]
            if j < i:
                lam[i][j] = u
            else:
                D[i + 1] = u

    def size_reduce(k, l):
        den = D[l + 1]
        if den == 0:
            return
        lm = lam[k][l]
        if abs(lm) * 2 > den:
            q = (abs(lm) * 2 + den) // (2 * den)
            if lm < 0:
                q = -q
            for c in range(cols):
                B[k][c] -= q * B[l][c]
            lam[k][l] -= q * den
            for j in range(l):
                lam[k][j] -= q * lam[l][j]

    k, swaps, it = 1, 0, 0
    while k < n and it < 100000:
        it += 1
        size_reduce(k, k - 1)
        lm = lam[k][k - 1]
        lhs = delta_den * (D[k + 1] * D[k - 1] + lm * lm)
        rhs = delta_num * D[k] * D[k]
        if lhs < rhs and D[k] != 0:
            B[k - 1], B[k] = B[k], B[k - 1]
            for j in range(k - 1):
                lam[k - 1][j], lam[k][j] = lam[k][j], lam[k - 1][j]
            nb = (D[k + 1] * D[k - 1] + lm * lm) // D[k]
            for i in range(k + 1, n):
                t = lam[i][k]
                lam[i][k] = (D[k + 1] * lam[i][k - 1] - lm * t) // D[k]
                lam[i][k - 1] = (D[k - 1] * t + lm * lam[i][k - 1]) // D[k]
            D[k] = nb
            swaps += 1
            if k > 1:
                k -= 1
        else:
            for l in range(k - 2, -1, -1):
                size_reduce(k, l)
            k += 1
    return B


def _poly_mul(a: list[int], b: list[int]) -> list[int]:
    out = [0] * (len(a) + len(b) - 1)
    for i, ai in enumerate(a):
        if ai:
            for j, bj in enumerate(b):
                out[i + j] += ai * bj
    return out


def _poly_pow(a: list[int], e: int) -> list[int]:
    r = [1]
    for _ in range(e):
        r = _poly_mul(r, a)
    return r


def _poly_eval(coeffs: list[int], x: int) -> int:
    acc = 0
    for c in reversed(coeffs):
        acc = acc * x + c
    return acc


def _frac_poly_trim(poly: list[Fraction]) -> list[Fraction]:
    out = poly[:]
    while len(out) > 1 and out[-1] == 0:
        out.pop()
    return out


def _frac_eval(poly: list[Fraction], x: Fraction) -> Fraction:
    acc = Fraction(0)
    for c in reversed(poly):
        acc = acc * x + c
    return acc


def _frac_remainder(a: list[Fraction], b: list[Fraction]) -> list[Fraction]:
    rest = _frac_poly_trim(a[:])
    divisor = _frac_poly_trim(b[:])
    while len(rest) >= len(divisor) and not (len(rest) == 1 and rest[0] == 0):
        shift = len(rest) - len(divisor)
        factor = rest[-1] / divisor[-1]
        for i, c in enumerate(divisor):
            rest[i + shift] -= factor * c
        rest = _frac_poly_trim(rest)
    return rest


def sturm_chain(poly: list[int]) -> list[list[Fraction]]:
    p = [Fraction(c) for c in _frac_poly_coeffs(poly)]
    d = [Fraction(i) * p[i] for i in range(1, len(p))] or [Fraction(0)]
    chain = [p, _frac_poly_trim(d)]
    while True:
        r = _frac_remainder(chain[-2], chain[-1])
        if len(r) == 1 and r[0] == 0:
            break
        chain.append([-c for c in r])
        if len(chain[-1]) == 1:
            break
    return chain


def _frac_poly_coeffs(poly: list[int]) -> list[int]:
    out = poly[:]
    while len(out) > 1 and out[-1] == 0:
        out.pop()
    return out


def _variations(chain: list[list[Fraction]], x: Fraction) -> int:
    signs = [c for c in (_frac_eval(p, x) for p in chain) if c != 0]
    return sum(1 for i in range(len(signs) - 1) if (signs[i] > 0) != (signs[i + 1] > 0))


def integer_roots(coeffs: list[int], lo: int, hi: int) -> list[int]:
    """Integer roots in [lo, hi] by exact Sturm isolation (mirrors the Kotlin code).

    Sturm counts keep even-multiplicity roots, which a pure sign-change scan misses.
    """
    poly = _frac_poly_coeffs(coeffs)
    if len(poly) <= 1:
        return []
    chain = sturm_chain(poly)
    half = Fraction(1, 2)
    found: set[int] = set()
    stack = [(lo, hi)]
    while stack:
        a, b = stack.pop()
        if _variations(chain, Fraction(a) - half) - _variations(chain, Fraction(b) + half) <= 0:
            continue
        if a == b:
            if _frac_eval([Fraction(c) for c in poly], Fraction(a)) == 0:
                found.add(a)
            continue
        mid = (a + b) // 2
        stack.append((a, mid))
        stack.append((mid + 1, b))
    return sorted(found)


def coppersmith_known_high_bits(n: int, p0: int, unknown_bits: int, m: int = 2, t: int = 1) -> tuple[int, int] | None:
    x_bound = 1 << unknown_bits
    dim = m + t + 1
    xp = [1]
    for _ in range(1, dim):
        xp.append(xp[-1] * x_bound)
    f = [p0, 1]
    basis: list[list[int]] = []
    for i in range(m):
        npow = n ** (m - i)
        fp = _poly_pow(f, i)
        row = [0] * dim
        for j, c in enumerate(fp):
            row[j] = npow * c * xp[j]
        basis.append(row)
    fm = _poly_pow(f, m)
    for k in range(t + 1):
        row = [0] * dim
        for j, c in enumerate(fm):
            col = j + k
            if col < dim:
                row[col] = c * xp[col]
        basis.append(row)
    for vec in lll_reduce(basis):
        coeffs = [vec[j] // xp[j] for j in range(dim)]
        for root in integer_roots(coeffs, -x_bound, x_bound):
            cand = p0 + root
            if 1 < cand < n:
                g = math.gcd(cand, n)
                if 1 < g < n:
                    return min(g, n // g), max(g, n // g)
    return None


# --------------------------------------------------------------------------
# small classical attacks
# --------------------------------------------------------------------------

def wiener_attack(n: int, e: int) -> int | None:
    """Returns d when the continued fraction of e/n reveals a small private exponent."""
    h2, h1 = 0, 1
    k2, k1 = 1, 0
    x, y = e, n
    while y:
        a = x // y
        h = a * h1 + h2
        d = a * k1 + k2
        h2, h1 = h1, h
        k2, k1 = k1, d
        if h and (e * d - 1) % h == 0:
            phi = (e * d - 1) // h
            s = n - phi + 1
            disc = s * s - 4 * n
            if disc >= 0 and is_perfect_square(disc) is not None:
                r = isqrt(disc)
                if (s - r) % 2 == 0 and (s - r) // 2 > 1 and n % ((s - r) // 2) == 0:
                    return d
        r = x - a * y
        if r == 0:
            break
        x, y = y, r
    return None


def lehman(n: int, cbrt_limit: int | None = None) -> int | None:
    if n % 2 == 0:
        return 2
    if is_perfect_square(n):
        return isqrt(n)
    limit = cbrt_limit or int(round(n ** (1 / 3))) + 1
    for k in range(1, limit + 1):
        a = isqrt(4 * k * n) + 1
        b = is_perfect_square(a * a - 4 * k * n)
        if b is not None:
            for cand in (a + b, a - b):
                g = math.gcd(cand, n)
                if 1 < g < n:
                    return g
    return None


def pollard_pm1(n: int, b1: int = 100_000) -> int | None:
    a = 2
    primes = _sieve(b1)
    for index, p in enumerate(primes, start=1):
        power = p
        while power <= b1 // p:
            power *= p
        a = pow(a, power, n)
        if index % 8 == 0 or index == len(primes):
            g = math.gcd(a - 1, n)
            if 1 < g < n:
                return g
            if g == n:
                return None
    return None


def _sieve(limit: int) -> list[int]:
    flags = bytearray([1]) * (limit + 1)
    flags[0:2] = b"\x00\x00"
    for i in range(2, isqrt(limit) + 1):
        if flags[i]:
            flags[i * i :: i] = bytes(len(flags[i * i :: i]))
    return [i for i in range(limit + 1) if flags[i]]


def batch_gcd(values: list[int]) -> list[tuple[int, int, int]]:
    product = 1
    for v in values:
        product *= v
    hits = []
    for i, v in enumerate(values):
        g = math.gcd(v, product // v)
        if 1 < g < v:
            for j, w in enumerate(values):
                if i != j:
                    h = math.gcd(v, w)
                    if 1 < h < min(v, w):
                        hits.append((i, j, h))
    return hits
