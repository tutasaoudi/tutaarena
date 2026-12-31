"""
AMPL Phase K: مكتبة إطار تطبيقات سطح المكتب للغة AMPL.

دوال داخلية تُستدعى من برامج AMPL لبناء تطبيقات سطح المكتب.
"""

from __future__ import annotations

from typing import Any


def تطبيق(اسم: str) -> Any:
    """إنشاء تطبيق سطح مكتب جديد."""
    from ..desktop import DesktopApp
    return DesktopApp(name=اسم)


def نافذة(التطبيق: Any, عنوان: str, عرض: int = 640,
          ارتفاع: int = 480) -> Any:
    """إنشاء نافذة جديدة في التطبيق."""
    from ..desktop import Window
    win = Window(title=عنوان, width=عرض, height=ارتفاع)
    التطبيق.add_window(win, عنوان)
    return win


def إضافة_عنصر(نافذة: Any, نوع: str, تسمية: str = "") -> Any:
    """إضافة عنصر واجهة إلى نافذة."""
    from ..desktop import Widget
    widget = Widget(kind=نوع, label=تسمية)
    نافذة.add(widget, تسمية or f"عنصر_{len(نافذة.widgets) + 1}")
    return widget


def إظهار(التطبيق: Any) -> str:
    """إظهار جميع النوافذ وبدء التشغيل."""
    التطبيق.show()
    return "تم إظهار التطبيق"


def إيقاف(التطبيق: Any) -> str:
    """إيقاف التطبيق."""
    التطبيق.stop()
    return "تم إيقاف التطبيق"


def حدث(نافذة: Any, عنصر: str, نوع: str,
        معالج: Any) -> str:
    """ربط حدث بعنصر."""
    نافذة.on(عنصر, نوع, معالج)
    return f"تم ربط الحدث {نوع} على {عنصر}"


def عناصر_النافذة(نافذة: Any) -> list:
    """عناصر واجهة النافذة."""
    return [w.to_dict() for w in نافذة.widgets_list()]
