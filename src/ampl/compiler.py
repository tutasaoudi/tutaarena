"""AMPL — المترجم (Compiler Pipeline).

المراحل: Lexer → Parser → Semantic/Mathematical Analyzer → IR → Optimizer → CodeGen.
الخط الأساسي: parse → analyze → lower → optimize → bytecode → VM.
"""

from __future__ import annotations

from dataclasses import dataclass, field

from .analyzer import MathematicalAnalyzer, Finding, SEVERITY_PROVEN
from .ast import (
    Assignment, AssertStmt, BinaryOp, BoolLiteral, ClassDecl, ConstraintStmt,
    Expr, ForStmt, FuncCall, FunctionDecl, Identifier, IfStmt, NumLiteral,
    PrintStmt, Program, ReturnStmt, StrLiteral, UnaryOp, WhileStmt, VarDecl,
)
from .codegen import generate_bytecode
from .ir import IRInstr, IRModule, IRValue
from .mathcore.exact import AmplMathError, BigInt, Rational, to_exact
from .optimizer import Optimizer
from .parser import parse
from .vm import VirtualMachine


class CompileError(Exception):
    """خطأ توقف الترجمة."""


@dataclass
class CompileResult:
    success: bool
    bytecode: list = field(default_factory=list)
    functions: dict = field(default_factory=dict)
    findings: list = field(default_factory=list)
    ir: IRModule | None = None
    output: list = field(default_factory=list)


class Lowerer:
    """تحويل AST → IR مع تبسيط الثوابت وبناء تعليمات التحكم."""

    def __init__(self, program: Program, module: IRModule, functions: dict | None = None):
        self.program = program
        self.module = module
        self.labels: dict[str, int] = {}
        # جدول دوال مشترك بين كل الـ lowerers (يدعم استدعاءات متداخلة)
        self.functions: dict[str, tuple] = functions if functions is not None else {}
        self.var_counter = 0

    def _new_var(self, typ: str = "any") -> IRValue:
        self.var_counter += 1
        name = f"v{self.var_counter}"
        return IRValue(name=name, typ=typ)

    def lower(self) -> IRModule:
        self._lower_block(self.program.statements)
        # تحليل الـ labels في تعليمات القفز
        self._resolve_labels()
        return self.module

    def _emit(self, instr: IRInstr):
        self.module.emit(instr)

    def _emit_label(self, label: str):
        self.labels[label] = len(self.module.instrs)
        return label

    def _resolve_labels(self):
        for ins in self.module.instrs:
            if ins.kind in ("jump", "jump_if_false") and ins.args:
                target = ins.args[0]
                if isinstance(target, str) and target in self.labels:
                    ins.args[0] = self.labels[target]

    # -- التحكم -------------------------------------------------------------------
    def _lower_block(self, statements):
        for stmt in statements:
            if stmt is None:
                continue
            self._lower_stmt(stmt)

    def _lower_stmt(self, stmt):
        if isinstance(stmt, VarDecl):
            self._lower_var_decl(stmt)
        elif isinstance(stmt, Assignment):
            self._lower_assignment(stmt)
        elif isinstance(stmt, FunctionDecl):
            self._lower_function(stmt)
        elif isinstance(stmt, ClassDecl):
            pass  # يُسجّل في المحرك، ولا يؤثر على الترجمة في النسخة 0.1
        elif isinstance(stmt, AssertStmt):
            result = self._lower_expr(stmt.condition)
            self._emit(IRInstr(kind="assert", args=[result.name], line=stmt.line))
        elif isinstance(stmt, ConstraintStmt):
            pass  # يتحقق في التحليل الساكن؛ وقت التشغيل يمكن إضافته لاحقاً
        elif isinstance(stmt, PrintStmt):
            val = self._lower_expr(stmt.value)
            self._emit(IRInstr(kind="print", args=[val.name], line=stmt.line))
        elif isinstance(stmt, ReturnStmt):
            if stmt.value:
                val = self._lower_expr(stmt.value)
                self._emit(IRInstr(kind="return", args=[val.name], line=stmt.line))
            else:
                self._emit(IRInstr(kind="return", args=[], line=stmt.line))
        elif isinstance(stmt, IfStmt):
            self._lower_if(stmt)
        elif isinstance(stmt, WhileStmt):
            self._lower_while(stmt)
        elif isinstance(stmt, ForStmt):
            self._lower_for(stmt)
        elif isinstance(stmt, Expr):
            val = self._lower_expr(stmt)
            if val is not None:
                self._emit(IRInstr(kind="pop", args=[val.name], result=val, line=stmt.line))

    def _lower_var_decl(self, stmt: VarDecl):
        # إعلان نوع فقط — لا يصدر تعليمات (يُعالج في التحليل الساكن)
        if stmt.value is None:
            return
        val = self._lower_expr(stmt.value)
        self._emit(IRInstr(kind="store_var", args=[stmt.name, val.name], result=val, line=stmt.line))

    def _lower_assignment(self, stmt: Assignment):
        val = self._lower_expr(stmt.value)
        self._emit(IRInstr(kind="store_var", args=[stmt.name, val.name], result=val, line=stmt.line))

    def _lower_if(self, stmt: IfStmt):
        cond = self._lower_expr(stmt.condition)
        c = self.var_counter
        l_else = f"L_else_{c}"
        l_end = f"L_end_{c}"
        self.var_counter = c + 2
        self._emit(IRInstr(kind="jump_if_false", args=[l_else, cond.name], result=cond, line=stmt.line))
        self._lower_block(stmt.body)
        self._emit(IRInstr(kind="jump", args=[l_end], line=stmt.line))
        self._emit_label(l_else)
        self._lower_block(stmt.else_body)
        self._emit_label(l_end)

    def _lower_while(self, stmt: WhileStmt):
        c = self.var_counter
        l_start = f"L_ws_{c}"
        l_end = f"L_we_{c}"
        self.var_counter = c + 2
        self._emit_label(l_start)
        cond = self._lower_expr(stmt.condition)
        self._emit(IRInstr(kind="jump_if_false", args=[l_end, cond.name], result=cond, line=stmt.line))
        self._lower_block(stmt.body)
        self._emit(IRInstr(kind="jump", args=[l_start], line=stmt.line))
        self._emit_label(l_end)

    def _lower_for(self, stmt: ForStmt):
        # تهيئة المتغير
        start_val = self._lower_expr(stmt.start)
        self._emit(IRInstr(kind="store_var", args=[stmt.var], result=start_val, line=stmt.line))
        c = self.var_counter
        l_cond = f"L_fc_{c}"
        l_end = f"L_fe_{c}"
        self.var_counter = c + 2
        self._emit_label(l_cond)
        # مقارنة: var <= end — يدفع المتغير أولاً ثم النهاية حتى يحسب الـ VM var ≤ end
        var_val = self._new_var("int")
        self._emit(IRInstr(kind="load_var", args=[stmt.var], result=var_val, line=stmt.line))
        end_val = self._lower_expr(stmt.end)
        cond = self._new_var("bool")
        self._emit(IRInstr(kind="cmp", args=["≤"], args_right=[var_val.name, end_val.name],
                          result=cond, line=stmt.line))
        self._emit(IRInstr(kind="jump_if_false", args=[l_end, cond.name], result=cond, line=stmt.line))
        self._lower_block(stmt.body)
        # تزايد المتغير بمقدار 1
        inc = self._new_var("int")
        self._emit(IRInstr(kind="load_const", args=[Rational(1)], result=inc, line=stmt.line))
        cur = self._new_var("int")
        self._emit(IRInstr(kind="load_var", args=[stmt.var], result=cur, line=stmt.line))
        summed = self._new_var("int")
        self._emit(IRInstr(kind="binop", args=["+"], args_right=[cur.name, inc.name],
                          result=summed, line=stmt.line))
        self._emit(IRInstr(kind="store_var", args=[stmt.var, summed.name], result=summed, line=stmt.line))
        self._emit(IRInstr(kind="jump", args=[l_cond], line=stmt.line))
        self._emit_label(l_end)

    def _lower_function(self, stmt: FunctionDecl):
        sub_module = IRModule(name=stmt.name)
        lowerer = Lowerer(self.program, sub_module, functions=self.functions)
        last_expr_value = None
        has_return = False
        body_stmts = [s for s in stmt.body if s is not None]
        for s in stmt.body:
            if s is None:
                continue
            if isinstance(s, ReturnStmt):
                has_return = True
                if s.value:
                    last_expr_value = lowerer._lower_expr(s.value)
                    lowerer._emit(IRInstr(kind="return", args=[last_expr_value.name], line=s.line))
                else:
                    lowerer._emit(IRInstr(kind="return", args=[], line=s.line))
            elif isinstance(s, Expr):
                is_last = (s is body_stmts[-1] if body_stmts else False)
                last_expr_value = lowerer._lower_expr(s)
                if not (not has_return and is_last):
                    if last_expr_value is not None:
                        lowerer._emit(IRInstr(kind="pop", args=[last_expr_value.name], result=last_expr_value, line=s.line))
            else:
                lowerer._lower_stmt(s)
        # إذا لم يحتوِ الجسم على استدعاء صريح، نُرجع قيمة التعبير الأخير
        if not has_return:
            if last_expr_value is not None:
                lowerer._emit(IRInstr(kind="return", args=[], line=stmt.line))
            else:
                lowerer._emit(IRInstr(kind="return", args=[], line=stmt.line))
        lowerer._resolve_labels()
        self.functions[stmt.name] = (list(stmt.params), sub_module.instrs)

    # -- التعبيرات --------------------------------------------------------------
    def _lower_expr(self, expr: Expr) -> IRValue:
        if isinstance(expr, NumLiteral):
            return self._lower_number(expr)
        if isinstance(expr, StrLiteral):
            result = self._new_var("str")
            self._emit(IRInstr(kind="load_const", args=[expr.value], result=result, line=expr.line))
            return result
        if isinstance(expr, BoolLiteral):
            result = self._new_var("bool")
            self._emit(IRInstr(kind="load_const", args=[expr.value], result=result, line=expr.line))
            return result
        if isinstance(expr, Identifier):
            result = self._new_var("any")
            self._emit(IRInstr(kind="load_var", args=[expr.name], result=result, line=expr.line))
            return result
        if isinstance(expr, UnaryOp):
            return self._lower_unary(expr)
        if isinstance(expr, BinaryOp):
            return self._lower_binary(expr)
        if isinstance(expr, (FuncCall,)):
            return self._lower_call(expr)
        raise CompileError(f"تعبير غير مدعوم في التحويل: {type(expr).__name__}")

    def _lower_number(self, expr: NumLiteral) -> IRValue:
        try:
            if "." in expr.value or "e" in expr.value.lower():
                from .mathcore.exact import DecimalExact
                value = DecimalExact(expr.value)
                typ = "decimal"
            else:
                value = BigInt(int(expr.value))
                typ = "int"
            result = self._new_var(typ)
            result.const_value = value
            self._emit(IRInstr(kind="load_const", args=[value], result=result, line=expr.line))
            return result
        except (AmplMathError, ValueError):
            result = self._new_var("any")
            result.const_value = None
            self._emit(IRInstr(kind="load_const", args=[expr.value], result=result, line=expr.line))
            return result

    def _lower_unary(self, expr: UnaryOp) -> IRValue:
        operand = self._lower_expr(expr.operand)
        result = self._new_var("any")
        if expr.op == "-":
            self._emit(IRInstr(kind="unaryop", args=["NEG"], result=result, line=expr.line))
        elif expr.op == "لا":
            self._emit(IRInstr(kind="unaryop", args=["NOT"], result=result, line=expr.line))
        else:
            self._emit(IRInstr(kind="binop", args=["+"], args_right=[operand.name, operand.name],
                              result=result, line=expr.line))
        return result

    def _eval_const_ast(self, expr):
        """تقييم تعبير ثابتي على مستوى AST (بدون إصدار تعليمات).

        يُرجع القيمة الدقيقة إذا كان التعبير ثابتياً تماماً، وإلا None.
        """
        if isinstance(expr, NumLiteral):
            try:
                if "." in expr.value or "e" in expr.value.lower():
                    from .mathcore.exact import DecimalExact
                    return DecimalExact(expr.value)
                return BigInt(int(expr.value))
            except (AmplMathError, ValueError):
                return None
        if isinstance(expr, UnaryOp):
            if expr.op == "-":
                inner = self._eval_const_ast(expr.operand)
                return -inner if inner is not None else None
            return None
        if isinstance(expr, BinaryOp):
            if expr.op in ("و", "أو"):
                a = self._eval_const_ast(expr.left)
                b = self._eval_const_ast(expr.right)
                if a is None or b is None:
                    return None
                try:
                    av = bool(to_exact(a))
                    bv = bool(to_exact(b))
                    return (av and bv) if expr.op == "و" else (av or bv)
                except AmplMathError:
                    return None
            if expr.op in ("=", "≠", "<", ">", "≤", "≥"):
                a = self._eval_const_ast(expr.left)
                b = self._eval_const_ast(expr.right)
                if a is None or b is None:
                    return None
                try:
                    av, bv = to_exact(a), to_exact(b)
                    if expr.op == "=":
                        return av == bv
                    if expr.op == "≠":
                        return av != bv
                    if expr.op == "<":
                        return av < bv
                    if expr.op == ">":
                        return av > bv
                    if expr.op == "≤":
                        return av <= bv
                    if expr.op == "≥":
                        return av >= bv
                except AmplMathError:
                    return None
                return None
            # حسابي
            a = self._eval_const_ast(expr.left)
            b = self._eval_const_ast(expr.right)
            if a is None or b is None:
                return None
            try:
                av, bv = to_exact(a), to_exact(b)
                op = self._map_op(expr.op)
                if op == "+":
                    return av + bv
                if op == "-":
                    return av - bv
                if op == "*":
                    return av * bv
                if op == "/":
                    return Rational(av) / Rational(bv)
                if op == "^":
                    return av ** bv
                if op == "%":
                    return av % bv
            except AmplMathError:
                return None
            return None
        return None

    def _lower_binary(self, expr: BinaryOp) -> IRValue:
        op = self._map_op(expr.op)
        result = self._new_var("any")

        # 1) تبسيط الثوابت على مستوى AST أولاً (لا يصدر تعليمات وسيطة)
        folded = self._eval_const_ast(expr)
        if folded is not None:
            result.const_value = folded
            if isinstance(folded, BigInt):
                result.typ = "int"
            elif isinstance(folded, Rational):
                result.typ = "rational"
            elif isinstance(folded, bool):
                result.typ = "bool"
            self._emit(IRInstr(kind="load_const", args=[folded], result=result, line=expr.line))
            return result

        left = self._lower_expr(expr.left)
        right = self._lower_expr(expr.right)

        # 2) العمليات المنطقية
        if expr.op in ("و", "أو"):
            self._emit(IRInstr(kind="binop", args=["and" if expr.op == "و" else "or"],
                              args_right=[left.name, right.name], result=result, line=expr.line))
            result.typ = "bool"
            return result

        # 3) المقارنات
        if expr.op in ("=", "≠", "<", ">", "≤", "≥"):
            self._emit(IRInstr(kind="cmp", args=[op], args_right=[left.name, right.name],
                              result=result, line=expr.line))
            result.typ = "bool"
            return result

        # 4) العمليات الحسابية العامة
        self._emit(IRInstr(kind="binop", args=[op], args_right=[left.name, right.name],
                          result=result, line=expr.line))
        return result

    def _map_op(self, op: str) -> str:
        if op == "×":
            return "*"
        if op == "÷":
            return "/"
        return op

    def _fold_bool(self, val: IRValue) -> bool | None:
        if val.const_value is None:
            return None
        try:
            return bool(to_exact(val.const_value))
        except AmplMathError:
            return None

    def _lower_call(self, expr) -> IRValue:
        # بناء متجه: متجه(v1, v2, ...) — يُصدره كتعليمة خاصة
        if expr.name == "متجه":
            arg_vals = [self._lower_expr(a) for a in expr.args]
            result = self._new_var("vector")
            result.dims = (len(arg_vals),)
            self._emit(IRInstr(kind="make_vector", args=["متجه"],
                               args_right=[v.name for v in arg_vals],
                               result=result, line=expr.line))
            return result
        # بناء مصفوفة ثنائية الأبعاد: مصفوفة(صف1, صف2, ...)
        if expr.name == "مصفوفة":
            arg_vals = [self._lower_expr(a) for a in expr.args]
            result = self._new_var("matrix")
            result.dims = (len(arg_vals),)
            self._emit(IRInstr(kind="make_matrix", args=["مصفوفة"],
                               args_right=[v.name for v in arg_vals],
                               result=result, line=expr.line))
            return result
        arg_vals = [self._lower_expr(a) for a in expr.args]
        result = self._new_var("any")
        self._emit(IRInstr(kind="call", args=[expr.name, result.name],
                           args_right=[v.name for v in arg_vals],
                           result=result, line=expr.line,
                           nargs=len(expr.args)))
        return result


# ---------------------------------------------------------------------------
# الخط الأساسي للمترجم
# ---------------------------------------------------------------------------

def compile_program(source: str, filename: str = "<ملف>", run: bool = False) -> CompileResult:
    """الترجمة الكاملة: نص → bytecode (وتنفيذ إذا طُلب)."""
    # 1. التحليل النحوي
    program = parse(source, filename)

    # 2. التحليل الدلالي والرياضي
    analyzer = MathematicalAnalyzer(filename)
    analyzer.analyze(program)
    findings = analyzer.findings

    # الأخطاء المثبتة تمنع الترجمة
    proven = [f for f in findings if f.severity == SEVERITY_PROVEN]
    if proven:
        return CompileResult(success=False, findings=findings)

    # 3. التحويل إلى IR
    module = IRModule(name=filename)
    lowerer = Lowerer(program, module)
    lowerer.lower()

    # 4. التحسين
    optimizer = Optimizer(module)
    optimizer.optimize()

    # 5. توليد الكود
    bytecode = generate_bytecode(module)

    # تحويل دوال IR إلى bytecode
    functions_bytecode: dict[str, tuple] = {}
    for fname, (params, body_instrs) in lowerer.functions.items():
        sub_module = IRModule(name=fname, instrs=list(body_instrs))
        functions_bytecode[fname] = (params, generate_bytecode(sub_module))

    result = CompileResult(success=True, bytecode=bytecode,
                           functions=functions_bytecode, findings=findings, ir=module)

    # 6. التنفيذ
    if run:
        vm = VirtualMachine()
        vm.load(bytecode, functions_bytecode)
        result.output = vm.run()
    return result


def compile_file(path: str, run: bool = False) -> CompileResult:
    with open(path, "r", encoding="utf-8") as f:
        source = f.read()
    return compile_program(source, filename=path, run=run)
