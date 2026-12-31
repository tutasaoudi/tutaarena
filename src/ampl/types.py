"""AMPL — نظام الأنواع (Type System).

أنواع أساسية، مركبة، مصفوفات ذات أبعاد زمنية، قيود، وتوافق الأنواع.
"""

from __future__ import annotations

from dataclasses import dataclass, field

from .mathcore.exact import AmplMathError, Rational


class TypeError_ampl(Exception):
    """خطأ في تحليل الأنواع."""

    def __init__(self, message: str, line: int, col: int, severity: str = "خطأ مثبت"):
        super().__init__(f"[{severity}] عند السطر {line}، العمود {col}: {message}")
        self.message = message
        self.line = line
        self.col = col
        self.severity = severity


# ---------------------------------------------------------------------------
# الأنواع الأساسية
# ---------------------------------------------------------------------------

class Type:
    name = "أى"

    def __str__(self) -> str:
        return self.name


@dataclass(frozen=True)
class IntType(Type):
    name: str = "صحيح"


@dataclass(frozen=True)
class RationalType(Type):
    name: str = "كسري"


@dataclass(frozen=True)
class DecimalType(Type):
    name: str = "عشري"


@dataclass(frozen=True)
class ComplexType(Type):
    name: str = "مركب"


@dataclass(frozen=True)
class BoolType(Type):
    name: str = "منطقي"


@dataclass(frozen=True)
class StrType(Type):
    name: str = "نص"


@dataclass(frozen=True)
class AnyType(Type):
    name: str = "أى"


@dataclass(frozen=True)
class MatrixType(Type):
    """مصفوفة ذات أبعاد زمنية: صفوف × أعمدة."""
    rows: int
    cols: int
    name: str = ""

    def __init__(self, rows: int, cols: int):
        # dataclass frozen مع __init__ مخصص
        object.__setattr__(self, "rows", rows)
        object.__setattr__(self, "cols", cols)
        object.__setattr__(self, "name", f"مصفوفة[{rows}×{cols}]")

    def __str__(self) -> str:
        return f"مصفوفة[{self.rows}×{self.cols}]"


@dataclass(frozen=True)
class VectorType(Type):
    dim: int
    name: str = ""

    def __init__(self, dim: int):
        object.__setattr__(self, "dim", dim)
        object.__setattr__(self, "name", f"متجه[{dim}]")

    def __str__(self) -> str:
        return f"متجه[{self.dim}]"


@dataclass(frozen=True)
class FunctionType(Type):
    param_types: tuple
    return_type: Type
    name: str = "دالة"

    def __str__(self) -> str:
        params = ", ".join(str(p) for p in self.param_types)
        return f"دالة({params}) -> {self.return_type}"


@dataclass(frozen=True)
class ClassType(Type):
    name: str = "صنف"


# ---------------------------------------------------------------------------
# فحص التوافق
# ---------------------------------------------------------------------------

def unify(actual: Type, expected: Type) -> bool:
    """هل النوع actual متوافق مع expected؟"""
    if isinstance(expected, AnyType):
        return True
    if isinstance(actual, AnyType):
        return True
    if isinstance(actual, expected.__class__) and not isinstance(expected, (MatrixType, VectorType)):
        return True
    if isinstance(actual, MatrixType) and isinstance(expected, MatrixType):
        return actual.rows == expected.rows and actual.cols == expected.cols
    if isinstance(actual, VectorType) and isinstance(expected, VectorType):
        return actual.dim == expected.dim
    # الأعداد: صحيح → كسري → عشري → مركب (توسع)
    number_chain = {
        IntType: (IntType, RationalType, DecimalType, ComplexType),
        RationalType: (RationalType, DecimalType, ComplexType),
        DecimalType: (DecimalType, ComplexType),
        ComplexType: (ComplexType,),
    }
    if isinstance(expected, (IntType, RationalType, DecimalType, ComplexType)) and \
       isinstance(actual, (IntType, RationalType, DecimalType, ComplexType)):
        return isinstance(actual, number_chain[expected.__class__])
    return False


def arithmetic_result_type(t1: Type, t2: Type, op: str) -> Type:
    """نوع نتيجة عملية حسابية بين نوعين."""
    if op in ("+", "-", "×", "^", "%"):
        # الجمع/الطرح/الضرب يحافظ على النوع الدقيق الأعلى
        chain = {
            IntType: (IntType, RationalType, DecimalType, ComplexType),
            RationalType: (RationalType, DecimalType, ComplexType),
            DecimalType: (DecimalType, ComplexType),
            ComplexType: (ComplexType,),
        }
        for base in (IntType, RationalType, DecimalType, ComplexType):
            if isinstance(t1, chain[base]) and isinstance(t2, chain[base]):
                # نرفع النوع إلى أقوى النوعين
                order = [IntType, RationalType, DecimalType, ComplexType]
                rank = max(order.index(t1.__class__) if isinstance(t1, tuple(order)) else 0,
                           order.index(t2.__class__) if isinstance(t2, tuple(order)) else 0)
                return order[rank]()
        return ComplexType()
    if op == "÷":
        return RationalType()
    return ComplexType()


def comparison_result_type(t1: Type, op: str) -> Type:
    if op in ("=", "≠", "<", ">", "≤", "≥"):
        return BoolType()
    return BoolType()
