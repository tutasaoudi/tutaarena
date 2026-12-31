"""
AMPL Phase K: محاكي Android — runtime محلي لتطبيقات AMPL.

يقرأ bytecode تطبيق AMPL من ملف APK ويُنفّذه على "جهاز محاكٍ"،
مع توفير واجهات Android API (النشاط، العرض، الأحداث) عبر
مكتبات داخلية. هذا يسمح بتطوير واختبار تطبيقات AMPL لـ Android
دون جهاز حقيقي — التنفيذ الفعلي على الجهاز يأتي مع runtime
AMPL لـ Android (مرحلة لاحقة).
"""

from __future__ import annotations

import io
import json
import zipfile
from dataclasses import dataclass, field
from typing import Dict, List, Optional

from ..vm import VirtualMachine


class EmulatorError(Exception):
    """استثناء المحاكي."""


@dataclass
class ActivityRecord:
    """سجل نشاط: اسم، الحالة، واجهة المستخدم."""
    name: str
    state: str = "غير_نشط"  # نشط، غير_نشط، مُدمَر
    views: List[str] = field(default_factory=list)
    intents: List[str] = field(default_factory=list)


class AndroidDevice:
    """جهاز Android محاكى: يستضيف التطبيق ويدير الأنشطة."""

    def __init__(self, manifest_package: str = "تطبيق") -> None:
        self.package = manifest_package
        self.activities: Dict[str, ActivityRecord] = {}
        self.current_activity: Optional[str] = None
        self.permissions: set[str] = set()
        self.resources: Dict[str, str] = {}
        self.logs: List[str] = []

    def register_activity(self, name: str) -> None:
        self.activities[name] = ActivityRecord(name=name)

    def start_activity(self, name: str, **kwargs) -> None:
        """تشغيل نشاط (كما يفعل ActivityManager على Android)."""
        if name not in self.activities:
            self.register_activity(name)
        act = self.activities[name]
        act.state = "نشط"
        act.intents.append(f"intent:{name}:{kwargs}")
        self.current_activity = name
        self._log(f"تشغيل النشاط {name}")

    def stop_activity(self, name: str) -> None:
        if name in self.activities:
            self.activities[name].state = "غير_نشط"
            if self.current_activity == name:
                self.current_activity = None

    def add_view(self, view: str) -> None:
        """إضافة عنصر واجهة (View) إلى النشاط الحالي."""
        if not self.current_activity:
            raise EmulatorError("لا يوجد نشاط نشط لإضافة العرض إليه")
        self.activities[self.current_activity].views.append(view)

    def get_views(self, activity: Optional[str] = None) -> List[str]:
        name = activity or self.current_activity
        if name not in self.activities:
            return []
        return list(self.activities[name].views)

    def request_permission(self, permission: str) -> bool:
        self.permissions.add(permission)
        self._log(f"إذن مُمنَح: {permission}")
        return True

    def _log(self, msg: str) -> None:
        self.logs.append(msg)


class AndroidEmulator:
    """المحاكي: يقرأ APK ويُنفّذ bytecode التطبيق."""

    def __init__(self) -> None:
        self.device = AndroidDevice()

    def load_apk(self, path: str) -> dict:
        """تحميل APK: استخراج manifest و bytecode."""
        try:
            with zipfile.ZipFile(path, "r") as zf:
                manifest_xml = zf.read("AndroidManifest.xml").decode("utf-8")
                bc_names = [n for n in zf.namelist()
                            if n.startswith("assets/")
                            and n.endswith(".bc")]
                if not bc_names:
                    raise EmulatorError("الـ APK لا يحتوي bytecode تطبيق AMPL")
                bc_bytes = zf.read(bc_names[0])
        except zipfile.BadZipFile as exc:
            raise EmulatorError(f"APK غير صالح: {exc}")

        package = _extract_attr(manifest_xml, "package")
        app_name = _extract_attr(manifest_xml, "android:label")
        self.device = AndroidDevice(manifest_package=package or "تطبيق")
        bytecode = json.loads(bc_bytes.decode("utf-8"))
        return {
            "package": package,
            "app": app_name,
            "bytecode": bytecode,
            "entries": bc_names,
        }

    def install(self, path: str) -> dict:
        """تثبيت التطبيق على الجهاز المحاكٍ."""
        info = self.load_apk(path)
        for act in _activities_from_manifest(info["package"]):
            self.device.register_activity(act)
        return info

    def run(self, path: str) -> dict:
        """تثبيت وتشغيل التطبيق: تنفيذ bytecode على الـ VM."""
        info = self.install(path)
        bytecode = info["bytecode"]
        vm = VirtualMachine()
        vm.verbose = False
        # تقديم واجهة Android APIs كمتغيرات داخل VM (بعد load)
        vm.load(bytecode["bytecode"], bytecode.get("functions", {}))
        vm.vars["جهاز"] = self.device
        vm.vars["نشاط"] = self.device.current_activity
        try:
            output = vm.run()
        except Exception as exc:
            raise EmulatorError(f"خطأ تنفيذ التطبيق: {exc}")
        return {
            "output": output,
            "views": self.device.get_views(),
            "logs": self.device.logs,
        }


def _extract_attr(xml: str, attr: str) -> str:
    """استخراج قيمة خاصية من نص XML مبسّط."""
    import re
    m = re.search(f'{re.escape(attr)}="([^"]*)"', xml)
    return m.group(1) if m else ""


def _activities_from_manifest(package: str) -> List[str]:
    """استخراج أسماء الأنشطة من الـ package (مبسّط)."""
    return ["MainActivity"]


def android_api(**kwargs) -> str:
    """واجهة داخلية لمكتبة Android APIs — تعطي وصف الإجراء."""
    return json.dumps(kwargs, ensure_ascii=False)
