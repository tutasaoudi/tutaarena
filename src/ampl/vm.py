"""AMPL — Runtime: محرك التنفيذ (Virtual Machine).

محرك تنفيذ خاص بـ AMPL ينفذ bytecode مصدره مترجم AMPL.
يستخدم ذاكرة مرقمة (stack machine) مع قيم دقيقة.
"""

from __future__ import annotations

from .mathcore.exact import AmplMathError, BigInt, Complex, DecimalExact, Rational, to_exact
from .memory import MemoryManager, MemoryError_ampl


class VMError(Exception):
    """خطأ وقت التنفيذ."""


class VirtualMachine:
    """محرك التنفيذ — stack-based bytecode VM."""

    def __init__(self, gc_enabled: bool = False):
        self.stack: list = []
        self.vars: dict[str, object] = {}
        self.functions: dict[str, tuple] = {}  # name -> (params, bytecode)
        self.instrs: list = []
        self.pc = 0
        self.output: list = []
        self.verbose = True  # هل تُطبّق النواتج مباشرةً
        self.memory = MemoryManager(gc_enabled=gc_enabled)
        self._obj_ids: dict[int, int] = {}  # id(obj) -> object_id (للجذور)

    # -- إعداد البرنامج ------------------------------------------------------------
    def load(self, bytecode: list, functions: dict):
        self.instrs = bytecode
        self.functions = functions
        self.pc = 0
        self.stack = []
        self.vars = {}

    # -- التنفيذ -----------------------------------------------------------------
    def run(self, max_steps: int = 10_000_000):
        steps = 0
        while self.pc < len(self.instrs):
            if steps > max_steps:
                raise VMError("تجاوز الحد الأقصى لعدد الخطوات (حلقة لا نهائية محتملة)")
            steps += 1
            instr = self.instrs[self.pc]
            op = instr[0]
            arg = instr[1] if len(instr) > 1 else None
            nargs = instr[2] if len(instr) > 2 else 0
            self.pc += 1
            self._dispatch(op, arg, nargs)
        return self.output

    # -- إدارة الذاكرة ------------------------------------------------------------
    def _track_object(self, obj):
        """تسجيل كائن في مدير الذاكرة وتتبع معرفّه."""
        if isinstance(obj, (list, str)):
            obj_id = self.memory.alloc_object(obj, arena_name="heap")
            self._obj_ids[id(obj)] = obj_id

    def _collect_roots(self) -> set[int]:
        """جمع معرفات الكائنات القابلة للوصول (المكدّس والمتغيرات)."""
        roots = set()
        for obj in self.stack:
            oid = self._obj_ids.get(id(obj))
            if oid is not None:
                roots.add(oid)
        for obj in self.vars.values():
            oid = self._obj_ids.get(id(obj))
            if oid is not None:
                roots.add(oid)
        return roots

    def collect_garbage(self) -> int:
        """تشغيل GC (إذا كان ممكّناً) وجمع الكائنات غير القابلة للوصول."""
        roots = self._collect_roots()
        return self.memory.collect_garbage(roots)

    def memory_stats(self) -> str:
        """إرجاع تقرير إحصاءات الذاكرة."""
        return self.memory.stats_report()

    def append_and_run(self, bytecode: list, functions: dict, max_steps: int = 10_000_000):
        """إضافة bytecode إلى البرنامج الجاري وتنفيذه من الموقع الحالي.

        يُستخدم في REPL للحفاظ على حالة المتغيرات والدوال بين الأسطر.
        """
        self.instrs.extend(bytecode)
        for name, (params, body) in functions.items():
            if name not in self.functions:
                self.functions[name] = (params, body)
        return self.run(max_steps=max_steps)

    def _dispatch(self, op: str, arg, nargs: int = 0):
        if op == "LOAD_CONST":
            if isinstance(arg, str) or isinstance(arg, bool):
                self.stack.append(arg)
            else:
                self.stack.append(to_exact(arg))
        elif op == "LOAD_VAR":
            if arg not in self.vars:
                raise VMError(f"المتغير '{arg}' غير مهيأ عند التنفيذ")
            self.stack.append(self.vars[arg])
        elif op == "STORE_VAR":
            name = arg
            value = self.stack.pop()
            self.vars[name] = value
        elif op == "BINOP":
            a = self.stack.pop()
            b = self.stack.pop()
            result = self._binop(b, a, arg)
            self.stack.append(result)
        elif op == "UNARYOP":
            a = self.stack.pop()
            if arg == "NEG":
                self.stack.append(-to_exact(a))
            elif arg == "NOT":
                self.stack.append(not self._to_bool(a))
        elif op == "CMP":
            a = self.stack.pop()
            b = self.stack.pop()
            self.stack.append(self._cmp(b, a, arg))
        elif op == "JUMP":
            self.pc = arg
        elif op == "JUMP_IF_FALSE":
            cond = self.stack.pop()
            if not self._to_bool(cond):
                self.pc = arg
        elif op == "POP":
            self.stack.pop()
        elif op == "CALL":
            self._call(arg, nargs)
        elif op == "MAKE_VECTOR":
            # يأخذ n من القيم من المكدّس ويبنى منها متجه (قائمة)
            n = arg
            vals = []
            for _ in range(n):
                vals.append(self.stack.pop())
            vals.reverse()
            self._track_object(vals)
            self.stack.append(vals)
        elif op == "MAKE_MATRIX":
            n = arg
            rows = []
            for _ in range(n):
                rows.append(self.stack.pop())
            rows.reverse()
            self._track_object(rows)
            self.stack.append(rows)
        elif op == "PRINT":
            value = self.stack.pop()
            text = self._format(value)
            self.output.append(text)
            if self.verbose:
                print(text)
        elif op == "ASSERT":
            cond = self.stack.pop()
            if not self._to_bool(cond):
                raise VMError(f"التحقق فشل عند التنفيذ: الشرط غير صحيح")
        elif op == "RETURN":
            return
        else:
            raise VMError(f"تعليمة غير معروفة: {op}")

    # -- helpers ---------------------------------------------------------------
    def _binop(self, a, b, op: str):
        # ضمّ النصوص
        if isinstance(a, str) or isinstance(b, str):
            if op == "+":
                return str(a) + str(b)
            raise VMError(f"عملية غير مدعومة على النصوص: {op}")
        a = to_exact(a)
        b = to_exact(b)
        if op == "+":
            return a + b
        if op == "-":
            return a - b
        if op == "*":
            return a * b
        if op == "/":
            if b == 0:
                raise VMError("قسمة على صفر وقت التنفيذ")
            return Rational(a) / Rational(b)
        if op == "^":
            return a ** b
        if op == "%":
            if b == 0:
                raise VMError("باقي القسمة على صفر وقت التنفيذ")
            return a % b
        if op == "and":
            return self._to_bool(b) and self._to_bool(a)
        if op == "or":
            return self._to_bool(b) or self._to_bool(a)
        raise VMError(f"عملية غير مدعومة: {op}")

    def _cmp(self, a, b, op: str) -> bool:
        if isinstance(a, str) or isinstance(b, str):
            sa, sb = str(a), str(b)
            if op == "=":
                return sa == sb
            if op == "≠":
                return sa != sb
            if op == "<":
                return sa < sb
            if op == ">":
                return sa > sb
            if op == "≤":
                return sa <= sb
            if op == "≥":
                return sa >= sb
            return False
        try:
            a = to_exact(a)
            b = to_exact(b)
        except AmplMathError:
            return False
        if op == "=":
            return a == b
        if op == "≠":
            return a != b
        if op == "<":
            return a < b
        if op == ">":
            return a > b
        if op == "≤":
            return a <= b
        if op == "≥":
            return a >= b
        raise VMError(f"مقارنة غير مدعومة: {op}")

    def _to_bool(self, value) -> bool:
        if isinstance(value, bool):
            return value
        if isinstance(value, (int, BigInt, Rational, DecimalExact, Complex)):
            return value != 0
        return bool(value)

    def _format(self, value) -> str:
        if isinstance(value, bool):
            return "صحيح" if value else "خطأ"
        if isinstance(value, DecimalExact):
            return str(value)
        if isinstance(value, list):
            return "[" + ", ".join(self._format(v) for v in value) + "]"
        return str(value)

    def _call(self, name: str, nargs: int = 0):
        # دالة داخلية من المكتبة القياسية
        from .stdlib.builtins import get_builtin
        builtin = get_builtin(name)
        if builtin is not None:
            func, arity, _doc = builtin
            if arity >= 0:
                count = arity
            else:
                # arity -1: عدد الحجج من تعليمات CALL
                count = nargs or len(self.stack)
            args = []
            for _ in range(count):
                args.append(self.stack.pop())
            args.reverse()
            try:
                result = func(*args)
            except Exception as e:
                raise VMError(f"خطأ في الدالة الداخلية '{name}': {e}")
            self.stack.append(result)
            return
        if name not in self.functions:
            raise VMError(f"استدعاء دالة غير معرفة: {name}")
        params_names, body = self.functions[name]
        args = []
        for _ in params_names:
            args.append(self.stack.pop())
        args.reverse()
        # حفظ السياق الأساسي
        saved_vars = self.vars
        saved_instrs = self.instrs
        saved_pc = self.pc
        # سياق الدالة
        self.instrs = body
        self.pc = 0
        self.vars = {}
        for pname, aval in zip(params_names, args):
            self.vars[pname] = aval
        ret_value = None
        has_ret = False
        try:
            steps = 0
            while self.pc < len(body):
                if steps > 1_000_000:
                    raise VMError(f"تجاوز الحد في الدالة {name}")
                steps += 1
                ins = body[self.pc]
                op = ins[0]
                arg = ins[1] if len(ins) > 1 else None
                nargs = ins[2] if len(ins) > 2 else 0
                self.pc += 1
                if op == "RETURN":
                    # القيمة المرجوعة على رأس المكدّس
                    has_ret = True
                    ret_value = self.stack.pop() if self.stack else None
                    break
                self._dispatch(op, arg, nargs)
        finally:
            self.instrs = saved_instrs
            self.pc = saved_pc
            self.vars = saved_vars
        if has_ret:
            self.stack.append(ret_value)
