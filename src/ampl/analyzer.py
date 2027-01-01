"""AMPL — محرك اكتشاف الأخطاء الرياضي (Mathematical Error Detection Engine).

يقوم بالتحليل الدلالي والرياضي الساكن للبرنامج:
- ربط الأسماء، فحص التكرار.
- تحليل الأنواع والأبعاد.
- التأويل المجرّد (فترات زمنية).
- اكتشاف الأخطاء الرياضية والمنطقية.
- تحليل القيود والمُثبّتات.
- إخراج نتائج مصنّفة بدرجات اليقين الخمس.
"""

from __future__ import annotations

from dataclasses import dataclass, field

from .ast import (
    Assignment, AssertStmt, BinaryOp, BoolLiteral, ClassDecl, ConstraintStmt,
    Expr, ForStmt, FuncCall, FunctionDecl, Identifier, IfStmt, NumLiteral,
    PrintStmt, Program, ReturnStmt, StrLiteral, UnaryOp, WhileStmt, VarDecl,
)
from .mathcore.exact import AmplMathError, BigInt, Rational, to_exact
from .mathcore.symbolic import Interval
from .types import (
    AnyType, BoolType, ClassType, ComplexType, DecimalType, FunctionType,
    IntType, MatrixType, RationalType, StrType, Type, TypeError_ampl,
    VectorType, unify,
)


# ---------------------------------------------------------------------------
# نتائج التحليل
# ---------------------------------------------------------------------------

SEVERITY_PROVEN = "خطأ مثبت"
SEVERITY_POSSIBLE = "خطأ محتمل"
SEVERITY_WARNING = "تحذير"
SEVERITY_UNPROVABLE = "غير قابل للإثبات"
SEVERITY_VERIFIED = "تم التحقق بنجاح"


@dataclass
class Finding:
    """نتيجة اكتشاف واحدة."""
    severity: str
    kind: str
    message: str
    line: int
    col: int
    cause: str = ""
    equation: str = ""
    example: str = ""
    fix: str = ""
    confidence: str = "عالي"

    def __str__(self) -> str:
        lines = [f"[{self.severity}] {self.kind}: {self.message}"]
        lines.append(f"  الموقع: السطر {self.line}، العمود {self.col}")
        if self.cause:
            lines.append(f"  السبب الرياضي: {self.cause}")
        if self.equation:
            lines.append(f"  المعادلة: {self.equation}")
        if self.example:
            lines.append(f"  مثال الحالة: {self.example}")
        if self.fix:
            lines.append(f"  اقتراح الإصلاح: {self.fix}")
        lines.append(f"  مستوى الثقة: {self.confidence}")
        return "\n".join(lines)


@dataclass
class SymbolInfo:
    name: str
    typ: Type
    value: object = None  # قيمة دقيقة ثابتة أو فترة مجردة
    is_constant: bool = False
    constraints: list = field(default_factory=list)
    line: int = 0
    col: int = 0


def expr_to_str(expr: Expr) -> str:
    """صياغة نصية لتعبير AST (للعرض في نتائج التحليل)."""
    if isinstance(expr, NumLiteral):
        return expr.value
    if isinstance(expr, StrLiteral):
        return f'"{expr.value}"'
    if isinstance(expr, BoolLiteral):
        return "صحيح" if expr.value else "خطأ"
    if isinstance(expr, Identifier):
        return expr.name
    if isinstance(expr, UnaryOp):
        inner = expr_to_str(expr.operand)
        if expr.op == "-":
            return f"-{inner}"
        if expr.op == "لا":
            return f"لا({inner})"
        return inner
    if isinstance(expr, BinaryOp):
        left = expr_to_str(expr.left)
        right = expr_to_str(expr.right)
        if expr.op == "و":
            return f"({left} و {right})"
        if expr.op == "أو":
            return f"({left} أو {right})"
        return f"({left} {expr.op} {right})"
    if isinstance(expr, FuncCall):
        args = ", ".join(expr_to_str(a) for a in expr.args)
        return f"{expr.name}({args})"
    return "?"


# ---------------------------------------------------------------------------
# المحرك
# ---------------------------------------------------------------------------

class MathematicalAnalyzer:
    # متغيرات خارجية يفرضها الـ runtime (مثل `جهاز` للمحاكي،
    # `التطبيق` لتطبيقات سطح المكتب، `الذاكرة` لأنظمة التشغيل) —
    # تُستخدم دون تعريف في البرنامج.
    EXTERNAL_VARS = {"جهاز", "التطبيق", "الذاكرة", "النواة",
                     "المهمة", "المقاطعة"}

    def __init__(self, filename: str = "<ملف>"):
        self.filename = filename
        self.symbols: dict[str, SymbolInfo] = {}
        self.findings: list[Finding] = []
        self.functions: dict[str, FunctionDecl] = {}
        self.classes: dict[str, ClassDecl] = {}
        for name in self.EXTERNAL_VARS:
            self.symbols[name] = SymbolInfo(name=name,
                                            typ=AnyType(), value=None)

    # -- helpers ---------------------------------------------------------------
    def add_finding(self, severity, kind, message, line, col, cause="",
                    equation="", example="", fix="", confidence="عالي"):
        self.findings.append(Finding(severity, kind, message, line, col,
                                     cause=cause, equation=equation,
                                     example=example, fix=fix, confidence=confidence))

    def define(self, name: str, typ: Type, value=None, is_constant=False, line=0, col=0):
        self.symbols[name] = SymbolInfo(name=name, typ=typ, value=value,
                                        is_constant=is_constant, line=line, col=col)

    # -- المرور على البرنامج -----------------------------------------------------
    def analyze(self, program: Program) -> list[Finding]:
        # المسار الأول: جمع كل دوال المستخدم لتدعم الإشارات المتقدمة
        for stmt in program.statements:
            if isinstance(stmt, FunctionDecl):
                self.functions[stmt.name] = stmt
        # المسار الثاني: التحليل الكامل
        for stmt in program.statements:
            if stmt is None:
                continue
            self._analyze_stmt(stmt)
        return self.findings

    def _analyze_stmt(self, stmt):
        if isinstance(stmt, VarDecl):
            self._analyze_var_decl(stmt)
        elif isinstance(stmt, FunctionDecl):
            self._analyze_function(stmt)
        elif isinstance(stmt, ClassDecl):
            self._analyze_class(stmt)
        elif isinstance(stmt, AssertStmt):
            self._analyze_assert(stmt)
        elif isinstance(stmt, ConstraintStmt):
            self._analyze_constraint(stmt)
        elif isinstance(stmt, PrintStmt):
            self._analyze_expr(stmt.value)
        elif isinstance(stmt, ReturnStmt):
            if stmt.value:
                self._analyze_expr(stmt.value)
        elif isinstance(stmt, IfStmt):
            self._analyze_if(stmt)
        elif isinstance(stmt, WhileStmt):
            self._analyze_while(stmt)
        elif isinstance(stmt, ForStmt):
            self._analyze_for(stmt)
        elif isinstance(stmt, Assignment):
            self._analyze_assignment(stmt)
        elif isinstance(stmt, Expr):
            self._analyze_expr(stmt)

    # -- التحليل الدلالي -----------------------------------------------------------
    def _analyze_var_decl(self, stmt: VarDecl):
        # إعلان نوع فقط (بدون قيمة): متغير الاسم: نوع
        if stmt.value is None:
            typ = self._parse_declared_type(stmt.declared_type) if stmt.declared_type else AnyType()
            if typ is None:
                typ = AnyType()
            self.define(stmt.name, typ, value=None,
                        is_constant=stmt.is_constant, line=stmt.line, col=stmt.col)
            return
        info = self._analyze_expr(stmt.value)
        # نوع القيمة
        typ = info.typ if info else AnyType()
        if stmt.declared_type:
            expected = self._parse_declared_type(stmt.declared_type)
            if expected and not unify(typ, expected):
                self.add_finding(
                    SEVERITY_PROVEN, "خطأ نوع",
                    f"القيمة المعينة لـ '{stmt.name}' من النوع {typ} لا تتوافق مع النوع المعلن {expected}",
                    stmt.line, stmt.col,
                    cause=f"{typ} لا يتوافق مع {expected}",
                    equation=f"{stmt.name}: {expected} ≢ {typ}",
                    fix=f"غيّر القيمة أو النوع المعلن لـ '{stmt.name}'",
                )
        self.define(stmt.name, typ, value=info.value if info else None,
                    is_constant=stmt.is_constant, line=stmt.line, col=stmt.col)

    def _parse_declared_type(self, text: str) -> Type | None:
        if text == "صحيح":
            return IntType()
        if text == "كسري":
            return RationalType()
        if text == "عشري":
            return DecimalType()
        if text == "مركب":
            return ComplexType()
        if text == "منطقي":
            return BoolType()
        if text == "نص":
            return StrType()
        if text == "مصفوفة":
            return MatrixType(0, 0)
        if text == "متجه":
            return VectorType(0)
        return None

    def _analyze_assignment(self, stmt: Assignment):
        if stmt.name not in self.symbols:
            self.add_finding(
                SEVERITY_PROVEN, "متغير غير معرف",
                f"المتغير '{stmt.name}' غير معرّف قبل التعيين",
                stmt.line, stmt.col,
                fix=f"أضف 'تعريف {stmt.name} = ...' قبل هذه العبارة",
            )
            return
        info = self._analyze_expr(stmt.value)
        existing = self.symbols[stmt.name]
        if info and not unify(info.typ, existing.typ):
            self.add_finding(
                SEVERITY_PROVEN, "خطأ نوع",
                f"القيمة الجديدة لـ '{stmt.name}' من النوع {info.typ} لا تتوافق مع النوع المسجل {existing.typ}",
                stmt.line, stmt.col,
                cause=f"{info.typ} لا يتوافق مع {existing.typ}",
                equation=f"{stmt.name}: {existing.typ} ≢ {info.typ}",
            )
        self.symbols[stmt.name] = SymbolInfo(
            name=stmt.name, typ=existing.typ, value=info.value if info else None,
            is_constant=False, constraints=existing.constraints, line=stmt.line, col=stmt.col,
        )

    def _analyze_function(self, stmt: FunctionDecl):
        self.functions[stmt.name] = stmt
        # تحليل params و body بمعزل (لا نربطها في الجدول العالمي إلا عند الاستدعاء)
        local = dict(self.symbols)
        for p in stmt.params:
            local[p] = SymbolInfo(name=p, typ=AnyType(), value=None)
        saved = self.symbols
        self.symbols = local
        for s in stmt.body:
            if s is not None:
                self._analyze_stmt(s)
        self.symbols = saved

    def _analyze_class(self, stmt: ClassDecl):
        self.classes[stmt.name] = stmt

    def _analyze_assert(self, stmt: AssertStmt):
        info = self._analyze_expr(stmt.condition)
        if info is None:
            return
        value = info.value
        if value is not None:
            try:
                v = to_exact(value)
                if v == 0 or v is False:
                    self.add_finding(
                        SEVERITY_PROVEN, "تناقض منطقي",
                        "التحقق يفشل: الشرط المبرهن خاطئ رياضياً",
                        stmt.line, stmt.col,
                        cause="القيمة المُحسّنة للشرط لا تساوي 1 (منطقي)",
                        equation=f"{expr_to_str(stmt.condition)} = {v}",
                        example="الشرط يُثبت أنه خطأ في جميع الحالات",
                        fix="صحّح التعبير حتى يكون صالحاً في جميع الحالات",
                    )
                else:
                    self.add_finding(
                        SEVERITY_VERIFIED, "تحقق ناجح",
                        "الشرط مبرهن أنه صحيح رياضياً في وقت الترجمة",
                        stmt.line, stmt.col,
                    )
            except AmplMathError:
                pass
        else:
            self.add_finding(
                SEVERITY_UNPROVABLE, "تحقق غير مبرهن",
                "لا يمكن إثبات صحة الشرط رياضياً وقت الترجمة (سيتم الفحص وقت التشغيل)",
                stmt.line, stmt.col,
                confidence="تحليل مجرّد غير مكتمل",
            )

    def _analyze_constraint(self, stmt: ConstraintStmt):
        info = self._analyze_expr(stmt.condition)
        if stmt.name and stmt.name in self.symbols:
            sym = self.symbols[stmt.name]
            sym.constraints.append((stmt.condition, info))
            # إذا كانت القيمة معروفة، نتحقق من القيد فوراً
            if sym.value is not None and info is not None:
                try:
                    val = to_exact(sym.value)
                    cond = info.value
                    if cond is not None:
                        if isinstance(cond, bool):
                            ok = cond
                        else:
                            ok = self._eval_bool(cond, sym.value)
                        if ok is False:
                            self.add_finding(
                                SEVERITY_PROVEN, "قيد مُنتهك",
                                f"القيمة الحالية لـ '{stmt.name}' تنتهك القيد",
                                stmt.line, stmt.col,
                                cause="القيمة لا تحقق الشرط الرياضي",
                                equation=f"{expr_to_str(stmt.condition)} = {cond}",
                                example=f"{stmt.name} = {sym.value}",
                                fix=f"غيّر قيمة '{stmt.name}' لتفي بالقيد",
                            )
                        elif ok is True:
                            self.add_finding(
                                SEVERITY_VERIFIED, "قيد محقّق",
                                f"القيمة الحالية لـ '{stmt.name}' تحقق القيد ببرهان",
                                stmt.line, stmt.col,
                            )
                except AmplMathError:
                    pass
        elif stmt.name and stmt.name not in self.symbols:
            self.add_finding(
                SEVERITY_WARNING, "قيد على متغير غير معرف",
                f"القيد يشير إلى متغير '{stmt.name}' غير معرّف بعد",
                stmt.line, stmt.col,
                fix=f"عرّف المتغير '{stmt.name}' قبل إضافة القيد",
            )

    def _eval_bool(self, cond, value) -> bool | None:
        """تقييم شرط منطقي ضد قيمة متغير."""
        if isinstance(cond, Interval):
            try:
                v = to_exact(value)
                if cond.lo is not None and not (v >= cond.lo):
                    return False
                if cond.hi is not None and not (v <= cond.hi):
                    return False
                return True
            except AmplMathError:
                return None
        return None

    def _analyze_if(self, stmt: IfStmt):
        self._analyze_expr(stmt.condition)
        for s in stmt.body:
            self._analyze_stmt(s)
        for s in stmt.else_body:
            self._analyze_stmt(s)

    def _analyze_while(self, stmt: WhileStmt):
        cond_info = self._analyze_expr(stmt.condition)
        # تحليل المُثبّتات: هل الشرط يتغير؟ (تقريب)
        for s in stmt.body:
            self._analyze_stmt(s)
        # تحقق بسيط: إذا كان الشرط مبرهناً خاطئاً → تحذير
        if cond_info and cond_info.value is not None:
            try:
                v = to_exact(cond_info.value)
                if v == 0:
                    self.add_finding(
                        SEVERITY_WARNING, "حلقة غير قابلة للتنفيذ",
                        "شرط الحلقة مبرهن أنه خاطئ، لذا لن تنفذ أبداً",
                        stmt.line, stmt.col,
                        equation=f"{expr_to_str(stmt.condition)} = 0",
                        fix="تأكد من أن الشرط يتغير داخل الحلقة",
                    )
            except AmplMathError:
                pass

    def _analyze_for(self, stmt: ForStmt):
        self._analyze_expr(stmt.start)
        self._analyze_expr(stmt.end)
        self.define(stmt.var, IntType(), value=None, line=stmt.line, col=stmt.col)
        for s in stmt.body:
            self._analyze_stmt(s)
        if stmt.var in self.symbols:
            del self.symbols[stmt.var]

    # -- التحليل الرياضي للتعبيرات --------------------------------------------------
    def _analyze_expr(self, expr: Expr) -> SymbolInfo | None:
        """تحليل تعبير ويُرجع معلومات عن قيمته/نوعه/فترته المجرّدة."""
        if expr is None:
            return None
        if isinstance(expr, NumLiteral):
            return self._analyze_number(expr)
        if isinstance(expr, StrLiteral):
            info = SymbolInfo(name="", typ=StrType(), value=expr.value)
            return info
        if isinstance(expr, BoolLiteral):
            return SymbolInfo(name="", typ=BoolType(), value=expr.value)
        if isinstance(expr, Identifier):
            return self._analyze_identifier(expr)
        if isinstance(expr, UnaryOp):
            return self._analyze_unary(expr)
        if isinstance(expr, BinaryOp):
            return self._analyze_binary(expr)
        if isinstance(expr, FuncCall):
            return self._analyze_call(expr)
        return None

    def _analyze_number(self, expr: NumLiteral):
        try:
            if "." in expr.value or "e" in expr.value.lower():
                from .mathcore.exact import DecimalExact
                value = DecimalExact(expr.value)
                return SymbolInfo(name="", typ=DecimalType(), value=value)
            value = BigInt(int(expr.value))
            return SymbolInfo(name="", typ=IntType(), value=value)
        except (AmplMathError, ValueError):
            return SymbolInfo(name="", typ=AnyType(), value=None)

    def _analyze_identifier(self, expr: Identifier):
        if expr.name not in self.symbols:
            self.add_finding(
                SEVERITY_PROVEN, "متغير غير معرف",
                f"المتغير '{expr.name}' غير معرّف",
                expr.line, expr.col,
                fix=f"أضف تعريفاً لـ '{expr.name}' قبل استخدامه",
            )
            return SymbolInfo(name=expr.name, typ=AnyType(), value=None)
        sym = self.symbols[expr.name]
        return SymbolInfo(name=expr.name, typ=sym.typ, value=sym.value)

    def _analyze_unary(self, expr: UnaryOp):
        info = self._analyze_expr(expr.operand)
        if info is None:
            return None
        if expr.op == "لا":
            return SymbolInfo(name="", typ=BoolType(),
                              value=not info.value if isinstance(info.value, bool) else None)
        if expr.op == "-":
            value = None
            if info.value is not None:
                value = -to_exact(info.value)
            return SymbolInfo(name="", typ=info.typ, value=value)
        return SymbolInfo(name="", typ=info.typ, value=info.value)

    def _analyze_binary(self, expr: BinaryOp):
        left = self._analyze_expr(expr.left)
        right = self._analyze_expr(expr.right)
        if left is None or right is None:
            return None

        # العمليات المنطقية
        if expr.op in ("و", "أو"):
            lv = left.value if isinstance(left.value, bool) else None
            rv = right.value if isinstance(right.value, bool) else None
            if lv is None or rv is None:
                # تحليل بسيط: إذا كان أحد الجانبين مبرهناً خاطئاً
                if expr.op == "و" and (lv is False or rv is False):
                    value = False
                elif expr.op == "أو" and (lv is True or rv is True):
                    value = True
                else:
                    value = None
            else:
                value = lv and rv if expr.op == "و" else lv or rv
            return SymbolInfo(name="", typ=BoolType(), value=value)

        # المقارنات
        if expr.op in ("=", "≠", "<", ">", "≤", "≥"):
            value = self._eval_comparison(expr.op, left, right)
            return SymbolInfo(name="", typ=BoolType(), value=value)

        # العمليات الحسابية
        if expr.op in ("+", "-", "×", "÷", "^", "%"):
            return self._analyze_arithmetic(expr, left, right)

        return None

    def _eval_comparison(self, op: str, left: SymbolInfo, right: SymbolInfo) -> bool | None:
        if left.value is not None and right.value is not None:
            try:
                lv = to_exact(left.value)
                rv = to_exact(right.value)
                if op == "=":
                    return lv == rv
                if op == "≠":
                    return lv != rv
                if op == "<":
                    return lv < rv
                if op == ">":
                    return lv > rv
                if op == "≤":
                    return lv <= rv
                if op == "≥":
                    return lv >= rv
            except AmplMathError:
                return None
        return None

    def _analyze_arithmetic(self, expr: BinaryOp, left: SymbolInfo, right: SymbolInfo):
        op = expr.op
        lv, rv = left.value, right.value

        # --- اكتشاف القسمة على صفر ---
        if op == "÷":
            if rv is not None:
                try:
                    rvv = to_exact(rv)
                    if rvv == 0:
                        self.add_finding(
                            SEVERITY_PROVEN, "قسمة على صفر",
                            "المقسوم عليه مبرهن أنه صفر، والقسمة على صفر غير معرفة رياضياً",
                            expr.line, expr.col,
                            cause="المقام = 0 في جميع الحالات الممكنة",
                            equation=f"{left.name or 'البسط'} ÷ {right.name or 'المقام'}، حيث {right.name or 'المقام'} = 0",
                            example=f"إذا كانت {right.name or 'المقام'} = 0، فإن النتيجة غير معرفة",
                            fix="تأكد أن المقام لا يساوي صفراً، أو أضف قيداً يمنع ذلك",
                        )
                    else:
                        self.add_finding(
                            SEVERITY_VERIFIED, "قسمة آمنة",
                            "المقسوم عليه مبرهن أنه غير صفر، والقسمة معرفة رياضياً",
                            expr.line, expr.col,
                        )
                except AmplMathError:
                    pass
            else:
                # غير مبرهن — تحليل فترة المجرّد
                right_interval = self._interval_of(right)
                if right_interval is not None and right_interval.is_zero_possible():
                    self.add_finding(
                        SEVERITY_POSSIBLE, "قسمة على صفر محتملة",
                        "المقسوم عليه قد يكون صفراً، والقسمة على صفر غير معرفة",
                        expr.line, expr.col,
                        cause=f"فترة قيمة المقام {right_interval} قد تحتوي الصفر",
                        equation=f"{right.name or 'المقام'} ∈ {right_interval} ⇒ 0 ∈ {right_interval}",
                        example=f"إذا كانت {right.name or 'المقام'} = 0، تنتج قسمة على صفر",
                        fix="أضف قيداً يمنع صفر المقام، أو تحقق من القيمة وقت التشغيل",
                        confidence="متوسط (التأويل المجرّد غير مكتمل)",
                    )
                elif right_interval is not None:
                    self.add_finding(
                        SEVERITY_VERIFIED, "قسمة آمنة",
                        "فترة المجادة لا تحتوي الصفر، والقسمة معرفة",
                        expr.line, expr.col,
                    )
            # نوع الناتج
            return SymbolInfo(name="", typ=RationalType(), value=None)

        # --- حساب القيمة الدقيقة عند توفرها ---
        if lv is not None and rv is not None:
            try:
                a = to_exact(lv)
                b = to_exact(rv)
                if op == "+":
                    value = a + b
                elif op == "-":
                    value = a - b
                elif op == "×":
                    value = a * b
                elif op == "^":
                    value = a ** b
                elif op == "%":
                    value = a % b
                else:
                    value = None
                if isinstance(value, BigInt):
                    return SymbolInfo(name="", typ=IntType(), value=value)
                if isinstance(value, Rational):
                    return SymbolInfo(name="", typ=RationalType(), value=value)
                return SymbolInfo(name="", typ=AnyType(), value=value)
            except AmplMathError as e:
                self.add_finding(
                    SEVERITY_PROVEN, "عملية غير معرفة",
                    f"العملية غير معرفة رياضياً: {e}",
                    expr.line, expr.col,
                )
                return SymbolInfo(name="", typ=AnyType(), value=None)

        # --- بناء فترة مجرّد من الفترات المتاحة ---
        li = self._interval_of(left)
        ri = self._interval_of(right)
        if li is not None and ri is not None:
            value = self._interval_arithmetic(op, li, ri)
            if value is not None:
                typ = RationalType() if op in ("÷",) else IntType()
                return SymbolInfo(name="", typ=typ, value=value)
        return SymbolInfo(name="", typ=AnyType(), value=None)

    def _interval_of(self, info: SymbolInfo) -> Interval | None:
        if info is None or info.value is None:
            return None
        v = info.value
        if isinstance(v, Interval):
            return v
        try:
            return Interval.point(v)
        except AmplMathError:
            return None

    def _interval_arithmetic(self, op: str, li: Interval, ri: Interval) -> Interval | None:
        if op == "+":
            lo = None if (li.lo is None or ri.lo is None) else li.lo + ri.lo
            hi = None if (li.hi is None or ri.hi is None) else li.hi + ri.hi
            return Interval(lo, hi)
        if op == "-":
            lo = None if (li.lo is None or ri.hi is None) else li.lo - ri.hi
            hi = None if (li.hi is None or ri.lo is None) else li.hi - ri.lo
            return Interval(lo, hi)
        if op == "×":
            # ضرب الفترات (حدود غير سالبة فقط تقريباً، وعموماً نحسب جميع الاحتمالات)
            bounds = []
            for a in (li.lo, li.hi):
                for b in (ri.lo, ri.hi):
                    if a is not None and b is not None:
                        bounds.append(a * b)
            if not bounds:
                return None
            return Interval(min(bounds), max(bounds))
        return None

    def _analyze_call(self, expr: FuncCall):
        if expr.name not in self.functions:
            # دالة مكتبية داخلية (builtin) من المكتبة القياسية
            from .stdlib.builtins import get_builtin
            builtin = get_builtin(expr.name)
            if builtin is not None:
                func, arity, doc = builtin
                if arity >= 0 and len(expr.args) != arity:
                    self.add_finding(
                        SEVERITY_PROVEN, "خطأ في عدد الحجج",
                        f"الدالة الداخلية '{expr.name}' تتطلب {arity} حجة، لكن وُجد {len(expr.args)}",
                        expr.line, expr.col,
                        equation=f"{expr.name}(...) ← {len(expr.args)} حجة (المتوقع {arity})",
                        fix=f"قلل أو زِد الحجج لتصبح {arity}",
                    )
                for a in expr.args:
                    self._analyze_expr(a)
                return SymbolInfo(name="", typ=AnyType(), value=None)
            # أسماء خاصة لبناء المصفوفات
            if expr.name in ("مصفوفة", "متجه", "مصفوفة_أبعاد"):
                args_info = [self._analyze_expr(a) for a in expr.args]
                if expr.name == "متجه":
                    if args_info and args_info[0] and isinstance(args_info[0].value, BigInt):
                        return SymbolInfo(name="", typ=VectorType(args_info[0].value.value), value=None)
                    return SymbolInfo(name="", typ=VectorType(0), value=None)
                return SymbolInfo(name="", typ=MatrixType(0, 0), value=None)
            self.add_finding(
                SEVERITY_PROVEN, "دالة غير معرفة",
                f"الدالة '{expr.name}' غير معرّفة",
                expr.line, expr.col,
                fix=f"عرّف دالة '{expr.name}' أو استخدم دالة داخلية من المكتبة القياسية",
            )
            return SymbolInfo(name="", typ=AnyType(), value=None)
        fn = self.functions[expr.name]
        if len(expr.args) != len(fn.params):
            self.add_finding(
                SEVERITY_PROVEN, "خطأ في عدد الحجج",
                f"الدالة '{expr.name}' تتطلب {len(fn.params)} حجة، لكن وُجد {len(expr.args)}",
                expr.line, expr.col,
                equation=f"{expr.name}({', '.join(fn.params)}) ≠ {expr.name}({len(expr.args)} حجة)",
                fix=f"قلل أو زِد الحجج لتصبح {len(fn.params)}",
            )
        for a in expr.args:
            self._analyze_expr(a)
        return SymbolInfo(name="", typ=AnyType(), value=None)


# ---------------------------------------------------------------------------
# نقطة الدخول
# ---------------------------------------------------------------------------

def analyze_program(program: Program, filename: str = "<ملف>") -> list[Finding]:
    """تشغيل المحرك الرياضي على البرنامج بأكمله."""
    analyzer = MathematicalAnalyzer(filename)
    return analyzer.analyze(program)
