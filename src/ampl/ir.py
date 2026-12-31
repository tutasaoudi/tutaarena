"""AMPL — التمثيل الوسيط (Intermediate Representation).

IR خاص بـ AMPL، مصمم للتمكين من التحسين الرياضي وتحسين الأداء.
كل قيمة لها نوع وأبعاد وقيود مرتبطة.
"""

from __future__ import annotations

from dataclasses import dataclass, field


# أنواع القيم في IR
IR_TYPES = {
    "int": "عدد صحيح",
    "rational": "عدد كسري",
    "decimal": "عدد عشري",
    "complex": "عدد مركب",
    "bool": "منطقي",
    "str": "نص",
    "matrix": "مصفوفة",
    "vector": "متجه",
    "any": "أى",
}


@dataclass
class IRValue:
    """قيمة في IR: نوع، قيمة أولية، وخصائص رياضية."""
    name: str
    typ: str
    const_value: object = None
    dims: tuple | None = None  # أبعاد (rows, cols) للمصفوفات
    constraints: list = field(default_factory=list)

    def __str__(self) -> str:
        base = f"{self.name}: {IR_TYPES.get(self.typ, self.typ)}"
        if self.dims:
            base += f"[{'×'.join(str(d) for d in self.dims)}]"
        if self.const_value is not None:
            base += f" = {self.const_value}"
        return base


@dataclass
class IRInstr:
    """تعليمة IR واحدة.

    args: الوسائط الأساسية (قيمة، اسم، تعليمة).
    args_right: أسماء القيم المرجعية المستخدمة (للعمليات الحسابية والمقارنات).
    """
    kind: str
    args: list = field(default_factory=list)
    args_right: list = field(default_factory=list)
    result: IRValue | None = None
    line: int = 0
    nargs: int = 0  # عدد الحجج (للاستدعاءات)

    def __str__(self) -> str:
        parts = [str(a) for a in self.args] + [str(a) for a in self.args_right]
        if self.result:
            return f"{self.result} ← {self.kind}({', '.join(parts)})"
        return f"{self.kind}({', '.join(parts)})"


@dataclass
class IRModule:
    """وحدة مترجم كاملة."""
    name: str
    values: list = field(default_factory=list)
    instrs: list = field(default_factory=list)
    functions: dict = field(default_factory=dict)  # name -> list[IRInstr]

    def emit(self, instr: IRInstr) -> IRInstr:
        self.instrs.append(instr)
        if instr.result:
            self.values.append(instr.result)
        return instr

    def __str__(self) -> str:
        lines = [f"مقطع {self.name}:"]
        for ins in self.instrs:
            lines.append("  " + str(ins))
        return "\n".join(lines)
