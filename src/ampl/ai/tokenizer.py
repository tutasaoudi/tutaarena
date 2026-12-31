"""
AMPL Phase M: tokenization — تقطيع النص إلى tokens.

- CharTokenizer: تقطيع بسيط حسب الأحرف (للنماذج الصغيرة).
- ByteTokenizer: تقطيع حسب البايتات (للنماذج العامة).
- Tokenizer: دعم تحويل نص → tokens ↔ tokens → نص.

نموذج تشغيلي حقيقي — لا يعتمد على مكتبات خارجية.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import List


class TokenizerError(Exception):
    """استثناء التقطيع."""


@dataclass
class Tokenizer:
    """مقطّع نصوص مبسّط."""
    kind: str = "char"  # char أو byte
    vocab: List[str] = field(default_factory=list)

    def __post_init__(self) -> None:
        if not self.vocab and self.kind == "char":
            # بناء قائمة مفردات افتراضية من ASCII + الحروف العربية
            self.vocab = [chr(i) for i in range(32, 127)] + list("ابتثجحخدذرزسشصضطظعغفقكلمنهوي")

    def encode(self, text: str) -> List[int]:
        """تحويل نص إلى قائمة أرقام tokens."""
        if self.kind == "char":
            tokens: List[int] = []
            for ch in text:
                idx = self.vocab.index(ch) if ch in self.vocab else None
                if idx is None:
                    raise TokenizerError(f"حرف غير موجود في المفردات: {ch!r}")
                tokens.append(idx)
            return tokens
        if self.kind == "byte":
            return list(text.encode("utf-8"))
        raise TokenizerError(f"نوع تقطيع غير مدعوم: {self.kind}")

    def decode(self, tokens: List[int]) -> str:
        """تحويل tokens إلى نص."""
        if self.kind == "char":
            chars = []
            for t in tokens:
                if 0 <= t < len(self.vocab):
                    chars.append(self.vocab[t])
                else:
                    raise TokenizerError(f"رمز غير معروف: {t}")
            return "".join(chars)
        if self.kind == "byte":
            try:
                return bytes(tokens).decode("utf-8")
            except UnicodeDecodeError:
                return "".join(chr(t & 0xFF) for t in tokens)
        raise TokenizerError(f"نوع تقطيع غير مدعوم: {self.kind}")

    @property
    def vocab_size(self) -> int:
        if self.kind == "byte":
            return 256
        return len(self.vocab)
