"""AMPL Standard Library — النصوص (text)."""

from __future__ import annotations


def length(s: str) -> int:
    """طول النص (عدد الأحرف)."""
    return len(s)


def concat(*parts: str) -> str:
    """ضمّ عدة نصوص."""
    return "".join(str(p) for p in parts)


def _to_index(x):
    """تحويل قيمة عددية (BigInt/Rational/Decimal/int) إلى int."""
    if hasattr(x, "to_int"):
        return x.to_int()
    return int(x)


def substring(s: str, start: int, end: int | None = None) -> str:
    """استخراج جزء من النص: من البداية إلى النهاية (استبعاد النهاية)."""
    start = _to_index(start)
    if end is None:
        return s[start:]
    return s[start:_to_index(end)]


def replace(s: str, old: str, new: str) -> str:
    """استبدال كل ظهورات `old` بـ `new`."""
    return s.replace(old, new)


def upper(s: str) -> str:
    """تحويل النص إلى الأحرف الكبيرة."""
    return s.upper()


def lower(s: str) -> str:
    """تحويل النص إلى الأحرف الصغيرة."""
    return s.lower()


def trim(s: str) -> str:
    """إزالة الفراغات من الطرفين."""
    return s.strip()


def split(s: str, sep: str) -> list:
    """تقسيم النص إلى قائمة باستخدام الفاصل."""
    return s.split(sep)


def join(parts: list, sep: str) -> str:
    """ضمّ قائمة من النصوص بفاصل."""
    return sep.join(str(p) for p in parts)


def starts_with(s: str, prefix: str) -> bool:
    return s.startswith(prefix)


def ends_with(s: str, suffix: str) -> bool:
    return s.endswith(suffix)


def contains(s: str, sub: str) -> bool:
    return sub in s


def index_of(s: str, sub: str) -> int:
    """موضع أول ظهور (-1 إذا لم يوجد)."""
    idx = s.find(sub)
    return idx


def char_code(s: str, idx: int = 0) -> int:
    """رمز الحرف (unicode) عند الفهرس المعطى."""
    return ord(s[int(idx)])


def char_category(s: str, idx: int = 0) -> str:
    """فئة الحرف (كود فئة Unicode: L لحرف، N لرقم، الخ)."""
    import unicodedata
    c = s[int(idx)]
    return unicodedata.category(c)


def repeat(s: str, n: int) -> str:
    return s * int(n)


def to_string(value) -> str:
    """تحويل أي قيمة إلى نص."""
    from ..mathcore.exact import DecimalExact, Rational, BigInt
    if isinstance(value, DecimalExact):
        return str(value)
    if isinstance(value, Rational):
        return str(value)
    if isinstance(value, BigInt):
        return str(value)
    if isinstance(value, bool):
        return "صحيح" if value else "خطأ"
    return str(value)


def to_number(s: str):
    """تحويل نص إلى عدد (دقيق)."""
    from ..mathcore.exact import BigInt, DecimalExact
    s = s.strip()
    try:
        if "." in s or "e" in s.lower():
            return DecimalExact(s)
        return BigInt(int(s))
    except ValueError:
        from ..mathcore.exact import AmplMathError
        raise AmplMathError(f"النص '{s}' لا يمكن تحويله إلى عدد")
