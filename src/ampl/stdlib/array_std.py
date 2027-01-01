"""AMPL Standard Library — المصفوفات والمتجهات (arrays)."""

from __future__ import annotations

from ..mathcore.exact import AmplMathError, Rational, to_exact


def _conv(x):
    """تحويل القيمة إلى الشكل الدقيق إذا كانت رقمية، أو تمريرها كما هي."""
    if isinstance(x, (list, str, bool)):
        return x
    try:
        return to_exact(x)
    except AmplMathError:
        return x


def _to_index(x):
    """تحويل قيمة عددية (BigInt/Rational/Decimal/int) إلى int."""
    if hasattr(x, "to_int"):
        return x.to_int()
    return int(x)


def length(arr) -> int:
    """طول المتجه/المصفوفة (عدد العناصر)."""
    if isinstance(arr, list):
        return len(arr)
    raise AmplMathError("الطول يتطلب متجهاً أو مصفوفة")


def get(arr, index: int):
    """الوصول إلى عنصر بمؤشر (مع فحص حدود)."""
    if hasattr(index, "value") and isinstance(index.value, int):
        idx = index.value
    else:
        idx = int(index)
    if not isinstance(arr, list):
        raise AmplMathError("الوصول يتطلب متجهاً أو مصفوفة")
    if idx < 0 or idx >= len(arr):
        raise AmplMathError(f"مؤشر خارج الحدود: {idx} (الطول {len(arr)})")
    return arr[idx]


def set(arr, index: int, value):
    """تعيين عنصر بمؤشر (مع فحص حدود)."""
    idx = _to_index(index)
    if not isinstance(arr, list):
        raise AmplMathError("التعيين يتطلب متجهاً أو مصفوفة")
    if idx < 0 or idx >= len(arr):
        raise AmplMathError(f"مؤشر خارج الحدود: {idx} (الطول {len(arr)})")
    arr[idx] = _conv(value)
    return arr


def push(arr, value):
    """إضافة عنصر إلى نهاية المتجه."""
    if not isinstance(arr, list):
        raise AmplMathError("الإضافة تتطلب متجهاً")
    arr.append(_conv(value))
    return arr


def pop(arr):
    """إزالة وإعادة آخر عنصر."""
    if not isinstance(arr, list) or not arr:
        raise AmplMathError("لا يمكن إزالة عنصر من متجه فارغ")
    return arr.pop()


def sum_(arr):
    """مجموع عناصر المتجه (حساب دقيق)."""
    if not isinstance(arr, list):
        raise AmplMathError("المجموع يتطلب متجهاً")
    total = Rational(0)
    for v in arr:
        total = total + _conv(v)
    return total


def min_(arr):
    if not isinstance(arr, list) or not arr:
        raise AmplMathError("الحد الأدنى يتطلب متجهاً غير فارغ")
    return min(arr, key=lambda v: _conv(v))


def max_(arr):
    if not isinstance(arr, list) or not arr:
        raise AmplMathError("الحد الأعلى يتطلب متجهاً غير فارغ")
    return max(arr, key=lambda v: _conv(v))


def reverse(arr):
    """عكس ترتيب المتجه."""
    if not isinstance(arr, list):
        raise AmplMathError("العكس يتطلب متجهاً")
    arr.reverse()
    return arr


def range_(start, end=None, step=1):
    """إنشاء متجه من قيم متتالية."""
    start = to_exact(start)
    if end is None:
        # range(ن) — من 0 إلى ن-1
        n = int(to_exact(start).to_fraction()) if hasattr(to_exact(start), "to_fraction") else int(start)
        return [to_exact(i) for i in range(n)]
    end = to_exact(end)
    step = to_exact(step)
    result = []
    i = start
    sv = int(step.to_fraction()) if hasattr(step, "to_fraction") else int(step)
    while (sv > 0 and i < end) or (sv < 0 and i > end):
        result.append(i)
        i = i + to_exact(sv)
    return result


def make_vector(*values):
    """بناء متجه من قيم."""
    return [_conv(v) for v in values]


def dot(a, b):
    """الضرب النقطي لمتجهين."""
    if not isinstance(a, list) or not isinstance(b, list):
        raise AmplMathError("الضرب النقطي يتطلب متجهين")
    if len(a) != len(b):
        raise AmplMathError(f"أخطاء أبعاد: {len(a)} ≠ {len(b)}")
    total = Rational(0)
    for x, y in zip(a, b):
        total = total + to_exact(x) * to_exact(y)
    return total


def matrix_mul(a, b):
    """ضرب مصفوفيتين."""
    if not isinstance(a, list) or not isinstance(b, list):
        raise AmplMathError("الضرب المصفوفي يتطلب مصفوفتين")
    rows_a = len(a)
    cols_a = len(a[0]) if a and isinstance(a[0], list) else 0
    rows_b = len(b)
    cols_b = len(b[0]) if b and isinstance(b[0], list) else 0
    if cols_a != rows_b:
        raise AmplMathError(f"أخطاء أبعاد: {rows_a}×{cols_a} × {rows_b}×{cols_b}")
    result = []
    for i in range(rows_a):
        row = []
        for j in range(cols_b):
            s = Rational(0)
            for k in range(cols_a):
                s = s + to_exact(a[i][k]) * to_exact(b[k][j])
            row.append(s)
        result.append(row)
    return result
