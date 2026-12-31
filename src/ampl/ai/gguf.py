"""
AMPL Phase M: GGUF — صيغة ملفات النماذج.

قارئ/كاتب ملفات GGUF (GPT-Generated Unified Format) مبسّط:
- قسم header: magic "GGUF"، الإصدار، عدد الـ metadata، عدد الـ tensors.
- قسم metadata: أزواج اسم/قيمة (سلاسل وأعداد).
- قسم tensors: أسماء، أشكال، أنواع.
- قسم البيانات: القيم الفعلية.

الصيغة قابلة للكتابة والقراءة والتحقق — نموذج حقيقي.
"""

from __future__ import annotations

import struct
from dataclasses import dataclass, field
from typing import Dict, List, Tuple

from .tensor import Tensor


class GgufError(Exception):
    """استثناء GGUF."""


MAGIC = b"GGUF"
VERSION = 3


@dataclass
class GgufTensor:
    """Tensor داخل ملف GGUF."""
    name: str
    tensor: Tensor
    dtype: str = "f32"


@dataclass
class GgufFile:
    """ملف GGUF."""
    metadata: Dict[str, object] = field(default_factory=dict)
    tensors: List[GgufTensor] = field(default_factory=list)


def write_gguf(path: str, metadata: Dict[str, object],
               tensors: List[GgufTensor]) -> int:
    """كتابة ملف GGUF — يُرجع حجم الملف بالبايت."""
    out = bytearray()

    # header
    out.extend(MAGIC)
    out.extend(struct.pack("<I", VERSION))
    out.extend(struct.pack("<Q", len(metadata)))
    out.extend(struct.pack("<Q", len(tensors)))

    # metadata (string key + string/number value)
    for key, value in metadata.items():
        kb = key.encode("utf-8")
        out.extend(struct.pack("<Q", len(kb)))
        out.extend(kb)
        if isinstance(value, str):
            out.extend(struct.pack("<B", 0))  # نوع string
            vb = value.encode("utf-8")
            out.extend(struct.pack("<Q", len(vb)))
            out.extend(vb)
        elif isinstance(value, int):
            out.extend(struct.pack("<B", 1))  # نوع int
            out.extend(struct.pack("<q", value))
        elif isinstance(value, float):
            out.extend(struct.pack("<B", 2))  # نوع float
            out.extend(struct.pack("<d", value))
        else:
            raise GgufError(f"نوع metadata غير مدعوم: {type(value)}")

    # tensors: name + shape + dtype + data
    for t in tensors:
        nb = t.name.encode("utf-8")
        out.extend(struct.pack("<Q", len(nb)))
        out.extend(nb)
        ndim = t.tensor.ndim
        out.extend(struct.pack("<I", ndim))
        for dim in t.tensor.shape:
            out.extend(struct.pack("<Q", dim))
        # dtype: 0 = f32
        out.extend(struct.pack("<I", 0 if t.dtype == "f32" else 1))
        for v in t.tensor.data:
            out.extend(struct.pack("<f", v))

    with open(path, "wb") as fh:
        fh.write(out)
    return len(out)


def read_gguf(path: str) -> GgufFile:
    """قراءة ملف GGUF."""
    with open(path, "rb") as fh:
        data = fh.read()

    if len(data) < 24 or data[:4] != MAGIC:
        raise GgufError(f"الملف ليس بصيغة GGUF: {path}")
    version = struct.unpack("<I", data[4:8])[0]
    if version != VERSION:
        raise GgufError(f"إصدار GGUF غير مدعوم: {version}")

    pos = 8
    n_meta = struct.unpack("<Q", data[pos:pos + 8])[0]
    pos += 8
    n_tensors = struct.unpack("<Q", data[pos:pos + 8])[0]
    pos += 8

    metadata: Dict[str, object] = {}
    for _ in range(n_meta):
        klen = struct.unpack("<Q", data[pos:pos + 8])[0]
        pos += 8
        key = data[pos:pos + klen].decode("utf-8")
        pos += klen
        vtype = data[pos]
        pos += 1
        if vtype == 0:  # string
            vlen = struct.unpack("<Q", data[pos:pos + 8])[0]
            pos += 8
            metadata[key] = data[pos:pos + vlen].decode("utf-8")
            pos += vlen
        elif vtype == 1:  # int
            metadata[key] = struct.unpack("<q", data[pos:pos + 8])[0]
            pos += 8
        elif vtype == 2:  # float
            metadata[key] = struct.unpack("<d", data[pos:pos + 8])[0]
            pos += 8
        else:
            raise GgufError(f"نوع metadata غير معروف: {vtype}")

    tensors: List[GgufTensor] = []
    for _ in range(n_tensors):
        tlen = struct.unpack("<Q", data[pos:pos + 8])[0]
        pos += 8
        name = data[pos:pos + tlen].decode("utf-8")
        pos += tlen
        ndim = struct.unpack("<I", data[pos:pos + 4])[0]
        pos += 4
        shape: List[int] = []
        for _ in range(ndim):
            shape.append(struct.unpack("<Q", data[pos:pos + 8])[0])
            pos += 8
        dtype = struct.unpack("<I", data[pos:pos + 4])[0]
        pos += 4
        dtype_str = "f32" if dtype == 0 else "f16"
        count = 1
        for d in shape:
            count *= d
        vals = []
        for _ in range(count):
            vals.append(struct.unpack("<f", data[pos:pos + 4])[0])
            pos += 4
        tensors.append(GgufTensor(
            name=name,
            tensor=Tensor(vals, tuple(shape)),
            dtype=dtype_str,
        ))

    return GgufFile(metadata=metadata, tensors=tensors)


def inspect_gguf(path: str) -> dict:
    """فحص ملف GGUF."""
    try:
        f = read_gguf(path)
        return {
            "valid": True,
            "metadata": f.metadata,
            "tensor_count": len(f.tensors),
            "tensors": [
                {"name": t.name, "shape": list(t.tensor.shape),
                 "dtype": t.dtype}
                for t in f.tensors
            ],
        }
    except GgufError as exc:
        return {"valid": False, "error": str(exc)}
