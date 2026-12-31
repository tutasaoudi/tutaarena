"""AMPL Math Core — الحساب الرمزي (Symbolic Computation).

يوفّر تعبيرات رمزية، تبسيطها، والتعامل مع المتغيرات والثوابت،
والمقارنة الرمزية، والتحويل إلى فترات زمنية لتغذية التحليل الساكن.
"""

from __future__ import annotations

import math
from dataclasses import dataclass, field

from .exact import AmplMathError, BigInt, Rational, to_exact


class Symbol:
    """متغير رمزي."""

    __slots__ = ("name",)

    def __init__(self, name: str):
        self.name = name

    def __repr__(self) -> str:
        return f"Symbol({self.name})"

    def __str__(self) -> str:
        return self.name

    def __eq__(self, other):
        return isinstance(other, Symbol) and self.name == other.name

    def __hash__(self) -> int:
        return hash(self.name)


@dataclass(frozen=True)
class Expr:
    """تعبير رمزي عام (مجموع حدوث، كسور، أسس)."""

    terms: tuple = field(default_factory=tuple)

    # -- البناء -------------------------------------------------------------
    @staticmethod
    def from_num(value) -> "Expr":
        v = to_exact(value)
        coeff = Rational(v) if isinstance(v, BigInt) else v
        return Expr(((coeff, ()),))

    @staticmethod
    def var(name: str) -> "Expr":
        return Expr(((Rational(1), (Symbol(name),)),))

    def simplify(self) -> "Expr":
        terms = {}
        for t in self.terms:
            coeff, rest = _split_term(t)
            if not rest:
                terms[()] = terms.get((), Rational(0)) + coeff
                continue
            terms[rest] = terms.get(rest, Rational(0)) + coeff
        # إزالة الحدود ذات المعامل 0
        result = [(c, r) for r, c in terms.items() if c != 0]
        result.sort(key=lambda tr: _term_key(tr[1]))
        return Expr(tuple((c, r) for c, r in result))

    # -- العمليات --------------------------------------------------------------
    def __add__(self, other):
        other = _as_expr(other)
        terms = tuple(self.terms) + tuple(other.terms)
        return Expr(terms).simplify()

    def __radd__(self, other):
        return self + other

    def __sub__(self, other):
        other = _as_expr(other)
        terms = tuple(self.terms) + tuple((-c, r) for c, r in other.terms)
        return Expr(terms).simplify()

    def __rsub__(self, other):
        other = _as_expr(other)
        terms = tuple(other.terms) + tuple((-c, r) for c, r in self.terms)
        return Expr(terms).simplify()

    def __mul__(self, other):
        other = _as_expr(other)
        terms = []
        for c1, r1 in self.terms:
            for c2, r2 in other.terms:
                if not r1:
                    terms.append((c1 * c2, r2))
                elif not r2:
                    terms.append((c1 * c2, r1))
                else:
                    terms.append((c1 * c2, tuple(sorted(r1 + r2, key=str))))
        return Expr(tuple(terms)).simplify()

    def __rmul__(self, other):
        return self * other

    def __pow__(self, exp):
        exp_val = to_exact(exp)
        if not isinstance(exp_val, BigInt) or exp_val.value < 0:
            raise AmplMathError("الأسس يجب أن تكون أعداداً صحيحة غير سالبة")
        n = exp_val.value
        if n == 0:
            return Expr.from_num(1)
        result = Expr.from_num(1)
        for _ in range(n):
            result = result * self
        return result

    def subs(self, var_map: dict) -> "Expr":
        """استبدال المتغيرات بقيم رمزية أو عددية."""
        terms = []
        for coeff, rest in self.terms:
            new_rest = []
            for factor in rest:
                if isinstance(factor, Symbol) and factor.name in var_map:
                    new_factor = var_map[factor.name]
                    if isinstance(new_factor, Expr):
                        # ضرب الحد بالمتغير في التعبير
                        sub_terms = [(c, r) for c, r in new_factor.terms]
                        coeff_times = [c * coeff for c in sub_terms]
                        for c, r in zip(coeff_times, sub_terms):
                            r_full = tuple(sorted(rest_remaining(rest, factor) + r, key=str))
                            terms.append((c, r_full))
                        continue
                    else:
                        new_rest.append(to_exact(new_factor))
                else:
                    new_rest.append(factor)
            if not new_rest:
                terms.append((coeff, ()))
            else:
                terms.append((coeff, tuple(new_rest)))
        return Expr(tuple(terms)).simplify()

    def is_constant(self) -> bool:
        return all(not rest for _, rest in self.terms)

    def evaluate(self, var_map: dict):
        """تقييم التعبير إلى قيمة دقيقة."""
        result = Expr.from_num(0)
        for coeff, rest in self.terms:
            term_value = coeff
            for factor in rest:
                if isinstance(factor, Symbol):
                    term_value = term_value * to_exact(var_map[factor.name])
                else:
                    term_value = term_value * to_exact(factor)
            result = result + Expr.from_num(term_value)
        if len(result.terms) == 0:
            return Rational(0)
        if len(result.terms) == 1 and not result.terms[0][1]:
            c = result.terms[0][0]
            return c if isinstance(c, (Rational, BigInt)) else Rational(c)
        return result

    def to_str(self) -> str:
        if len(self.terms) == 0:
            return "0"
        parts = []
        for coeff, rest in self.terms:
            if not rest:
                parts.append(_fmt_coeff(coeff))
            else:
                monomial = "".join(_fmt_factor(f) for f in rest)
                if coeff == 1:
                    parts.append(monomial)
                elif coeff == -1:
                    parts.append("-" + monomial)
                else:
                    parts.append(f"{_fmt_coeff(coeff)}×{monomial}")
        return " + ".join(parts)

    def __repr__(self) -> str:
        return f"Expr({self.to_str()})"

    def __str__(self) -> str:
        return self.to_str()

    # -- المقارنة رمزية ---------------------------------------------------------
    def equals(self, other) -> bool:
        """مقارنة رمزية: هل التعبيران متساويان بعد التبسيط؟"""
        return (self.simplify().terms == _as_expr(other).simplify().terms)

    def solve_linear(self, var: Symbol) -> "Expr | None":
        """حل معادلة خطية من الشكل a*var + b = 0 بالنسبة لمتغير واحد."""
        e = self.simplify()
        coeff = Rational(0)
        constant = Rational(0)
        for c, rest in e.terms:
            if len(rest) == 1 and rest[0] == var:
                coeff = coeff + c
            else:
                constant = constant + c * _monomial_value(rest)
        if coeff == 0:
            if constant == 0:
                return Expr.var(var.name)  # أي قيمة
            return None  # تناقض
        return Expr.from_num(-constant / coeff)


def _split_term(term):
    coeff, rest = term
    return coeff, rest


def _monomial_value(rest) -> Rational:
    value = Rational(1)
    for f in rest:
        value = value * to_exact(f)
    return value


def _term_key(rest) -> str:
    return "".join(sorted(str(f) for f in rest))


def _fmt_coeff(c) -> str:
    return str(c)


def _fmt_factor(f) -> str:
    return str(f)


def _as_expr(value) -> Expr:
    if isinstance(value, Expr):
        return value
    if isinstance(value, (int, Rational, BigInt)):
        return Expr.from_num(value)
    if isinstance(value, Symbol):
        return Expr.var(value.name)
    raise AmplMathError(f"لا يمكن تحويل القيمة إلى تعبير رمزي: {type(value).__name__}")


def rest_remaining(rest, factor):
    return tuple(f for f in rest if f != factor)


# ---------------------------------------------------------------------------
# الفترات الزمنية (Intervals) — للتحليل المجرّد
# ---------------------------------------------------------------------------

@dataclass(frozen=True)
class Interval:
    """فترة [lo, hi] أو قيم مفردة."""

    lo: object
    hi: object
    can_be_empty: bool = False

    @staticmethod
    def point(v) -> "Interval":
        return Interval(to_exact(v), to_exact(v))

    @staticmethod
    def unbounded() -> "Interval":
        return Interval(None, None)

    def contains(self, v) -> bool:
        v = to_exact(v)
        if self.lo is not None and v < self.lo:
            return False
        if self.hi is not None and v > self.hi:
            return False
        return True

    def is_zero_possible(self) -> bool:
        """هل يمكن أن تكون القيمة صفراً؟"""
        if self.lo is None or self.hi is None:
            return True
        return self.lo <= 0 <= self.hi

    def intersect(self, other: "Interval") -> "Interval":
        lo = self.lo if self.lo is None else (other.lo if other.lo is None else max(self.lo, other.lo))
        hi = self.hi if self.hi is None else (other.hi if other.hi is None else min(self.hi, other.hi))
        if lo is not None and hi is not None and lo > hi:
            return Interval(lo, hi, can_be_empty=True)
        return Interval(lo, hi)

    def __str__(self) -> str:
        if self.can_be_empty:
            return "∅"
        if self.lo is None and self.hi is None:
            return "(-∞, ∞)"
        if self.lo is not None and self.hi is not None and self.lo == self.hi:
            return str(self.lo)
        lo = "-∞" if self.lo is None else str(self.lo)
        hi = "∞" if self.hi is None else str(self.hi)
        return f"[{lo}, {hi}]"
