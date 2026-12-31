"""
AMPL Phase K: مكتبة واجهات Android APIs للغة AMPL.

دوال داخلية تُستدعى من برامج AMPL لبناء تطبيقات Android.
عند التنفيذ على المحاكي، تتصل بواجهة الجهاز المحاكٍ
(AndroidDevice). هذه المكتبات جزء من اللغة، وليست خدمة خارجية.
"""

from __future__ import annotations

from typing import Any


def نشاط(جهاز: Any, اسم: str) -> str:
    """تشغيل نشاط في التطبيق."""
    جهاز.start_activity(اسم)
    return f"تم تشغيل النشاط {اسم}"


def إضافة_عرض(جهاز: Any, عنصر: str) -> str:
    """إضافة عنصر واجهة (View) إلى النشاط الحالي."""
    جهاز.add_view(عنصر)
    return f"تم إضافة العرض {عنصر}"


def الحصول_على_العناصر(جهاز: Any) -> list:
    """قائمة عناصر واجهة النشاط الحالي."""
    return جهاز.get_views()


def طلب_إذن(جهاز: Any, إذن: str) -> bool:
    """طلب إذن نظام (مثل الوصول إلى الكاميرا)."""
    return جهاز.request_permission(إذن)


def إيقاف_نشاط(جهاز: Any, اسم: str) -> str:
    """إيقاف نشاط."""
    جهاز.stop_activity(اسم)
    return f"تم إيقاف النشاط {اسم}"


def حالة_النشاط(جهاز: Any) -> str:
    """حالة النشاط الحالي."""
    act = جهاز.activities.get(جهاز.current_activity or "")
    return act.state if act else "بدون نشاط"
