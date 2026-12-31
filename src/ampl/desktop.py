"""
AMPL Phase K: إطار تطبيقات سطح المكتب (Desktop App Framework).

إطار مبسّط لبناء تطبيقات سطح المكتب في AMPL: نوافذ، عناصر
واجهة (أزرار، مربعات نص، صناديق اختيار)، ونظام أحداث.
التنفيذ الفعلي على سطح المكتب الحقيقي يأتي مع backend
محلي (مرحلة لاحقة)؛ هذا الإطار يمثّل التطبيق ويُختبر رأسياً.
"""

from __future__ import annotations

import time
from dataclasses import dataclass, field
from typing import Callable, Dict, List, Optional


class DesktopError(Exception):
    """استثناء إطار تطبيقات سطح المكتب."""


@dataclass
class Widget:
    """عنصر واجهة."""
    kind: str  # نافذة، زر، مربع_نص، صندوق_اختيار، لوحة
    label: str = ""
    value: str = ""
    checked: bool = False
    enabled: bool = True

    def to_dict(self) -> dict:
        return {
            "kind": self.kind, "label": self.label,
            "value": self.value, "checked": self.checked,
            "enabled": self.enabled,
        }


@dataclass
class Event:
    """حدث (click، تغيير...)."""
    kind: str
    widget: str
    value: str = ""
    timestamp: float = field(default_factory=time.time)

    def to_dict(self) -> dict:
        return {
            "kind": self.kind, "widget": self.widget,
            "value": self.value, "timestamp": self.timestamp,
        }


class Window:
    """نافذة تطبيق سطح المكتب."""

    def __init__(self, title: str, width: int = 640,
                 height: int = 480) -> None:
        self.title = title
        self.width = width
        self.height = height
        self.widgets: Dict[str, Widget] = {}
        self.events: List[Event] = []
        self.callbacks: Dict[str, Callable] = {}
        self.visible = False

    def add(self, widget: Widget, name: str) -> None:
        if name in self.widgets:
            raise DesktopError(f"عنصر موجود: {name}")
        self.widgets[name] = widget

    def get(self, name: str) -> Widget:
        if name not in self.widgets:
            raise DesktopError(f"عنصر غير موجود: {name}")
        return self.widgets[name]

    def show(self) -> None:
        self.visible = True

    def hide(self) -> None:
        self.visible = False

    def on(self, widget: str, event: str,
           callback: Callable) -> None:
        """ربط حدث بعنصر (مثلاً: النقر على زر)."""
        if widget not in self.widgets:
            raise DesktopError(f"عنصر غير موجود: {widget}")
        self.callbacks[f"{widget}:{event}"] = callback

    def click(self, widget: str) -> Event:
        """توليد حدث نقر على عنصر واستدعاء الـ callback المرتب."""
        ev = Event(kind="click", widget=widget)
        self.events.append(ev)
        key = f"{widget}:click"
        if key in self.callbacks:
            return Event(kind="click", widget=widget,
                         value=str(self.callbacks[key]()))
        return ev

    def change(self, widget: str, value: str) -> Event:
        """توليد حدث تغيير قيمة (مربع نص، صندوق اختيار)."""
        widget_obj = self.get(widget)
        if widget_obj.kind in ("مربع_نص", "صندوق_اختيار"):
            widget_obj.value = value
        ev = Event(kind="change", widget=widget, value=value)
        self.events.append(ev)
        key = f"{widget}:change"
        if key in self.callbacks:
            return Event(kind="change", widget=widget,
                         value=str(self.callbacks[key](value)))
        return ev

    def widgets_list(self) -> List[Widget]:
        return list(self.widgets.values())


class DesktopApp:
    """تطبيق سطح مكتب: مجموعة نوافذ وإدارة أحداث."""

    def __init__(self, name: str) -> None:
        self.name = name
        self.windows: Dict[str, Window] = {}
        self.running = False

    def add_window(self, window: Window, name: str) -> None:
        self.windows[name] = window

    def window(self, name: str) -> Window:
        if name not in self.windows:
            raise DesktopError(f"نافذة غير موجودة: {name}")
        return self.windows[name]

    def show(self) -> None:
        for win in self.windows.values():
            win.show()
        self.running = True

    def stop(self) -> None:
        self.running = False

    def event_count(self) -> int:
        return sum(len(w.events) for w in self.windows.values())
