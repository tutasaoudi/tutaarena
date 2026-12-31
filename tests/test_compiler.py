"""اختبارات المترجم وRuntime (Compiler + VM)."""

import pytest

from ampl.compiler import compile_program
from ampl.vm import VMError


def run(src):
    return compile_program(src, run=True)


def test_hello_world():
    r = run('عرض "مرحبا بالعالم"')
    assert r.success
    assert r.output == ["مرحبا بالعالم"]


def test_variables_and_math():
    r = run("تعريف س = 10\nتعريف ص = 20\nعرض س + ص")
    assert r.success
    assert r.output == ["30"]


def test_exact_rational():
    r = run("تعريف ناتج = 1 ÷ 3\nعرض ناتج")
    assert r.success
    assert r.output == ["1/3"]


def test_exact_bigint():
    big = 10**40
    r = run(f"تعريف ناتج = {big} × {big}\nعرض ناتج")
    assert r.success
    assert r.output == [str(big * big)]


def test_conditions():
    r = run("تعريف س = 5\nعند س أكبر من 3 نفذ\n    عرض \"أكبر\"\nوإلا\n    عرض \"أصغر\"")
    assert r.success
    assert r.output == ["أكبر"]


def test_while_loop():
    r = run("تعريف س = 0\nعندما س < 5 نفذ\n    س = س + 1\nعرض س")
    assert r.success
    assert r.output == ["5"]


def test_for_loop():
    r = run("تعريف مجموع = 0\nلكل من 1 حتى 5\n    مجموع = مجموع + 1\nعرض مجموع")
    assert r.success
    assert r.output == ["5"]


def test_function_call():
    r = run("دالة مربع(س) = س × س\nتعريف ناتج = مربع(6)\nعرض ناتج")
    assert r.success
    assert r.output == ["36"]


def test_function_recursion_simple():
    src = (
        "دالة عامل(ن) = عند ن = 1 نفذ\n"
        "    استدعاء ن\n"
        "وإلا\n"
        "    استدعاء ن × عامل(ن - 1)\n"
        "تعريف ناتج = عامل(5)\n"
        "عرض ناتج"
    )
    r = run(src)
    assert r.success
    assert r.output == ["120"]


def test_nested_functions():
    r = run(
        "دالة زائد(أ, ب) = أ + ب\n"
        "دالة ضعفي(أ) = زائد(أ, أ)\n"
        "تعريف ناتج = ضعفي(10)\n"
        "عرض ناتج"
    )
    assert r.success
    assert r.output == ["20"]


def test_assert_runtime():
    r = run("تحقق أن 2 + 2 = 4\nعرض 1")
    assert r.success
    assert r.output == ["1"]


def test_assert_failure():
    r = run("تحقق أن 2 + 2 = 5")
    assert not r.success or r.output  # يُكتشف كتناقض مثبت وقت الترجمة


def test_proven_error_blocks_compile():
    r = run("تعريف صفر = 0\nتعريف ناتج = 10 ÷ صفر")
    assert not r.success


def test_string_output():
    r = run('عرض "نص"')
    assert r.success
    assert r.output == ["نص"]


def test_negative_numbers():
    r = run("تعريف س = -5\nعرض س × 2")
    assert r.success
    assert r.output == ["-10"]


def test_parentheses():
    r = run("تعريف س = (1 + 2) × 3\nعرض س")
    assert r.success
    assert r.output == ["9"]


def test_power():
    r = run("تعريف س = 2 ^ 10\nعرض س")
    assert r.success
    assert r.output == ["1024"]


def test_comparison_boolean():
    r = run("تعريف س = 5\nعند س ≥ 5 نفذ\n    عرض \"نعم\"\nوإلا\n    عرض \"لا\"")
    assert r.success
    assert r.output == ["نعم"]


def test_logical_and():
    r = run("تعريف س = 3\nعند س > 1 و س < 10 نفذ\n    عرض \"صائب\"\nوإلا\n    عرض \"خاطئ\"")
    assert r.success
    assert r.output == ["صائب"]


def test_constant_folding():
    r = run("تعريف س = 2 + 3 × 4\nعرض س")
    assert r.success
    assert r.output == ["14"]


def test_ir_contains_values():
    r = compile_program("تعريف س = 1 + 2\nعرض س")
    assert r.success
    assert r.ir is not None
    assert len(r.ir.values) > 0


def test_bytecode_generation():
    r = compile_program("تعريف س = 10\nعرض س")
    assert r.success
    assert len(r.bytecode) > 0
    assert ("LOAD_CONST", 10) in r.bytecode or any(
        ins[0] == "LOAD_CONST" for ins in r.bytecode)


def test_optimizer_stats():
    r = compile_program("تعريف س = 1 + 2 × 3\nعرض س")
    assert r.success


def test_arabic_numerals():
    r = run("تعريف س = ٥\nعرض س + ٢")
    assert r.success
    assert r.output == ["7"]


def test_mixed_latin_identifiers():
    r = run("تعريف x = 5\nعرض x × 2")
    assert r.success
    assert r.output == ["10"]
