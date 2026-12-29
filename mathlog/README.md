# Mathlog — نواة Bootstrap

هذه بداية تنفيذ **Mathlog** بلغة Rust داخل حزمة مستقلة وبلا اعتماديات خارجية.
النواة الحالية مفسّر Bootstrap مع Semantic Analysis وType Checker وتوليد MIR
أولي؛ وليست مترجماً Native أو Self-Hosted Compiler مكتملاً.

## التشغيل

```sh
cd packages/mathlog
cargo test
cargo run --bin mlc -- check examples/hello.mlog
cargo run --bin mlc -- mir examples/hello.mlog
cargo run --bin mlc -- run examples/hello.mlog
cargo run --bin mlc -- run examples/factorial.mlog
cargo run --bin mlc -- run examples/arrays.mlog
cargo run --bin mlrepl
```

- `mlc check`: parsing ثم Semantic Analysis ثم Type Checking ثم lowering إلى MIR.
- `mlc mir`: prints the resulting Mathlog IR.
- `mlc run`: executes through the bootstrap interpreter after the same front end.
- الحزمة لا تحتاج إلى crates.io.

> في الصندوق الضيق الحالي، حزمة `rustc-bin` لا تضمّن `rust-lld`؛ إذا ظهر خطأ
> linker، يمكن تشغيل الاختبارات مع:
>
> ```sh
> export CARGO_TARGET_X86_64_UNKNOWN_LINUX_GNU_RUSTFLAGS='-C linker-features=-lld'
> ```

هذا workaround خاص ببيئة البناء، وليس جزءاً من دلالات Mathlog.

## ما هو منفّذ فعلاً

- Lexer مع Source byte spans وتعليقات `//` و`/* */` وتحقق من literals.
- Parser وAST للدوال، `let`/`let mut`، الشروط، `while`، `for`/`foreach`، `return`،
  `break`/`continue`، المصفوفات، إسناد عناصر المصفوفة (`a[i] = v`)،
  `struct`/`enum`/`match` (مع استخراج payload)، الاستدعاءات والفهرسة.
- Semantic Analysis: جمع توقيعات الدوال، كشف التكرار مع موقع التعريف السابق،
  التحقق من سياق `return` و`break` و`continue`، و`always_returns` Conservative
  للدوال التي تصرّح بنوع عائد.
- Type Checker: نطاقات ورموز، أنواع Expressions، Arrays متجانسة، استدعاءات،
  تحويلات محققة، فحص `struct`/`enum`/`match`، وقواعد Numeric promotion ومنع
  الخلط الضمني Integer/Float.
- MIR أولي: Basic Blocks، Operands، Convert، Binary، Call، Array، Index،
  IndexAssign، Struct، Enum، Field، FieldAssign، EnumTest، Branch/Jump/Return،
  وPhi للمحافظة على Short-circuit لـ `&&` و`||`.
- مفسّر مع recursion وقراءة/تعديل المصفوفات و`print` و`print_raw` و`len`،
  ودوال السلاسل (`char_at`, `str_slice`, `str_contains`)، بالإضافة إلى دوال
  رياضية مدمجة (`sin`, `cos`, `tan`, `asin`, `acos`, `atan`, `sqrt`, `abs`,
  `pi`, `floor`, `ceil`, `round`, `format_hm`).
- تحويل النوع الصريح `as` (مثل `n as f64` أو `big as i32`) عبر خط الأنابيب كاملاً.
- استيراد الملفات عبر `use "path/to/file.mlog";` في `load_program` و`mlc` و`mlnative`.
- أول نواة مكتبة قياسية بلغة Mathlog نفسها في `stdlib/core.mlog`.
- خطوات أولية نحو Self-hosting: `examples/mini_lexer.mlog`،
  `examples/mini_parser.mlog`، و`examples/mini_eval.mlog`.
- التحقق من integer overflow، القسمة على صفر، وحدود المصفوفة.
- إعلان `module name;` يُحلَّل ويُخزَّن في `Program.module` (كإعلان اسمي فقط حالياً).
- تدقيق A1 لـ Gram وtrace وdeterminant وrank/nullity وcharacteristic
  polynomial باستخدام حساب صحيح محقّق.

## الأدوات التنفيذية (`src/bin/`)

- `mlc` (`src/bin/mlc.rs`): واجهة سطر الأوامر (`check` / `mir` / `run`).
- `mlrepl` (`src/bin/mlrepl.rs`): REPL تفاعلي يحتفظ بالتعاريف بين الأسطر.
- `mlnative` (`src/bin/mlnative.rs`): Backend تجريبي يحوّل MIR النصي إلى C ثم
  `gcc` (غير مصرّح به كـ `[[bin]]` في `Cargo.toml`).
- `mlwasm` (`src/bin/mlwasm.rs`): نقطة دخول تجريبية لـ WASM (`ml_run`)
  (غير مصرّح بها في `Cargo.toml`).

## الأهداف المتعددة المنصات (backends)

من نفس MIR يُنتج `mlc` أهدافاً تُبنى وتُنفَّذ فعلياً (وليس سقوفاً فقط):

- `c` / `native` — C + gcc.
- `js` — JavaScript على Node ومتصفح (مع `mljs build` ينتج `app.js` و`index.html`).
- `rust` — Rust عبر `rustc`.
- `wasm` — wasm32 (cdylib) مع صفحة HTML يحمل الملف الضمني (لا خادم مطلوب).
- `web` — صفحة HTML واحدة بكود JS مضمّن.
- `csharp` — .NET/C# يُبنى بـ `dotnet build` وينفَّذ على Windows/Linux/macOS
  (والأندرويد لاحقاً عبر .NET MAUI). أمثلة:

  ```
  mlc run examples/hello.mlog --target csharp
  mlc build examples/hello.mlog --target csharp -o build/app --run
  ```

التنفيذ: `CSharpBackend` في `src/mir_backend.rs` + التفاف `mlc` في
`src/bin/mlc.rs`. الاختبارات: `cargo test` يقارن مخرجات C# بلالمفسّر على
النماذج الـ13 (يُتخطى إذا لم يوجد SDK .NET).

## الدلالات الأولية

- Literal العدد الصحيح غير المصرح بنوعه يكون `i32` عندما fits، وإلا `i64`.
- العمليات بين الأنواع الصحيحة ترفع النوع وفق قاعدة محددة، مع checked arithmetic.
- لا يُسمح بخليط Integer/Float في arithmetic أو المقارنات بصورة ضمنية؛ التحويل
  عند TYPE annotations وparameters صريح ومحقق.
- `let` افتراضي immutable، و`let mut` يسمح بالتعيين. التعيين يحافظ على نوع
  Binding ولا يحوّل Integer إلى `f64` بصورة ضمنية.
- `main` يُستدعى تلقائياً إذا كان موجوداً بعد تسجيل الدوال وتنفيذ التصاريح العامة.
- كل AST يحمل Span للربط بأخطاء المصدر؛ REPL يحتفظ بالتعاريف بين الأسطر.
- `Type` مملوك (`Clone`) وليس `Copy` ليصبح قادراً على تمثيل Arrays وGenerics
  المستقبلية؛ جدول `TypeId` Interning يبقى تحسيناً لاحقاً عند حدود MIR.
- التحويل الصريح `x as i32` من `f64` إلى عدد صحيح **يبتر نحو الصفر** ويُخطئ إذا
  خرجت القيمة عن المدى؛ التحويل الضمني يبقى مرفوضاً.
- `sqrt/asin/acos` خارج المجال (NaN) خطأ لغوي (`domain error`) لا قيمة `NaN`
  صامتة؛ `floor/ceil/round` تُرجع `i64` وتُخطئ بدل الإشباع الصامت إذا لم تَسَع
  القيمة؛ `round` نصف‑بعيداً‑عن‑الصفر في كل القوالب.
- `format_hm(m)`: يأخذ `floor(m)` كدقائق صحيحة ثم يُرجعها modulo 1440 (إقليدياً)،
  فـ `format_hm(-0.001)` هي `23:59` في المفسّر وC وJS وRust معاً.
- تعريف دالة باسم builtin (`abs`, `sqrt`, `len`, …) خطأ دلالي؛ العمق الأقصى
  للاستدعاءات المتداخلة 1000 (`maximum call depth exceeded`) بدل انهيار المكدّس.
- `match` يقبل أنماطاً حرفية (`1`, `-1`, `"a"`, `true`) إلى جانب `_` والربط
  والـ enum؛ `true`+`false` يجعلان مطابقة `bool` شاملة. `match` كجملة لا يحتاج `;`.
- `-9223372036854775808` literal صالح (`i64::MIN`)؛ `a[i] += v` و`p.x -= v`
  مدعومان؛ حلقة `for` حتى `i64::MAX` تنتهي دون overflow؛ متغيّر الحلقة يحمل
  النوع الذي يستنتجه مدقّق الأنواع (`i32` لـ `0..10`، و`i64` إن كان أحد الحدّين
  `i64`).

## القوابم (multi-target) — المرحلة 2

مجرى واحد (MIR) وقاعدة إخراج مشتركة في `src/mir_backend.rs` (trait `Backend`)
تنتج الآن قابمين مختبرين:

- `c`: C → gcc → executable (Linux/macOS، وWindows عبر MinGW).
- `js`: JavaScript → Node أو متصفح (يُنتج `app.js` + `index.html`).

```sh
cargo run --bin mlc -- run examples/adhan.mlog --target c
cargo run --bin mlc -- run examples/adhan.mlog --target js
cargo run --bin mlc -- build examples/adhan.mlog --target js -o build/adhan --run
cargo run --bin mljs -- build examples/hello.mlog -o build/hello-web
```

- `mlc run` بلا `--target` يبقى على المفسّر (bootstrap).
- `tests/backends.rs` يُجبر كل مثال في `examples/` على إنتاج الخروج نفسه
  في الثلاثة (مفسّر / C / JS) — أي انحراف في قابم يفشل الاختبار.
- إضافة قابم جديد (Kotlin/Android، C#/Windows، raylib) = تطبيق `Backend`
  فقط: نوع الإخراج، التعليمة، الحالة العامة، phi، والجداول. لا يتغيّر المترجم.

## آلة حاسبة علمية مكتوبة بـ Mathlog (ويب)

`examples/scicalc.mlog` محرّك آلة حاسبة علمية كامل بلغة Mathlog نفسها: محلّل
تنازلي نقي (عائلتا دوال `end_*`/`val_*` بلا حالة مشتركة)، أولويات، `^` و`!`،
دوال علمية (`exp`/`ln`/`pow` بمتسلسلات مكتوبة بالمثال نفسه)، ومتغيرات في بيئة
نصّية كسولة (`x=2+3;y=x*2;`). يُترجَم إلى JavaScript عبر `mljs` ويُقدَّم كصفحة
ويب في `web/scicalc/` (واجهة فقط — كل حساب يمرّ عبر دوال Mathlog المولَّدة).

```sh
cargo run --bin mlc -- run examples/scicalc.mlog      # عرض توضيحي بالمفسّر
bash web/scicalc/build.sh                              # web/scicalc/dist/{app.js,index.html}
```

`vercel.json` يبني الصفحة على Vercel (تثبيت Rust ثم `build.sh`).

## ما لم يُنفّذ بعد

LLVM Backend، Self-hosting الكامل (توجد نماذج أولية فقط في `examples/mini_*.mlog`)،
Ownership/Borrow Checker الكامل، تخزين Struct/Enum/Match في MIR (المفسّر يدعمهما)،
Generics، Async، Macros، FFI، AI/Game runtimes، LSP، Debugger وDWARF ما زالت خارج
هذه البداية. نظام الوحدات متعددة الملفات ما زال بدائياً (`use "path";` يضمّ الملف
نصياً، وإعلان `module name;` يُحلَّل اسمياً فقط). لم يكتمل optimizer ولا lowering
إلى LLVM. تجميع عدة أخطاء في Diagnostic واحد لا يزال لاحقاً.

## A1 reference policy

مصفوفة A1 وGram مضمّنان كقيم ثابتة في `src/a1.rs`. لا يجوز تعديلها دون مرجع
مراجع جديد وبصمة SHA-256. determinant يستخدم modular arithmetic وCRT مع التحقق
من حد Hadamard؛ rank يُستنبط من nonzero determinant وليس مجرد نسخ القيمة.
التدقيق الحالي لا يغني عن اختبارات Kernel/Projector/Lattice/Spectral المستقلة.

## الترخيص والمساهمات

لم يُحسم ترخيص المشروع بعد. لا تُقبل مساهمات خارجية اعتماداً على هذه النواة
قبل إضافة LICENSE وسياسة إصدارات واضحة.
