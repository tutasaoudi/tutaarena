"""
AMPL Phase M: مكتبة الذكاء الاصطناعي للغة AMPL.

دوال داخلية تُستدعى من برامج AMPL لبناء محرك ذكاء اصطناعي:
مصفوفات، كميات، attention، توليد نص — كلها جزء من اللغة.
"""

from __future__ import annotations

from typing import Any, List


# -- Tensor ------------------------------------------------------------

def تينسر(data: Any, شكل: Any = None) -> Any:
    """إنشاء Tensor من بيانات."""
    from ..ai.tensor import Tensor
    if isinstance(data, Tensor):
        return data
    return Tensor.from_list(data, شكل)


def ضرب_مصفوفي(أ: Any, ب: Any) -> Any:
    """ضرب مصفوفي."""
    return أ.matmul(ب)


def جمع_مصفوفات(أ: Any, ب: Any) -> Any:
    """جمع مصفوفتين."""
    return أ.add(ب)


def ريلو(مصفوفة: Any) -> Any:
    """دالة ReLU."""
    return مصفوفة.relu()


def سوفتماكس(مصفوفة: Any) -> Any:
    """دالة Softmax."""
    return مصفوفة.softmax()


def شكل_مصفوفة(مصفوفة: Any) -> tuple:
    """إرجاع شكل المصفوفة."""
    return مصفوفة.shape


# -- الكميات -----------------------------------------------------------

def كمية(مصفوفة: Any, نوع: str) -> Any:
    """كمّية Tensor."""
    from ..ai.quantize import quantize_tensor
    return quantize_tensor(مصفوفة, نوع)


# -- الذكاء الاصطناعي ---------------------------------------------------

def نموذج(فراغ_مفردات: Any, بُعد: Any, طبقات: Any,
           نواتج: Any) -> Any:
    """إنشاء نموذج ذكاء اصطناعي."""
    from ..ai.engine import InferenceEngine, ModelConfig, Tokenizer

    def _ك_int(قيمة: Any) -> int:
        if hasattr(قيمة, "value") and isinstance(قيمة.value, int):
            return قيمة.value
        return int(قيمة)

    config = ModelConfig(vocab_size=_ك_int(فراغ_مفردات),
                         d_model=_ك_int(بُعد),
                         n_layers=_ك_int(طبقات),
                         n_heads=_ك_int(نواتج))
    engine = InferenceEngine(config=config,
                             tokenizer=Tokenizer(kind="char"))
    engine.initialize_weights()
    return engine


def تعليقات_نموذج(نموذج: Any, نص: str) -> Any:
    """حساب logits لنص."""
    tokens = نموذج.tokenizer.encode(نص)
    return نموذج.logits(tokens)


def توليد(نموذج: Any, نص: str, حد_أقصى: Any) -> str:
    """توليد نص من نموذج."""
    if hasattr(حد_أقصى, "value") and isinstance(حد_أقصى.value, int):
        حد_أقصى = حد_أقصى.value
    return نموذج.generate_text(نص, max_new_tokens=int(حد_أقصى))
