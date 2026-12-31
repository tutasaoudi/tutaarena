"""AMPL — لغة البرمجة الرياضية العربية (Arabic Mathematical Programming Language).

مترجم وبائي (bootstrap) مكتوب بلغة تنفيذية موجودة (Python 3، مكتبة قياسية فقط)
تسريعاً للتطوير في المرحلة 1 من خطة الانتقال إلى Self-Hosting.

الوحدات:
- lexer: المحلّل اللفظي
- parser: المحلّل النحوي
- ast: شجرة النحو المجرّدة
- types: نظام الأنواع
- analyzer: محرك اكتشاف الأخطاء الرياضي (MEDE)
- ir: التمثيل الوسيط
- optimizer: محرك التحسين
- codegen: توليد الكود
- vm: Runtime
- compiler: الخط الأساسي للمترجم
- mathcore: المحرك الرياضي
"""

__version__ = "0.1.0"

from .compiler import compile_program, compile_file, CompileResult
from .analyzer import analyze_program, Finding

__all__ = ["compile_program", "compile_file", "CompileResult",
           "analyze_program", "Finding"]
