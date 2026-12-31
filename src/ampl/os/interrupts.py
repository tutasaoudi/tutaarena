"""
AMPL Phase L: المقاطعات — جدول المقاطعات (IDT) ومدير المقاطعات.

- InterruptVector: جدول المقاطعات مع معالج لكل رقم مقاطعة.
- InterruptController: نموذج متحكم المقاطعات (مثل GIC/APIC).
- Interrupt: معلومات المقاطعة (الرقم، سبب، السياق).
- يمكن تسجيل معالجات، تعطيل/تمكين المقاطعات، واستدعاء معالج
  مقاطعة بشكل يدوي (كما تفعل المعالجات الدقيقة).
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Callable, Dict, List, Optional


class InterruptError(Exception):
    """استثناء أنظمة المقاطعات."""


@dataclass
class Interrupt:
    """معلومات مقاطعة واحدة."""
    number: int
    source: str = ""
    context: dict = field(default_factory=dict)
    timestamp: float = 0.0

    def to_dict(self) -> dict:
        return {
            "number": self.number, "source": self.source,
            "context": self.context, "timestamp": self.timestamp,
        }


class InterruptVector:
    """جدول المقاطعات (IDT) — معالج لكل رقم مقاطعة."""

    def __init__(self, size: int = 256) -> None:
        self.size = size
        self.handlers: Dict[int, Callable[[Interrupt], None]] = {}
        self.names: Dict[int, str] = {}

    def register(self, number: int, handler: Callable[[Interrupt], None],
                 name: str = "") -> None:
        if number < 0 or number >= self.size:
            raise InterruptError(f"رقم مقاطعة خارج النطاق: {number}")
        self.handlers[number] = handler
        if name:
            self.names[number] = name

    def unregister(self, number: int) -> None:
        self.handlers.pop(number, None)
        self.names.pop(number, None)

    def dispatch(self, interrupt: Interrupt) -> bool:
        """استدعاء معالج المقاطعة — يُرجع True إذا كان هناك معالج."""
        handler = self.handlers.get(interrupt.number)
        if handler is None:
            return False
        handler(interrupt)
        return True

    def has_handler(self, number: int) -> bool:
        return number in self.handlers


class InterruptController:
    """نموذج متحكم المقاطعات (مثل GIC في ARM أو APIC في x86)."""

    def __init__(self, vector: InterruptVector) -> None:
        self.vector = vector
        self.enabled = True
        self.disabled_sources: set[int] = set()
        self.pending: List[Interrupt] = []
        self.served: List[Interrupt] = []
        self.disabled_count = 0

    # -- التحكم --------------------------------------------------------

    def enable(self) -> None:
        self.enabled = True

    def disable(self) -> None:
        self.enabled = False
        self.disabled_count += 1

    def enable_source(self, number: int) -> None:
        self.disabled_sources.discard(number)

    def disable_source(self, number: int) -> None:
        self.disabled_sources.add(number)

    def is_enabled(self, number: int) -> bool:
        return self.enabled and number not in self.disabled_sources

    # -- إرسال المقاطعات ----------------------------------------------

    def raise_interrupt(self, number: int, source: str = "",
                        **context) -> Optional[Interrupt]:
        """إرسال مقاطعة — تُعالج فوراً إذا كان المعالج مُمكّناً."""
        if not self.is_enabled(number):
            # تُخزّن لتعرياضها لاحقاً
            intr = Interrupt(number=number, source=source,
                             context=context)
            self.pending.append(intr)
            return intr
        intr = Interrupt(number=number, source=source, context=context)
        self.served.append(intr)
        self.vector.dispatch(intr)
        return intr

    def inject_pending(self) -> int:
        """معالجة المقاطعات المُعلّقة — يُرجع عدد ما تمت معالجته."""
        count = 0
        pending, self.pending = self.pending, []
        for intr in pending:
            if self.is_enabled(intr.number):
                self.served.append(intr)
                self.vector.dispatch(intr)
                count += 1
            else:
                self.pending.append(intr)
        return count

    # -- السجلات المبسّطة ----------------------------------------------

    def register_register(self, number: int, handler: Callable,
                          name: str = "") -> None:
        """تسجيل معالج (واجهات مبسّطة للاستخدام الداخلي)."""
        self.vector.register(number, handler, name)
        self.enable_source(number)
