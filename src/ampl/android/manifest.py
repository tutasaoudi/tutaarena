"""
AMPL Phase K: بنية Android — ملف التعريف (AndroidManifest.xml).

يولّد ملف AndroidManifest.xml صالح بصيغة XML حقيقية، مع التحقق
من صحة البيانات (الاسم، الإصدار، الأذونات، المكونات).
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field
from typing import List


class ManifestError(Exception):
    """استثناء صحة ملف التعريف."""


# ABIs المتاحة على Android ( arm64 ، armv7 ، x86 ، x86_64 )
SUPPORTED_ABIS = ("armeabi-v7a", "arm64-v8a", "x86", "x86_64")


@dataclass
class Activity:
    """نشاط (Activity) في التطبيق."""
    name: str
    label: str = ""
    launcher: bool = False

    def __post_init__(self) -> None:
        if not re.match(r"^[A-Za-z][A-Za-z0-9_]*$", self.name):
            raise ManifestError(f"اسم النشاط غير صالح: {self.name}")


@dataclass
class Manifest:
    """ملف تعريف تطبيق Android."""
    package: str
    app_name: str
    version_code: int = 1
    version_name: str = "1.0.0"
    min_sdk: int = 24
    target_sdk: int = 34
    activities: List[Activity] = field(default_factory=list)
    permissions: List[str] = field(default_factory=list)
    abi_filters: List[str] = field(default_factory=list)

    def __post_init__(self) -> None:
        if not re.match(r"^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$",
                        self.package or ""):
            raise ManifestError(
                f"اسم الحزمة غير صالح (يُشترط النطاق): {self.package}")
        if self.version_code < 1:
            raise ManifestError("version_code يجب أن يكون ≥ 1")
        for abi in self.abi_filters:
            if abi not in SUPPORTED_ABIS:
                raise ManifestError(
                    f"ABI غير مدعوم: {abi} (المتاح: {'، '.join(SUPPORTED_ABIS)})")

    def add_activity(self, activity: Activity) -> None:
        self.activities.append(activity)

    @property
    def launcher_activity(self) -> Activity | None:
        for act in self.activities:
            if act.launcher:
                return act
        return self.activities[0] if self.activities else None

    def to_xml(self) -> str:
        """تمثيل الملف كصيغة XML."""
        lines = [
            '<?xml version="1.0" encoding="utf-8"?>',
            f'<manifest xmlns:android="http://schemas.android.com/apk/res/android"',
            f'    package="{self.package}"',
            f'    android:versionCode="{self.version_code}"',
            f'    android:versionName="{self.version_name}">',
        ]
        if self.permissions:
            for perm in self.permissions:
                lines.append(
                    f'    <uses-permission android:name="{perm}"/>')
        if self.abi_filters:
            for abi in self.abi_filters:
                feature = "android.hardware.arm64" if abi == "arm64-v8a" \
                    else "android.hardware.armeabi" if abi == "armeabi-v7a" \
                    else f"android.hardware.{abi}"
                lines.append(
                    f'    <uses-feature android:name="{feature}" '
                    f'android:required="false"/>')
        lines.append("    <application")
        lines.append(f'        android:label="{self.app_name}">')
        for act in self.activities:
            label = act.label or act.name
            lines.append(
                f'        <activity android:name="{self.package}.{act.name}"'
                f'            android:label="{label}">')
            if act.launcher:
                lines.append(
                    '            <intent-filter>'
                    '<action android:name="android.intent.action.MAIN"/>'
                    '<category android:name="'
                    'android.intent.category.LAUNCHER"/>'
                    '</intent-filter>')
            lines.append('        </activity>')
        lines.append("    </application>")
        lines.append("</manifest>")
        return "\n".join(lines) + "\n"

    @classmethod
    def from_dict(cls, d: dict) -> "Manifest":
        """بناء ملف تعريف من قاموس."""
        m = cls(
            package=d.get("package", ""),
            app_name=d.get("app_name", "تطبيق"),
            version_code=d.get("version_code", 1),
            version_name=d.get("version_name", "1.0.0"),
            min_sdk=d.get("min_sdk", 24),
            target_sdk=d.get("target_sdk", 34),
            permissions=d.get("permissions", []),
            abi_filters=d.get("abi_filters", []),
        )
        for act in d.get("activities", []):
            m.add_activity(Activity(
                name=act["name"],
                label=act.get("label", ""),
                launcher=act.get("launcher", False),
            ))
        return m
