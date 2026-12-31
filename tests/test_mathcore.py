"""اختبارات المحرك الرياضي (Math Core)."""

import pytest
from fractions import Fraction

from ampl.mathcore.exact import (
    AmplMathError, BigInt, Complex, DecimalExact, Rational, to_exact,
)
from ampl.mathcore.linear import Matrix, Vector, check_dims
from ampl.mathcore.symbolic import Expr, Interval, Symbol
from ampl.mathcore.calculus import differentiate, integrate, solve_poly


# -- BigInt -------------------------------------------------------------------

def test_bigint_arithmetic():
    a = BigInt(10**30)
    b = BigInt(10**30 + 5)
    assert a + b == BigInt(2 * 10**30 + 5)
    assert b - a == BigInt(5)
    assert a * b == BigInt(10**60 + 5 * 10**30)
    assert a ** 3 == BigInt(10**90)


def test_bigint_division_by_zero():
    with pytest.raises(AmplMathError):
        BigInt(5) // BigInt(0)


def test_bigint_negative_pow():
    assert BigInt(2) ** -3 == Rational(1, 8)


def test_bigint_mod():
    assert BigInt(17) % BigInt(5) == BigInt(2)


# -- Rational ------------------------------------------------------------------

def test_rational_reduced():
    r = Rational(4, 6)
    assert r.numerator == 2
    assert r.denominator == 3


def test_rational_operations():
    assert Rational(1, 2) + Rational(1, 3) == Rational(5, 6)
    assert Rational(1, 2) * Rational(2, 3) == Rational(1, 3)
    assert Rational(3, 4) / Rational(1, 2) == Rational(3, 2)


def test_rational_division_by_zero():
    with pytest.raises(AmplMathError):
        Rational(1) / Rational(0)


def test_rational_negative_normalized():
    r = Rational(-4, -6)
    assert r.numerator == 2
    assert r.denominator == 3


def test_rational_is_integer():
    assert Rational(6, 3).is_integer()
    assert not Rational(1, 2).is_integer()


# -- DecimalExact --------------------------------------------------------------

def test_decimal_exact():
    d = DecimalExact("0.10")
    assert d.to_fraction() == Fraction(1, 10)


def test_decimal_add():
    d = DecimalExact("0.1") + DecimalExact("0.2")
    assert d.to_fraction() == Fraction(3, 10)


def test_decimal_from_fraction_rejects_non_terminating():
    with pytest.raises(AmplMathError):
        DecimalExact.from_fraction(Rational(1, 3).to_fraction())


# -- Complex -------------------------------------------------------------------

def test_complex():
    z = Complex(1, 2) * Complex(3, 4)
    assert z.real == Fraction(-5)
    assert z.imag == Fraction(10)


def test_complex_div_zero():
    with pytest.raises(AmplMathError):
        Complex(1, 1) / Complex(0, 0)


# -- Linear algebra ------------------------------------------------------------

def test_vector_add_dim_mismatch():
    with pytest.raises(AmplMathError):
        Vector([1, 2]) + Vector([1])


def test_vector_dot():
    v = Vector([1, 2, 3])
    assert v.dot(Vector([4, 5, 6])) == Rational(32)


def test_matrix_mul_dim_check():
    # 1×2 × 2×1 متوافق (لا يرفع خطأ)
    result = Matrix([[1, 2]], 1, 2) * Matrix([[1], [2]], 2, 1)
    assert result.shape == (1, 1)
    # 1×2 × 1×2 غير متوافق
    with pytest.raises(AmplMathError):
        Matrix([[1, 2]], 1, 2) * Matrix([[1, 2]], 1, 2)


def test_matrix_determinant():
    m = Matrix([[1, 2], [3, 4]])
    assert m.determinant() == Rational(-2)


def test_matrix_add_dim_mismatch():
    with pytest.raises(AmplMathError):
        Matrix([[1, 2], [3, 4]]) + Matrix([[1, 2, 3]])


def test_check_dims_add():
    assert check_dims((3, 3), (3, 3), "add") is None
    assert check_dims((3, 3), (2, 2), "add") is not None


def test_check_dims_mul():
    assert check_dims((2, 3), (3, 4), "mul") is None
    assert check_dims((2, 3), (2, 4), "mul") is not None


# -- Symbolic ------------------------------------------------------------------

def test_expr_simplify():
    x = Symbol("س")
    expr = Expr.var("س") + Expr.var("س")
    assert expr.simplify().equals(Expr.from_num(2) * Expr.var("س"))


def test_expr_subs_and_eval():
    x = Symbol("س")
    expr = (Expr.var("س") * Expr.from_num(2) + Expr.from_num(1))
    assert expr.subs({"س": 3}).evaluate({}).to_fraction() == Fraction(7)


def test_expr_solve_linear():
    x = Symbol("س")
    expr = Expr.var("س") * Expr.from_num(2) - Expr.from_num(6)
    sol = expr.solve_linear(x)
    assert sol is not None
    assert sol.evaluate({}).to_fraction() == Fraction(3)


def test_interval_contains():
    iv = Interval(Rational(0), Rational(10))
    assert iv.contains(Rational(5))
    assert not iv.contains(Rational(11))
    assert iv.is_zero_possible()


def test_interval_unbounded_zero_possible():
    iv = Interval.unbounded()
    assert iv.is_zero_possible()


def test_interval_intersect():
    iv = Interval(Rational(0), Rational(5)).intersect(Interval(Rational(3), Rational(10)))
    assert iv.lo == Rational(3) and iv.hi == Rational(5)


# -- Calculus ------------------------------------------------------------------

def test_differentiate_poly():
    x = Symbol("س")
    expr = Expr.var("س") ** 3
    # التعبير الناتج: 3*س² (كمجموع حدود)
    deriv = differentiate(expr, x)
    assert deriv.subs({"س": 2}).evaluate({}).to_fraction() == Fraction(12)


def test_integrate_poly():
    x = Symbol("س")
    expr = Expr.var("س")
    integ = integrate(expr, x)
    # ∫س dس = س²/2 — التقييم عند س=2 يعطي 2
    assert integ.subs({"س": 2}).evaluate({}).to_fraction() == Fraction(2)


def test_solve_poly_quadratic():
    x = Symbol("س")
    expr = Expr.var("س") ** 2 - Expr.from_num(4)
    roots = solve_poly(expr, x)
    assert roots is not None and len(roots) == 2


def test_to_exact_conversion():
    assert to_exact(5) == BigInt(5)
    assert to_exact(Rational(1, 2)) == Rational(1, 2)
