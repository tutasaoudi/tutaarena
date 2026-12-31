"""AMPL Math Core — القيم الدقيقة (Exact Arithmetic).

الجزء الأساسي من المحرك الرياضي: أعداد صحيحة دقيقة غير محدودة،
أعداد كسرية مختزلة، أعداد عشرية دقيقة، وأعداد مركبة.

كل الحساب هنا دقيق (Exact): لا توجد أخطاء تقريب إلا عند التحويل
الصريح إلى قيمة تقريبية (to_float) أو عند استخدام دوال عددية.
"""

from __future__ import annotations

import math
from dataclasses import dataclass
from fractions import Fraction


class AmplMathError(Exception):
    """خطأ رياضي يصعد من المحرك الرياضي."""


# ---------------------------------------------------------------------------
# BigInt — الأعداد الصحيحة ذات الدقة غير المحدودة
# ---------------------------------------------------------------------------

class BigInt:
    """عدد صحيح بدقة غير محدودة (يستخدم int الداخلي ذي الدقة غير المحدودة)."""

    __slots__ = ("value",)

    def __init__(self, value=0):
        if isinstance(value, BigInt):
            self.value = value.value
        elif isinstance(value, int):
            self.value = value
        elif isinstance(value, Fraction):
            if value.denominator != 1:
                raise AmplMathError("لا يمكن تحويل الكسر إلى عدد صحيح")
            self.value = value.numerator
        elif isinstance(value, float):
            if not float(value).is_integer():
                raise AmplMathError("القيمة العشرية ليست عدداً صحيحاً")
            self.value = int(value)
        else:
            raise AmplMathError(f"نوع غير مدعوم للتحويل إلى عدد صحيح: {type(value).__name__}")

    # -- التحويلات -----------------------------------------------------------
    @staticmethod
    def from_int(n: int) -> "BigInt":
        return BigInt(n)

    def to_int(self) -> int:
        return self.value

    def __hash__(self) -> int:
        return hash(self.value)

    # -- العمليات --------------------------------------------------------------
    def __add__(self, other):
        return BigInt(self.value + _as_bigint(other))

    def __radd__(self, other):
        return BigInt(_as_bigint(other).value + self.value)

    def __sub__(self, other):
        return BigInt(self.value - _as_bigint(other).value)

    def __rsub__(self, other):
        return BigInt(_as_bigint(other).value - self.value)

    def __mul__(self, other):
        return BigInt(self.value * _as_bigint(other).value)

    def __rmul__(self, other):
        return BigInt(_as_bigint(other).value * self.value)

    def __floordiv__(self, other):
        other = _as_bigint(other)
        if other.value == 0:
            raise AmplMathError("القسمة على صفر")
        return BigInt(self.value // other.value)

    def __rfloordiv__(self, other):
        other = _as_bigint(other)
        if other.value == 0:
            raise AmplMathError("القسمة على صفر")
        return BigInt(other.value // self.value)

    def __mod__(self, other):
        other = _as_bigint(other)
        if other.value == 0:
            raise AmplMathError("الباقي بالقسمة على صفر")
        return BigInt(self.value % other.value)

    def __pow__(self, exp):
        exp = _as_bigint(exp)
        if exp.value < 0:
            return Rational(1, self.value ** (-exp.value))
        return BigInt(self.value ** exp.value)

    def __neg__(self):
        return BigInt(-self.value)

    def __pos__(self):
        return self

    def __abs__(self):
        return BigInt(abs(self.value))

    def __eq__(self, other):
        if isinstance(other, BigInt):
            return self.value == other.value
        if isinstance(other, Rational):
            return Fraction(self.value, 1) == other.to_fraction()
        if isinstance(other, int):
            return self.value == other
        return NotImplemented

    def __lt__(self, other):
        if isinstance(other, (BigInt, int)):
            return self.value < _as_bigint(other).value
        if isinstance(other, Rational):
            return Fraction(self.value, 1) < other.to_fraction()
        return NotImplemented

    def __le__(self, other):
        if isinstance(other, (BigInt, int)):
            return self.value <= _as_bigint(other).value
        if isinstance(other, Rational):
            return Fraction(self.value, 1) <= other.to_fraction()
        return NotImplemented

    def __gt__(self, other):
        if isinstance(other, (BigInt, int)):
            return self.value > _as_bigint(other).value
        if isinstance(other, Rational):
            return Fraction(self.value, 1) > other.to_fraction()
        return NotImplemented

    def __ge__(self, other):
        if isinstance(other, (BigInt, int)):
            return self.value >= _as_bigint(other).value
        if isinstance(other, Rational):
            return Fraction(self.value, 1) >= other.to_fraction()
        return NotImplemented

    def gcd(self, other) -> "BigInt":
        return BigInt(math.gcd(self.value, _as_bigint(other).value))

    def __repr__(self) -> str:
        return f"BigInt({self.value})"

    def __str__(self) -> str:
        return str(self.value)


def _as_bigint(other) -> BigInt:
    if isinstance(other, BigInt):
        return other
    if isinstance(other, int):
        return BigInt(other)
    if isinstance(other, Rational):
        if other.denominator != 1:
            raise AmplMathError("لا يمكن استخدام العدد الكسري في عملية عدد صحيح")
        return BigInt(other.numerator)
    raise AmplMathError(f"نوع غير مدعوم: {type(other).__name__}")


# ---------------------------------------------------------------------------
# Rational — الأعداد الكسرية المختزلة
# ---------------------------------------------------------------------------

class Rational:
    """عدد كسري مختزل (بسط/مقام، المقام > 0، القاسم المشترك = 1)."""

    __slots__ = ("numerator", "denominator")

    def __init__(self, numerator=0, denominator=1):
        if isinstance(numerator, Rational):
            f = numerator.to_fraction()
            numerator, denominator = f.numerator, f.denominator
            denominator = denominator
        elif isinstance(numerator, BigInt):
            numerator = numerator.value
        elif not isinstance(numerator, int):
            numerator = int(numerator)
        if isinstance(denominator, BigInt):
            denominator = denominator.value
        elif isinstance(denominator, Rational):
            raise AmplMathError("يجب تحديد المقام بشكل منفصل")
        elif not isinstance(denominator, int):
            denominator = int(denominator)

        if denominator == 0:
            raise AmplMathError("المقام لا يمكن أن يكون صفراً")

        sign = 1
        if denominator < 0:
            sign = -1
            denominator = -denominator
            numerator = sign * numerator if numerator != 0 else numerator
            sign = -sign
        if numerator < 0:
            sign = -1
            numerator = -numerator
        else:
            sign = 1
        g = math.gcd(abs(numerator), denominator) if numerator != 0 else denominator
        self.numerator = sign * (numerator // g)
        self.denominator = denominator // g
        if self.numerator == 0:
            self.denominator = 1

    @staticmethod
    def from_fraction(f: Fraction) -> "Rational":
        return Rational(f.numerator, f.denominator)

    def to_fraction(self) -> Fraction:
        return Fraction(self.numerator, self.denominator)

    def to_int(self) -> int:
        if self.denominator != 1:
            raise AmplMathError("العدد ليس صحيحاً")
        return self.numerator

    def is_integer(self) -> bool:
        return self.denominator == 1

    def __hash__(self) -> int:
        return hash(self.to_fraction())

    # -- العمليات --------------------------------------------------------------
    def __add__(self, other):
        f1 = self.to_fraction()
        f2 = _as_fraction(other)
        return Rational.from_fraction(f1 + f2)

    def __radd__(self, other):
        return self + other

    def __sub__(self, other):
        f1 = self.to_fraction()
        f2 = _as_fraction(other)
        return Rational.from_fraction(f1 - f2)

    def __rsub__(self, other):
        return _as_fraction(other).__class__ and Rational.from_fraction(_as_fraction(other) - self.to_fraction())

    def __mul__(self, other):
        f2 = _as_fraction(other)
        return Rational.from_fraction(self.to_fraction() * f2)

    def __rmul__(self, other):
        return self * other

    def __truediv__(self, other):
        f2 = _as_fraction(other)
        if f2 == 0:
            raise AmplMathError("القسمة على صفر")
        return Rational.from_fraction(self.to_fraction() / f2)

    def __rtruediv__(self, other):
        f2 = _as_fraction(other)
        if self.to_fraction() == 0:
            raise AmplMathError("القسمة على صفر")
        return Rational.from_fraction(f2 / self.to_fraction())

    def __floordiv__(self, other):
        f2 = _as_fraction(other)
        if f2 == 0:
            raise AmplMathError("القسمة على صفر")
        return BigInt(self.to_fraction() // f2)

    def __pow__(self, exp):
        exp = _as_bigint(exp).value
        return Rational.from_fraction(self.to_fraction() ** exp)

    def __neg__(self):
        return Rational(-self.numerator, self.denominator)

    def __pos__(self):
        return self

    def __abs__(self):
        return Rational(abs(self.numerator), self.denominator)

    def __eq__(self, other):
        if isinstance(other, Rational):
            return self.to_fraction() == other.to_fraction()
        if isinstance(other, BigInt):
            return self.to_fraction() == Fraction(other.value, 1)
        if isinstance(other, int):
            return self.to_fraction() == Fraction(other, 1)
        return NotImplemented

    def __lt__(self, other):
        return self.to_fraction() < _as_fraction(other)

    def __le__(self, other):
        return self.to_fraction() <= _as_fraction(other)

    def __gt__(self, other):
        return self.to_fraction() > _as_fraction(other)

    def __ge__(self, other):
        return self.to_fraction() >= _as_fraction(other)

    def __repr__(self) -> str:
        return f"Rational({self.numerator}, {self.denominator})"

    def __str__(self) -> str:
        if self.denominator == 1:
            return str(self.numerator)
        return f"{self.numerator}/{self.denominator}"


def _as_fraction(other) -> Fraction:
    if isinstance(other, Rational):
        return other.to_fraction()
    if isinstance(other, BigInt):
        return Fraction(other.value, 1)
    if isinstance(other, int):
        return Fraction(other, 1)
    if isinstance(other, Fraction):
        return other
    if isinstance(other, float):
        return Fraction(other).limit_denominator(10**12)
    raise AmplMathError(f"نوع غير مدعوم: {type(other).__name__}")


# ---------------------------------------------------------------------------
# DecimalExact — الأعداد العشرية الدقيقة
# ---------------------------------------------------------------------------

class DecimalExact:
    """عدد عشري دقيق (scale-based). القيمة تساوي integer / 10^scale."""

    __slots__ = ("integer", "scale")

    def __init__(self, value=0, scale: int = 0):
        if isinstance(value, DecimalExact):
            self.integer = value.integer
            self.scale = value.scale
        elif isinstance(value, int):
            self.integer = value
            self.scale = scale
        elif isinstance(value, str):
            self.integer, self.scale = _parse_decimal_str(value)
        elif isinstance(value, float):
            self.integer, self.scale = _parse_decimal_float(value)
        else:
            raise AmplMathError(f"نوع غير مدعوم للتحويل إلى عشري: {type(value).__name__}")
        # اختزال
        while self.scale > 0 and self.integer % 10 == 0:
            self.integer //= 10
            self.scale -= 1

    @staticmethod
    def from_fraction(f: Fraction) -> "DecimalExact":
        # ملاحظة: لا يمكن تمثيل كل الكسور عشرياً بدقة — يرجى التأكد من أن المقام
        # من مضاعفات 2 و5 فقط.
        den = f.denominator
        num = f.numerator
        scale = 0
        while den % 2 == 0:
            den //= 2
            num *= 5
            scale += 1
        while den % 5 == 0:
            den //= 5
            num *= 2
            scale += 1
        if den != 1:
            raise AmplMathError("الكسر لا يمكن تمثيله عشرياً بدقة")
        sign = 1
        if num < 0:
            sign = -1
            num = -num
        return DecimalExact(sign * num, scale)

    def to_fraction(self) -> Fraction:
        return Fraction(self.integer, 10 ** self.scale)

    def to_float(self) -> float:
        return self.integer / (10.0 ** self.scale)

    def __add__(self, other):
        o = _as_decimal(other)
        s = max(self.scale, o.scale)
        return DecimalExact(self.integer * (10 ** (s - self.scale)) +
                            o.integer * (10 ** (s - o.scale)), s)

    def __radd__(self, other):
        return self + other

    def __sub__(self, other):
        o = _as_decimal(other)
        s = max(self.scale, o.scale)
        return DecimalExact(self.integer * (10 ** (s - self.scale)) -
                            o.integer * (10 ** (s - o.scale)), s)

    def __mul__(self, other):
        o = _as_decimal(other)
        return DecimalExact(self.integer * o.integer, self.scale + o.scale)

    def __rmul__(self, other):
        return self * other

    def __truediv__(self, other):
        o = _as_decimal(other)
        if o.to_fraction() == 0:
            raise AmplMathError("القسمة على صفر")
        return Rational.from_fraction(self.to_fraction() / o.to_fraction())

    def __neg__(self):
        return DecimalExact(-self.integer, self.scale)

    def __abs__(self):
        return DecimalExact(abs(self.integer), self.scale)

    def __eq__(self, other):
        if isinstance(other, DecimalExact):
            return self.to_fraction() == other.to_fraction()
        try:
            return self.to_fraction() == _as_fraction(other)
        except AmplMathError:
            return NotImplemented

    def __lt__(self, other):
        return self.to_fraction() < _as_fraction(other)

    def __le__(self, other):
        return self.to_fraction() <= _as_fraction(other)

    def __gt__(self, other):
        return self.to_fraction() > _as_fraction(other)

    def __ge__(self, other):
        return self.to_fraction() >= _as_fraction(other)

    def __repr__(self) -> str:
        return f"DecimalExact({self.integer}, {self.scale})"

    def __str__(self) -> str:
        s = str(abs(self.integer)).rjust(self.scale + 1, "0")
        if self.scale == 0:
            return str(self.integer)
        if self.integer < 0:
            return "-" + s[:-self.scale] + "." + s[-self.scale:]
        return s[:-self.scale] + "." + s[-self.scale:]


def _as_decimal(other) -> DecimalExact:
    if isinstance(other, DecimalExact):
        return other
    if isinstance(other, (BigInt, int)):
        return DecimalExact(int(other), 0)
    if isinstance(other, Rational):
        return DecimalExact.from_fraction(other.to_fraction())
    if isinstance(other, Fraction):
        return DecimalExact.from_fraction(other)
    if isinstance(other, float):
        return DecimalExact.from_fraction(Fraction(other).limit_denominator(10**12))
    raise AmplMathError(f"نوع غير مدعوم: {type(other).__name__}")


def _parse_decimal_str(s: str):
    s = s.strip()
    neg = False
    if s.startswith("-"):
        neg = True
        s = s[1:]
    if "." in s:
        parts = s.split(".")
        integer = int(parts[0] + parts[1]) if parts[0] or parts[1] else 0
        scale = len(parts[1])
    else:
        integer = int(s)
        scale = 0
    return (-integer if neg else integer), scale


def _parse_decimal_float(f: float):
    from decimal import Decimal as Dec
    d = Dec(str(f))
    return int(d.as_tuple().digits), -d.as_tuple().exponent


# ---------------------------------------------------------------------------
# Complex — الأعداد المركبة
# ---------------------------------------------------------------------------

class Complex:
    """عدد مركب: حقيقي + تخيلي."""

    __slots__ = ("real", "imag")

    def __init__(self, real=0, imag=0):
        self.real = _as_fraction(real)
        self.imag = _as_fraction(imag)

    def __add__(self, other):
        if not isinstance(other, Complex):
            other = Complex(other)
        return Complex(self.real + other.real, self.imag + other.imag)

    def __radd__(self, other):
        return self + other

    def __sub__(self, other):
        if not isinstance(other, Complex):
            other = Complex(other)
        return Complex(self.real - other.real, self.imag - other.imag)

    def __mul__(self, other):
        if not isinstance(other, Complex):
            other = Complex(other)
        return Complex(
            self.real * other.real - self.imag * other.imag,
            self.real * other.imag + self.imag * other.real,
        )

    def __truediv__(self, other):
        if not isinstance(other, Complex):
            other = Complex(other)
        den = other.real ** 2 + other.imag ** 2
        if den == 0:
            raise AmplMathError("القسمة على صفر")
        return Complex(
            (self.real * other.real + self.imag * other.imag) / den,
            (self.imag * other.real - self.real * other.imag) / den,
        )

    def __eq__(self, other):
        if isinstance(other, Complex):
            return self.real == other.real and self.imag == other.imag
        return self.real == other and self.imag == 0

    def conjugate(self) -> "Complex":
        return Complex(self.real, -self.imag)

    def __repr__(self) -> str:
        return f"Complex({self.real}, {self.imag})"

    def __str__(self) -> str:
        if self.imag == 0:
            return str(self.real)
        sign = "+" if self.imag.to_fraction() > 0 else "-"
        return f"{self.real} {sign} {abs(self.imag)}i"


# ---------------------------------------------------------------------------
# helpers عامة
# ---------------------------------------------------------------------------

def to_exact(value):
    """تحويل أي قيمة قابلة إلى صيغة دقيقة مناسبة."""
    if isinstance(value, (BigInt, Rational, DecimalExact, Complex)):
        return value
    if isinstance(value, int):
        return BigInt(value)
    if isinstance(value, Fraction):
        return Rational.from_fraction(value)
    if isinstance(value, float):
        return Rational.from_fraction(Fraction(value).limit_denominator(10**12))
    raise AmplMathError(f"لا يمكن تحويل القيمة إلى شكل دقيق: {type(value).__name__}")
