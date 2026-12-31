"""
AMPL Phase K: باني AAB (Android App Bundle).

يبني ملف AAB (Android App Bundle) — صيغة zip تحتوي على modules
(base module) مع bytecode التطبيق والأصول، بالإضافة إلى
BundleMetadata للإصدار.
"""

from __future__ import annotations

import os
import zipfile
from dataclasses import dataclass, field
from typing import Dict, List

from .manifest import Manifest


class BundleError(Exception):
    """استثناء بناء AAB."""


@dataclass
class BundleBuildResult:
    """نتيجة بناء AAB."""
    path: str
    size_bytes: int
    modules: List[str] = field(default_factory=list)

    @property
    def checksum(self) -> str:
        import hashlib
        h = hashlib.sha256()
        with open(self.path, "rb") as fh:
            for chunk in iter(lambda: fh.read(65536), b""):
                h.update(chunk)
        return h.hexdigest()


def build_aab(
    manifest: Manifest,
    app_bytecode: bytes,
    output_path: str = "app.aab",
    extra_assets: Dict[str, bytes] | None = None,
) -> BundleBuildResult:
    """يبني ملف AAB من ملف تعريف و bytecode.

    صيغة AAB: zip ببنية modules/base/... + metadata.
    """
    entries: List[tuple] = []

    # base module
    entries.append((
        "base/manifest/AndroidManifest.xml",
        manifest.to_xml().encode("utf-8"),
    ))
    entries.append((
        "base/assets/ampl-app.bc", app_bytecode,
    ))
    if extra_assets:
        for name, data in extra_assets.items():
            if name.startswith("/") or ".." in name:
                raise BundleError(f"مسار أصل غير صالح: {name}")
            entries.append((f"base/assets/{name}", data))

    # metadata
    meta = (
        f"bundle_version={manifest.version_code}\n"
        f"bundle_version_name={manifest.version_name}\n"
        f"package={manifest.package}\n"
        f"app={manifest.app_name}\n"
    )
    entries.append(("metadata/com.android.bundle", meta.encode("utf-8")))

    with zipfile.ZipFile(output_path, "w",
                         compression=zipfile.ZIP_DEFLATED) as zf:
        for path, data in entries:
            zf.writestr(path, data)

    return BundleBuildResult(
        path=output_path,
        size_bytes=os.path.getsize(output_path),
        modules=["base"],
    )


def inspect_bundle(path: str) -> dict:
    """فحص ملف AAB."""
    info: dict = {"path": path, "entries": [], "valid": True,
                  "error": ""}
    try:
        with zipfile.ZipFile(path, "r") as zf:
            info["entries"] = zf.namelist()
            if not any(e.startswith("base/") for e in info["entries"]):
                info["valid"] = False
                info["error"] = "base module مفقود"
    except zipfile.BadZipFile:
        info["valid"] = False
        info["error"] = "الملف ليس بصيغة zip صحيحة"
    return info
