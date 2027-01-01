"""AMPL — توليد الكود (Code Generator).

يحوّل IR إلى bytecode قابل للتنفيذ على Runtime VM.
التوليد 1:1 مع تعليمات IR، مع دعم التحكم بالتدفق (jumps).
"""

from __future__ import annotations

from .ir import IRModule


class CodeGenerator:
    def __init__(self, module: IRModule):
        self.module = module
        self.bytecode: list = []

    def generate(self) -> list:
        """تحويل IR module إلى bytecode."""
        bytecode = []
        # تعليمات IR مباشرة
        for ins in self.module.instrs:
            if ins.kind == "binop":
                bytecode.append(("BINOP", ins.args[0]))
            elif ins.kind == "unaryop":
                bytecode.append(("UNARYOP", ins.args[0]))
            elif ins.kind == "cmp":
                bytecode.append(("CMP", ins.args[0]))
            elif ins.kind == "jump":
                bytecode.append(("JUMP", ins.args[0]))
            elif ins.kind == "jump_if_false":
                bytecode.append(("JUMP_IF_FALSE", ins.args[0]))
            elif ins.kind == "call":
                bytecode.append(("CALL", ins.args[0],
                                 ins.nargs if ins.nargs else 0))
            elif ins.kind == "make_vector":
                bytecode.append(("MAKE_VECTOR", len(ins.args_right)))
            elif ins.kind == "make_matrix":
                bytecode.append(("MAKE_MATRIX", len(ins.args_right)))
            elif ins.kind == "print":
                bytecode.append(("PRINT",))
            elif ins.kind == "assert":
                bytecode.append(("ASSERT",))
            elif ins.kind == "return":
                bytecode.append(("RETURN",))
            elif ins.kind == "pop":
                bytecode.append(("POP",))
            elif ins.kind == "load_const":
                bytecode.append(("LOAD_CONST", ins.args[0]))
            elif ins.kind == "load_var":
                bytecode.append(("LOAD_VAR", ins.args[0]))
            elif ins.kind == "store_var":
                bytecode.append(("STORE_VAR", ins.args[0]))
            else:
                raise ValueError(f"تعليمة IR غير مدعومة في التوليد: {ins.kind}")
        return bytecode


def generate_bytecode(module: IRModule) -> list:
    """نقطة دخول: توليد bytecode من IR module."""
    return CodeGenerator(module).generate()
