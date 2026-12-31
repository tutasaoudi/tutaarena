"""AMPL Compiler — شجرة النحو المجرّدة (AST)."""

from __future__ import annotations

from dataclasses import dataclass, field


@dataclass
class Node:
    """العقدة الأساسية."""
    line: int
    col: int


@dataclass
class Program(Node):
    statements: list = field(default_factory=list)


@dataclass
class VarDecl(Node):
    name: str
    value: "Expr"
    is_constant: bool = False
    declared_type: str | None = None


@dataclass
class FunctionDecl(Node):
    name: str
    params: list
    body: list  # قائمة عبارات (قد تتضمن استدعاء للعودة)
    return_type: str | None = None


@dataclass
class ClassDecl(Node):
    name: str
    fields: list = field(default_factory=list)
    methods: list = field(default_factory=list)


@dataclass
class Expr(Node):
    pass


@dataclass
class NumLiteral(Expr):
    value: str  # النص العددي كما ورد


@dataclass
class StrLiteral(Expr):
    value: str


@dataclass
class BoolLiteral(Expr):
    value: bool


@dataclass
class Identifier(Expr):
    name: str


@dataclass
class BinaryOp(Expr):
    op: str
    left: Expr
    right: Expr


@dataclass
class UnaryOp(Expr):
    op: str
    operand: Expr


@dataclass
class FuncCall(Expr):
    name: str
    args: list = field(default_factory=list)


@dataclass
class Assignment(Expr):
    name: str
    value: Expr


@dataclass
class IfStmt(Node):
    condition: Expr
    body: list
    else_body: list = field(default_factory=list)


@dataclass
class WhileStmt(Node):
    condition: Expr
    body: list


@dataclass
class ForStmt(Node):
    var: str
    start: Expr
    end: Expr
    body: list


@dataclass
class AssertStmt(Node):
    condition: Expr


@dataclass
class ConstraintStmt(Node):
    """قيد: افتراض أو شرط يُطبّق على متغير."""
    name: str | None
    condition: Expr


@dataclass
class PrintStmt(Node):
    value: Expr


@dataclass
class ReturnStmt(Node):
    value: Expr | None = None
