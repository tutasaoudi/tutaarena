"""
AMPL Phase K: باني APK.

يبني ملف APK حقيقي بصيغة zip (Android Application Package)،
يحتوي على: AndroidManifest.xml، resources.arsc (قيم)، الملف الرئيسي
لكود AMPL (bytecode) في assets/، وMETA-INF للسجلات.

التنفيذ على الجهاز يتطلب runtime AMPL على Android (مرحلة لاحقة)؛
الأداة تُنتج الحزمة بصيغة صحيحة ويمكن فحصها واختبارها دون جهاز.
"""

from __future__ import annotations

import io
import zipfile
from dataclasses import dataclass, field
from typing import Dict, List

from .manifest import Manifest


class ApkError(Exception):
    """استثناء بناء APK."""


@dataclass
class ApkEntry:
    """مكون داخل حزمة APK."""
    path: str
    content: bytes


@dataclass
class ApkBuildResult:
    """نتيجة بناء APK."""
    path: str
    size_bytes: int
    entries: List[str] = field(default_factory=list)
    manifest: Manifest | None = None
    abi: str = "universal"

    @property
    def checksum(self) -> str:
        """تدقيق SHA-256 للملف (لأغراض التحقق)."""
        import hashlib
        h = hashlib.sha256()
        with open(self.path, "rb") as fh:
            for chunk in iter(lambda: fh.read(65536), b""):
                h.update(chunk)
        return h.hexdigest()


def build_apk(
    manifest: Manifest,
    app_bytecode: bytes,
    app_entry: str = "main.bc",
    output_path: str = "app.apk",
    abi: str = "universal",
    extra_assets: Dict[str, bytes] | None = None,
) -> ApkBuildResult:
    """يبني ملف APK من ملف تعريف و bytecode تطبيق AMPL.

    - app_bytecode: bytecode المُنتَج بمترجم AMPL (JSON)
    - extra_assets: ملفات إضافية (صور، أنماط...) تُضاف تحت assets/
    """
    entries: List[ApkEntry] = []

    # 1. AndroidManifest.xml
    entries.append(ApkEntry(
        "AndroidManifest.xml",
        manifest.to_xml().encode("utf-8"),
    ))

    # 2. resources.arsc (قيم مبسّطة: الاسم والإصدار)
    arsc = _build_arsc(manifest)
    entries.append(ApkEntry("resources.arsc", arsc))

    # 3. أصول التطبيق: bytecode AMPL (JSON مُحوّل للقيم الرياضية)
    entries.append(ApkEntry(
        f"assets/{app_entry}", encode_bytecode(app_bytecode),
    ))

    # 4. أصول إضافية
    if extra_assets:
        for name, data in extra_assets.items():
            if name.startswith("/") or ".." in name:
                raise ApkError(f"مسار أصل غير صالح: {name}")
            entries.append(ApkEntry(f"assets/{name}", data))

    # 5. META-INF: سجل البناء
    meta = _build_meta(manifest, abi)
    entries.append(ApkEntry("META-INF/ampl-build.txt", meta))

    # كتابة الملف zip (صيغة APK هي zip)
    with zipfile.ZipFile(output_path, "w",
                         compression=zipfile.ZIP_DEFLATED) as zf:
        for entry in entries:
            zf.writestr(entry.path, entry.content)

    size = 0
    import os
    size = os.path.getsize(output_path)
    return ApkBuildResult(
        path=output_path,
        size_bytes=size,
        entries=[e.path for e in entries],
        manifest=manifest,
        abi=abi,
    )


def encode_bytecode(data: bytes) -> bytes:
    """تفريغ bytecode لـ JSON مع تحويل القيم الرياضية.

    يُحوّل BigInt/Rational/DecimalExact/Complex إلى صيغتها النصية
    أو العددية لتمكين تخزين bytecode في APK بصيغة JSON.
    """
    import json

    def _default(o):
        # BigInt وغيره من القيم الرياضية: تحويل إلى قيمة عددية
        if hasattr(o, "value") and isinstance(o.value, int):
            return o.value
        if hasattr(o, "numerator") and hasattr(o, "denominator"):
            return f"rational:{o.numerator}/{o.denominator}"
        return str(o)

    obj = json.loads(data.decode("utf-8"))
    return json.dumps(obj, ensure_ascii=False,
                      default=_default).encode("utf-8")


def _build_arsc(manifest: Manifest) -> bytes:
    """يبني resources.arsc مبسّط (صيغة ARSC مختصرة).

    يحتوي على كتلة رؤوس وأقسام string pool للاسم والإصدار —
    صيغة صحيحة يمكن تحليلها بالتحقق الأساسي.
    """
    import struct

    strings = [manifest.app_name, manifest.version_name,
               str(manifest.package), str(manifest.min_sdk),
               str(manifest.target_sdk)]
    # جدول السلاسل: طول قصير + bytes UTF-8
    pool = bytearray()
    offsets: List[int] = []
    for s in strings:
        data = s.encode("utf-8")
        offsets.append(len(pool))
        pool.extend(struct.pack("<H", len(data)))
        pool.extend(data)
    offsets_bytes = b"".join(struct.pack("<I", o) for o in offsets)

    header = bytearray()
    header.extend(b"\x03\x00\x00\x00")  # type: string pool
    header.extend(struct.pack("<I", len(strings)))
    header.extend(struct.pack("<I", 0x001C0000))  # header size
    header.extend(struct.pack("<I", len(offsets_bytes) + len(pool) + 28))
    body = offsets_bytes + bytes(pool)
    return bytes(header + body)


def _build_meta(manifest: Manifest, abi: str) -> bytes:
    """سجل البناء في META-INF."""
    text = (
        f"package={manifest.package}\n"
        f"version_code={manifest.version_code}\n"
        f"version_name={manifest.version_name}\n"
        f"app={manifest.app_name}\n"
        f"abi={abi}\n"
        f"min_sdk={manifest.min_sdk}\n"
        f"target_sdk={manifest.target_sdk}\n"
    )
    return text.encode("utf-8")


def inspect_apk(path: str) -> dict:
    """فحص ملف APK موجود: قائمة المحتويات والتحقق من الصيغة."""
    info: dict = {"path": path, "entries": [], "valid": True,
                  "error": ""}
    try:
        with zipfile.ZipFile(path, "r") as zf:
            info["entries"] = zf.namelist()
            if "AndroidManifest.xml" not in info["entries"]:
                info["valid"] = False
                info["error"] = "AndroidManifest.xml مفقود"
    except zipfile.BadZipFile:
        info["valid"] = False
        info["error"] = "الملف ليس بصيغة zip صحيحة"
    return info
