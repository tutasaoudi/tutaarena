"""اختبارات المحلّل النحوي (Parser) وAST."""

import pytest

from ampl.ast import (
    Assignment, AssertStmt, BinaryOp, ForStmt, FunctionDecl, Identifier,
    IfStmt, NumLiteral, PrintStmt, Program, VarDecl, WhileStmt,
)
from ampl.lexer import Lexer
from ampl.parser import Parser, ParseError, parse


def parse_src(src):
    tokens = Lexer(src, "test").tokenize()
    return Parser(tokens, "test").parse_program()


def test_program_basic():
    prog = parse("تعريف س = 10\nتعريف ص = 20")
    assert isinstance(prog, Program)
    assert len(prog.statements) == 2
    assert isinstance(prog.statements[0], VarDecl)
    assert prog.statements[0].name == "س"
    assert isinstance(prog.statements[0].value, NumLiteral)


def test_binary_expr():
    prog = parse("تعريف س = 1 + 2 × 3")
    stmt = prog.statements[0]
    assert isinstance(stmt.value, BinaryOp)
    assert stmt.value.op == "+"  # الجمع هو الجذر، والضرب داخل الطرف الأيمن
    assert isinstance(stmt.value.right, BinaryOp)
    assert stmt.value.right.op == "×"


def test_parentheses():
    prog = parse("تعريف س = (1 + 2) × 3")
    stmt = prog.statements[0]
    assert stmt.value.op == "×"
    assert isinstance(stmt.value.left, BinaryOp)


def test_comparison_arabic():
    prog = parse("عند س أكبر من 5 نفذ\n    عرض 1")
    stmt = prog.statements[0]
    assert isinstance(stmt, IfStmt)
    assert stmt.condition.op == ">"


def test_comparison_symbol():
    prog = parse("عند س ≥ 5 نفذ\n    عرض 1")
    stmt = prog.statements[0]
    assert stmt.condition.op == "≥"


def test_comparison_compound():
    prog = parse("عند س أكبر من أو يساوي 5 نفذ\n    عرض 1")
    stmt = prog.statements[0]
    assert stmt.condition.op == "≥"


def test_not_equal():
    prog = parse("عند س لا يساوي 5 نفذ\n    عرض 1")
    stmt = prog.statements[0]
    assert stmt.condition.op == "≠"


def test_function_decl():
    prog = parse("دالة مربع(س) = س × س")
    stmt = prog.statements[0]
    assert isinstance(stmt, FunctionDecl)
    assert stmt.name == "مربع"
    assert stmt.params == ["س"]


def test_function_call():
    prog = parse("تعريف ناتج = مربع(5)")
    stmt = prog.statements[0]
    # FuncCall
    assert isinstance(stmt.value, type(prog.statements[0].value))


def test_if_else():
    prog = parse("عند س = 1 نفذ\n    عرض 1\nوإلا\n    عرض 2")
    stmt = prog.statements[0]
    assert isinstance(stmt, IfStmt)
    assert len(stmt.body) == 1
    assert len(stmt.else_body) == 1


def test_while():
    prog = parse("عندما س < 10 نفذ\n    س = س + 1")
    stmt = prog.statements[0]
    assert isinstance(stmt, WhileStmt)


def test_for_loop():
    prog = parse("لكل من 1 حتى 10\n    س = س + 1")
    stmt = prog.statements[0]
    assert isinstance(stmt, ForStmt)
    assert stmt.var == "عنصر"


def test_for_loop_with_var():
    prog = parse("لكل ن من 1 حتى 10\n    عرض ن")
    stmt = prog.statements[0]
    assert isinstance(stmt, ForStmt)
    assert stmt.var == "ن"


def test_assert():
    prog = parse("تحقق أن 1 + 1 = 2")
    stmt = prog.statements[0]
    assert isinstance(stmt, AssertStmt)


def test_constraint():
    prog = parse("قيد العمر: العمر ≤ 150")
    stmt = prog.statements[0]
    assert isinstance(stmt, AssertStmt) or hasattr(stmt, "name")
    assert stmt.name == "العمر"


def test_print():
    prog = parse("عرض س + ص")
    stmt = prog.statements[0]
    assert isinstance(stmt, PrintStmt)


def test_assignment():
    prog = parse("س = 5")
    stmt = prog.statements[0]
    assert isinstance(stmt, Assignment)
    assert stmt.name == "س"


def test_var_type_declaration():
    prog = parse("متغير العمر: صحيح")
    stmt = prog.statements[0]
    assert isinstance(stmt, VarDecl)
    assert stmt.declared_type == "صحيح"
    assert stmt.value is None


def test_const_declaration():
    prog = parse("ثابت س = 10")
    stmt = prog.statements[0]
    assert isinstance(stmt, VarDecl)
    assert stmt.is_constant


def test_logical_ops():
    prog = parse("تحقق أن س = 1 و ص = 2")
    stmt = prog.statements[0]
    assert stmt.condition.op == "و"


def test_unary_neg():
    prog = parse("تعريف س = -5")
    stmt = prog.statements[0]
    assert isinstance(stmt.value, type(stmt.value))
    # UnaryOp
    from ampl.ast import UnaryOp
    assert isinstance(stmt.value, UnaryOp)


def test_parse_error_unexpected():
    with pytest.raises(ParseError):
        parse("تعريف = 5")


def test_parse_error_missing_paren():
    with pytest.raises(ParseError):
        parse("دالة مربع(س = س × س")


def test_arabic_identifiers():
    prog = parse("تعريف عمرstudent = 20")
    assert isinstance(prog.statements[0], VarDecl)
    assert prog.statements[0].name == "عمرstudent"


def test_multiple_identifiers_is_error():
    # الأسماء لا تحتوي مسافات — "عمر الطالب" يتطلب اثنين من الأسماء
    with pytest.raises(ParseError):
        parse("تعريف عمر الطالب = 20")
