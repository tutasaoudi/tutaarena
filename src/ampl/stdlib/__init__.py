"""AMPL Standard Library — المكتبة القياسية.

تضم الرياضيات، النصوص، المصفوفات، الخوارزميات، الملفات، الوقت،
والتشفير. تُستدعى الدوال من داخل برامج AMPL مباشرة.
"""

from .builtins import BUILTINS, builtin_names, get_builtin, is_builtin

__all__ = ["BUILTINS", "builtin_names", "get_builtin", "is_builtin"]
