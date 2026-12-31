"""
AMPL Phase M: sampling — توليد الـ tokens من الاحتمالات.

- softmax: دالة الاحتمال.
- sample: اختيار token عشوائي بحسب الاحتمالات.
- دعم temperature (درجة الحرارة)، top-k، وtop-p (nucleus).
- توليد نص من الاحتمالات باستخدام اختيار مشروط.
"""

from __future__ import annotations

import random
from dataclasses import dataclass
from typing import List, Optional

from .tensor import Tensor


class SamplingError(Exception):
    """استثناء الـ sampling."""


def softmax(logits: List[float]) -> List[float]:
    """تحويل الـ logits إلى احتمالات."""
    if not logits:
        raise SamplingError("الـ logits فارغة")
    m = max(logits)
    exps = [_safe_exp(v - m) for v in logits]
    total = sum(exps)
    return [e / total for e in exps]


def _safe_exp(x: float) -> float:
    import math
    if x < -700:
        return 0.0
    return math.exp(x)


@dataclass
class Sampler:
    """مولّد الـ tokens."""
    temperature: float = 1.0
    top_k: Optional[int] = None
    top_p: Optional[float] = None
    seed: Optional[int] = None

    def __post_init__(self) -> None:
        if self.temperature <= 0:
            raise SamplingError("درجة الحرارة يجب أن تكون > 0")
        if self.top_k is not None and self.top_k <= 0:
            raise SamplingError("top_k يجب أن يكون > 0")
        if self.top_p is not None and not (0 < self.top_p <= 1):
            raise SamplingError("top_p يجب أن يكون بين 0 و 1")
        self._rng = random.Random(self.seed)

    def _apply_temperature(self, logits: List[float]) -> List[float]:
        return [v / self.temperature for v in logits]

    def _apply_top_k(self, probs: List[float]) -> List[float]:
        if self.top_k is None or self.top_k >= len(probs):
            return probs
        threshold = sorted(probs, reverse=True)[self.top_k - 1]
        return [p if p >= threshold else 0.0 for p in probs]

    def _apply_top_p(self, probs: List[float]) -> List[float]:
        if self.top_p is None:
            return probs
        sorted_idx = sorted(range(len(probs)), key=lambda i: -probs[i])
        cumulative = 0.0
        keep = []
        for i in sorted_idx:
            cumulative += probs[i]
            keep.append(i)
            if cumulative >= self.top_p:
                break
        out = [p if i in keep else 0.0 for i, p in enumerate(probs)]
        return out

    def sample_one(self, logits: List[float]) -> int:
        """اختيار token واحد من الـ logits."""
        adjusted = self._apply_temperature(logits)
        probs = softmax(adjusted)
        probs = self._apply_top_k(probs)
        probs = self._apply_top_p(probs)
        total = sum(probs)
        if total <= 0:
            # لا احتمالات صالحة: اختيار عشوائي موحد
            return self._rng.randrange(len(probs))
        # اختيار مشروط
        r = self._rng.random() * total
        cumulative = 0.0
        for i, p in enumerate(probs):
            cumulative += p
            if cumulative >= r:
                return i
        return len(probs) - 1

    def sample_sequence(self, logits_seq: List[List[float]],
                        max_length: int = 10) -> List[int]:
        """توليد سلسلة tokens من سلسلة logits."""
        tokens: List[int] = []
        for _ in range(min(max_length, len(logits_seq))):
            logits = logits_seq[len(tokens)]
            token = self.sample_one(logits)
            tokens.append(token)
        return tokens
