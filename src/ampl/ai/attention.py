"""
AMPL Phase M: attention و KV cache.

- KVCache: مخزن قيم المفتاح (K) والقيمة (V) للـ tokens السابقة —
  يُستخدم في نماذج التحويل لإعادة استخدام المخرجات.
- Attention: آلية التركيز (scaled dot-product) مع قيد مسبب
  (causal mask) — عملية حقيقية قابلة للاختبار.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import List, Optional

from .tensor import Tensor, TensorError


class AttentionError(Exception):
    """استثناء attention."""


@dataclass
class KVCache:
    """مخزن K/V cache — يُخزن قيم المفتاح والقيمة لكل طبقة."""
    keys: List[Tensor] = field(default_factory=list)
    values: List[Tensor] = field(default_factory=list)

    def add(self, key: Tensor, value: Tensor) -> None:
        self.keys.append(key)
        self.values.append(value)

    def clear(self) -> None:
        self.keys.clear()
        self.values.clear()

    def __len__(self) -> int:
        return len(self.keys)


@dataclass
class Attention:
    """آلية attention — تركيز مسبب (causal)."""
    scale: float = 1.0  # عامل تغيير الحجم (1/sqrt(d))
    causal: bool = True

    def __post_init__(self) -> None:
        if self.scale <= 0:
            raise AttentionError("عامل التغيير يجب أن يكون > 0")

    def _matmul(self, a: Tensor, b: Tensor) -> Tensor:
        return a.matmul(b)

    def forward(self, query: Tensor, key: Tensor, value: Tensor,
                cache: Optional[KVCache] = None) -> Tensor:
        """تنفيذ forward لاهتمام.

        - query: (seq, d)
        - key/value: (seq, d) — قد تُضاف إلى cache
        - يُرجع (seq, seq) × value = (seq, d)
        """
        if query.ndim != 2 or key.ndim != 2 or value.ndim != 2:
            raise AttentionError("attention يدعم المصفوفات 2D")
        if key.shape[0] != value.shape[0]:
            raise AttentionError("key و value طولهما غير متساوٍ")
        if query.shape[1] != key.shape[1]:
            raise AttentionError("أبعاد query/key غير متوافقة")

        # إذا كان cache موجوداً، استخدمه للـ keys/values السابقة
        if cache is not None:
            cache.add(key, value)
            prev_keys = cache.keys
            prev_values = cache.values
            # دمج القيم الجديدة مع القديمة
            all_keys = prev_keys
            all_values = prev_values
        else:
            all_keys = [key]
            all_values = [value]

        # دمج الـ keys والـ values في مصفوفات
        if len(all_keys) == 1:
            keys = all_keys[0]
            values = all_values[0]
        else:
            keys = _stack(all_keys, axis=0)
            values = _stack(all_values, axis=0)

        # scores = query × keys^T / scale
        keys_t = keys.transpose(0, 1)
        scores = self._matmul(query, keys_t).scale(1.0 / self.scale)

        # قيد مسبب: لا يسمح بالاهتمام على الـ tokens المستقبلية
        if self.causal:
            mask = _causal_mask(scores.shape[0], scores.shape[1])
            scores = _apply_mask(scores, mask)

        # softmax على المحور الثاني
        probs = scores.softmax(axis=-1)

        # الناتج = probs × values
        return self._matmul(probs, values)


def _stack(tensors: List[Tensor], axis: int = 0) -> Tensor:
    """دمج Tensors على محور."""
    if not tensors:
        raise AttentionError("لا يوجد Tensors لدمجها")
    if len(tensors) == 1:
        return tensors[0]
    rows = tensors[0].shape[0]
    cols = tensors[0].shape[1]
    total_rows = len(tensors) * rows
    data: List[float] = []
    for t in tensors:
        data.extend(t.data)
    return Tensor(data, (total_rows, cols))


def _causal_mask(rows: int, cols: int) -> List[List[float]]:
    """قيد مسبب: -inf فوق القطر (أبعاد غير مربعة مسموحة)."""
    return [[0.0 if i >= j else -1e30 for j in range(cols)]
            for i in range(rows)]


def _apply_mask(scores: Tensor,
                mask: List[List[float]]) -> Tensor:
    """تطبيق القيد على الـ scores."""
    data = list(scores.data)
    rows, cols = scores.shape
    out = []
    for r in range(rows):
        for c in range(cols):
            out.append(data[r * cols + c] + mask[r][c])
    return Tensor(out, scores.shape)
