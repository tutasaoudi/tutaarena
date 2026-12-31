"""اختبارات المرحلة M: محرك الذكاء الاصطناعي."""

import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "src"))

import pytest

from ampl.ai.tensor import Tensor, TensorError
from ampl.ai.quantize import (QuantizedTensor, quantize_tensor,
                              dequantize_tensor, QuantizeError,
                              FP16, BF16, INT8, INT4)
from ampl.ai.attention import Attention, KVCache, AttentionError
from ampl.ai.tokenizer import Tokenizer, TokenizerError
from ampl.ai.sampling import Sampler, softmax, SamplingError
from ampl.ai.gguf import (GgufFile, GgufTensor, write_gguf, read_gguf,
                          inspect_gguf, GgufError)
from ampl.ai.engine import (InferenceEngine, ModelConfig, LinearLayer,
                            EngineError)


class TestTensor:
    def test_create(self):
        t = Tensor.from_list([[1, 2], [3, 4]])
        assert t.shape == (2, 2)
        assert t.size == 4

    def test_matmul(self):
        a = Tensor.from_list([[1, 2], [3, 4]])
        b = Tensor.from_list([[5, 6], [7, 8]])
        out = a.matmul(b)
        assert out.data == [19.0, 22.0, 43.0, 50.0]

    def test_matmul_incompatible(self):
        a = Tensor.from_list([[1, 2]])
        b = Tensor.from_list([[1, 2, 3]])
        with pytest.raises(TensorError):
            a.matmul(b)

    def test_add(self):
        a = Tensor.from_list([1, 2, 3])
        b = Tensor.from_list([4, 5, 6])
        out = a.add(b)
        assert out.data == [5.0, 7.0, 9.0]

    def test_relu(self):
        a = Tensor.from_list([-1, 2, -3, 4])
        out = a.relu()
        assert out.data == [0.0, 2.0, 0.0, 4.0]

    def test_softmax_1d(self):
        a = Tensor.from_list([1.0, 2.0, 3.0])
        out = a.softmax()
        total = sum(out.data)
        assert abs(total - 1.0) < 0.001

    def test_softmax_2d(self):
        a = Tensor.from_list([[1.0, 2.0], [3.0, 4.0]])
        out = a.softmax(axis=-1)
        assert out.shape == (2, 2)

    def test_layer_norm(self):
        a = Tensor.from_list([1.0, 2.0, 3.0, 4.0])
        out = a.layer_norm()
        mean = sum(out.data) / len(out.data)
        assert abs(mean) < 0.001

    def test_reshape(self):
        a = Tensor.from_list([1, 2, 3, 4, 5, 6])
        out = a.reshape(2, 3)
        assert out.shape == (2, 3)

    def test_reshape_neg1(self):
        a = Tensor.from_list([1, 2, 3, 4])
        out = a.reshape(-1)
        assert out.shape == (4,)

    def test_transpose(self):
        a = Tensor.from_list([[1, 2], [3, 4]])
        out = a.transpose(0, 1)
        assert out.shape == (2, 2)
        assert out.data == [1.0, 3.0, 2.0, 4.0]

    def test_invalid_shape(self):
        with pytest.raises(TensorError):
            Tensor([1, 2, 3], (2, 2))


class TestQuantize:
    def test_fp16(self):
        t = Tensor.from_list([1.5, 2.25, -3.0])
        qt = quantize_tensor(t, FP16)
        rebuilt = qt.dequantize()
        assert qt.dtype == FP16
        assert rebuilt.shape == t.shape

    def test_bf16(self):
        t = Tensor.from_list([1.5, 2.25, -3.0])
        qt = quantize_tensor(t, BF16)
        assert qt.dtype == BF16

    def test_int8(self):
        t = Tensor.from_list([-1.0, 0.0, 1.0, 2.0])
        qt = quantize_tensor(t, INT8)
        rebuilt = qt.dequantize()
        assert qt.dtype == INT8
        assert qt.scale > 0

    def test_int4(self):
        t = Tensor.from_list([0.0, 1.0, 2.0, 3.0])
        qt = quantize_tensor(t, INT4)
        assert qt.dtype == INT4

    def test_invalid_dtype(self):
        t = Tensor.from_list([1.0])
        with pytest.raises(QuantizeError):
            quantize_tensor(t, "unknown")

    def test_round_trip_error(self):
        t = Tensor.from_list([1.0, 2.0, 3.0])
        qt = quantize_tensor(t, FP16)
        assert qt.round_trip_error() >= 0.0


class TestAttention:
    def test_forward(self):
        a = Attention(scale=1.0)
        q = Tensor.from_list([[1.0, 0.0], [0.0, 1.0]])
        k = Tensor.from_list([[1.0, 0.0], [0.0, 1.0]])
        v = Tensor.from_list([[2.0, 0.0], [0.0, 2.0]])
        out = a.forward(q, k, v)
        assert out.shape == (2, 2)

    def test_causal_mask(self):
        a = Attention(scale=1.0, causal=True)
        q = Tensor.from_list([[1.0, 0.0], [0.0, 1.0]])
        k = Tensor.from_list([[1.0, 0.0], [0.0, 1.0]])
        v = Tensor.from_list([[2.0, 0.0], [0.0, 2.0]])
        out = a.forward(q, k, v)
        # في القيد المسبب، العنصر (0,1) يجب أن يكون 0 تقريباً
        assert out.data[1] < 0.1

    def test_kv_cache(self):
        a = Attention()
        cache = KVCache()
        # token أول
        q1 = Tensor.from_list([[1.0, 0.0]])
        k1 = Tensor.from_list([[1.0, 0.0]])
        v1 = Tensor.from_list([[2.0, 0.0]])
        a.forward(q1, k1, v1, cache=cache)
        assert len(cache) == 1
        # token ثانٍ: query بطول 2، key/value لـ token جديد واحد
        q2 = Tensor.from_list([[1.0, 0.0], [0.0, 1.0]])
        k2 = Tensor.from_list([[0.0, 1.0]])
        v2 = Tensor.from_list([[0.0, 2.0]])
        out = a.forward(q2, k2, v2, cache=cache)
        assert out.shape == (2, 2)
        assert len(cache) == 2

    def test_invalid_shapes(self):
        a = Attention()
        q = Tensor.from_list([1.0, 2.0])  # 1D
        k = Tensor.from_list([[1.0, 2.0]])
        v = Tensor.from_list([[1.0, 2.0]])
        with pytest.raises(AttentionError):
            a.forward(q, k, v)


class TestTokenizer:
    def test_encode_decode(self):
        tok = Tokenizer(kind="char")
        tokens = tok.encode("مرحبا")
        assert tok.decode(tokens) == "مرحبا"

    def test_byte(self):
        tok = Tokenizer(kind="byte")
        tokens = tok.encode("abc")
        assert tok.decode(tokens) == "abc"

    def test_vocab_size(self):
        tok = Tokenizer(kind="char")
        assert tok.vocab_size > 0
        byte_tok = Tokenizer(kind="byte")
        assert byte_tok.vocab_size == 256

    def test_unknown_char(self):
        tok = Tokenizer(kind="char", vocab=["a", "b"])
        with pytest.raises(TokenizerError):
            tok.encode("مرحبا")


class TestSampling:
    def test_softmax(self):
        probs = softmax([1.0, 2.0, 3.0])
        assert abs(sum(probs) - 1.0) < 0.001

    def test_sample_one(self):
        s = Sampler(seed=42)
        out = s.sample_one([1.0, 2.0, 3.0, 4.0])
        assert 0 <= out < 4

    def test_temperature(self):
        s = Sampler(temperature=0.1, seed=1)
        out = s.sample_one([1.0, 2.0, 3.0])
        assert 0 <= out < 3

    def test_top_k(self):
        s = Sampler(top_k=1, seed=2)
        out = s.sample_one([1.0, 5.0, 2.0])
        assert out == 1  # الأعلى قيمة

    def test_top_p(self):
        s = Sampler(top_p=0.5, seed=3)
        out = s.sample_one([1.0, 2.0, 3.0, 4.0])
        assert 0 <= out < 4

    def test_invalid_temperature(self):
        with pytest.raises(SamplingError):
            Sampler(temperature=0)

    def test_sample_sequence(self):
        s = Sampler(seed=5)
        seq = [[1.0, 2.0], [3.0, 4.0], [5.0, 6.0]]
        tokens = s.sample_sequence(seq, max_length=3)
        assert len(tokens) == 3


class TestGguf:
    def test_write_read(self, tmp_path):
        path = str(tmp_path / "m.gguf")
        tensors = [
            GgufTensor(name="w", tensor=Tensor.from_list([[1, 2], [3, 4]])),
        ]
        size = write_gguf(path, {"name": "test", "layers": 2}, tensors)
        assert size > 0
        f = read_gguf(path)
        assert f.metadata["name"] == "test"
        assert len(f.tensors) == 1
        assert f.tensors[0].tensor.shape == (2, 2)

    def test_inspect(self, tmp_path):
        path = str(tmp_path / "m.gguf")
        write_gguf(path, {"name": "x"}, [])
        info = inspect_gguf(path)
        assert info["valid"]
        assert info["tensor_count"] == 0

    def test_read_invalid(self, tmp_path):
        path = str(tmp_path / "bad.gguf")
        with open(path, "wb") as f:
            f.write(b"not gguf")
        with pytest.raises(GgufError):
            read_gguf(path)


class TestEngine:
    def test_model_config(self):
        cfg = ModelConfig(vocab_size=50, d_model=16, n_layers=2,
                          n_heads=2)
        assert cfg.vocab_size == 50

    def test_linear_layer(self):
        layer = LinearLayer(
            weight=Tensor.from_list([[1.0, 0.0], [0.0, 1.0]]))
        x = Tensor.from_list([[1.0, 2.0], [3.0, 4.0]])
        out = layer.forward(x)
        assert out.shape == (2, 2)

    def test_engine_initialize(self):
        cfg = ModelConfig(vocab_size=50, d_model=16, n_layers=1,
                          n_heads=2)
        engine = InferenceEngine(config=cfg, tokenizer=Tokenizer())
        engine.initialize_weights()
        assert engine.embed is not None
        assert len(engine.blocks) == 1

    def test_engine_logits(self):
        cfg = ModelConfig(vocab_size=50, d_model=16, n_layers=1,
                          n_heads=2)
        engine = InferenceEngine(config=cfg, tokenizer=Tokenizer())
        engine.initialize_weights()
        tokens = [1, 2, 3]
        logits = engine.logits(tokens)
        assert logits.size == cfg.vocab_size

    def test_engine_generate(self):
        cfg = ModelConfig(vocab_size=50, d_model=16, n_layers=1,
                          n_heads=2)
        engine = InferenceEngine(config=cfg, tokenizer=Tokenizer())
        engine.initialize_weights()
        tokens = engine.generate([1, 2], max_new_tokens=3)
        assert len(tokens) == 5  # 2 مدخل + 3 مُولَّد

    def test_engine_generate_text(self):
        cfg = ModelConfig(vocab_size=50, d_model=16, n_layers=1,
                          n_heads=2)
        engine = InferenceEngine(config=cfg, tokenizer=Tokenizer())
        engine.initialize_weights()
        text = engine.generate_text("مرحبا", max_new_tokens=3)
        assert isinstance(text, str)

    def test_engine_quantize(self):
        cfg = ModelConfig(vocab_size=50, d_model=16, n_layers=1,
                          n_heads=2)
        engine = InferenceEngine(config=cfg, tokenizer=Tokenizer())
        engine.initialize_weights()
        weights = engine.quantize_weights(FP16)
        assert len(weights) > 0
        assert all(w.dtype == FP16 for w in weights)

    def test_engine_stats(self):
        cfg = ModelConfig(vocab_size=50, d_model=16, n_layers=2,
                          n_heads=2)
        engine = InferenceEngine(config=cfg, tokenizer=Tokenizer())
        engine.initialize_weights()
        stats = engine.stats()
        assert stats["layers"] == 2
        assert stats["params"] > 0


class TestAiStdlib:
    def test_ai_functions(self):
        from ampl.stdlib import ai_std
        t = ai_std.تينسر([[1, 2], [3, 4]])
        assert t.shape == (2, 2)
        prod = ai_std.ضرب_مصفوفي(t, t)
        assert prod.size == 4
        shape = ai_std.شكل_مصفوفة(t)
        assert shape == (2, 2)

    def test_model_functions(self):
        from ampl.stdlib import ai_std
        model = ai_std.نموذج(50, 16, 1, 2)
        assert model.stats()["layers"] == 1
        text = ai_std.توليد(model, "مرحبا", 3)
        assert isinstance(text, str)
