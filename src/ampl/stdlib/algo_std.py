"""AMPL Standard Library — الخوارزميات وهياكل البيانات (algorithms)."""

from __future__ import annotations

from ..mathcore.exact import to_exact


def sort_(arr):
    """ترتيب المتجه تصاعدياً (نسخة مُرتبة، لا يغير الأصل)."""
    if not isinstance(arr, list):
        raise ValueError("الترتيب يتطلب متجهاً")
    return sorted(arr, key=lambda v: to_exact(v))


def sort_desc(arr):
    """ترتيب المتجه تنازلياً."""
    if not isinstance(arr, list):
        raise ValueError("الترتيب يتطلب متجهاً")
    return sorted(arr, key=lambda v: to_exact(v), reverse=True)


def binary_search(arr, target):
    """بحث ثنائي في متجه مُرتب. يُرجع المؤشر أو -1."""
    if not isinstance(arr, list):
        raise ValueError("البحث يتطلب متجهاً")
    lo, hi = 0, len(arr) - 1
    t = to_exact(target)
    while lo <= hi:
        mid = (lo + hi) // 2
        if to_exact(arr[mid]) == t:
            return mid
        if to_exact(arr[mid]) < t:
            lo = mid + 1
        else:
            hi = mid - 1
    return -1


def linear_search(arr, target):
    """بحث خطي. يُرجع المؤشر أو -1."""
    t = to_exact(target)
    for i, v in enumerate(arr):
        if to_exact(v) == t:
            return i
    return -1


def unique(arr):
    """إزالة التكرارات (مع الحفاظ على الترتيب الأول)."""
    seen = []
    result = []
    for v in arr:
        if not any(to_exact(v) == to_exact(s) for s in seen):
            seen.append(v)
            result.append(v)
    return result


def reverse_(arr):
    """عكس المتجه (نسخة مُعادة)."""
    return list(reversed(arr))


def count(arr, value):
    """عدد مرات ظهور قيمة."""
    t = to_exact(value)
    return sum(1 for v in arr if to_exact(v) == t)


def sum_(arr):
    """مجموع عناصر المتجه."""
    from ..mathcore.exact import Rational
    total = Rational(0)
    for v in arr:
        total = total + to_exact(v)
    return total


def product(arr):
    """ضرب عناصر المتجه."""
    from ..mathcore.exact import Rational
    total = Rational(1)
    for v in arr:
        total = total * to_exact(v)
    return total


def mean(arr):
    """المتوسط الحسابي."""
    if not arr:
        raise ValueError("المتوسط يتطلب متجهاً غير فارغ")
    from ..mathcore.exact import Rational
    total = Rational(0)
    for v in arr:
        total = total + to_exact(v)
    return total / len(arr)
