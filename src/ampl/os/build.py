"""
AMPL Phase L: باني صور نظام التشغيل (Freestanding OS Image).

يأخذ برنامج AMPL (نواة/نظام تشغيل) ويُنتج صورة ثنائية freestanding
بصيغة AMPL-OS: قسم header مع معلومات النواة، ثم bytecode التطبيق.
الصورة قابلة للتحميل في المحاكي المحلي وتُختبر دون أجهزة حقيقية.

صيغة الصورة:
- Magic: "AMPLOS" (6 بايت)
- version: عدد صحيح
- entry: عنوان بدء التنفيذ
- header_size: حجم القسم
- code: bytecode JSON للتطبيق
"""

from __future__ import annotations

import json
import struct
from dataclasses import dataclass
from typing import Optional

from ..compiler import compile_program


class OsImageError(Exception):
    """استثناء بناء صورة OS."""


MAGIC = b"AMPLOS"
VERSION = 1


@dataclass
class OsImage:
    """صورة نظام تشغيل مبنيّة."""
    path: str
    size_bytes: int
    entry: int
    header: dict
    checksum: str


def build_os_image(
    source: str,
    output_path: str = "kernel.osimg",
    entry: int = 0x1000,
    name: str = "nucleus",
) -> OsImage:
    """يبني صورة OS من نص برنامج AMPL."""
    try:
        compiled = compile_program(source, filename="kernel.mpl",
                                   run=False)
    except Exception as exc:
        raise OsImageError(f"الترجمة فشلت: {exc}")
    if not compiled.success:
        errors = "؛ ".join(f.message for f in compiled.findings)
        raise OsImageError(f"البرنامج به أخطاء مثبتة: {errors}")

    header = {
        "name": name,
        "version": VERSION,
        "entry": entry,
        "code_size": len(compiled.bytecode),
        "functions": len(compiled.functions),
    }
    header_bytes = json.dumps(header, ensure_ascii=False).encode("utf-8")

    # قسم header: magic + version + header_size + header JSON
    magic_part = MAGIC + struct.pack("<I", VERSION)
    size_part = struct.pack("<I", len(header_bytes))
    header_blob = magic_part + size_part + header_bytes

    code_bytes = json.dumps(
        {"bytecode": compiled.bytecode,
         "functions": compiled.functions},
        ensure_ascii=False,
        default=lambda o: getattr(o, "value", str(o)),
    ).encode("utf-8")

    image = header_blob + code_bytes
    with open(output_path, "wb") as fh:
        fh.write(image)

    checksum = _sha256(image)
    return OsImage(path=output_path, size_bytes=len(image),
                   entry=entry, header=header, checksum=checksum)


def load_os_image(path: str) -> dict:
    """تحميل صورة OS وتحليلها."""
    with open(path, "rb") as fh:
        data = fh.read()
    if len(data) < 14 or data[:6] != MAGIC:
        raise OsImageError(f"صيغة غير صحيحة: {path}")
    version = struct.unpack("<I", data[6:10])[0]
    header_size = struct.unpack("<I", data[10:14])[0]
    header = json.loads(data[14:14 + header_size].decode("utf-8"))
    code = json.loads(data[14 + header_size:].decode("utf-8"))
    header["version_raw"] = version
    header["checksum"] = _sha256(data)
    return {"header": header, "code": code, "size": len(data)}


def _sha256(data: bytes) -> str:
    import hashlib
    return hashlib.sha256(data).hexdigest()
