"""AMPL — محرك التحسين (Optimization Engine).

تقنيات التحسين الرياضي والأداء:
- تبسيط التعبيرات (Constant Folding).
- إزالة الكود الميت.
- إزاحة الثوابت.
- تبسيط العمليات الحسابية.
"""

from __future__ import annotations

from .ir import IRModule, IRInstr, IRValue
from .mathcore.exact import BigInt, Rational, to_exact


class Optimizer:
    def __init__(self, module: IRModule):
        self.module = module
        self.stats = {"constant_folded": 0, "dead_code_removed": 0, "simplified": 0}

    def optimize(self) -> IRModule:
        self._constant_folding()
        self._dead_code_elimination()
        self._simplify_instrs()
        return self.module

    # -- Constant Folding --------------------------------------------------------
    def _constant_folding(self):
        """تقييم الثوابت في وقت الترجمة (يعمل على تعليمات binop بعد التحويل)."""
        for ins in self.module.instrs:
            if ins.result and ins.result.const_value is None and ins.kind == "binop":
                op = ins.args[0] if ins.args else None
                if op is None or len(ins.args_right) != 2:
                    continue
                av = self._const_of(ins.args_right[0])
                bv = self._const_of(ins.args_right[1])
                if av is not None and bv is not None:
                    try:
                        a_ex = to_exact(av)
                        b_ex = to_exact(bv)
                        folded = None
                        if op == "+":
                            folded = a_ex + b_ex
                        elif op == "-":
                            folded = a_ex - b_ex
                        elif op == "*":
                            folded = a_ex * b_ex
                        elif op == "/":
                            folded = Rational(a_ex) / Rational(b_ex)
                        elif op == "^":
                            folded = a_ex ** b_ex
                        elif op == "%":
                            folded = a_ex % b_ex
                        if folded is not None:
                            ins.result.const_value = folded
                            if isinstance(folded, BigInt):
                                ins.result.typ = "int"
                            elif isinstance(folded, Rational):
                                ins.result.typ = "rational"
                            self.stats["constant_folded"] += 1
                    except Exception:
                        pass

    def _const_of(self, name: str):
        for v in self.module.values:
            if v.name == name and v.const_value is not None:
                return v.const_value
        return None

    # -- Dead Code Elimination ---------------------------------------------------
    def _dead_code_elimination(self):
        """إزالة تعليمات التعبير الصامتة (binop/cmp/unaryop) التي نتائجها غير مستعملة.

        التعليمات ذات الأثر الجانبي (store_var، load_const، load_var، jump، print،
        assert، call، return) تبقى دائماً لأنها تؤثر على المكدّس أو التدفق.
        """
        used = set()
        for ins in self.module.instrs:
            for arg in list(ins.args) + list(ins.args_right):
                if isinstance(arg, str):
                    used.add(arg)
        eliminable = {"binop", "cmp", "unaryop"}
        keep = []
        for ins in self.module.instrs:
            if ins.kind in eliminable and ins.result and ins.result.name not in used:
                self.stats["dead_code_removed"] += 1
                continue
            keep.append(ins)
        self.module.instrs = keep

    # -- التبسيط -----------------------------------------------------------------
    def _simplify_instrs(self):
        for ins in self.module.instrs:
            if ins.kind == "assign" and len(ins.args) == 2:
                val_name = ins.args[1]
                target_val = self._find_value(ins.result.name)
                src = self._find_value(val_name)
                if target_val and src and src.const_value is not None:
                    target_val.const_value = src.const_value
                    self.stats["simplified"] += 1

    def _find_value(self, name: str) -> IRValue | None:
        for v in self.module.values:
            if v.name == name:
                return v
        return None
