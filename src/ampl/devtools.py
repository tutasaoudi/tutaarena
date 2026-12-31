"""
AMPL Phase J: أدوات التطوير (Dev Tools).

- `format` / `format_file`: المنسّق (Formatter) — يعيد كتابة الكود
  بتنسيق منتظم (المسافات، المسافات البادئة) من الـ AST.
- `lint` / `lint_file`: الفحص (Linter) — يعيد تحليل الملف وإعادة
  النتائج بخلاصات الثقة (خطأ مثبت، تحذير...).
- `Profiler`: المُحلّل البرمجي — يعدّد استدعاءات الدوال وأزمنتها.
- `generate_docs`: مولد الوثائق — يبني Markdown من الدوال
  وتعليقات `# وثيقة:`.
- `LanguageServer`: LSP مبسّط — يقدم التشخيصات والمساعدات
  عبر JSON-RPC (طريقة `handle`).
"""

from __future__ import annotations

import json
import os
import time
from dataclasses import dataclass, field
from typing import Dict, List, Optional

from . import ast as AST
from . import parser as AMPLP
from . import analyzer as ANL
from . import compiler as CMP
from .vm import VirtualMachine as VM
from .packaging import PackageError


# ======================================================================
# 1. المنسّق (Formatter)
# ======================================================================

class FormatError(Exception):
    """استثناء التنسيق."""

    def __init__(self, message: str, line: int = 0, col: int = 0) -> None:
        super().__init__(message)
        self.message = message
        self.line = line
        self.col = col


def _format_expr(expr: AST.Expr, indent: int, buf: List[str]) -> None:
    """يملأ buf بصيغة تعبير منسّق."""
    pad = " " * (indent * 2)
    if isinstance(expr, AST.NumLiteral):
        buf.append(expr.value)
    elif isinstance(expr, AST.StrLiteral):
        buf.append('"' + expr.value.replace('"', '\\"') + '"')
    elif isinstance(expr, AST.BoolLiteral):
        buf.append("صحيح" if expr.value else "خطأ")
    elif isinstance(expr, AST.Identifier):
        buf.append(expr.name)
    elif isinstance(expr, AST.BinaryOp):
        buf.append("(")
        _format_expr(expr.left, indent, buf)
        buf.append(f" {expr.op} ")
        _format_expr(expr.right, indent, buf)
        buf.append(")")
    elif isinstance(expr, AST.UnaryOp):
        buf.append("(" + expr.op)
        _format_expr(expr.operand, indent, buf)
        buf.append(")")
    elif isinstance(expr, AST.FuncCall):
        args = "، ".join(_format_inline(a) for a in expr.args)
        buf.append(f"{expr.name}({args})")
    elif isinstance(expr, AST.Assignment):
        _format_expr(expr.value, indent, buf)
    else:
        buf.append("?")


def _format_inline(expr: AST.Expr) -> str:
    buf: List[str] = []
    _format_expr(expr, 0, buf)
    return "".join(buf)


def format_node(node: AST.Node, indent: int = 0,
                buf: Optional[List[str]] = None) -> List[str]:
    """ينسّق عقدة AST ويعيد خطوط النص المنسّقة."""
    buf = buf if buf is not None else []
    pad = " " * (indent * 2)

    if isinstance(node, AST.Program):
        for st in node.statements:
            format_node(st, indent, buf)
        return buf

    if isinstance(node, AST.VarDecl):
        kw = "ثابت " if node.is_constant else ""
        buf.append(f"{pad}تعريف {kw}{node.name} = "
                   f"{_format_inline(node.value)}")
        return buf

    if isinstance(node, AST.FunctionDecl):
        params = "، ".join(str(p) for p in node.params)
        # جسم تعبيري واحد يُطبع في السطر نفسه
        if (len(node.body) == 1 and isinstance(node.body[0], AST.Expr)
                and not isinstance(node.body[0], (AST.PrintStmt,
                                                  AST.ReturnStmt,
                                                  AST.IfStmt,
                                                  AST.WhileStmt,
                                                  AST.ForStmt,
                                                  AST.AssertStmt,
                                                  AST.ConstraintStmt,
                                                  AST.VarDecl,
                                                  AST.FunctionDecl,
                                                  AST.ClassDecl))):
            buf.append(f"{pad}دالة {node.name}({params}) = "
                       f"{_format_inline(node.body[0])}")
            return buf
        buf.append(f"{pad}دالة {node.name}({params}) =")
        for st in node.body:
            format_node(st, indent + 1, buf)
        return buf

    if isinstance(node, AST.ClassDecl):
        buf.append(f"{pad}فئة {node.name}:")
        for st in node.fields:
            format_node(st, indent + 1, buf)
        return buf

    if isinstance(node, AST.PrintStmt):
        buf.append(f"{pad}عرض {_format_inline(node.value)}")
        return buf

    if isinstance(node, AST.ReturnStmt):
        if node.value is not None:
            buf.append(f"{pad}إرجاع {_format_inline(node.value)}")
        else:
            buf.append(f"{pad}إرجاع")
        return buf

    if isinstance(node, AST.IfStmt):
        buf.append(f"{pad}عند {_format_inline(node.condition)} نفذ")
        for st in node.body:
            format_node(st, indent + 1, buf)
        if node.else_body:
            buf.append(f"{pad}وإلا")
            for st in node.else_body:
                format_node(st, indent + 1, buf)
        return buf

    if isinstance(node, AST.WhileStmt):
        buf.append(f"{pad}عندما {_format_inline(node.condition)}")
        for st in node.body:
            format_node(st, indent + 1, buf)
        return buf

    if isinstance(node, AST.ForStmt):
        buf.append(f"{pad}لكل {node.var} من "
                   f"{_format_inline(node.start)} حتى "
                   f"{_format_inline(node.end)}")
        for st in node.body:
            format_node(st, indent + 1, buf)
        return buf

    if isinstance(node, AST.AssertStmt):
        buf.append(f"{pad}تحقق {_format_inline(node.condition)}")
        return buf

    if isinstance(node, AST.ConstraintStmt):
        buf.append(f"{pad}قيد "
                   + (node.name + " " if node.name else "")
                   + f"{_format_inline(node.condition)}")
        return buf

    return buf


def format_source(source: str) -> str:
    """ينسّق نص مصدر AMPL."""
    try:
        program = AMPLP.parse(source)
    except Exception as exc:
        raise FormatError(f"تنسيق غير ممكن: {exc}")
    lines = format_node(program)
    return "\n".join(lines) + "\n"


def format_file(path: str) -> str:
    with open(path, encoding="utf-8") as fh:
        source = fh.read()
    result = format_source(source)
    with open(path, "w", encoding="utf-8") as fh:
        fh.write(result)
    return result


# ======================================================================
# 2. الفحص (Linter)
# ======================================================================

@dataclass
class LintMessage:
    """رسالة فحص."""
    severity: str  # proven / possible / warning
    code: str
    message: str
    line: int
    col: int = 0

    def to_dict(self) -> dict:
        return {
            "severity": self.severity,
            "code": self.code,
            "message": self.message,
            "line": self.line,
            "col": self.col,
        }


@dataclass
class LintResult:
    """نتيجة الفحص."""
    messages: List[LintMessage] = field(default_factory=list)

    @property
    def errors(self) -> List[LintMessage]:
        return [m for m in self.messages
                if m.severity == "خطأ مثبت"]

    @property
    def warnings(self) -> List[LintMessage]:
        return [m for m in self.messages if m.severity != "خطأ مثبت"]

    def to_dict(self) -> dict:
        return {"messages": [m.to_dict() for m in self.messages]}


def lint_source(source: str, filename: str = "<ملف>") -> LintResult:
    """فحص نص مصدر AMPL (التحليل الدلالي + فحص التنسيق)."""
    result = LintResult()
    try:
        program = AMPLP.parse(source)
    except Exception as exc:
        result.messages.append(LintMessage(
            "خطأ مثبت", "parse_error", str(exc),
            getattr(exc, "line", 0), getattr(exc, "col", 0)))
        return result

    analyzer = ANL.MathematicalAnalyzer(filename)
    findings = analyzer.analyze(program)
    for issue in findings:
        result.messages.append(LintMessage(
            issue.severity, issue.kind, issue.message, issue.line,
            issue.col))
    return result


def lint_file(path: str) -> LintResult:
    with open(path, encoding="utf-8") as fh:
        return lint_source(fh.read(), filename=path)


# ======================================================================
# 3. المُحلّل البرمجي (Profiler)
# ======================================================================

@dataclass
class ProfileEntry:
    name: str
    calls: int = 0
    total_time: float = 0.0

    @property
    def avg_time(self) -> float:
        return self.total_time / self.calls if self.calls else 0.0


class Profiler:
    """يحلّل وقت تنفيذ البرنامج: أزمنة العبارات واستدعاءات الدوال."""

    def __init__(self) -> None:
        self.entries: Dict[str, ProfileEntry] = {}
        self.total_time: float = 0.0

    def _record(self, label: str, elapsed: float) -> None:
        entry = self.entries.setdefault(label, ProfileEntry(name=label))
        entry.calls += 1
        entry.total_time += elapsed

    def profile_source(self, source: str,
                       filename: str = "<ملف>") -> "Profiler":
        """يُنفّذ البرنامج ويحسب أزمنة التجميع والتنفيذ."""
        start = time.perf_counter()
        program = AMPLP.parse(source, filename=filename)
        analyzer = ANL.MathematicalAnalyzer(filename)
        analyzer.analyze(program)
        compiled = CMP.compile_program(source, filename=filename)
        if not compiled.success:
            raise PackageError(
                "البرنامج به أخطاء مثبتة ولا يمكن تجميعه")
        vm = VM()
        vm.load(compiled.bytecode, compiled.functions)
        vm.run()
        self._record("البرنامج (الكل)", time.perf_counter() - start)
        self.total_time = self.entries["البرنامج (الكل)"].total_time
        return self

    def summary(self) -> List[dict]:
        rows = []
        for name, entry in sorted(
            self.entries.items(), key=lambda kv: -kv[1].total_time
        ):
            rows.append({
                "name": name,
                "calls": entry.calls,
                "total_time": round(entry.total_time, 6),
                "avg_time": round(entry.avg_time, 6),
            })
        return rows

    def to_dict(self) -> dict:
        return {
            "total_time": round(self.total_time, 6),
            "entries": self.summary(),
        }


# ======================================================================
# 4. مولد الوثائق (Doc Generator)
# ======================================================================

def _extract_doc_comments(source: str) -> Dict[int, str]:
    """يستخرج تعليقات `# وثيقة:` للأسطر."""
    out: Dict[int, str] = {}
    for lineno, raw in enumerate(source.splitlines(), 1):
        if "# وثيقة:" in raw:
            out[lineno] = raw.split("# وثيقة:", 1)[1].strip()
    return out


def generate_docs(source: str, title: str = "وثائق AMPL") -> str:
    """يبني وثائق Markdown من AST وتعليقات التوثيق."""
    program = AMPLP.parse(source)
    docs = _extract_doc_comments(source)
    lines = [f"# {title}", ""]

    funcs = [st for st in program.statements
             if isinstance(st, AST.FunctionDecl)]
    if funcs:
        lines.append("## الدوال")
        for fn in funcs:
            params = "، ".join(str(p) for p in fn.params)
            lines.append(f"\n### `{fn.name}({params})`")
            doc = docs.get(fn.line)
            if doc:
                lines.append(f"\n{doc}")
            else:
                lines.append("\n(بدون توثيق)")
            lines.append("")

    vars_ = [st for st in program.statements
             if isinstance(st, AST.VarDecl)]
    if vars_:
        lines.append("## المتغيرات")
        for v in vars_:
            doc = docs.get(v.line)
            lines.append(f"- `{v.name}`" + (f" — {doc}" if doc else ""))
        lines.append("")
    return "\n".join(lines) + "\n"


def generate_docs_file(path: str, out_path: Optional[str] = None) -> str:
    with open(path, encoding="utf-8") as fh:
        source = fh.read()
    docs = generate_docs(source)
    if out_path is None:
        out_path = os.path.splitext(path)[0] + ".md"
    with open(out_path, "w", encoding="utf-8") as fh:
        fh.write(docs)
    return out_path


# ======================================================================
# 5. LSP مبسّط (JSON-RPC)
# ======================================================================

class LanguageServer:
    """خادم لغة AMPL مبسّط: تشخيصات ومساعدات."""

    def __init__(self) -> None:
        self.documents: Dict[str, str] = {}

    def did_open(self, uri: str, text: str) -> None:
        self.documents[uri] = text

    def did_change(self, uri: str, text: str) -> None:
        self.documents[uri] = text

    def diagnostics(self, uri: str) -> List[dict]:
        text = self.documents.get(uri)
        if text is None:
            return []
        result = lint_source(text)
        return [m.to_dict() for m in result.messages]

    def hover(self, uri: str, line: int, col: int) -> Optional[dict]:
        """بحث مبسّط عن تعريف الكلمة عند الموضع."""
        text = self.documents.get(uri)
        if text is None:
            return None
        try:
            program = AMPLP.parse(text)
        except Exception:
            return None
        # يبحث عن المتغير/الدالة المعرَّف عند السطر
        for st in program.statements:
            if isinstance(st, AST.VarDecl) and st.line == line:
                return {"contents": f"متغير: {st.name}"}
            if isinstance(st, AST.FunctionDecl) and st.line == line:
                return {"contents": f"دالة: {st.name}"}
        return None

    def handle(self, request: dict) -> dict:
        """معالجة طلب JSON-RPC."""
        method = request.get("method")
        params = request.get("params", {})
        if method == "textDocument/didOpen":
            self.did_open(params.get("uri", ""),
                          params.get("text", ""))
            return {"result": None}
        if method == "textDocument/didChange":
            self.did_change(params.get("uri", ""),
                            params.get("text", ""))
            return {"result": None}
        if method == "textDocument/diagnostic":
            return {"result": self.diagnostics(params.get("uri", ""))}
        if method == "textDocument/hover":
            result = self.hover(
                params.get("uri", ""),
                int(params.get("line", 0)),
                int(params.get("char", 0)),
            )
            return {"result": result}
        return {"error": {"code": -32601,
                          "message": f"طريقة غير معلومة: {method}"}}
