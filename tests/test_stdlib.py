"""اختبارات المكتبة القياسية (المرحلة I)."""

import pytest
from fractions import Fraction

from ampl import compile_program
from ampl.stdlib import builtin_names, get_builtin, is_builtin
from ampl.stdlib.builtins import BUILTINS
from ampl.stdlib import math_std, text_std, array_std, algo_std, fs_std, time_std, crypto_std


def run(src):
    return compile_program(src, run=True)


# -- السجل المركزي -----------------------------------------------------------

def test_registry_has_functions():
    names = builtin_names()
    assert "جذر" in names
    assert "طول_نص" in names
    assert "متجه" in names
    assert len(names) >= 50


def test_is_builtin():
    assert is_builtin("جذر")
    assert not is_builtin("دالة_غير_موجودة")


def test_get_builtin_signature():
    func, arity, doc = get_builtin("جذر")
    assert arity == 1
    assert doc


def test_all_builtins_have_docs():
    for name, (func, arity, doc) in BUILTINS.items():
        assert doc, f"الدالة '{name}' بلا توثيق"


# -- الرياضيات ----------------------------------------------------------------

def test_sqrt_exact():
    assert math_std.sqrt(16) == 4


def test_sqrt_approx():
    from ampl.mathcore.exact import DecimalExact
    result = math_std.sqrt(2)
    assert isinstance(result, DecimalExact)


def test_sqrt_negative():
    from ampl.mathcore.exact import AmplMathError
    with pytest.raises(AmplMathError):
        math_std.sqrt(-1)


def test_factorial():
    assert math_std.factorial(5) == 120


def test_is_prime():
    assert math_std.is_prime(7) is True
    assert math_std.is_prime(8) is False


def test_gcd_lcm():
    assert math_std.gcd(12, 18) == 6
    assert math_std.lcm(4, 6) == 12


def test_math_functions_from_ampl():
    r = run("عرض جذر(16)")
    assert r.success
    assert r.output == ["4"]


def test_math_factorial_from_ampl():
    r = run("عرض عاملية(5)")
    assert r.output == ["120"]


def test_math_prime_from_ampl():
    r = run("عرض أولي(7)")
    assert r.output == ["صحيح"]


def test_math_pi_from_ampl():
    r = run("عرض باي()")
    assert r.success
    assert r.output  # قيمة عشرية


# -- النصوص -------------------------------------------------------------------

def test_text_length():
    assert text_std.length("مرحبا") == 5


def test_text_concat():
    assert text_std.concat("أ", "ب", "ج") == "أبج"


def test_text_upper_lower():
    assert text_std.upper("نص") == "نص"
    assert text_std.lower("نص") == "نص"


def test_text_from_ampl():
    r = run('عرض طول_نص("مرحبا")')
    assert r.output == ["5"]


def test_text_concat_from_ampl():
    r = run('عرض ضم("أ"، "ب")')
    assert r.output == ["أب"]


# -- المصفوفات -----------------------------------------------------------------

def test_array_length():
    assert array_std.length([1, 2, 3]) == 3


def test_array_sum():
    assert array_std.sum_([1, 2, 3]) == 6


def test_array_get_bounds():
    from ampl.mathcore.exact import AmplMathError
    with pytest.raises(AmplMathError):
        array_std.get([1, 2, 3], 10)


def test_array_dot():
    assert array_std.dot([1, 2], [3, 4]) == 11


def test_array_matrix_mul():
    result = array_std.matrix_mul([[1, 2], [3, 4]], [[5, 6], [7, 8]])
    assert result == [[19, 22], [43, 50]]


def test_array_from_ampl():
    r = run("تعريف أ = متجه(1, 2, 3)\nعرض مجموع_متجه(أ)")
    assert r.output == ["6"]


def test_array_sort_from_ampl():
    r = run("عرض ترتيب(متجه(3, 1, 2))")
    assert r.output == ["[1, 2, 3]"]


# -- الخوارزميات ---------------------------------------------------------------

def test_algo_binary_search():
    arr = [1, 3, 5, 7, 9]
    assert algo_std.binary_search(arr, 5) == 2
    assert algo_std.binary_search(arr, 4) == -1


def test_algo_sort():
    assert algo_std.sort_([3, 1, 2]) == [1, 2, 3]


def test_algo_mean():
    assert algo_std.mean([1, 2, 3, 4]).to_fraction() == Fraction(5, 2)


# -- الملفات -------------------------------------------------------------------

def test_fs_write_read(tmp_path):
    path = str(tmp_path / "test.txt")
    fs_std.write_file(path, "محتوى")
    assert fs_std.read_file(path) == "محتوى"
    assert fs_std.exists(path)


def test_fs_append(tmp_path):
    path = str(tmp_path / "test.txt")
    fs_std.write_file(path, "أ")
    fs_std.append_file(path, "ب")
    assert fs_std.read_file(path) == "أب"


# -- الوقت ---------------------------------------------------------------------

def test_time_now():
    assert isinstance(time_std.now(), str)


def test_time_timestamp():
    assert isinstance(time_std.now_timestamp(), int)


# -- التشفير -------------------------------------------------------------------

def test_crypto_sha256():
    result = crypto_std.sha256("نص")
    assert len(result) == 64


def test_crypto_from_ampl():
    r = run("تعريف h = تجزئة(\"نص\")\nتحقق أن طول_نص(h) = 64\nعرض \"ok\"")
    assert r.success


# -- فحص التواقيع في الـ Analyzer -----------------------------------------------

def test_builtin_arity_checked():
    r = compile_program("عرض جذر(2, 3)")
    assert not r.success
    errs = [f for f in r.findings if f.kind == "خطأ في عدد الحجج"]
    assert errs


def test_unknown_function_still_error():
    r = compile_program("عرض دالة_غير_موجودة(1)")
    assert not r.success


# -- أداة تشغيل الاختبارات ------------------------------------------------------

def test_testrunner(tmp_path):
    from ampl.testrunner import run_test_file
    path = tmp_path / "my_test.mpl"
    path.write_text("# توقع: 4\nعرض جذر(16)\n", encoding="utf-8")
    result = run_test_file(str(path))
    assert result.passed
    assert result.output == ["4"]


def test_testrunner_failure(tmp_path):
    from ampl.testrunner import run_test_file
    path = tmp_path / "my_test.mpl"
    path.write_text("# توقع: 5\nعرض جذر(16)\n", encoding="utf-8")
    result = run_test_file(str(path))
    assert not result.passed


def test_testrunner_proven_error(tmp_path):
    from ampl.testrunner import run_test_file
    path = tmp_path / "my_test.mpl"
    path.write_text("تعريف صفر = 0\nتعريف ناتج = 10 ÷ صفر\n", encoding="utf-8")
    result = run_test_file(str(path))
    assert not result.passed
    assert result.error
