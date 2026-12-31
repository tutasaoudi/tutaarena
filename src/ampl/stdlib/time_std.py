"""AMPL Standard Library — الوقت والتاريخ (time)."""

from __future__ import annotations

import datetime


def now() -> str:
    """الوقت الحالي كنص (تنسيق ISO)."""
    return datetime.datetime.now().isoformat()


def now_timestamp() -> int:
    """الوقت الحالي كطابع زمني (ثواني منذ 1970)."""
    return int(datetime.datetime.now().timestamp())


def year() -> int:
    return datetime.datetime.now().year


def month() -> int:
    return datetime.datetime.now().month


def day() -> int:
    return datetime.datetime.now().day


def hour() -> int:
    return datetime.datetime.now().hour


def minute() -> int:
    return datetime.datetime.now().minute


def second() -> int:
    return datetime.datetime.now().second
