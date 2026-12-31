"""AMPL Standard Library — الرياضيات (math).

دوال رياضية قياسية متاحة من داخل برامج AMPL. القيم الدقيقة هي الأساس:
- جذر مربع كامل يُرجع قيمة دقيقة.
- الدوال المثلثية واللوغاريتمية تُرجع قيماً عشرية دقيقة (تقريب عالي الدقة)
  مع الإشارة إلى أنها تقريبية.
"""

from __future__ import annotations

import math

from ..mathcore.exact import (
    AmplMathError, BigInt, Complex, DecimalExact, Rational, to_exact,
)
from ..mathcore.symbolic import Expr, Symbol
from ..mathcore.calculus import differentiate, integrate


def _to_decimal(x) -> DecimalExact:
    if isinstance(x, DecimalExact):
        return x
    return DecimalExact.from_fraction(Rational(x).to_fraction())


def sqrt(x):
    """الجذر التربيعي: دقيق إذا كان مربعاً كاملاً، وإلا تقريبي عشري."""
    x = to_exact(x)
    if isinstance(x, Complex):
        # جذر مركب: يُحسب تقريباً
        r = math.sqrt(abs(float(x.real.to_fraction())) + abs(float(x.imag.to_fraction())))
        return DecimalExact(str(r))
    xv = float(Rational(x).to_fraction())
    if xv < 0:
        raise AmplMathError("الجذر التربيعي لعدد سالب غير معرف في الأعداد الحقيقية")
    root = math.sqrt(xv)
    # التحقق من كونه مربعاً كاملاً
    r_exact = int(round(root))
    if r_exact * r_exact == int(xv) if xv == int(xv) else False:
        return Rational(r_exact)
    return DecimalExact(str(root))


def cbrt(x):
    x = to_exact(x)
    xv = float(Rational(x).to_fraction())
    return DecimalExact(str(math.cbrt(xv) if hasattr(math, "cbrt") else xv ** (1 / 3)))


def sin(x):
    x = to_exact(x)
    return DecimalExact(str(math.sin(float(Rational(x).to_fraction()))))


def cos(x):
    x = to_exact(x)
    return DecimalExact(str(math.cos(float(Rational(x).to_fraction()))))


def tan(x):
    x = to_exact(x)
    return DecimalExact(str(math.tan(float(Rational(x).to_fraction()))))


def asin(x):
    x = to_exact(x)
    return DecimalExact(str(math.asin(float(Rational(x).to_fraction()))))


def acos(x):
    x = to_exact(x)
    return DecimalExact(str(math.acos(float(Rational(x).to_fraction()))))


def log(x, base=None):
    """اللوغاريتم: لوغاريتم طبيعي أو بالأساس المعطى."""
    x = to_exact(x)
    xv = float(Rational(x).to_fraction())
    if xv <= 0:
        raise AmplMathError("اللوغاريتم لعدد غير موجب غير معرف")
    if base is None:
        return DecimalExact(str(math.log(xv)))
    base = to_exact(base)
    bv = float(Rational(base).to_fraction())
    if bv <= 0 or bv == 1:
        raise AmplMathError("الأساس يجب أن يكون موجباً ومختلفاً عن 1")
    return DecimalExact(str(math.log(xv, bv)))


def exp(x):
    x = to_exact(x)
    return DecimalExact(str(math.exp(float(Rational(x).to_fraction()))))


def pi():
    """ثابت π (تقريب عشري دقيق)."""
    return DecimalExact(str(math.pi))


def e():
    """ثابت e (تقريب عشري دقيق)."""
    return DecimalExact(str(math.e))


def gamma(x):
    """دالة غاما (تقريبية)."""
    x = to_exact(x)
    return DecimalExact(str(math.gamma(float(Rational(x).to_fraction()))))


def gcd(a, b):
    a = to_exact(a)
    b = to_exact(b)
    return BigInt(math.gcd(int(Rational(a).to_fraction()),
                            int(Rational(b).to_fraction())))


def lcm(a, b):
    a = to_exact(a)
    b = to_exact(b)
    av = int(Rational(a).to_fraction())
    bv = int(Rational(b).to_fraction())
    return BigInt(abs(av * bv) // math.gcd(av, bv) if av and bv else 0)


def factorial(n):
    n = to_exact(n)
    nv = int(Rational(n).to_fraction())
    if nv < 0:
        raise AmplMathError("العاملية لعدد سالب غير معرف")
    result = BigInt(1)
    for i in range(2, nv + 1):
        result = result * BigInt(i)
    return result


def abs_(x):
    x = to_exact(x)
    return abs(x)


def floor(x):
    x = to_exact(x)
    return BigInt(math.floor(float(Rational(x).to_fraction())))


def ceil(x):
    x = to_exact(x)
    return BigInt(math.ceil(float(Rational(x).to_fraction())))


def round_(x):
    x = to_exact(x)
    return BigInt(round(float(Rational(x).to_fraction())))


def sign(x):
    x = to_exact(x)
    if x > 0:
        return BigInt(1)
    if x < 0:
        return BigInt(-1)
    return BigInt(0)


def is_prime(n):
    """اختبار الأولية."""
    n = to_exact(n)
    nv = int(Rational(n).to_fraction())
    if nv < 2:
        return False
    if nv == 2:
        return True
    if nv % 2 == 0:
        return False
    for i in range(3, int(math.isqrt(nv)) + 1, 2):
        if nv % i == 0:
            return False
    return True


def is_even(n):
    n = to_exact(n)
    return (int(Rational(n).to_fraction()) % 2) == 0


def is_odd(n):
    n = to_exact(n)
    return (int(Rational(n).to_fraction()) % 2) != 0


def degrees(rad):
    """تحويل راديان إلى درجات."""
    rad = to_exact(rad)
    return DecimalExact(str(math.degrees(float(Rational(rad).to_fraction()))))


def radians(deg):
    """تحويل درجات إلى راديان."""
    deg = to_exact(deg)
    return DecimalExact(str(math.radians(float(Rational(deg).to_fraction()))))


def derivative(expr_str: str, var: str):
    """اشتقاق رمزي: يُأخذ تعبير رمزي ومتغير.

    في الإصدار 0.1، يُستخدم عبر المكتبة مع تعبيرات رمزية.
    """
    sym = Symbol(var)
    # بناء تعبير من نص بسيط (حدود متعددة الحدود)
    expr = _parse_simple_expr(expr_str, sym)
    return differentiate(expr, sym)


def integral(expr_str: str, var: str):
    """تكامل رمزي غير محدد."""
    sym = Symbol(var)
    expr = _parse_simple_expr(expr_str, sym)
    return integrate(expr, sym)


def _parse_simple_expr(text: str, var: Symbol) -> Expr:
    """بناء تعبير رمزي بسيط من نص (حدود متعددة الحدود وعمليات أساسية)."""
    # تبسيط: ندعم صيغة مثل "2*س^3 + س"
    text = text.replace("^", "**").replace(" ", "")
    # استخدام eval في سياق محدود جداً (فقط Symbol وعمليات رياضية)
    safe = {"س": var, "x": var, "Expr": Expr, "Rational": Rational,
            "Symbol": Symbol, "to_exact": to_exact}
    try:
        expr = eval(text, {"__builtins__": {}}, safe)
    except Exception as e:
        raise AmplMathError(f"تعبير رمزي غير صحيح: {text} ({e})")
    if isinstance(expr, (int, Rational, BigInt)):
        return Expr.from_num(expr)
    if isinstance(expr, Symbol):
        return Expr.var(expr.name)
    return expr
