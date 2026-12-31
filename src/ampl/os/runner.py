"""
AMPL Phase L: محاكي bare metal لتشغيل صور OS.

يقرأ صورة OS (AMPL-OS) ويُنفّذها على محاكي نواة مبسّط:
ينشئ Kernel، يربط bytecode بالـ VM، ويُنفّذ البرنامج مع تقديم
واجهات النواة (ذاكرة، مقاطعات، أجهزة) كمتغيرات داخلية.
التنفيذ حقيقي — يُختبر دون أجهزة فعلية.
"""

from __future__ import annotations

import json
from dataclasses import dataclass, field
from typing import Dict, List

from ..vm import VirtualMachine
from .kernel import Kernel
from .build import load_os_image


class RunnerError(Exception):
    """استثناء المحاكي."""


@dataclass
class RunnerResult:
    """نتيجة تشغيل صورة OS."""
    kernel: Kernel
    output: List[str] = field(default_factory=list)
    tasks: List[dict] = field(default_factory=list)
    devices: List[dict] = field(default_factory=list)
    stats: dict = field(default_factory=dict)


class BareMetalRunner:
    """محاكي bare metal: ينفّذ صور OS."""

    def __init__(self, memory_mb: int = 16) -> None:
        self.kernel = Kernel(memory_mb=memory_mb)

    def boot(self) -> None:
        self.kernel.boot()

    def run_image(self, path: str) -> RunnerResult:
        """تحميل وتشغيل صورة OS."""
        try:
            image = load_os_image(path)
        except Exception as exc:
            raise RunnerError(f"تحميل الصورة فشل: {exc}")

        self.kernel.boot()
        bytecode = image["code"]

        # إنشاء مهمة للتطبيق وربط مساحة العناوين
        task = self.kernel.create_task("تطبيق_النظام")
        self.kernel.run_task(task)

        # تجهيز VM مع واجهات النواة كمتغيرات داخلية
        vm = VirtualMachine()
        vm.verbose = False
        vm.load(bytecode["bytecode"], bytecode.get("functions", {}))
        vm.vars["النواة"] = self.kernel
        vm.vars["المهمة"] = task
        vm.vars["المقاطعة"] = self.kernel.interrupts
        vm.vars["الجهاز"] = self.kernel.devices
        vm.vars["الذاكرة"] = self.kernel.mmu

        try:
            output = vm.run()
        except Exception as exc:
            raise RunnerError(f"خطأ تنفيذ الصورة: {exc}")

        return RunnerResult(
            kernel=self.kernel,
            output=list(output),
            tasks=self.kernel.list_tasks(),
            devices=self.kernel.devices.enumerate(),
            stats=self.kernel.stats(),
        )

    def run_source(self, source: str, name: str = "nucleus") -> RunnerResult:
        """بناء وتشغيل صورة OS مباشرة من النص."""
        from .build import build_os_image
        import tempfile
        import os
        fd, path = tempfile.mkstemp(suffix=".osimg", prefix=name)
        os.close(fd)
        try:
            build_os_image(source, output_path=path, name=name)
            return self.run_image(path)
        finally:
            if os.path.exists(path):
                os.remove(path)
