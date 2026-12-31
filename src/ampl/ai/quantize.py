"""
AMPL Phase M: الكميات (Quantization) — FP16/BF16/INT8/INT4.

- QuantizedTensor: تمثيل كمّي لـ Tensor بمستويات دقة مختلفة.
- التحويل من/إلى float، وتقريب القيم، وحساب حدود الكمية
  (min/max) — نموذج تشغيلي حقيقي قابل للاختبار.

الكميات المدعومة:
- FP16: نصف دقة عائمة (16 بت).
- BF16: نصف دقة عائم موسّع (8 بت أسس).
- INT8: أعداد صحيحة 8 بت مع عامل قياس.
- INT4: أعداد صحيحة 4 بت مع عامل قياس.
"""

from __future__ import annotations

import struct
from dataclasses import dataclass
from typing import List, Tuple

from .tensor import Tensor, TensorError


class QuantizeError(Exception):
    """استثناء الكميات."""


# أنواع الكميات
FP16 = "fp16"
BF16 = "bf16"
INT8 = "int8"
INT4 = "int4"


def _fp16(x: float) -> float:
    """تقريب قيمة إلى نصف دقة عائمة (FP16)."""
    if x == 0:
        return 0.0
    try:
        packed = struct.pack("<e", x)
        return struct.unpack("<e", packed)[0]
    except OverflowError:
        # قيم كبيرة جداً: تقريب إلى الحدود
        if x > 65504.0:
            return 65504.0
        return 0.0


def _bf16(x: float) -> float:
    """تقريب قيمة إلى BF16 (نصف دقة عائم موسّع)."""
    if x == 0:
        return 0.0
    packed = struct.pack("<f", x)
    truncated = packed[:2] + b"\x00\x00"
    return struct.unpack("<f", truncated)[0]


def _int8_quantize(values: List[float], symmetric: bool = True
                   ) -> Tuple[List[int], float]:
    """كمّية INT8 مع عامل قياس."""
    if not values:
        return [], 0.0
    vmin, vmax = min(values), max(values)
    if symmetric:
        bound = max(abs(vmin), abs(vmax))
        scale = bound / 127.0 if bound > 0 else 1.0
        q = [max(-128, min(127, int(round(v / scale)))) for v in values]
    else:
        scale = (vmax - vmin) / 255.0 if vmax > vmin else 1.0
        q = [max(0, min(255, int(round((v - vmin) / scale)))) for v in values]
    return q, scale


def _int4_quantize(values: List[float]) -> Tuple[List[int], float]:
    """كمّية INT4 (قيم 0-15، بت واحد إشارة)."""
    if not values:
        return [], 0.0
    vmin, vmax = min(values), max(values)
    scale = (vmax - vmin) / 15.0 if vmax > vmin else 1.0
    q = [max(0, min(15, int(round((v - vmin) / scale)))) for v in values]
    return q, scale


@dataclass
class QuantizedTensor:
    """Tensor مكمّم."""
    tensor: Tensor
    dtype: str = FP16
    scale: float = 1.0
    zero_point: int = 0

    def quantize(self, dtype: str) -> "QuantizedTensor":
        """كمّية الـ Tensor إلى نوع دقة."""
        if dtype == FP16:
            data = [_fp16(v) for v in self.tensor.data]
            return QuantizedTensor(Tensor(data, self.tensor.shape),
                                   dtype=FP16)
        if dtype == BF16:
            data = [_bf16(v) for v in self.tensor.data]
            return QuantizedTensor(Tensor(data, self.tensor.shape),
                                   dtype=BF16)
        if dtype == INT8:
            q, scale = _int8_quantize(self.tensor.data)
            return QuantizedTensor(
                Tensor([float(x) for x in q], self.tensor.shape),
                dtype=INT8, scale=scale)
        if dtype == INT4:
            q, scale = _int4_quantize(self.tensor.data)
            return QuantizedTensor(
                Tensor([float(x) for x in q], self.tensor.shape),
                dtype=INT4, scale=scale, zero_point=0)
        raise QuantizeError(f"نوع كمية غير مدعوم: {dtype}")

    def dequantize(self) -> Tensor:
        """إرجاع Tensor عادي من التمثيل المكمّم."""
        if self.dtype == FP16 or self.dtype == BF16:
            return Tensor(list(self.tensor.data), self.tensor.shape)
        if self.dtype == INT8:
            return Tensor(
                [(v * self.scale) for v in self.tensor.data],
                self.tensor.shape)
        if self.dtype == INT4:
            vmin = self.zero_point * self.scale
            return Tensor(
                [vmin + v * self.scale for v in self.tensor.data],
                self.tensor.shape)
        raise QuantizeError(f"نوع كمية غير مدعوم: {self.dtype}")

    def round_trip_error(self) -> float:
        """خطأ التقريب من الكمية (القيمة العظمى)."""
        original = self.tensor
        rebuilt = self.dequantize()
        if not original.data:
            return 0.0
        return max(abs(a - b) for a, b in zip(original.data, rebuilt.data))


def quantize_tensor(tensor: Tensor, dtype: str) -> QuantizedTensor:
    """كمّية Tensor مباشرة."""
    return QuantizedTensor(tensor).quantize(dtype)


def dequantize_tensor(qt: QuantizedTensor) -> Tensor:
    """إرجاع Tensor من QuantizedTensor."""
    return qt.dequantize()
