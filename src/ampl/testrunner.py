"""AMPL — أداة تشغيل الاختبارات (Test Runner).

تكتشف ملفات .mpl في دليل (تنتهي بـ _test.mpl أو داخل دليل tests_mpl)،
تنفّذها، وتُبلغ بالنتائج. تدعم:
- برامج الاختبار العادية (يجب أن تُنفّذ دون أخطاء مثبتة).
- تعليقات التوقع: سطر يبدأ بـ `# توقع:` يُحدد الناتج المتوقع،
  ويُقارن مع الناتج الفعلي.
"""

from __future__ import annotations

import glob
import os

from .compiler import compile_program


class TestResult:
    def __init__(self, path: str, passed: bool, output: list,
                 expected: list | None, error: str = ""):
        self.path = path
        self.passed = passed
        self.output = output
        self.expected = expected
        self.error = error

    def __str__(self) -> str:
        status = "✓ نجح" if self.passed else "✗ فشل"
        lines = [f"{status}: {self.path}"]
        if self.error:
            lines.append(f"  الخطأ: {self.error}")
        if self.expected is not None:
            lines.append(f"  الناتج المتوقع: {self.expected}")
            lines.append(f"  الناتج الفعلي:   {self.output}")
        elif self.output:
            lines.append(f"  الناتج: {self.output}")
        return "\n".join(lines)

    def to_dict(self) -> dict:
        return {
            "path": self.path,
            "passed": self.passed,
            "output": self.output,
            "expected": self.expected,
            "error": self.error,
        }


def _run_with_externals(source: str, filename: str):
    """تنفيذ البرنامج مع فرض متغيرات runtime الخارجية.

    توفر هذه المتغيرات (جهاز، تطبيق، الذاكرة، النواة...) كائنات
    افتراضية لتمكين اختبار البرامج التي تستخدم مكتبات الـ runtime.
    """
    from .compiler import compile_program
    from .vm import VirtualMachine
    from .os.kernel import Kernel
    from .desktop import DesktopApp

    def _default_externals() -> dict:
        kernel = Kernel()
        kernel.boot()
        return {
            "جهاز": None,
            "التطبيق": DesktopApp(name="اختبار"),
            "الذاكرة": kernel.mmu,
            "النواة": kernel,
            "المهمة": None,
            "المقاطعة": kernel.interrupts,
        }

    result = compile_program(source, filename=filename, run=False)
    if not result.success:
        return result
    vm = VirtualMachine()
    vm.verbose = False
    vm.load(result.bytecode, result.functions)
    for name, value in _default_externals().items():
        if value is not None:
            vm.vars[name] = value
    result.output = vm.run()
    return result


def run_test_file(path: str) -> TestResult:
    """تشغيل ملف اختبار واحد."""
    with open(path, "r", encoding="utf-8") as f:
        source = f.read()
    # استخراج التوقعات من التعليقات
    expected = None
    for line in source.splitlines():
        stripped = line.strip()
        if stripped.startswith("# توقع:"):
            expected_text = stripped[len("# توقع:"):].strip()
            expected = [expected_text] if expected_text else []
            break
    # تنفيذ البرنامج مع فرض متغيرات runtime الخارجية
    result = _run_with_externals(source, path)
    if not result.success:
        errors = "; ".join(f.message for f in result.findings
                           if f.severity == "خطأ مثبت")
        return TestResult(path, False, [], expected, error=errors)
    passed = True
    if expected is not None:
        passed = result.output == expected
    return TestResult(path, passed, result.output, expected)


def discover_tests(directory: str) -> list[str]:
    """اكتشاف ملفات الاختبار."""
    patterns = [
        os.path.join(directory, "**", "*_test.mpl"),
        os.path.join(directory, "**", "*.test.mpl"),
    ]
    files = []
    for pattern in patterns:
        files.extend(glob.glob(pattern, recursive=True))
    return sorted(set(files))


def run_tests(directory: str) -> list[TestResult]:
    """تشغيل كل اختبارات الدليل."""
    files = discover_tests(directory)
    if not files:
        # إذا لم توجد ملفات اختبار، نبحث عن أي ملفات .mpl
        files = sorted(glob.glob(os.path.join(directory, "**", "*.mpl"), recursive=True))
    return [run_test_file(f) for f in files]


def summary(results: list[TestResult]) -> tuple[int, int]:
    passed = sum(1 for r in results if r.passed)
    return passed, len(results)
