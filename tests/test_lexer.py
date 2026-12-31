"""اختبارات المحلّل اللفظي (Lexer)."""

import pytest

from ampl.lexer import Lexer, LexError


def tokenize(src):
    return Lexer(src, "test").tokenize()


def test_identifiers_arabic():
    tokens = tokenize("س ص عمر")
    idents = [t for t in tokens if t.kind == "IDENT"]
    assert [t.value for t in idents] == ["س", "ص", "عمر"]


def test_identifiers_latin():
    tokens = tokenize("x myVar foo_bar")
    idents = [t for t in tokens if t.kind == "IDENT"]
    assert [t.value for t in idents] == ["x", "myVar", "foo_bar"]


def test_arabic_numbers():
    tokens = tokenize("١٢٣")
    nums = [t for t in tokens if t.kind == "NUMBER"]
    assert nums[0].value == "123"


def test_western_numbers():
    tokens = tokenize("42 3.14 1_000")
    nums = [t for t in tokens if t.kind == "NUMBER"]
    assert [t.value for t in nums] == ["42", "3.14", "1000"]


def test_hex_bin_oct():
    tokens = tokenize("0xFF 0b1010 0o17")
    nums = [t for t in tokens if t.kind == "NUMBER"]
    assert [t.value for t in nums] == ["255", "10", "15"]


def test_symbols():
    tokens = tokenize("+ - × ÷ = ≠ ≤ ≥ ^ √ ( ) [ ] , ; :")
    syms = [t for t in tokens if t.kind == "SYMBOL"]
    assert [t.value for t in syms] == ["+", "-", "×", "÷", "=", "≠", "≤", "≥",
                                       "^", "√", "(", ")", "[", "]", ",", ";", ":"]


def test_keywords():
    tokens = tokenize("تعريف دالة عند تحقق قيد عرض")
    kws = [t for t in tokens if t.kind == "KEYWORD"]
    assert [t.value for t in kws] == ["تعريف", "دالة", "عند", "تحقق", "قيد", "عرض"]


def test_comments():
    tokens = tokenize("# تعليق\n42 /* تعليق كتلي */ 43")
    nums = [t for t in tokens if t.kind == "NUMBER"]
    assert [t.value for t in nums] == ["42", "43"]


def test_strings():
    tokens = tokenize('"نص عربي" \'نص لاتيني\'')
    strs = [t for t in tokens if t.kind == "STRING"]
    assert strs[0].value == "نص عربي"
    assert strs[1].value == "نص لاتيني"


def test_string_escapes():
    tokens = tokenize('"سطر\\nجديد"')
    strs = [t for t in tokens if t.kind == "STRING"]
    assert strs[0].value == "سطر\nجديد"


def test_line_numbers():
    tokens = tokenize("42\n\n43")
    lines = {t.line for t in tokens if t.kind == "NUMBER"}
    assert lines == {1, 3}


def test_unterminated_string():
    with pytest.raises(LexError):
        tokenize('"نص غير مغلق')


def test_unterminated_block_comment():
    with pytest.raises(LexError):
        tokenize("/* تعليق غير مغلق")


def test_invalid_char():
    with pytest.raises(LexError):
        tokenize("@")
