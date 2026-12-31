"""AMPL Standard Library — التشفير (crypto)."""

from __future__ import annotations

import hashlib


def sha256(data: str) -> str:
    """تجزئه SHA-256 كنص سداسي عشري."""
    return hashlib.sha256(data.encode("utf-8")).hexdigest()


def sha1(data: str) -> str:
    """تجزئه SHA-1 كنص سداسي عشري."""
    return hashlib.sha1(data.encode("utf-8")).hexdigest()


def md5(data: str) -> str:
    """تجزئه MD5 كنص سداسي عشري."""
    return hashlib.md5(data.encode("utf-8")).hexdigest()


def hash_text(data: str, algorithm: str = "sha256") -> str:
    """تجزئه نص بأي خوارزمية مدعومة."""
    algos = {"sha256": sha256, "sha1": sha1, "md5": md5}
    if algorithm not in algos:
        raise ValueError(f"خوارزمية التجزئة غير مدعومة: {algorithm}")
    return algos[algorithm](data)
