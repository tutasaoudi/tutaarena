"""AMPL Math Core — الجبر الخطي: متجهات، مصفوفات، وأبعاد.

المصفوفات لها أبعاد زمنية (static) تُستخدم من قبل محرك اكتشاف
الأخطاء الرياضي لاكتشاف أخطاء الأبعاد وقت الترجمة.
"""

from __future__ import annotations

from .exact import AmplMathError, BigInt, Rational, to_exact


class Vector:
    """متجه حقيقي/كسري دقيق."""

    __slots__ = ("values",)

    def __init__(self, values):
        self.values = [to_exact(v) for v in values]

    @property
    def dim(self) -> int:
        return len(self.values)

    def __len__(self) -> int:
        return len(self.values)

    def __getitem__(self, i):
        return self.values[i]

    def __setitem__(self, i, v):
        self.values[i] = to_exact(v)

    def __add__(self, other):
        if not isinstance(other, Vector):
            raise AmplMathError("لا يمكن جمع متجه مع قيمة غير متجه")
        if self.dim != other.dim:
            raise AmplMathError(f"أخطاء أبعاد: {self.dim} ≠ {other.dim}")
        return Vector([a + b for a, b in zip(self.values, other.values)])

    def __sub__(self, other):
        if not isinstance(other, Vector):
            raise AmplMathError("لا يمكن طرح متجه من قيمة غير متجه")
        if self.dim != other.dim:
            raise AmplMathError(f"أخطاء أبعاد: {self.dim} ≠ {other.dim}")
        return Vector([a - b for a, b in zip(self.values, other.values)])

    def dot(self, other) -> Rational:
        if not isinstance(other, Vector):
            raise AmplMathError("الضرب النقطي يتطلب متجهين")
        if self.dim != other.dim:
            raise AmplMathError(f"أخطاء أبعاد: {self.dim} ≠ {other.dim}")
        total = Rational(0)
        for a, b in zip(self.values, other.values):
            total = total + a * b
        return total

    def __repr__(self) -> str:
        return f"Vector({self.values})"


class Matrix:
    """مصفوفة دقيقة ذات أبعاد (rows × cols)."""

    __slots__ = ("rows", "cols", "data")

    def __init__(self, data, rows=None, cols=None):
        if isinstance(data, Matrix):
            self.rows, self.cols = data.rows, data.cols
            self.data = [list(r) for r in data.data]
            return
        if not isinstance(data, (list, tuple)) or not data:
            raise AmplMathError("المصفوفة فارغة أو غير صحيحة")
        if rows is None or cols is None:
            if not all(len(r) == len(data[0]) for r in data):
                raise AmplMathError("المصفوفة ليست مستطيلة")
            self.rows = len(data)
            self.cols = len(data[0])
        else:
            self.rows, self.cols = rows, cols
        self.data = [[to_exact(v) for v in row] for row in data]

    @property
    def shape(self):
        return (self.rows, self.cols)

    def __add__(self, other):
        if not isinstance(other, Matrix):
            raise AmplMathError("لا يمكن جمع مصفوفة مع قيمة غير مصفوفة")
        if self.shape != other.shape:
            raise AmplMathError(f"أخطاء أبعاد: {self.shape} ≠ {other.shape}")
        return Matrix([[a + b for a, b in zip(r1, r2)] for r1, r2 in zip(self.data, other.data)],
                      self.rows, self.cols)

    def __mul__(self, other):
        if isinstance(other, (int, Rational, BigInt)):
            return Matrix([[v * other for v in row] for row in self.data], self.rows, self.cols)
        if not isinstance(other, Matrix):
            raise AmplMathError("الضرب المصفوفي يتطلب مصفوفة")
        if self.cols != other.rows:
            raise AmplMathError(f"أخطاء أبعاد في الضرب المصفوفي: {self.shape} × {other.shape}")
        result = []
        for i in range(self.rows):
            row = []
            for j in range(other.cols):
                s = Rational(0)
                for k in range(self.cols):
                    s = s + self.data[i][k] * other.data[k][j]
                row.append(s)
            result.append(row)
        return Matrix(result, self.rows, other.cols)

    def transpose(self) -> "Matrix":
        return Matrix([[self.data[i][j] for i in range(self.rows)] for j in range(self.cols)],
                      self.cols, self.rows)

    def determinant(self) -> Rational:
        if self.rows != self.cols:
            raise AmplMathError("المحدد يتطلب مصفوفة مربعة")
        n = self.rows
        # تحويل كل القيم إلى كسرية للتأكد من الحساب الدقيق
        m = [[Rational(v) for v in row] for row in self.data]
        det = Rational(1)
        for i in range(n):
            pivot = i
            while pivot < n and m[pivot][i] == 0:
                pivot += 1
            if pivot == n:
                return Rational(0)
            if pivot != i:
                m[i], m[pivot] = m[pivot], m[i]
                det = -det
            piv = m[i][i]
            det = det * piv
            for r in range(i + 1, n):
                factor = m[r][i] / piv
                for c in range(i, n):
                    m[r][c] = m[r][c] - factor * m[i][c]
        return det

    def identity(cls_or_self, n: int) -> "Matrix":
        mat = Matrix.zeros(n, n)
        for i in range(n):
            mat.data[i][i] = Rational(1)
        return mat

    @staticmethod
    def zeros(rows: int, cols: int) -> "Matrix":
        return Matrix([[Rational(0) for _ in range(cols)] for _ in range(rows)], rows, cols)

    def __repr__(self) -> str:
        return f"Matrix({self.shape})"


def check_dims(shape_a, shape_b, op: str):
    """فحص أبعاد زمني يُستخدمه محرك اكتشاف الأخطاء الرياضي.

    يُرجع None إذا كانت الأبعاد متوافقة، وإلا يُرجع وصف الخطأ.
    """
    if op == "add":
        if shape_a != shape_b:
            return f"أخطاء أبعاد: لا يمكن جمع مصفوفات {shape_a} مع {shape_b}"
        return None
    if op == "mul":
        if shape_a[1] != shape_b[0]:
            return f"أخطاء أبعاد: لا يمكن ضرب مصفوفات {shape_a} مع {shape_b}"
        return None
    return f"أخطاء أبعاد غير متوافقة لـ {op}"
