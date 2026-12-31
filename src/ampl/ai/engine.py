"""
AMPL Phase M: محرك التخمين (Inference Engine).

- ModelConfig: تكوين نموذج (عدد الطبقات، الأبعاد، الرأس).
- LinearLayer: طبقة خطية (w × x + b).
- InferenceEngine: محرك تخمين كامل — يجمع Tensor، كميات،
  attention، tokenizer، sampling.

المحرك مستقل — لا يعتمد على Python وقت التشغيل في التصميم
(التنفيذ الحالي bootstrap في Python، الواجهة خاصة بالغة AMPL).
"""

from __future__ import annotations

import random
from dataclasses import dataclass, field
from typing import List, Optional

from .tensor import Tensor, TensorError
from .attention import Attention, KVCache
from .tokenizer import Tokenizer
from .sampling import Sampler, softmax
from .quantize import QuantizedTensor, quantize_tensor


class EngineError(Exception):
    """استثناء محرك التخمين."""


@dataclass
class ModelConfig:
    """تكوين نموذج."""
    vocab_size: int = 100
    d_model: int = 32
    n_layers: int = 2
    n_heads: int = 2
    max_seq: int = 64

    @classmethod
    def from_dict(cls, d: dict) -> "ModelConfig":
        return cls(**{k: v for k, v in d.items()
                      if k in cls.__dataclass_fields__})


@dataclass
class LinearLayer:
    """طبقة خطية: y = w × x + b."""
    weight: Tensor
    bias: Optional[Tensor] = None

    def forward(self, x: Tensor) -> Tensor:
        """تنفيذ الطبقة: y = x × weight^T + bias."""
        if self.weight.ndim != 2:
            raise EngineError("وزن الطبقة الخطية يجب أن يكون 2D")
        # x: (seq, d) — weight: (out, d)
        weight_t = self.weight.transpose(0, 1)  # (d, out)
        out = x.matmul(weight_t)
        if self.bias is not None:
            # إضافة الميل إلى كل صف
            b = self.bias.data
            rows, cols = out.shape
            data = []
            for r in range(rows):
                for c in range(cols):
                    data.append(out.data[r * cols + c]
                                + b[c % len(b)])
            out = Tensor(data, out.shape)
        return out


@dataclass
class TransformerBlock:
    """كتلة تحويل: attention + طبقة خطية + تطبيع."""
    attention: Attention
    q_proj: LinearLayer
    k_proj: LinearLayer
    v_proj: LinearLayer
    out_proj: LinearLayer
    ffn: LinearLayer

    def forward(self, x: Tensor, cache: Optional[KVCache] = None
                ) -> Tensor:
        """تنفيذ الكتلة."""
        # المخرجات: Q، K، V
        q = self.q_proj.forward(x)
        k = self.k_proj.forward(x)
        v = self.v_proj.forward(x)
        # attention
        attn_out = self.attention.forward(q, k, v, cache=cache)
        # الخروج
        out = self.out_proj.forward(attn_out)
        # طبقة الخطية (FFN)
        out = self.ffn.forward(out)
        return out


@dataclass
class InferenceEngine:
    """محرك تخمين كامل."""
    config: ModelConfig
    tokenizer: Tokenizer
    blocks: List[TransformerBlock] = field(default_factory=list)
    embed: Optional[LinearLayer] = None
    lm_head: Optional[LinearLayer] = None
    sampler: Optional[Sampler] = None
    _rng: random.Random = field(default_factory=random.Random)

    def __post_init__(self) -> None:
        if self.sampler is None:
            self.sampler = Sampler(seed=42)

    def initialize_weights(self) -> None:
        """تهيئة أوزان عشوائية صغيرة."""
        d = self.config.d_model
        self.embed = LinearLayer(
            weight=self._rand_tensor(self.config.vocab_size, d))
        # lm_head: (vocab, d_model) — الضرب بـ (d_model, 1)
        self.lm_head = LinearLayer(
            weight=self._rand_tensor(self.config.vocab_size, d))
        self.blocks = []
        for _ in range(self.config.n_layers):
            self.blocks.append(self._make_block(d))

    def _rand_tensor(self, rows: int, cols: int) -> Tensor:
        data = [self._rng.uniform(-0.1, 0.1) for _ in range(rows * cols)]
        return Tensor(data, (rows, cols))

    def _make_block(self, d: int) -> TransformerBlock:
        return TransformerBlock(
            attention=Attention(scale=1.0),
            q_proj=LinearLayer(self._rand_tensor(d, d)),
            k_proj=LinearLayer(self._rand_tensor(d, d)),
            v_proj=LinearLayer(self._rand_tensor(d, d)),
            out_proj=LinearLayer(self._rand_tensor(d, d)),
            ffn=LinearLayer(self._rand_tensor(d, d)),
        )

    # -- التخمين ----------------------------------------------------------

    def embed_tokens(self, tokens: List[int]) -> Tensor:
        """تحويل tokens إلى تمثيلات."""
        if self.embed is None:
            self.initialize_weights()
        data: List[float] = []
        for t in tokens:
            row = self.embed.weight.data
            d = self.config.d_model
            data.extend(row[t * d:(t + 1) * d] if t * d + d <= len(row)
                        else [0.0] * d)
        return Tensor(data, (len(tokens), self.config.d_model))

    def logits(self, tokens: List[int]) -> Tensor:
        """حساب logits للـ tokens — التخمين الأساسي."""
        if self.embed is None:
            self.initialize_weights()
        x = self.embed_tokens(tokens)
        cache = KVCache()
        for block in self.blocks:
            x = block.forward(x, cache=cache)
        # الخروج: ضرب بـ lm_head على الـ token الأخير
        # lm_head.weight: (vocab, d_model) — الضرب بـ (1, d_model)
        last = x.data[-self.config.d_model:]
        last_tensor = Tensor(last, (1, self.config.d_model))
        out = self.lm_head.forward(last_tensor)
        return out.reshape(-1)

    def generate(self, prompt_tokens: List[int],
                 max_new_tokens: int = 5) -> List[int]:
        """توليد tokens جديدة من prompt."""
        tokens = list(prompt_tokens)
        for _ in range(max_new_tokens):
            logits = self.logits(tokens)
            probs = softmax(logits.data)
            next_token = self.sampler.sample_one(logits.data)
            tokens.append(next_token)
        return tokens

    def generate_text(self, prompt: str,
                      max_new_tokens: int = 5) -> str:
        """توليد نص من prompt."""
        tokens = self.tokenizer.encode(prompt)
        out_tokens = self.generate(tokens, max_new_tokens)
        return self.tokenizer.decode(out_tokens)

    # -- الكميات -----------------------------------------------------------

    def quantize_weights(self, dtype: str) -> List[QuantizedTensor]:
        """كمّية أوزان النموذج."""
        weights: List[QuantizedTensor] = []
        for attr in ("embed", "lm_head"):
            obj = getattr(self, attr, None)
            if obj is not None:
                weights.append(quantize_tensor(obj.weight, dtype))
        for block in self.blocks:
            for layer in (block.q_proj, block.k_proj, block.v_proj,
                          block.out_proj, block.ffn):
                weights.append(quantize_tensor(layer.weight, dtype))
        return weights

    def stats(self) -> dict:
        """إحصاءات المحرك."""
        return {
            "vocab_size": self.config.vocab_size,
            "d_model": self.config.d_model,
            "layers": self.config.n_layers,
            "heads": self.config.n_heads,
            "params": self._param_count(),
        }

    def _param_count(self) -> int:
        total = 0
        for attr in ("embed", "lm_head"):
            obj = getattr(self, attr, None)
            if obj is not None:
                total += obj.weight.size
        for block in self.blocks:
            for layer in (block.q_proj, block.k_proj, block.v_proj,
                          block.out_proj, block.ffn):
                total += layer.weight.size
        return total
