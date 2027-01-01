"""AMPL Standard Library — الاستضافة الذاتية (Self-Hosting).

جسر يسمح لبرنامج AMPL (مثل مُترجم AMPL المكتوب بلغة AMPL) بتشغيل bytecode
على صمام AMPL مباشرة. هذه الوظيفة هي نقطة الربط الوحيدة بين طبقة AMPL
وبين محرك التنفيذ؛ أما منطق المترجم نفسه فمكتوب كله بلغة AMPL.
"""

from __future__ import annotations

from ..vm import VirtualMachine


def _to_tuple_list(vec):
    """تحويل متجه AMPL (قائمة) إلى قائمة من الأزواج، بما يتوافق مع توقع الـ VM."""
    if vec is None:
        return []
    out = []
    for ins in vec:
        if isinstance(ins, list):
            out.append(tuple(ins))
        else:
            out.append(ins)
    return out


def شغل_bytecode(bytecode, functions=None):
    """تشغيل bytecode على صمام AMPL جديد وإرجاع قائمة المخرجات.

    الوسيط `bytecode`: متجه من تعليمات bytecode، كل تعليمة متجه مثل
    ["LOAD_CONST", القيمة]. الوسيط `functions`: متجه من تعريفات الدوال،
    كل تعريف متجه [الاسم, قائمة_الحجج, bytecode_الدالة]، أو متجه فارغ.

    الإرجاع: قائمة (متجه) من النصوص المخرجة (مثل نتائج عرض).
    """
    bc = _to_tuple_list(bytecode)
    funcs = {}
    if functions is not None:
        for entry in functions:
            if isinstance(entry, list) and len(entry) >= 3:
                name = entry[0]
                params = entry[1] if isinstance(entry[1], list) else []
                fbc = _to_tuple_list(entry[2])
                funcs[name] = (params, fbc)
    vm = VirtualMachine(gc_enabled=False)
    vm.verbose = False
    # سعة كبيرة للإقسام الإقليمي heap: المترجم الذاتي ينشئ أعداداً كبيرة
    # من الأجسام المؤقتة (نصوص وقوائم) أثناء الترجمة.
    vm.memory.get_arena("heap", capacity=1 << 26)
    vm.load(bc, funcs)
    output = vm.run()
    return output
