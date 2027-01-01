"""Phase O: Self-Hosting Parity Tests

يُقارن بين مخرجات المترجم البيثوني (Python VM) والمترجم الذاتي
(`examples/25_selfhost.mpl`) على مجموعة برامج اختبار.

لكل برنامج في `tests/selfhost_samples/`:
1. يُترجم ويُشغَّل عبر المترجم البيثوني → ناتج_بيثوني
2. يُشغَّل عبر المترجم الذاتي (تشغيل_برنامج) → ناتج_ذاتي
3. تُقارن النتائج.
"""

from __future__ import annotations

import os
import unittest

from ampl.compiler import compile_program
from ampl.vm import VirtualMachine

SELFHOST_FILE = os.path.join(os.path.dirname(__file__), "..", "examples", "25_selfhost.mpl")
SAMPLES_DIR = os.path.join(os.path.dirname(__file__), "selfhost_samples")


def _load_selfhost_vm():
    """تحميل المترجم الذاتي في VM بيثوني جاهز للتشغيل."""
    src = open(SELFHOST_FILE, encoding="utf-8").read()
    result = compile_program(src, run=False)
    vm = VirtualMachine()
    vm.load(result.bytecode, result.functions)
    return vm


def _run_python(source: str) -> list:
    """تشغيل برنامج عبر المترجم البيثوني وإرجاع قائمة المخرجات."""
    result = compile_program(source, run=True)
    if not result.success:
        return [f"COMPILE_ERROR: {result.findings[0].message[:80]}" if result.findings else "COMPILE_ERROR"]
    return list(result.output or [])


def _run_selfhost(vm: VirtualMachine, source: str) -> list:
    """تشغيل برنامج عبر المترجم الذاتي وإرجاع قائمة المخرجات."""
    vm.stack.clear()
    vm.vars.clear()
    vm.stack.append(source)
    vm._call("تشغيل_برنامج", 1)
    if not vm.stack:
        return ["NO_OUTPUT"]
    result = vm.stack.pop()
    if result is None:
        return ["NO_OUTPUT"]
    if not isinstance(result, list):
        return [str(result)]
    if len(result) == 0:
        return ["NO_OUTPUT"]
    # الناتج: متجه(مخرجات, اخطاء) — العنصر 0 هو المخرجات
    outputs = result[0] if isinstance(result[0], list) else []
    return list(outputs)


def _sample_files():
    """إرجاع قائمة ملفات الاختبار."""
    files = []
    for name in sorted(os.listdir(SAMPLES_DIR)):
        if name.endswith(".mpl"):
            files.append(os.path.join(SAMPLES_DIR, name))
    return files


class SelfHostParityTest(unittest.TestCase):
    """مقارنة مخرجات المترجمين على كل برنامج اختبار."""

    @classmethod
    def setUpClass(cls):
        cls.vm = _load_selfhost_vm()
        cls.samples = _sample_files()
        if not cls.samples:
            raise unittest.SkipTest("لا توجد برامج اختبار في selfhost_samples")

    def test_parity_all_samples(self):
        """جميع برامج الاختبار تُنتج نفس الناتج عبر كلا المحركين."""
        for path in self.samples:
            with self.subTest(sample=os.path.basename(path)):
                source = open(path, encoding="utf-8").read()
                py_out = _run_python(source)
                sh_out = _run_selfhost(self.vm, source)
                self.assertEqual(
                    py_out, sh_out,
                    f"اختلاف في المخرجات: بيثوني={py_out} ذاتي={sh_out}",
                )

    def test_python_outputs_correct(self):
        """التحقق من أن المترجم البيثوني يُنتج القيم الصحيحة."""
        expectations = {
            "01_factorial.mpl": ["120"],
            "02_sum_loop.mpl": ["15"],
            "03_conditions.mpl": ["-25"],
            "04_text.mpl": ["13", "مرحبا"],
            "05_vector.mpl": ["3", "10", "20", "30"],
            "06_math.mpl": ["24"],
            "07_while.mpl": ["10"],
            "08_recursion_fib.mpl": ["5"],
        }
        for path in self.samples:
            name = os.path.basename(path)
            if name not in expectations:
                continue
            with self.subTest(sample=name):
                source = open(path, encoding="utf-8").read()
                py_out = _run_python(source)
                self.assertEqual(py_out, expectations[name],
                                 f"المترجم البيثوني أنتج {py_out}، المتوقع {expectations[name]}")

    def test_selfhost_count_matches(self):
        """عدد برامج الاختبار كافٍ."""
        self.assertGreaterEqual(len(self.samples), 5, "يجب وجود 5 برامج اختبار على الأقل")


if __name__ == "__main__":
    unittest.main()
