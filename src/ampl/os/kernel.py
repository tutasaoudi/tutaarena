"""
AMPL Phase L: النواة (Kernel) — نموذج نواة نظام تشغيل مبسّط.

- Task: مهمة (عملية) بمساحة عناوين خاصة.
- Kernel: النواة — إدارة المهام، المقاطعات، الأجهزة،
  واستدعاءات النظام (syscalls).
- Syscall: جدول استدعاءات النظام مع تحقق وتحويل السياق.

نموذج تشغيلي حقيقي قابل للاختبار — لا يعتمد على أجهزة حقيقية.
"""

from __future__ import annotations

import time
from dataclasses import dataclass, field
from typing import Callable, Dict, List, Optional

from .memory import PhysicalMemory, MMU, MemoryError_os
from .interrupts import InterruptController, InterruptVector, Interrupt
from .devices import DeviceRegistry, Driver, Device


class KernelError(Exception):
    """استثناء النواة."""


@dataclass
class Task:
    """مهمة (عملية) بمساحة عناوين افتراضية خاصة."""
    pid: int
    name: str
    mmu: MMU
    status: str = "جاهز"  # جاهز، قيد_التشغيل، متوقف
    registers: Dict[str, int] = field(default_factory=dict)


class SyscallTable:
    """جدول استدعاءات النظام."""

    def __init__(self) -> None:
        self.handlers: Dict[int, Callable] = {}

    def register(self, number: int, handler: Callable) -> None:
        self.handlers[number] = handler

    def call(self, kernel: "Kernel", task: Task,
             number: int, *args) -> object:
        """تنفيذ استدعاء نظام — مع التحقق من الوجود."""
        handler = self.handlers.get(number)
        if handler is None:
            raise KernelError(f"استدعاء نظام غير معرف: {number}")
        return handler(kernel, task, *args)


class Kernel:
    """النواة — تدير المهام، الأجهزة، والمقاطعات."""

    def __init__(self, memory_mb: int = 16) -> None:
        self.physical = PhysicalMemory(memory_mb)
        self.mmu = MMU(self.physical)
        self.interrupts = InterruptController(InterruptVector())
        self.devices = DeviceRegistry()
        self.syscalls = SyscallTable()
        self.tasks: Dict[int, Task] = {}
        self._next_pid = 1
        self.boot_time = time.time()
        self.booted = False
        self.logs: List[str] = []
        self._register_default_syscalls()

    # -- التشغيل --------------------------------------------------------

    def boot(self) -> None:
        """بدء تشغيل النواة."""
        self.logs.append("بدء تشغيل النواة")
        self.booted = True

    # -- المهام ----------------------------------------------------------

    def create_task(self, name: str) -> Task:
        """إنشاء مهمة جديدة بمساحة عناوين خاصة."""
        pid = self._next_pid
        self._next_pid += 1
        task = Task(pid=pid, name=name, mmu=self.mmu)
        self.mmu.use_table(pid)
        self.tasks[pid] = task
        self.logs.append(f"إنشاء مهمة {name} (id={pid})")
        return task

    def run_task(self, task: Task) -> None:
        """تشغيل مهمة."""
        if task.pid not in self.tasks:
            raise KernelError(f"مهمة غير موجودة: {task.pid}")
        task.status = "قيد_التشغيل"
        self.mmu.use_table(task.pid)

    def stop_task(self, task: Task) -> None:
        task.status = "متوقف"

    def list_tasks(self) -> List[dict]:
        return [
            {"pid": t.pid, "name": t.name, "status": t.status}
            for t in self.tasks.values()
        ]

    # -- المقاطعات -----------------------------------------------------

    def handle_interrupt(self, number: int, source: str = "",
                         **context) -> Optional[Interrupt]:
        """معالجة مقاطعة عبر المتحكم."""
        return self.interrupts.raise_interrupt(number, source, **context)

    # -- الأجهزة ---------------------------------------------------------

    def load_driver(self, name: str, device_name: str,
                    kind: str = "عام") -> Driver:
        """تحميل برنامج ثابت لجهاز مكتشف."""
        device = self.devices.discover(device_name, kind=kind)
        driver = Driver(name=name, device=device)
        driver.init()
        self.devices.register_driver(driver)
        self.logs.append(f"تحميل البرنامج الثابت {name} لـ {device_name}")
        return driver

    # -- استدعاءات النظام -------------------------------------------------

    def _register_default_syscalls(self) -> None:
        """تسجيل استدعاءات النظام الأساسية."""

        def _exit(kernel: "Kernel", task: Task, code: int) -> int:
            task.status = "متوقف"
            return code

        def _write(kernel: "Kernel", task: Task,
                   address: int, data: bytes) -> int:
            kernel.mmu.write(address, data)
            return len(data)

        def _read(kernel: "Kernel", task: Task,
                  address: int, size: int) -> bytes:
            return kernel.mmu.read(address, size)

        self.syscalls.register(1, _exit)    # exit
        self.syscalls.register(2, _write)   # write
        self.syscalls.register(3, _read)    # read

    def syscall(self, task: Task, number: int, *args) -> object:
        """تنفيذ استدعاء نظام."""
        return self.syscalls.call(self, task, number, *args)

    # -- المعلومات ------------------------------------------------------

    def stats(self) -> dict:
        """إحصاءات النواة."""
        return {
            "booted": self.booted,
            "tasks": len(self.tasks),
            "devices": len(self.devices.devices),
            "drivers": len(self.devices.drivers),
            "physical_used_kb": self.physical.used_bytes // 1024,
            "page_faults": len(self.mmu.faults),
            "interrupts_served": len(self.interrupts.served),
            "interrupts_pending": len(self.interrupts.pending),
        }

    def log_summary(self) -> str:
        return "\n".join(self.logs)
