"""AMPL — واجهة المستخدم البرمجية (CLI).

الأوامر:
- ampl run <ملف>      : ترجمة وتنفيذ البرنامج
- ampl compile <ملف>  : ترجمة إلى bytecode وإظهار IR
- ampl lint <ملف>     : تشغيل محرك اكتشاف الأخطاء الرياضي فقط
- ampl repl            : بيئة تفاعلية (REPL)
- ampl version         : طباعة الإصدار
"""

from __future__ import annotations

import argparse
import sys

from . import __version__
from .analyzer import analyze_program
from .compiler import compile_file, compile_program
from .testrunner import run_tests, summary
from .vm import VirtualMachine
from .parser import parse


def _print_findings(findings, title: str):
    if not findings:
        print(f"✓ {title}: لا توجد مشاكل")
        return
    for f in findings:
        print(f)
        print()


def cmd_run(args):
    result = compile_file(args.file, run=True)
    if not result.success:
        _print_findings(result.findings, "اكتشاف الأخطاء")
        print("✗ الترجمة فشلت بسبب أخطاء مثبتة")
        return 1
    _print_findings(result.findings, "التحليل الرياضي")
    if args.mem:
        vm = VirtualMachine()
        vm.load(result.bytecode, result.functions)
        vm.run()
        print("=== إحصاءات الذاكرة ===")
        print(vm.memory_stats())
    return 0


def cmd_compile(args):
    result = compile_file(args.file)
    if not result.success:
        _print_findings(result.findings, "اكتشاف الأخطاء")
        return 1
    _print_findings(result.findings, "التحليل الرياضي")
    print("=== IR ===")
    print(result.ir)
    print("=== bytecode ===")
    for i, ins in enumerate(result.bytecode):
        print(f"{i:4}: {ins}")
    return 0


def cmd_lint(args):
    with open(args.file, "r", encoding="utf-8") as f:
        source = f.read()
    program = parse(source, args.file)
    findings = analyze_program(program, args.file)
    _print_findings(findings, "التحليل الرياضي")
    proven = [f for f in findings if f.severity == "خطأ مثبت"]
    return 1 if proven else 0


def cmd_mem(args):
    """تنفيذ البرنامج وعرض إحصاءات إدارة الذاكرة."""
    result = compile_file(args.file, run=False)
    if not result.success:
        _print_findings(result.findings, "اكتشاف الأخطاء")
        return 1
    _print_findings(result.findings, "التحليل الرياضي")
    vm = VirtualMachine(gc_enabled=args.gc)
    vm.load(result.bytecode, result.functions)
    vm.run()
    if args.gc:
        collected = vm.collect_garbage()
        print(f"جمع قمامة: حرّك {collected} كائناً")
    print("=== إحصاءات الذاكرة ===")
    print(vm.memory_stats())
    return 0


def cmd_test(args):
    """تشغيل اختبارات AMPL من دليل."""
    results = run_tests(args.directory)
    if not results:
        print(f"✗ لا توجد اختبارات في: {args.directory}")
        return 1
    for r in results:
        print(r)
        print()
    passed, total = summary(results)
    print(f"المجموع: {passed}/{total} اختباراً نجح")
    return 0 if passed == total else 1


def cmd_repl(args):
    from .vm import VirtualMachine

    print(f"بيئة تفاعلية AMPL — الإصدار {__version__}")
    print("اكتب عبارة AMPL واضغط Enter. Ctrl+D للخروج.")
    source_lines: list[str] = []
    prev_vars: dict = {}
    prev_functions: dict = {}
    prev_output_count = 0

    while True:
        try:
            line = input("ampl> ")
        except EOFError:
            break
        if not line.strip():
            continue
        source_lines.append(line)
        full_source = "\n".join(source_lines)
        # تحليل المصدر التراكمي (لتسجيل الدوال والمتغيرات بشكل صحيح)
        result = compile_program(full_source, "<repl>", run=False)
        if not result.success:
            _print_findings(result.findings, "اكتشاف الأخطاء")
            source_lines.pop()  # تجاهل السطر الذي أحدث الخطأ
            continue
        _print_findings(result.findings, "التحليل الرياضي")
        # تنفيذ البرنامج الكامل في VM جديد مع الحفاظ على الحالة السابقة
        vm = VirtualMachine()
        vm.verbose = False  # الـ REPL يطبع النواتج الجديدة فقط
        vm.vars = dict(prev_vars)
        vm.functions = dict(prev_functions)
        try:
            vm.load(result.bytecode, result.functions)
            vm.run()
            # طباعة النواتج الجديدة فقط
            for out in vm.output[prev_output_count:]:
                print(out)
            prev_vars = dict(vm.vars)
            prev_functions = dict(vm.functions)
            prev_output_count = len(vm.output)
        except Exception as e:
            print(f"✗ خطأ وقت التنفيذ: {e}")
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(
        prog="ampl",
        description="AMPL — لغة البرمجة الرياضية العربية",
    )
    parser.add_argument("--version", action="version", version=f"AMPL {__version__}")
    sub = parser.add_subparsers(dest="command")

    p_run = sub.add_parser("run", help="ترجمة وتنفيذ البرنامج")
    p_run.add_argument("file", help="ملف البرنامج .mpl")
    p_run.add_argument("--mem", action="store_true", help="عرض إحصاءات الذاكرة بعد التنفيذ")
    p_run.set_defaults(func=cmd_run)

    p_compile = sub.add_parser("compile", help="ترجمة البرنامج إلى IR و bytecode")
    p_compile.add_argument("file", help="ملف البرنامج .mpl")
    p_compile.set_defaults(func=cmd_compile)

    p_lint = sub.add_parser("lint", help="تشغيل محرك اكتشاف الأخطاء الرياضي")
    p_lint.add_argument("file", help="ملف البرنامج .mpl")
    p_lint.set_defaults(func=cmd_lint)

    p_repl = sub.add_parser("repl", help="بيئة تفاعلية")
    p_repl.set_defaults(func=cmd_repl)

    p_mem = sub.add_parser("mem", help="تنفيذ وعرض إحصاءات إدارة الذاكرة")
    p_mem.add_argument("file", help="ملف البرنامج .mpl")
    p_mem.add_argument("--gc", action="store_true", help="تمكين جامع القمامة الاختياري")
    p_mem.set_defaults(func=cmd_mem)

    p_test = sub.add_parser("test", help="تشغيل اختبارات AMPL")
    p_test.add_argument("directory", help="دليل الاختبارات")
    p_test.set_defaults(func=cmd_test)

    args = parser.parse_args(argv)
    if not getattr(args, "func", None):
        parser.print_help()
        return 0
    return args.func(args)


if __name__ == "__main__":
    sys.exit(main())
