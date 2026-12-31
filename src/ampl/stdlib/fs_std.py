"""AMPL Standard Library — الملفات والأنظمة (files & systems)."""

from __future__ import annotations

import os


def read_file(path: str) -> str:
    """قراءة محتويات ملف كامل كنص."""
    with open(path, "r", encoding="utf-8") as f:
        return f.read()


def read_lines(path: str) -> list:
    """قراءة ملف كقائمة أسطر."""
    with open(path, "r", encoding="utf-8") as f:
        return f.read().splitlines()


def write_file(path: str, content: str) -> None:
    """كتابة نص إلى ملف (يُنشئ أو يُستبدل)."""
    with open(path, "w", encoding="utf-8") as f:
        f.write(content)


def append_file(path: str, content: str) -> None:
    """إضافة نص إلى نهاية ملف."""
    with open(path, "a", encoding="utf-8") as f:
        f.write(content)


def exists(path: str) -> bool:
    """هل الملف/المسار موجود؟"""
    return os.path.exists(path)


def delete_file(path: str) -> None:
    """حذف ملف."""
    if os.path.exists(path):
        os.remove(path)


def file_size(path: str) -> int:
    """حجم الملف بالبايت."""
    return os.path.getsize(path)


def list_dir(path: str = ".") -> list:
    """قائمة محتويات دليل."""
    return os.listdir(path)
