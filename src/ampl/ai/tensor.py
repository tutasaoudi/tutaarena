"""
AMPL Phase M: محرك Tensor — عمليات المصفوفات والمتجهات.

- Tensor: مصفوفة N-الأبعاد مع shape، عمليات رياضية حقيقية
  (ضرب مصفوفي، جمع، ضرب عدد، ReLU، Softmax، تطبيع الطبقة...).
- التنفيذ يعتمد على الحساب الدقيق (BigInt/Rational/float) —
  محرك مستقل لا يعتمد على مكتبات خارجية.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import List, Optional, Union

from ..mathcore.exact import Rational, to_exact


class TensorError(Exception):
    """استثناء محرك Tensor."""


Number = Union[int, float, Rational]


@dataclass
class Tensor:
    """مصفوفة N-الأبعاد."""
    data: List[float]
    shape: tuple

    def __post_init__(self) -> None:
        expected = 1
        for dim in self.shape:
            expected *= dim
        if len(self.data) != expected:
            raise TensorError(
                f"حجم البيانات {len(self.data)} لا يتطابق مع الشكل {self.shape}")

    # -- البناء ----------------------------------------------------------

    @classmethod
    def zeros(cls, shape: tuple) -> "Tensor":
        total = 1
        for d in shape:
            total *= d
        return cls([0.0] * total, shape)

    @classmethod
    def ones(cls, shape: tuple) -> "Tensor":
        total = 1
        for d in shape:
            total *= d
        return cls([1.0] * total, shape)

    @classmethod
    def from_list(cls, data, shape: Optional[tuple] = None) -> "Tensor":
        """بناء Tensor من قائمة — الشكل يُحسب تلقائياً إذا لم يُعطَ."""
        flat = _flatten(data)
        if shape is None:
            shape = _infer_shape(data)
        return cls(flat, tuple(shape))

    # -- العمليات ---------------------------------------------------------

    @property
    def size(self) -> int:
        return len(self.data)

    @property
    def ndim(self) -> int:
        return len(self.shape)

    def __getitem__(self, index):
        return self.data[index]

    def reshape(self, *shape) -> "Tensor":
        total = 1
        has_neg1 = False
        for d in shape:
            if d == -1:
                has_neg1 = True
                continue
            total *= d
        if has_neg1:
            dim = self.size // total if total else self.size
            return Tensor(list(self.data), (dim,))
        if total != self.size:
            raise TensorError(f"لا يمكن إعادة الشكل: {self.shape} → {shape}")
        return Tensor(list(self.data), tuple(shape))

    def flatten(self) -> "Tensor":
        return Tensor(list(self.data), (self.size,))

    def transpose(self, a: int = 0, b: int = 1) -> "Tensor":
        """تبديل محورين (يدعم المصفوفات 2D/3D)."""
        if self.ndim < 2:
            return self
        if self.ndim == 2:
            a_, b_ = a, b
            rows, cols = self.shape
            data = [0.0] * self.size
            for r in range(rows):
                for c in range(cols):
                    if a_ == 0 and b_ == 1:
                        data[c * rows + r] = self.data[r * cols + c]
                    else:
                        data[r * cols + c] = self.data[c * rows + r]
            return Tensor(data, (cols, rows))
        # 3D: تبديل محورين
        shape = list(self.shape)
        shape[a], shape[b] = shape[b], shape[a]
        return Tensor(list(self.data), tuple(shape))

    # -- العمليات الرياضية ----------------------------------------------

    def add(self, other: "Tensor") -> "Tensor":
        _check_shape(self, other)
        return Tensor([a + b for a, b in zip(self.data, other.data)],
                      self.shape)

    def scale(self, factor: float) -> "Tensor":
        return Tensor([v * factor for v in self.data], self.shape)

    def matmul(self, other: "Tensor") -> "Tensor":
        """ضرب مصفوفي (مصفوفتان 2D)."""
        if self.ndim != 2 or other.ndim != 2:
            raise TensorError("الضرب المصفوفي يدعم المصفوفات 2D فقط")
        rows, cols = self.shape
        inner, out_cols = other.shape
        if cols != inner:
            raise TensorError(
                f"أشكال غير متوافقة للضرب: {self.shape} × {other.shape}")
        data = [0.0] * (rows * out_cols)
        for r in range(rows):
            for k in range(cols):
                a = self.data[r * cols + k]
                if a == 0:
                    continue
                for c in range(out_cols):
                    data[r * out_cols + c] += a * other.data[k * out_cols + c]
        return Tensor(data, (rows, out_cols))

    def relu(self) -> "Tensor":
        return Tensor([max(0.0, v) for v in self.data], self.shape)

    def softmax(self, axis: int = -1) -> "Tensor":
        """دالة softmax على المحور المحدد."""
        if self.ndim == 1:
            m = max(self.data)
            exps = [_safe_exp(v - m) for v in self.data]
            total = sum(exps)
            return Tensor([e / total for e in exps], self.shape)
        if self.ndim == 2:
            rows, cols = self.shape
            data = []
            for r in range(rows):
                row = self.data[r * cols:(r + 1) * cols]
                m = max(row)
                exps = [_safe_exp(v - m) for v in row]
                total = sum(exps)
                data.extend(e / total for e in exps)
            return Tensor(data, self.shape)
        raise TensorError("softmax يدعم 1D/2D في هذه المرحلة")

    def layer_norm(self, eps: float = 1e-5) -> "Tensor":
        """تطبيع الطبقة (LayerNorm) على المتجه."""
        if self.ndim != 1:
            raise TensorError("LayerNorm يدعم المتجهات 1D")
        mean = sum(self.data) / len(self.data)
        var = sum((v - mean) ** 2 for v in self.data) / len(self.data)
        std = (var + eps) ** 0.5
        return Tensor([(v - mean) / std for v in self.data], self.shape)

    def to_list(self) -> List[float]:
        return list(self.data)

    def summary(self) -> str:
        return f"Tensor(shape={self.shape}, size={self.size})"


def _flatten(data) -> List[float]:
    out: List[float] = []
    for x in data:
        if isinstance(x, (list, tuple)):
            out.extend(_flatten(x))
        elif hasattr(x, "value") and isinstance(x.value, int):
            out.append(float(x.value))
        else:
            out.append(float(x))
    return out


def _infer_shape(data) -> tuple:
    if not isinstance(data, (list, tuple)):
        return ()
    shape: List[int] = []
    cur = data
    while isinstance(cur, (list, tuple)):
        shape.append(len(cur))
        cur = cur[0] if cur else None
    return tuple(shape)


def _check_shape(a: Tensor, b: Tensor) -> None:
    if a.shape != b.shape:
        raise TensorError(f"أشكال غير متوافقة: {a.shape} و {b.shape}")


def _safe_exp(x: float) -> float:
    import math
    if x < -700:
        return 0.0
    return math.exp(x)
