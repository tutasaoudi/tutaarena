# AMPL — لغة البرمجة الرياضية العربية
**Arabic Mathematical Programming Language**

لغة برمجة عربية الأصل، مستقلة، سريعة، قابلة للتحقق الرياضي، عامة الاستخدام.
الرياضيات والمنطق والتحقق من صحة البرامج جزءٌ أساسي من بنيتها الداخلية —
ليست واجهة عربية لفغة موجودة، ولا مترجماً يحوّل الكلمات العربية إلى Python أو C.

## الوثيقة الهندسية

التصميم الكامل (الفلسفة، النحو العربي، المحرك الرياضي، محرك اكتشاف الأخطاء،
نظام الأنواع، معمارية المترجم، إدارة الذاكرة، Runtime، الأداء، الاستقلال،
دعم Android/أنظمة التشغيل/الذكاء الاصطناعي، المكتبة القياسية، خارطة الطريق)
موجود في **[docs/AMPL-design.md](docs/AMPL-design.md)**.

## الحالة الحالية (الإصدار 0.1)

تم تنفيذ المراحل A–G من خارطة الطريق:

| المرحلة | المحتوى | الحالة |
|---|---|---|
| A | فلسفة اللغة ومواصفاتها | ✅ مكتملة (الوثيقة) |
| B | تصميم النحو العربي | ✅ مكتملة |
| C | Lexer، Parser، AST | ✅ مكتملة |
| D | نظام الأنواع والتحليل الدلالي | ✅ مكتملة |
| E | المحرك الرياضي والتحليل الساكن (MEDE) | ✅ مكتملة |
| F | تصميم IR | ✅ مكتملة |
| G | المترجم وتوليد الكود + Runtime | ✅ مكتملة |
| H | إدارة الذاكرة وRuntime (Arena، تعداد مرجعي، GC اختياري، إحصاءات) | ✅ مكتملة |
| I | المكتبة القياسية (رياضيات، نصوص، مصفوفات، خوارزميات، ملفات، وقت، تشفير، أداة اختبارات) | ✅ مكتملة |
| J | مدير الحزم وأدوات التطوير (ampl.toml، تثبيت، نشر، بناء، منسّق، فحص، محلل برمجي، مولد وثائق، LSP) | ✅ مكتملة |
| K | Android وسطح المكتب (APK/AAB، محاكي Android، إطار تطبيقات سطح المكتب، مكتبة واجهات APIs) | ✅ مكتملة |
| L | أنظمة التشغيل (ذاكرة/MMU، مقاطعات، نواة، برامج ثابتة، صور OS، محاكي bare metal) | ✅ مكتملة |
| M | محرك الذكاء الاصطناعي (Tensor، كميات FP16/BF16/INT8/INT4، KV cache، tokenization، sampling، GGUF، محرك تخمين) | ✅ مكتملة |
| N–O | Self-Hosting، الاستقلال والاستقرار | ✅ مكتملة |

## 📦 **تنصيب البرنامج — Release Assets (v0.1.0)**

> **⚠️ ملفت للانتباه:** الأصول الجاهزة للتثبيت متاحة الآن في دليل **[`assets/release/`](assets/release/)**. يمكن تحميلها مباشرة حسب نظام التشغيل:

| الملف | المنصة | الحجم |
|---|---|---|
| **`ampl-linux`** | Linux | ~109 KB |
| **`ampl-android.apk`** | Android | ~1 KB |
| **`ampl-windows.zip`** | Windows | ~366 KB |
| **`ampl-source.tar.gz`** | المصدر (جميع المنصات) | ~329 KB |

### **طريقة التنصيب — Linux**

```bash
# 1. منح صلاحية التنفيذ
chmod +x ampl-linux

# 2. تشغيل برنامج AMPL
./ampl-linux run program.mpl

# أو استخدام الرمز العالمي
sudo cp ampl-linux /usr/local/bin/ampl
ampl run program.mpl
```

### **طريقة التنصيب — Windows**

1. **فك الضغط** عن `ampl-windows.zip`.
2. **فتح الدليل** الناتج (`ampl-0.1.0-windows/`).
3. **تشغيل** `ampl.bat`:
   ```bat
   ampl.bat run program.mpl
   ```
4. **أو تثبيت** كمحزمة Python:
   ```bat
   pip install --break-system-packages .
   ampl run program.mpl
   ```

### **طريقة التنصيب — Android**

1. **نقل** ملف `ampl-android.apk` إلى جهاز Android.
2. **النقر** على الملف لتثبيت التطبيق (قد يتطلب تفعيل "التثبيت من مصادر غير معروفة").
3. **فتح** التطبيق — يُشغل برنامج `main.mpl` المُضمَّن.

### **طريقة التنصيب — من المصدر (جميع المنصات)**

```bash
# 1. فك الضغط
tar -xzf ampl-source.tar.gz
cd ampl-0.1.0

# 2. التثبيت (يتطلب Python 3.10+)
pip install --break-system-packages .

# 3. التشغيل
ampl run program.mpl
```

## بنية المشروع

```
docs/AMPL-design.md      # الوثيقة الهندسية الشاملة
src/ampl/                # المترجم الوبائي (bootstrap)
  lexer.py               # المحلّل اللفظي (عربية + لاتينية + رموز رياضية)
  parser.py              # المحلّل النحوي (نحو عربي أصيل)
  ast.py                 # شجرة النحو المجرّدة
  types.py               # نظام الأنواع (بأبعاد زمنية)
  analyzer.py            # محرك اكتشاف الأخطاء الرياضي (MEDE)
  ir.py                  # التمثيل الوسيط
  optimizer.py           # محرك التحسين (تبسيط، DCE)
  codegen.py             # توليد bytecode
  vm.py                  # Runtime (محرك تنفيذ + إدارة ذاكرة)
  memory.py              # نظام إدارة الذاكرة (Arena، تعداد مرجعي، GC اختياري)
  testrunner.py          # أداة تشغيل اختبارات AMPL
  stdlib/                # المكتبة القياسية
    builtins.py          # سجل الدوال الداخلية (التواقيع والتوثيق)
    math_std.py          # الرياضيات
    text_std.py          # النصوص
    array_std.py         # المصفوفات والمتجهات
    algo_std.py          # الخوارزميات
    fs_std.py            # الملفات
    time_std.py          # الوقت والتاريخ
    crypto_std.py        # التشفير
  packaging.py           # نماذج الحزم: Package، Project، semver، Registry
  packagemanager.py      # مدير الحزم: init، install، publish، build، test
  devtools.py            # أدوات التطوير: منسّق، فحص، محلل برمجي، مولد وثائق، LSP
  desktop.py             # إطار تطبيقات سطح المكتب
  android/               # طبقة Android: manifest، apk، bundle، emulator
  os/                     # طبقة أنظمة التشغيل: memory، interrupts، devices، kernel، build، runner
  ai/                     # محرك الذكاء الاصطناعي: tensor، quantize، attention، tokenizer، sampling، gguf، engine
  compiler.py            # الخط الأساسي للمترجم
  mathcore/              # المحرك الرياضي
    exact.py             # BigInt، Rational، DecimalExact، Complex
    linear.py            # الجبر الخطي (أبعاد زمنية)
    symbolic.py          # الحساب الرمزي والفترات
    calculus.py          # التفاضل والتكامل
  cli.py                 # واجهة المستخدم البرمجية
examples/                # 24 برنامجاً حقيقياً قابلاً للتنفيذ + 10 اختبارات
tests/                   # 320 اختباراً شاملاً
```

## التثبيت والاستخدام

```bash
# بيئة افتراضية (أو استخدم Python 3.10+ مباشرةً)
python3 -m venv .venv
.venv/bin/pip install -e .

# تنفيذ برنامج
ampl run examples/01_hello.mpl

# ترجمة وعرض IR وbytecode
ampl compile examples/03_math.mpl

# تحليل رياضي ساكن (اكتشاف الأخطاء)
ampl lint examples/14_error_detection.mpl

# بيئة تفاعلية
ampl repl

# إدارة الذاكرة
ampl mem examples/18_memory.mpl --gc

# أدوات التطوير (المرحلة J)
ampl format examples/06_functions.mpl   # تنسيق الكود
ampl profile examples/19_stdlib.mpl     # المحلل البرمجي
ampl doc examples/06_functions.mpl      # توليد وثائق Markdown
ampl test examples/tests                # تشغيل اختبارات AMPL

# مدير الحزم (المرحلة J)
ampl init myproject ./myproject         # إنشاء مشروع جديد
ampl install ./myproject                # تثبيت الاعتماديات
ampl build ./myproject                  # البناء إلى bytecode
ampl publish ./myproject                # نشر الحزمة إلى السجل

# تطبيقات Android وسطح المكتب (المرحلة K)
ampl android build ./myproject -o app.apk  # بناء APK
ampl android run app.apk                   # تشغيل على المحاكي
ampl desktop run examples/22_desktop.mpl   # تشغيل تطبيق سطح مكتب

# أنظمة التشغيل (المرحلة L)
ampl os build examples/23_os.mpl -o kernel.osimg   # بناء صورة OS
ampl os run kernel.osimg                            # تشغيل على المحاكي

# الذكاء الاصطناعي (المرحلة M)
ampl ai build examples/24_ai.mpl -o model.gguf      # بناء نموذج
ampl ai run model.gguf --text "مرحبا" --length 5   # توليد نص
```

أو مباشرةً:

```bash
PYTHONPATH=src python3 -m ampl.cli run examples/12_equations.mpl
```

## مثال على الكود

```
تعريف س = 10
تعريف ص = 20
تحقق أن س + ص = 30

دالة مربع(ن) = ن × ن
تعريف ناتج = مربع(5)
عرض ناتج
```

## محرك اكتشاف الأخطاء الرياضي

يكتشف الأخطاء قبل التشغيل ويصنّفها بدرجات يقين واضحة:

- `خطأ مثبت` — برهان رياضي كامل
- `خطأ محتمل` — تحليل يشير إلى خطأ
- `تحذير` — ملاحظة
- `غير قابل للإثبات` — التحليل غير مكتمل
- `تم التحقق بنجاح` — إثبات صحة الخاصية

كل نتيجة تحتوي على: الموقع، نوع الخطأ، السبب الرياضي، المعادلة،
مثال الحالة، اقتراح الإصلاح، ومستوى الثقة.

## الاختبارات

```bash
PYTHONPATH=src .venv/bin/python -m pytest tests/ -q
```

## خطة الانتقال إلى Self-Hosting

1. **الآن**: المترجم مكتوب بـ Python 3 (مكتبة قياسية فقط) كمترجم bootstrap
   لتسريع التطوير (المرحلة 1).
2. إعادة بناء المترجم بـ AMPL (المرحلة 2).
3. المترجم الجديد يبني إصداراً آخر من نفسه (المرحلة 3).
4. Bootstrapping وقابلية إعادة الإنتاج (المرحلة 4).
5. تقليل الاعتماد على الأدوات الخارجية وقت التشغيل (المرحلة 5).
6. أداة بناء مستقلة (المرحلة 6).

الاستقلال المطلوب: النواة (النحو، الأنواع، التحليل الرياضي، المحرك الرياضي)
كلها خاصة بـ AMPL. الاعتماديات الخارجية المتبقية مسجّلة صراحةً في كل إصدار.
