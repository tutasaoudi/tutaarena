"""AMPL — نظام إدارة الذاكرة (Memory Management).

يوفّر إستراتيجية ذاكرة متقدمة للـ Runtime:

- **Arena Allocation**: إقسام إقليمي (bump allocator) للكائنات.
- **Stack Allocation**: للقيم الصغيرة (تُدار ضمن الـ VM مباشرة).
- **Reference Counting**: تعداد مرجعي للكائنات المُقاسمة.
- **Garbage Collection (اختياري)**: علامات-مسح (mark-sweep) بسيط
  لجمع الكائنات غير القابلة للوصول في البيئات التي تستفيد منه.
- **إحصاءات الذاكرة**: حجم المخصص، الذروة، عدد الكائنات.

السياسة: أداء مرتفع + ذاكرة منخفضة + أمان + تحكم دقيق.
لا يُفرض جامع قمامة (GC) على جميع البرامج.
"""

from __future__ import annotations

import gc
from dataclasses import dataclass, field


class MemoryError_ampl(Exception):
    """خطأ في إدارة الذاكرة."""


# ---------------------------------------------------------------------------
# Arena — الإقسام الإقليمي
# ---------------------------------------------------------------------------

class Arena:
    """إقسام إقليمي للذاكرة (bump allocator).

    يُخصص الكائنات بشكل متتابع من كتلة واحدة، ويُحرّرها دفعة واحدة
    عند نهاية النطاق. مثالي للكائنات قصيرة العمر والمتجهة.
    """

    __slots__ = ("name", "buffer", "offset", "peak", "alloc_count", "freed_count")

    def __init__(self, name: str = "arena", capacity: int = 1 << 20):
        self.name = name
        self.buffer = bytearray(capacity)
        self.offset = 0
        self.peak = 0
        self.alloc_count = 0
        self.freed_count = 0

    def alloc(self, size: int) -> int:
        """تخصيص `size` بايت، وإرجاع المؤشر."""
        if self.offset + size > len(self.buffer):
            raise MemoryError_ampl(f"الإقسام الإقليمي '{self.name}' تجاوز السعة")
        ptr = self.offset
        self.offset += size
        self.peak = max(self.peak, self.offset)
        self.alloc_count += 1
        return ptr

    def reset(self):
        """تحرير كل الذاكرة المخصصة في هذا الإقسام."""
        self.offset = 0
        self.freed_count += self.alloc_count
        self.alloc_count = 0

    @property
    def used(self) -> int:
        return self.offset

    @property
    def capacity(self) -> int:
        return len(self.buffer)


# ---------------------------------------------------------------------------
# تعداد مرجعي
# ---------------------------------------------------------------------------

@dataclass
class RefEntry:
    object_id: int
    refcount: int = 0
    arena_ptr: int | None = None
    arena_name: str | None = None


class ReferenceCounter:
    """تعداد مرجعي للكائنات المُقاسمة بين السياقات."""

    def __init__(self):
        self._entries: dict[int, RefEntry] = {}

    def retain(self, obj_id: int, arena_ptr: int | None = None,
               arena_name: str | None = None) -> int:
        entry = self._entries.get(obj_id)
        if entry is None:
            entry = RefEntry(object_id=obj_id, refcount=0,
                             arena_ptr=arena_ptr, arena_name=arena_name)
            self._entries[obj_id] = entry
        entry.refcount += 1
        return entry.refcount

    def release(self, obj_id: int) -> int:
        entry = self._entries.get(obj_id)
        if entry is None:
            return 0
        entry.refcount -= 1
        return entry.refcount

    def is_alive(self, obj_id: int) -> bool:
        entry = self._entries.get(obj_id)
        return entry is not None and entry.refcount > 0

    def count(self) -> int:
        return len(self._entries)

    def alive_count(self) -> int:
        return sum(1 for e in self._entries.values() if e.refcount > 0)


# ---------------------------------------------------------------------------
# إحصاءات الذاكرة
# ---------------------------------------------------------------------------

@dataclass
class MemoryStats:
    arena_used: int = 0
    arena_peak: int = 0
    arena_capacity: int = 0
    arena_allocations: int = 0
    objects_tracked: int = 0
    objects_alive: int = 0
    collections: int = 0
    collected_objects: int = 0

    def __str__(self) -> str:
        return (
            f"الذاكرة المستخدمة: {self.arena_used} بايت\n"
            f"الذروة: {self.arena_peak} بايت\n"
            f"سعة الإقسامات: {self.arena_capacity} بايت\n"
            f"التخصيصات: {self.arena_allocations}\n"
            f"الكائنات المُدارة: {self.objects_tracked} (حية: {self.objects_alive})\n"
            f"عمليات جمع: {self.collections} (كائنات مُجمّعة: {self.collected_objects})"
        )


# ---------------------------------------------------------------------------
# مدير الذاكرة
# ---------------------------------------------------------------------------

class MemoryManager:
    """مدير الذاكرة المركزي للـ Runtime.

    يجمع بين الإقسامات الإقليمية والتعداد المرجعي وGC اختياري.
    """

    def __init__(self, gc_enabled: bool = False):
        self.arenas: dict[str, Arena] = {}
        self.refs = ReferenceCounter()
        self.gc_enabled = gc_enabled
        self.stats = MemoryStats()
        self._next_id = 1
        self._object_registry: dict[int, object] = {}

    # -- الإقسامات الإقليمية ---------------------------------------------------
    def get_arena(self, name: str = "default", capacity: int = 1 << 20) -> Arena:
        if name not in self.arenas:
            self.arenas[name] = Arena(name, capacity)
        return self.arenas[name]

    def alloc_object(self, obj, arena_name: str = "default") -> int:
        """تخصيص كائن في الإقسام الإقليمي وتسجيله.

        يُرجِع معرف الكائن (object id).
        """
        arena = self.get_arena(arena_name)
        # تقدير حجم الكائن (تقريبي)
        size = self._estimate_size(obj)
        ptr = arena.alloc(size)
        obj_id = self._next_id
        self._next_id += 1
        self._object_registry[obj_id] = obj
        self.refs.retain(obj_id, arena_ptr=ptr, arena_name=arena_name)
        self._refresh_stats()
        return obj_id

    def _estimate_size(self, obj) -> int:
        if isinstance(obj, str):
            return len(obj.encode("utf-8")) + 32
        if isinstance(obj, list):
            return 64 + sum(self._estimate_size(v) for v in obj)
        if isinstance(obj, (int, float, bool)):
            return 24
        return 64

    def free_object(self, obj_id: int):
        """تحرير كائن (تنازل عن مرجع واحد)."""
        remaining = self.refs.release(obj_id)
        if remaining <= 0:
            self._object_registry.pop(obj_id, None)
            self._refresh_stats()

    def reset_arena(self, name: str = "default"):
        arena = self.get_arena(name)
        arena.reset()

    # -- GC اختياري ------------------------------------------------------------
    def collect_garbage(self, roots: set[int]) -> int:
        """جمع قمامة بعلامات-مسح.

        roots: معرفات الكائنات القابلة للوصول (المكدّس، المتغيرات).
        يُرجع عدد الكائنات المُجمّعة.
        """
        if not self.gc_enabled:
            return 0
        # مرحلة العلامات: الكائنات المشار إليها من الجذور تبقى
        marked = set(roots)
        changed = True
        while changed:
            changed = False
            for obj_id, obj in list(self._object_registry.items()):
                if obj_id in marked:
                    # البحث عن الكائنات الفرعية (بالهوية)
                    for child_id in self._children_of(obj):
                        if child_id in self._object_registry and child_id not in marked:
                            marked.add(child_id)
                            changed = True
        # مرحلة المسح: تحرير الكائنات غير المميزة
        collected = 0
        for obj_id in list(self._object_registry.keys()):
            if obj_id not in marked:
                self._object_registry.pop(obj_id, None)
                self.refs._entries.pop(obj_id, None)
                collected += 1
        self.stats.collections += 1
        self.stats.collected_objects += collected
        self._refresh_stats()
        return collected

    def _children_of(self, obj) -> list[int]:
        """إرجاع معرفات الكائنات التي يشير إليها الكائن (بالهوية)."""
        children = []
        if isinstance(obj, list):
            for v in obj:
                for oid, o in self._object_registry.items():
                    if o is v:
                        children.append(oid)
                        break
        return children

    # -- إحصاءات ----------------------------------------------------------------
    def _refresh_stats(self):
        total_used = sum(a.used for a in self.arenas.values())
        total_peak = sum(a.peak for a in self.arenas.values())
        total_cap = sum(a.capacity for a in self.arenas.values())
        total_alloc = sum(a.alloc_count for a in self.arenas.values())
        self.stats.arena_used = total_used
        self.stats.arena_peak = total_peak
        self.stats.arena_capacity = total_cap
        self.stats.arena_allocations = total_alloc
        self.stats.objects_tracked = len(self._object_registry)
        self.stats.objects_alive = self.refs.alive_count()

    def stats_report(self) -> str:
        return str(self.stats)


# سجل معرفات الكائنات (للبحث عن الكائنات المرجعية في GC)
MemoryManager._global_id_map = {}


def managed_id(obj) -> int:
    """إرجاع معرف الكائن (يُستخدم لتتبع الكائنات في GC)."""
    return id(obj)
