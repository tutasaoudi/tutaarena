"""
AMPL Phase L: طبقة أنظمة التشغيل.

يتكون من:
- memory.py: الذاكرة المادية، MMU، MMIO
- interrupts.py: جدول المقاطعات ومتحكم المقاطعات
- devices.py: الأجهزة، منافذ I/O، البرامج الثابتة
- kernel.py: النواة — المهام، الأجهزة، استدعاءات النظام
- build.py: باني صور OS (freestanding binary)
- runner.py: محاكي bare metal لتشغيل صور OS
"""

from .memory import (PhysicalMemory, MMU, PageEntry, MemoryMappedIO,
                     MemoryError_os, PAGE_SIZE)
from .interrupts import (InterruptVector, InterruptController,
                         Interrupt, InterruptError)
from .devices import Device, Driver, DeviceRegistry, IOPorts, DeviceError
from .kernel import Kernel, Task, SyscallTable, KernelError
from .build import build_os_image, load_os_image, OsImage, OsImageError
from .runner import BareMetalRunner, RunnerError

__all__ = [
    "PhysicalMemory", "MMU", "PageEntry", "MemoryMappedIO",
    "MemoryError_os", "PAGE_SIZE",
    "InterruptVector", "InterruptController", "Interrupt",
    "InterruptError",
    "Device", "Driver", "DeviceRegistry", "IOPorts", "DeviceError",
    "Kernel", "Task", "SyscallTable", "KernelError",
    "build_os_image", "load_os_image", "OsImage", "OsImageError",
    "BareMetalRunner", "RunnerError",
]
