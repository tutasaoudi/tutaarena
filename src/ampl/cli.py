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
import json
import os
import sys

from . import __version__
from .analyzer import analyze_program
from .compiler import compile_file, compile_program
from .testrunner import run_tests, summary
from .vm import VirtualMachine
from .parser import parse
from .packaging import PackageError
from .android import (ManifestError, ApkError, BundleError,
                      EmulatorError)
from .desktop import DesktopError
from .os import OsImageError, RunnerError
from .ai import (TensorError, QuantizeError, AttentionError,
                 TokenizerError, SamplingError, GgufError, EngineError)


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


def cmd_format(args):
    """تنسيق كود AMPL."""
    from .devtools import format_file
    format_file(args.file)
    print(f"✓ تم تنسيق: {args.file}")
    return 0


def cmd_profile(args):
    """تشغيل المحلل البرمجي."""
    from .devtools import Profiler
    with open(args.file, "r", encoding="utf-8") as f:
        source = f.read()
    prof = Profiler().profile_source(source, filename=args.file)
    print(f"إجمالي وقت التنفيذ: {prof.total_time * 1000:.3f} مللي ثانية")
    for row in prof.summary():
        print(f"  {row['name']}: {row['calls']} استدعاء، "
              f"{row['total_time'] * 1000:.3f} مللي ثانية")
    return 0


def cmd_doc(args):
    """توليد وثائق Markdown من ملف AMPL."""
    from .devtools import generate_docs_file
    out = generate_docs_file(args.file, args.output)
    print(f"✓ تم توليد الوثائق: {out}")
    return 0


def cmd_init(args):
    """إنشاء مشروع AMPL جديد."""
    from .packagemanager import PackageManager
    pm = PackageManager()
    project = pm.create_project(args.name, args.path, args.description or "")
    print(f"✓ تم إنشاء مشروع: {project.name} في {args.path}")
    print(f"  الملف الرئيسي: {project.main}")
    print("  استخدم 'ampl install .' لتثبيت الاعتماديات، 'ampl build .' للبناء")
    return 0


def cmd_install(args):
    """تثبيت اعتماديات مشروع."""
    from .packagemanager import PackageManager
    pm = PackageManager()
    installed = pm.install(args.path)
    if not installed:
        print("✓ لا توجد اعتماديات للتثبيت")
        return 0
    for pkg in installed:
        print(f"✓ تم تثبيت {pkg.name} الإصدار {pkg.version}")
    return 0


def cmd_publish(args):
    """نشر حزمة إلى السجل."""
    from .packagemanager import PackageManager
    pm = PackageManager()
    pkg = pm.publish(args.path, args.version)
    print(f"✓ تم نشر الحزمة: {pkg.name} الإصدار {pkg.version}")
    return 0


def cmd_build(args):
    """بناء مشروع: ترجمة الملف الرئيسي إلى bytecode."""
    from .packagemanager import PackageManager
    pm = PackageManager()
    paths = pm.build(args.path)
    for p in paths:
        print(f"✓ تم البناء: {p}")
    return 0


def _android_json_default(obj):
    """تحويل أنواع BigInt/Rational إلى نصوص لـ JSON serialization."""
    try:
        from .mathcore.exact import BigInt, Rational, DecimalExact
        if isinstance(obj, (BigInt, Rational, DecimalExact)):
            return str(obj)
    except ImportError:
        pass
    return str(obj)


def cmd_android_build(args):
    """بناء APK لتطبيق AMPL من مشروع (دليل يحتوي ampl.toml و main.mpl)."""
    from .android import Manifest, Activity, build_apk
    from .packagemanager import PackageManager
    pm = PackageManager()
    project_dir = args.path
    app_bc = os.path.join(project_dir, "build", "project.bc")
    if not os.path.exists(app_bc):
        paths = pm.build(project_dir)
        app_bc = paths[0] if paths else app_bc
    bytecode = json.load(open(app_bc, encoding="utf-8"))
    bc_bytes = json.dumps(bytecode, ensure_ascii=False,
                          default=_android_json_default).encode("utf-8")

    manifest_data = {}
    mt = os.path.join(project_dir, "android_manifest.json")
    if os.path.exists(mt):
        manifest_data = json.load(open(mt, encoding="utf-8"))
    else:
        # افتراضي: مشروع بسيط
        manifest_data = {
            "package": "تطبيق.amplapp",
            "app_name": "تطبيق AMPL",
        }
    manifest = Manifest.from_dict(manifest_data)
    result = build_apk(manifest, bc_bytes,
                       output_path=args.output,
                       abi=args.abi)
    print(f"✓ تم بناء APK: {result.path}")
    print(f"  الحجم: {result.size_bytes} بايت")
    print(f"  المحتويات: {'، '.join(result.entries)}")
    print(f"  التدقيق SHA-256: {result.checksum[:16]}…")
    return 0


def cmd_android_run(args):
    """تثبيت وتشغيل APK على المحاكي المحلي."""
    from .android import AndroidEmulator
    emulator = AndroidEmulator()
    result = emulator.run(args.apk)
    print(f"✓ تم تثبيت وتشغيل التطبيق: {args.apk}")
    print(f"  النواتج: {result['output']}")
    print(f"  عناصر واجهة النشاط: {result['views']}")
    print(f"  سجل الجهاز: {result['logs']}")
    return 0


def cmd_desktop_run(args):
    """بناء وتشغيل تطبيق سطح مكتب AMPL."""
    from .compiler import compile_file
    from .desktop import DesktopApp
    result = compile_file(args.file, run=False)
    if not result.success:
        _print_findings(result.findings, "اكتشاف الأخطاء")
        return 1
    _print_findings(result.findings, "التحليل الرياضي")
    app = DesktopApp(name=os.path.basename(args.file))
    # تمرير التطبيق إلى VM كمتغير للدوال الداخلية
    from .vm import VirtualMachine
    vm = VirtualMachine()
    vm.verbose = False
    vm.vars["التطبيق"] = app
    vm.load(result.bytecode, result.functions)
    output = vm.run()
    for line in output:
        print(line)
    # التطبيق الفعلي: المتغير المعرّف في البرنامج إن وُجد، وإلا الافتراضي
    final_app = vm.vars.get("التطبيق", app)
    print(f"✓ التطبيق: {final_app.name}")
    print(f"  النوافذ: {len(final_app.windows)}")
    print(f"  الأحداث المسجلة: {final_app.event_count()}")
    for name, win in final_app.windows.items():
        print(f"  نافذة {name}: {len(win.widgets)} عنصر")
    return 0


def cmd_os_build(args):
    """بناء صورة نظام تشغيل (freestanding) من ملف AMPL."""
    from .os import build_os_image
    with open(args.file, encoding="utf-8") as fh:
        source = fh.read()
    image = build_os_image(source, output_path=args.output,
                           name=args.name)
    print(f"✓ تم بناء صورة OS: {image.path}")
    print(f"  الحجم: {image.size_bytes} بايت")
    print(f"  الاسم: {image.header['name']} الإصدار: {image.header['version']}")
    print(f"  نقطة الدخول: 0x{image.entry:x}")
    print(f"  التدقيق SHA-256: {image.checksum[:16]}…")
    return 0


def cmd_os_run(args):
    """تشغيل صورة OS على محاكي bare metal."""
    from .os import BareMetalRunner
    runner = BareMetalRunner()
    result = runner.run_image(args.image)
    print("✓ تم تشغيل صورة OS على المحاكي")
    for line in result.output:
        print(f"  الناتج: {line}")
    print(f"  المهام: {result.tasks}")
    print(f"  الأجهزة: {result.devices}")
    print(f"  إحصاءات النواة: {result.stats}")
    return 0


def cmd_ai_build(args):
    """بناء نموذج ذكاء اصطناعي وحفظه بصيغة GGUF."""
    from .ai import InferenceEngine, ModelConfig, Tokenizer, write_gguf, GgufTensor
    from .stdlib.ai_std import نموذج as إنشاء_نموذج
    with open(args.file, encoding="utf-8") as fh:
        source = fh.read()
    # ترجمة البرنامج للحصول على التكوين
    from .compiler import compile_program
    result = compile_program(source, filename=args.file, run=False)
    if not result.success:
        _print_findings(result.findings, "اكتشاف الأخطاء")
        return 1
    _print_findings(result.findings, "التحليل الرياضي")

    # تكوين افتراضي (يمكن للبرنامج تعديله)
    cfg = ModelConfig(vocab_size=128, d_model=32, n_layers=2, n_heads=2)
    engine = InferenceEngine(config=cfg, tokenizer=Tokenizer(kind="char"))
    engine.initialize_weights()

    tensors = []
    for qt in engine.quantize_weights("fp16"):
        tensors.append(GgufTensor(name=f"w_{len(tensors)}", tensor=qt.tensor))
    size = write_gguf(args.output, {"name": "ampl-ai", "layers": cfg.n_layers},
                      tensors)
    print(f"✓ تم بناء النموذج: {args.output}")
    print(f"  الحجم: {size} بايت")
    print(f"  إحصاءات النموذج: {engine.stats()}")
    return 0


def cmd_ai_run(args):
    """تشغيل نموذج ذكاء اصطناعي وتوليد نص."""
    from .ai import InferenceEngine, ModelConfig, Tokenizer, read_gguf
    import os
    model_path = args.model
    text = args.text or "مرحبا"
    tokenizer = Tokenizer(kind="char")
    cfg = ModelConfig(vocab_size=tokenizer.vocab_size, d_model=32,
                      n_layers=2, n_heads=2)
    engine = InferenceEngine(config=cfg, tokenizer=tokenizer)
    engine.initialize_weights()
    # تحميل الأوزان من GGUF إذا وُجد (بالمحاذاة الصحيحة)
    if os.path.exists(model_path):
        gguf = read_gguf(model_path)
        tensors = gguf.tensors
        idx = 0
        if idx < len(tensors) and engine.embed:
            engine.embed.weight = tensors[idx].tensor
            idx += 1
        if idx < len(tensors) and engine.lm_head:
            engine.lm_head.weight = tensors[idx].tensor
            idx += 1
        layer_names = ("q_proj", "k_proj", "v_proj", "out_proj", "ffn")
        for block in engine.blocks:
            for name in layer_names:
                if idx < len(tensors):
                    layer = getattr(block, name)
                    layer.weight = tensors[idx].tensor
                    idx += 1
    generated = engine.generate_text(text, max_new_tokens=args.length)
    print(f"✓ تم تشغيل النموذج")
    print(f"  المدخل: {text}")
    print(f"  المخرج: {generated}")
    return 0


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

    p_format = sub.add_parser("format", help="تنسيق كود AMPL")
    p_format.add_argument("file", help="ملف البرنامج .mpl")
    p_format.set_defaults(func=cmd_format)

    p_profile = sub.add_parser("profile", help="تشغيل المحلل البرمجي")
    p_profile.add_argument("file", help="ملف البرنامج .mpl")
    p_profile.set_defaults(func=cmd_profile)

    p_doc = sub.add_parser("doc", help="توليد وثائق Markdown")
    p_doc.add_argument("file", help="ملف البرنامج .mpl")
    p_doc.add_argument("-o", "--output", help="مسار ملف الوثائق")
    p_doc.set_defaults(func=cmd_doc)

    p_init = sub.add_parser("init", help="إنشاء مشروع AMPL جديد")
    p_init.add_argument("name", help="اسم المشروع")
    p_init.add_argument("path", nargs="?", default=".", help="دليل المشروع")
    p_init.add_argument("-d", "--description", help="وصف المشروع")
    p_init.set_defaults(func=cmd_init)

    p_install = sub.add_parser("install", help="تثبيت اعتماديات مشروع")
    p_install.add_argument("path", help="دليل المشروع")
    p_install.set_defaults(func=cmd_install)

    p_publish = sub.add_parser("publish", help="نشر حزمة إلى السجل")
    p_publish.add_argument("path", help="دليل الحزمة")
    p_publish.add_argument("--version", help="إصدار الحزمة")
    p_publish.set_defaults(func=cmd_publish)

    p_build = sub.add_parser("build", help="بناء مشروع إلى bytecode")
    p_build.add_argument("path", help="دليل المشروع")
    p_build.set_defaults(func=cmd_build)

    p_android = sub.add_parser("android", help="أدوات تطبيقات Android")
    android_sub = p_android.add_subparsers(dest="android_command")

    p_ab = android_sub.add_parser("build", help="بناء APK لتطبيق AMPL")
    p_ab.add_argument("path", help="دليل مشروع التطبيق")
    p_ab.add_argument("-o", "--output", default="app.apk", help="مسار APK")
    p_ab.add_argument("--abi", default="universal", help="ABI مستهدف")
    p_ab.set_defaults(func=cmd_android_build)

    p_ar = android_sub.add_parser("run", help="تثبيت وتشغيل APK على المحاكي")
    p_ar.add_argument("apk", help="مسار ملف APK")
    p_ar.set_defaults(func=cmd_android_run)

    p_desktop = sub.add_parser("desktop", help="أدوات تطبيقات سطح المكتب")
    desktop_sub = p_desktop.add_subparsers(dest="desktop_command")

    p_dr = desktop_sub.add_parser("run", help="بناء وتشغيل تطبيق سطح مكتب")
    p_dr.add_argument("file", help="ملف التطبيق .mpl")
    p_dr.set_defaults(func=cmd_desktop_run)

    p_os = sub.add_parser("os", help="أدوات أنظمة التشغيل")
    os_sub = p_os.add_subparsers(dest="os_command")

    p_ob = os_sub.add_parser("build", help="بناء صورة نظام تشغيل (freestanding)")
    p_ob.add_argument("file", help="ملف البرنامج .mpl")
    p_ob.add_argument("-o", "--output", default="kernel.osimg",
                      help="مسار الصورة")
    p_ob.add_argument("--name", default="nucleus", help="اسم الصورة")
    p_ob.set_defaults(func=cmd_os_build)

    p_or = os_sub.add_parser("run", help="تشغيل صورة OS على المحاكي")
    p_or.add_argument("image", help="مسار صورة OS")
    p_or.set_defaults(func=cmd_os_run)

    p_ai = sub.add_parser("ai", help="أدوات محرك الذكاء الاصطناعي")
    ai_sub = p_ai.add_subparsers(dest="ai_command")

    p_ab = ai_sub.add_parser("build", help="بناء نموذج ذكاء اصطناعي (GGUF)")
    p_ab.add_argument("file", help="ملف برنامج AMPL")
    p_ab.add_argument("-o", "--output", default="model.gguf",
                      help="مسار النموذج")
    p_ab.set_defaults(func=cmd_ai_build)

    p_ar = ai_sub.add_parser("run", help="تشغيل نموذج وتوليد نص")
    p_ar.add_argument("model", help="مسار النموذج GGUF")
    p_ar.add_argument("--text", default="مرحبا", help="النص المدخل")
    p_ar.add_argument("--length", type=int, default=5,
                      help="عدد الـ tokens المولَّدة")
    p_ar.set_defaults(func=cmd_ai_run)

    args = parser.parse_args(argv)
    if not getattr(args, "func", None):
        parser.print_help()
        return 0
    try:
        return args.func(args)
    except PackageError as exc:
        print(f"✗ مدير الحزم: {exc.message}")
        return 1
    except (ManifestError, ApkError, BundleError, EmulatorError,
            DesktopError, OsImageError, RunnerError, TensorError,
            QuantizeError, AttentionError, TokenizerError,
            SamplingError, GgufError, EngineError) as exc:
        print(f"✗ خطأ الذكاء الاصطناعي/النظام: {exc}")
        return 1


if __name__ == "__main__":
    sys.exit(main())
