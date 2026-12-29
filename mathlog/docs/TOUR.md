# جولة تعريفية في Mathlog — الخطوة 1

> وثيقة تعليمية (عربي) تشرح بنية المشروع الحالي كما هو **فعلاً في الكود**،
> وليس كما يصفه README القديم. آخر مراجعة: 2026-12-28.

---

## 1) ما هي Mathlog؟

**Mathlog** لغة برمجة جديدة تُبنى بـ **Rust** وبدون أي اعتماديات خارجية
(`Cargo.toml` فارغ من `[dependencies]`). النواة الحالية هي **مفسّر Bootstrap**:

```
نص المصدر (.mlog)
   │
   ▼
Lexer ──► Parser ──► Semantic ──► Type Checker ──► MIR ──► Interpreter
(رموز)    (AST)      (تحقق بنيوي)  (أنواع)         (IR)     (تنفيذ)
```

أي أننا **لا نترجم إلى Native بعد** — ننفّذ البرنامج مباشرة داخل Rust،
لكن عبر خط أنابيب مترجم حقيقي (ليس `eval` ساذجاً): كل برنامج يمرّ
بالتحليل الدلالي وفحص الأنواع وتوليد MIR قبل التنفيذ.

---

## 2) خريطة الملفات

| الملف | الأسطر | دوره |
|---|---|---|
| `src/span.rs` | 22 | `Span` — موقع كل رمز/عقدة في المصدر (لأخطاء دقيقة) |
| `src/error.rs` | 46 | `MathlogError` — خطأ واحد + موقع اختياري |
| `src/lexer.rs` | 471 | تحويل النص إلى `Token`s + تعليقات `//` و`/* */` |
| `src/ast.rs` | 295 | تعريف الشجرة النحوية: `Stmt`, `Expr`, `Type`, `Pattern` |
| `src/parser.rs` | 856 | بناء AST من الرموز (أولوية العمليات، كتل، دوال...) |
| `src/semantic.rs` | 303 | جمع التوقيعات، كشف التكرار، سياق `return`/`break`، `always_returns` |
| `src/type_checker.rs` | 1157 | النطاقات والأنواع، ترقية الأعداد، منع خلط int/float ضمنياً |
| `src/mir.rs` | 1418 | خفض AST إلى MIR: كتل أساسية، Phi لـ `&&`/`\|\|`، `render()` |
| `src/interpreter.rs` | 1373 | تنفيذ AST مباشرة + دوال مدمجة + حدّ خطوات `MAX_STEPS` |
| `src/value.rs` | 150 | قيم التشغيل `Value` + التحويلات الصريحة المحقّقة |
| `src/a1.rs` | 335 | بيانات مرجعية A1 ثابتة + تدقيق حسابي دقيق (i128) |
| `src/lib.rs` | 303 | الواجهة العامة: `run_source`, `analyze_program`, REPL, تشخيصات |
| `src/bin/mlc.rs` | 65 | واجهة سطر الأوامر: `check` / `mir` / `run` |
| `src/bin/mlrepl.rs` | 38 | REPL تفاعلي يحفظ التعريفات بين الأسطر |
| `src/bin/mlnative.rs` | 487 | Backend تجريبي: MIR (نص) → C → gcc → تنفيذ |
| `src/bin/mlwasm.rs` | 36 | نقطة دخول WASM: `ml_run` بواجهة C ABI |

**إجمالي الاختبارات:** 39 اختباراً (`grep -c '#[test]'` = 39) موزعة على الملفات.

---

## 3) تتبّع مثال كامل: `examples/hello.mlog`

```mathlog
module main;

fn main() -> i32 {
    let x: f64 = 25.5;
    let y: f64 = 10.5;
    print(x * y);
    return 0;
}
```

### المرحلة 1 — Lexer (`src/lexer.rs`)
النص يتحول إلى رموز، كل رمز يحمل `Span` (بداية/نهاية بالبايت):

```
Module, Ident("main"), Semicolon, Fn, Ident("main"), LeftParen, RightParen,
Arrow, Ident("i32"), LeftBrace, Let, Ident("x"), Colon, Ident("f64"),
Equal, Float(25.5), Semicolon, ... Eof
```

قواعد مهمة في الـ Lexer:
- الأعداد الصحيحة تُقرأ كـ `i64`، والعشرية/الأسية كـ `f64` (مع رفض `1e+` وoverflow).
- السلاسل تدعم `\n \r \t \0 \\ \"` فقط — أي escape آخر خطأ.
- `&` وحده خطأ (يجب `&&`)، وكذلك `|` وحده.

### المرحلة 2 — Parser (`src/parser.rs` → `src/ast.rs`)
يبني AST. أهم الأنواع:

- `Stmt`: `Let`, `Expr`, `Function`, `Struct`, `Enum`, `If`, `While`,
  `For` (نطاق `0..5` / `0..=5`)، `Foreach`, `Return`, `Break`, `Continue`
- `Expr`: `Literal`, `Variable`, `Array`, `Unary`, `Binary`, `Call`,
  `Index`, `Assign`, `StructLit`, `Field`, `Match`
- `Type`: `i32`, `i64`, `u8`, `f64`, `bool`, `string`, `Named(...)`

ملاحظة: `module main;` **مُحلَّل فعلاً** (يُخزَّن في `Program.module`)
لكن لا يوجد نظام ملفات/وحدات بعد — هو مجرد إعلان اسمي حالياً.

### المرحلة 3 — Semantic (`src/semantic.rs`)
تحققات لا تحتاج أنواعاً:
- جمع توقيعات الدوال + كشف التكرار (مع موقع التعريف السابق).
- `return` فقط داخل دالة، `break`/`continue` فقط داخل حلقة.
- الدوال ذات نوع عائد يجب أن تُرجع في **كل المسارات** (`always_returns`
  المحافظ: `if` تُحسب فقط إذا رجع الفرعان، والحلقات لا تُحسب أبداً).

### المرحلة 4 — Type Checker (`src/type_checker.rs`)
- نطاقات متداخلة (`scopes`) مع `let` غير قابل للتعديل افتراضياً،
  و`let mut` فقط يسمح بالتعيين. متغير `for`/`foreach` غير قابل للتعديل.
- **لا خلط ضمني** بين صحيح وعشري في الحساب أو المقارنات.
  التحويل يتم فقط عند حدود صريحة (annotation أو وسائط) وبشكل محقّق
  (مثلاً `i64 → i32` يفشل إذا تجاوز النطاق).
- `main` يجب ألا تأخذ وسائط.

### المرحلة 5 — MIR (`src/mir.rs`)
خفض إلى كتل أساسية. لـ `hello.mlog` تقريباً:

```
fn main() -> i32 {
block0:
  let x$: f64 = 25.5;
  let y$: f64 = 10.5;
  %0: f64 = MUL($x, $y);
  call print(%0);
  return 0;
}
```

(`mlc mir examples/hello.mlog` يطبع الشكل الدقيق.)
`&&` و`||` يُخفضان إلى فروع + `Phi` للحفاظ على **Short-circuit**.

### المرحلة 6 — Interpreter (`src/interpreter.rs`)
ينفّذ AST مباشرة (MIR حالياً للفحص/التحليل، والتنفيذ عبر AST):
- حساب محقّق: overflow، قسمة على صفر، حدود المصفوفة → أخطاء.
- حدّ أقصى للخطوات `MAX_STEPS` ضد الحلقات اللانهائية.
- دوال مدمجة: `print`, `print_raw`, `len`, `sin/cos/tan/asin/acos/atan`,
  `sqrt`, `abs`, `pi`, `floor/ceil/round`, `format_hm` (تنسيق ساعة:دقيقة).
- `main` تُستدعى تلقائياً إن وُجدت.

النتيجة المتوقعة لـ hello: `267.75` ثم قيمة عائد `0`.

---

## 4) قواعد اللغة الأساسية (مختصر)

| الموضوع | القاعدة |
|---|---|
| Literal صحيح | `i32` إن اتسع، وإلا `i64` |
| `let` | غير قابل للتعديل افتراضياً؛ `let mut` فقط يُعدَّل |
| التعيين | يحافظ على نوع المتغير؛ لا تحويل ضمني int↔float |
| المصفوفات | متجانسة، فهرسة محقّقة، **إسناد العناصر مدعوم** (`a[1] = 99`) |
| الحلقات | `while`, `for i in 0..5` / `0..=5`, `foreach x in arr` |
| Struct/Enum | **مدعومة**: حقول، `match` مع استخراج payload |
| الدوال | recursion مدعومة، توقيعات تُجمع قبل الفحص (ترتيب حر) |
| الأخطاء | `error: الرسالة` + سطر:عمود + السطر + `^` |

---

## 5) ما يعمل فعلاً — وما لا يعمل (تحقق ستاتيكي)

### ✅ يعمل (مؤكد بقراءة الكود + الاختبارات)
Lexer/Parser/Semantic/TypeChecker/MIR/Interpreter، مصفوفات + إسناد عناصر،
`for`/`foreach`، تعيين مركّب (`+=`...)، struct/enum/match، دوال رياضية،
REPL، `mlc check/mir/run`، أمثلة: hello, factorial, arrays, for_loop,
foreach, first_app (FizzBuzz), capabilities, adhan (حساب مواقيت فلكي).

### ⚠️ تناقضات وجدتها بين README والكود (README قديم — يحتاج تحديث)
1. README يقول "إسناد عناصر المصفوفة غير مدعوم" — **بل مدعوم** (اختبار
   `array_element_assignment_works` في `src/lib.rs`).
2. README يقول "Struct/Enum/Match خارج البداية" — **بل مدعومة**
   (اختبار `structs_and_enums_through_full_pipeline`).
3. README يقول "Modules و`use` غير منفّذين" — `module name;` **مُحلَّل**،
   لكن لا توجد وحدات متعددة الملفات ولا `use` بعد. نصف صحيح.
4. `Cargo.toml` يصرّح بـ `mlc` و`mlrepl` فقط، لكن `mlnative.rs` و`mlwasm.rs`
   موجودان في `src/bin/` ويُبنيان تلقائياً (Cargo autodiscovery).

### ❌ لا يعمل بعد
LLVM/Native كامل (يوجد `mlnative` تجريبي MIR→C→gcc)، Self-hosting،
Ownership/Borrow Checker، `use`/وحدات ملفات، FFI، Async، Macros،
Optimizer، LSP/Debugger، تجميع عدة أخطاء في تقرير واحد.

### ملاحظة بيئة التحقق
هذه الحاوية **لا تحتوي Rust** (`cargo: command not found`، ومصدر تنزيل
Rust محجوب من الشبكة المسموحة)، و`gcc` متوفر لكنه لا يكفي لبناء Rust.
لذلك التحقق هنا **ستاتيكي**: قراءة كل ملف + تتبّع يدوي للأمثلة.
التحقق الكامل يحتاج على جهازك:

```sh
cargo test
cargo run --bin mlc -- run examples/hello.mlog
```

---

## 6) خطة الخطوات التالية (مقترحة)

| الخطوة | المحتوى | المخرج |
|---|---|---|
| **1 (هذه)** | جولة تعريفية + تحقق ستاتيكي | هذه الوثيقة |
| **2** | تحديث README ليعكس الواقع + تشغيل `cargo test` على جهازك وتأكيد 39 اختباراً | README دقيق |
| **3** | ميزة صغيرة كاملة (Lexer→...→تنفيذ): مرشح — `else if` سلسلة؟ موجودة. مرشح جيد: **تعليقات doc** أو **تحسين رسائل الخطأ** أو **`string` methods** | ميزة + اختبارات |
| **4** | stdlib صغيرة بلغة Mathlog نفسها (ملف `.mlog` يُحمَّل كوحدة) | أول مكتبة |
| **5** | Native backend (توسيع `mlnative`) | أداء حقيقي |
| **6** | Self-hosting: كتابة Lexer بلغة Mathlog | الهدف النهائي |

---

*الخطوة التالية المقترحة: **الخطوة 2** — تحديث README + تأكيد الاختبارات على جهازك،
ثم نختار معاً الميزة الصغيرة في الخطوة 3.*
