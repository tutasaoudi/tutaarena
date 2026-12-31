"""
AMPL Phase M: محرك الذكاء الاصطناعي.

يتكون من:
- tensor.py: محرك Tensor (مصفوفات، عمليات رياضية)
- quantize.py: الكميات (FP16/BF16/INT8/INT4)
- attention.py: attention و KV cache
- tokenizer.py: تقطيع النصوص
- sampling.py: توليد الـ tokens (temperature، top-k، top-p)
- gguf.py: صيغة ملفات GGUF
- engine.py: محرك التخمين الكامل
"""

from .tensor import Tensor, TensorError
from .quantize import (QuantizedTensor, quantize_tensor,
                       dequantize_tensor, QuantizeError,
                       FP16, BF16, INT8, INT4)
from .attention import Attention, KVCache, AttentionError
from .tokenizer import Tokenizer, TokenizerError
from .sampling import Sampler, softmax, SamplingError
from .gguf import (GgufFile, GgufTensor, write_gguf, read_gguf,
                   inspect_gguf, GgufError)
from .engine import (InferenceEngine, ModelConfig, LinearLayer,
                     TransformerBlock, EngineError)

__all__ = [
    "Tensor", "TensorError",
    "QuantizedTensor", "quantize_tensor", "dequantize_tensor",
    "QuantizeError", "FP16", "BF16", "INT8", "INT4",
    "Attention", "KVCache", "AttentionError",
    "Tokenizer", "TokenizerError",
    "Sampler", "softmax", "SamplingError",
    "GgufFile", "GgufTensor", "write_gguf", "read_gguf",
    "inspect_gguf", "GgufError",
    "InferenceEngine", "ModelConfig", "LinearLayer",
    "TransformerBlock", "EngineError",
]
