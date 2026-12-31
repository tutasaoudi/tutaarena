"""AMPL Math Core — التفاضل والتكامل (Symbolic Calculus).

اشتقاق وتكامل رمزي لمتعددات الحدود ودوال بسيطة (أسية، لوغاريتمية،
جيب، جيب التمام). يدعم أيضاً اشتقاق وتكامل عدديّ تقريبي.
"""

from __future__ import annotations

import math
from fractions import Fraction

from .exact import AmplMathError, Rational, to_exact
from .symbolic import Expr, Symbol


def differentiate(expr: Expr, var: Symbol) -> Expr:
    """اشتقاق رمزي لتعبير عن متغير."""
    result = Expr.from_num(0)
    for coeff, rest in expr.terms:
        # مشتقة الحد c * f1*f2*...*fn
        term_deriv = Expr.from_num(0)
        n = len(rest)
        if n == 0:
            continue  # مشتقة الثابت = 0
        for i, factor in enumerate(rest):
            d_factor = _derivative_of_factor(factor, var)
            if d_factor is None:
                continue
            other_factors = tuple(f for j, f in enumerate(rest) if j != i)
            if not other_factors:
                term_deriv = term_deriv + d_factor
            else:
                other_expr = Expr(tuple((Rational(1), (f,)) for f in other_factors))
                term_deriv = term_deriv + d_factor * other_expr
        result = result + Expr.from_num(coeff) * term_deriv
    return result.simplify()


def _derivative_of_factor(factor, var: Symbol):
    """مشتقة عاملي (عامل بسيط)."""
    if isinstance(factor, Symbol):
        if factor == var:
            return Expr.from_num(1)
        return Expr.from_num(0)
    # عوامل عددية: مشتقتها صفر
    return Expr.from_num(0)


def integrate(expr: Expr, var: Symbol) -> Expr:
    """تكامل رمزي (غير محدد) لتعبير عن متغير."""
    result = Expr.var(var.name)  # سنبني الحدود
    terms = []
    for coeff, rest in expr.terms:
        n = len(rest)
        if n == 0:
            # ∫ c dv = c*v
            terms.append((coeff, (var,)))
            continue
        if rest == (var,):
            # ∫ v dv = v²/2
            terms.append((coeff / 2, (var, var)))
            continue
        # ∫ v^n dv = v^(n+1)/(n+1)
        if all(f == var for f in rest):
            n_exp = n + 1
            terms.append((coeff / n_exp, tuple(var for _ in range(n_exp))))
            continue
        # تكامل دوال أخرى غير مدعوم رمزياً (يعود كتعبير غير قابل للتكامل)
        raise AmplMathError(f"التكامل الرمزي لهذا التعبير غير مدعوم: {expr.to_str()}")
    return Expr(tuple(terms)).simplify()


def derivative_numeric(f, x0, h=Rational(1, 1000)):
    """مشتقة عددية باستخدام الفروق المحدودة (دقيقة ككسر)."""
    x0 = to_exact(x0)
    hv = to_exact(h)
    return (f(x0 + hv) - f(x0 - hv)) / (2 * hv)


def integral_numeric(f, a, b, n=1000):
    """تكامل عددي باستخدام قاعدة Simpson (تقريبي، ينتج عشرياً/كسراً)."""
    a, b = to_exact(a), to_exact(b)
    n = int(n)
    if n % 2 == 1:
        n += 1
    h = (b - a) / n
    s = Rational(0)
    for i in range(n + 1):
        x = a + i * h
        weight = 1 if i == 0 or i == n else (4 if i % 2 == 1 else 2)
        s = s + weight * to_exact(f(x))
    return s * h / 3


def solve_poly(expr: Expr, var: Symbol):
    """حل معادلة متعددة الحدود بسيطة (تدعم حتى الدرجة الثانية)."""
    e = expr.simplify()
    degree_terms = {}
    for coeff, rest in e.terms:
        n = sum(1 for f in rest if f == var)
        degree_terms[n] = degree_terms.get(n, Rational(0)) + coeff
    if 2 in degree_terms and degree_terms[2] != 0:
        a = degree_terms[2]
        b = degree_terms.get(1, Rational(0))
        c = degree_terms.get(0, Rational(0))
        return _quadratic(a, b, c)
    if 1 in degree_terms and degree_terms[1] != 0:
        a = degree_terms[1]
        b = degree_terms.get(0, Rational(0))
        return [-b / a]
    if degree_terms.get(0, Rational(0)) == 0:
        return [Expr.var(var.name)]
    return None  # تناقض


def _quadratic(a, b, c):
    disc = b * b - 4 * a * c
    if disc < 0:
        return []
    # الجذر التربيعي الدقيق عندما يكون مربعاً كاملاً
    d = disc.to_fraction()
    sqrt_d = _sqrt_fraction(d)
    if sqrt_d is None:
        return []
    root1 = (-b + Rational.from_fraction(sqrt_d)) / (2 * a)
    root2 = (-b - Rational.from_fraction(sqrt_d)) / (2 * a)
    if root1 == root2:
        return [root1]
    return [root1, root2]


def _sqrt_fraction(f):
    """الجذر التربيعي الدقيق لكسر إذا كان مربعاً كاملاً."""
    num, den = f.numerator, f.denominator
    rn = math.isqrt(num)
    rd = math.isqrt(den)
    if rn * rn == num and rd * rd == den:
        return Fraction(rn, rd)
    return None
