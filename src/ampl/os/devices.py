"""
AMPL Phase L: نموذج الأجهزة — الأجهزة، المنافذ I/O، والبرامج الثابتة.

- Device: جهاز عام مع اسم، نوع، وحالة.
- IOPorts: وصول مباشر لمنافس I/O (منافذ مدخلات/مخرجات).
- Driver: برنامج ثابت (driver) نموذجي مع طرق init، read، write.
- DeviceRegistry: سجل الأجهزة القابل للاكتشاف (مثل PCI/ACPI).
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Dict, List, Optional

from .memory import MemoryMappedIO, MemoryError_os


class DeviceError(Exception):
    """استثناء أجهزة النظام."""


@dataclass
class Device:
    """جهاز نظام عام."""
    name: str
    kind: str = "عام"          # منفذ، تخزين، شبكة، عرض...
    mmio: Optional[MemoryMappedIO] = None
    present: bool = True

    @property
    def address(self) -> int:
        return self.mmio.base if self.mmio else 0


@dataclass
class IOPorts:
    """منفذ I/O (منافذ مدخلات/مخرجات) — وصول مباشر."""
    _ports: Dict[int, int] = field(default_factory=dict)
    _base: int = 0x0

    def read(self, port: int) -> int:
        return self._ports.get(port, 0)

    def write(self, port: int, value: int) -> None:
        self._ports[port] = value & 0xFFFF

    def read_reg(self, offset: int) -> int:
        return self.read(self._base + offset)

    def write_reg(self, offset: int, value: int) -> None:
        self.write(self._base + offset, value)


class Driver:
    """برنامج ثابت (driver) لجهاز — نموذج تشغيلي."""

    def __init__(self, name: str, device: Device) -> None:
        self.name = name
        self.device = device
        self.initialized = False
        self.events: List[str] = []

    def init(self) -> None:
        """تهيئة الجهاز والبرنامج الثابت."""
        self.initialized = True
        self.events.append("تهيئة")

    def read(self, offset: int = 0) -> int:
        """قراءة من الجهاز."""
        if not self.initialized:
            raise DeviceError(f"البرنامج الثابت '{self.name}' غير مُهيأ")
        if self.device.mmio is not None:
            return self.device.mmio.read_reg(offset)
        return 0

    def write(self, offset: int, value: int) -> None:
        """كتابة إلى الجهاز."""
        if not self.initialized:
            raise DeviceError(f"البرنامج الثابت '{self.name}' غير مُهيأ")
        if self.device.mmio is not None:
            self.device.mmio.write_reg(offset, value)
        self.events.append(f"كتابة 0x{value:x}@0x{offset:x}")


class DeviceRegistry:
    """سجل الأجهزة القابل للاكتشاف."""

    def __init__(self) -> None:
        self.devices: Dict[str, Device] = {}
        self.drivers: Dict[str, Driver] = {}
        self._next_addr = 0x1000

    def discover(self, name: str, kind: str = "عام",
                 mmio_size: int = 0x100) -> Device:
        """اكتشاف جهاز جديد (تعيين عنوان MMIO له)."""
        addr = self._next_addr
        self._next_addr += mmio_size
        mmio = MemoryMappedIO(addr, mmio_size) if mmio_size else None
        device = Device(name=name, kind=kind, mmio=mmio)
        self.devices[name] = device
        return device

    def register_driver(self, driver: Driver) -> None:
        self.drivers[driver.name] = driver

    def get_device(self, name: str) -> Device:
        if name not in self.devices:
            raise DeviceError(f"جهاز غير موجود: {name}")
        return self.devices[name]

    def get_driver(self, name: str) -> Driver:
        if name not in self.drivers:
            raise DeviceError(f"برنامج ثابت غير موجود: {name}")
        return self.drivers[name]

    def enumerate(self) -> List[dict]:
        """قائمة الأجهزة المكتشفة."""
        return [
            {"name": d.name, "kind": d.kind,
             "address": d.address, "present": d.present}
            for d in self.devices.values()
        ]
