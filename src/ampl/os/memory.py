"""
AMPL Phase L: التحكم المباشر بالذاكرة — الذاكرة المادية والافتراضية.

- PhysicalMemory: ذاكرة مادية بسيطة بمساحة محددة (صفحات 4KB).
- PageTable / MMU: جدول صفحات ووحدة إدارة الذاكرة الافتراضية
  مع ترجمة العناوين، وحماية الصفحات (قراءة/كتابة/تنفيذ).
- MemoryMappedIO: قراءة/كتابة مباشرة على عناوين MMIO.

هذه نماذج تشغيلية حقيقية قابلة للاختبار — لا تعتمد على
أي مكتبة خارجية.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Dict, List, Optional


PAGE_SIZE = 4096          # 4KB
PAGE_MASK = PAGE_SIZE - 1
PAGE_SHIFT = 12


class MemoryError_os(Exception):
    """استثناء ذاكرة نظام التشغيل."""


# أنواع حماية الصفحات
P_READ = 1
P_WRITE = 2
P_EXEC = 4


@dataclass
class PageEntry:
    """عنصر جدول صفحات."""
    physical: int = 0        # العنوان المادي للصفحة
    present: bool = False    # موجودة في الذاكرة؟
    user: bool = False       # قابل للتنفيذ من وضع المستخدم؟
    flags: int = P_READ      # أعلام الحماية

    @property
    def writable(self) -> bool:
        return bool(self.flags & P_WRITE)

    @property
    def executable(self) -> bool:
        return bool(self.flags & P_EXEC)


class PhysicalMemory:
    """ذاكرة مادية بسيطة (نموذج تشغيلي)."""

    def __init__(self, size_mb: int = 16) -> None:
        self.size = size_mb * 1024 * 1024
        self._data = bytearray(self.size)
        self._alloc_top = 0  # مؤشر التخصيص الرفع

    def read_byte(self, addr: int) -> int:
        self._check(addr, 1)
        return self._data[addr]

    def write_byte(self, addr: int, value: int) -> None:
        self._check(addr, 1)
        self._data[addr] = value & 0xFF

    def read(self, addr: int, size: int) -> bytes:
        self._check(addr, size)
        return bytes(self._data[addr:addr + size])

    def write(self, addr: int, data: bytes) -> None:
        self._check(addr, len(data))
        self._data[addr:addr + len(data)] = data

    def _check(self, addr: int, size: int) -> None:
        if addr < 0 or addr + size > self.size:
            raise MemoryError_os(
                f"عنوان خارج الذاكرة: 0x{addr:x} (+{size})")

    # -- إدارة الصفحات ------------------------------------------------

    def allocate_page(self, count: int = 1) -> int:
        """تخصيص صفحات مادية متتالية ورفع المؤشر."""
        addr = self._alloc_top
        self._alloc_top += count * PAGE_SIZE
        if self._alloc_top > self.size:
            raise MemoryError_os("الذاكرة المادية نفدت")
        for i in range(count * PAGE_SIZE):
            self._data[addr + i] = 0
        return addr

    def free_page(self, addr: int) -> None:
        """إطلاق صفحة (تجميع بسيط — لا يعيد استخدام في هذا النموذج)."""
        self._check(addr, PAGE_SIZE)
        # في نموذج تشغيلي مبسّط، لا ندعم إعادة الاستخدام

    @property
    def used_bytes(self) -> int:
        return self._alloc_top


class MMU:
    """وحدة إدارة الذاكرة الافتراضية (MMU)."""

    def __init__(self, physical: PhysicalMemory) -> None:
        self.physical = physical
        # جدول صفحات لكل مهمة (id → قائمة PageEntry)
        self.page_tables: Dict[int, List[PageEntry]] = {}
        self.current_pid = 0
        self.faults: List[int] = []  # سجل أخطاء الصفحات

    @staticmethod
    def _as_int(value) -> int:
        """تحويل القيم الرياضية (BigInt...) إلى int."""
        if hasattr(value, "value") and isinstance(value.value, int):
            return value.value
        return int(value)

    def create_table(self, pid: int) -> List[PageEntry]:
        """إنشاء جدول صفحات جديد."""
        table = [PageEntry() for _ in range(PAGE_SIZE)]
        self.page_tables[pid] = table
        return table

    def use_table(self, pid: int) -> None:
        if pid not in self.page_tables:
            self.create_table(pid)
        self.current_pid = pid

    def map(self, pid: int, virtual: int, physical_addr: int,
            flags: int = P_READ | P_WRITE) -> None:
        """ربط عنوان افتراضي بصفحة مادية."""
        table = self.page_tables.setdefault(
            pid, [PageEntry() for _ in range(PAGE_SIZE)])
        vpn = self._as_int(virtual) >> PAGE_SHIFT
        if vpn >= len(table):
            raise MemoryError_os(f"فهرس صفحة خارج النطاق: {vpn}")
        table[vpn] = PageEntry(physical=self._as_int(physical_addr),
                               present=True, flags=flags)

    def translate(self, virtual: int, write: bool = False,
                  exec: bool = False) -> int:
        """ترجمة عنوان افتراضي إلى مادي مع فحص الحماية."""
        table = self.page_tables.get(self.current_pid)
        if table is None:
            raise MemoryError_os("لا يوجد جدول صفحات للمهمة الحالية")
        virt_int = self._as_int(virtual)
        vpn = virt_int >> PAGE_SHIFT
        if vpn >= len(table):
            raise MemoryError_os("عنوان افتراضي خارج النطاق")
        entry = table[vpn]
        if not entry.present:
            self.faults.append(virt_int)
            raise MemoryError_os(f"خطأ صفحة عند 0x{virt_int:x}")
        if write and not entry.writable:
            raise MemoryError_os(
                f"صفحة غير قابلة للكتابة عند 0x{virt_int:x}")
        if exec and not entry.executable:
            raise MemoryError_os(
                f"صفحة غير قابلة للتنفيذ عند 0x{virt_int:x}")
        offset = virt_int & PAGE_MASK
        return (entry.physical & ~PAGE_MASK) + offset

    def read(self, virtual: int, size: int) -> bytes:
        data = bytearray()
        for i in range(size):
            phys = self.translate(virtual + i)
            data.append(self.physical.read_byte(phys))
        return bytes(data)

    def write(self, virtual: int, data: bytes) -> None:
        for i, byte in enumerate(data):
            phys = self.translate(virtual + i, write=True)
            self.physical.write_byte(phys, byte)


class MemoryMappedIO:
    """وصول مباشر للأجهزة عبر MMIO (الذاكرة المصورة للأجهزة)."""

    def __init__(self, base: int, size: int) -> None:
        self.base = base
        self.size = size
        self._region: Dict[int, int] = {}

    def _check(self, addr: int) -> None:
        if addr < self.base or addr >= self.base + self.size:
            raise MemoryError_os(f"عنوان MMIO خارج النطاق: 0x{addr:x}")

    def read(self, addr: int) -> int:
        self._check(addr)
        return self._region.get(addr, 0)

    def write(self, addr: int, value: int) -> None:
        self._check(addr)
        self._region[addr] = value & 0xFFFFFFFF

    def read_reg(self, offset: int) -> int:
        return self.read(self.base + offset)

    def write_reg(self, offset: int, value: int) -> None:
        self.write(self.base + offset, value)
