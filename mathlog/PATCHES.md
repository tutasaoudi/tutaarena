# تصحيحات نسخة Mathlog الداخلية

هذه نسخة داخلية من [drsaoudimo/mathlog](https://github.com/drsaoudimo/mathlog)
(لقطة على `main`) استُخدمت لبناء منطق تطبيق MGZ Guard. هذا الملف يسجّل كل تغيير
عن الأصل، وسببه، وكيف يتحقق.

كل شيء هنا يُتحقّق في CI عبر `cargo test --all-targets` على GitHub Actions
(`.github/workflows/android.yml` → job `mathlog`)، وليس بالمراجعة اليدوية فقط.

---

## 1. `match` على `enum` لم يكن exhaustive فعلاً — **خطأ حقيقي، مُصحّح**

**الملف:** `src/type_checker.rs` (`Expr::Match`).

**السلوك السابق:**

```rust
let total = self.enum_variant_names(enum_name).map(|v| v.len()).unwrap_or(0);
if covered.len() != total {
    return Err(... "is not exhaustive" ...);
}
```

الفحص كان يقارن **عدد الأذرع** بعدد **المتغيّرات**، لا مجموعة المتغيّرات
المغطاة. لذا مرّ هذا البرنامج من مدقّق الأنواع:

```mathlog
enum Color { Red, Green }
fn main() -> i32 {
    let c = Color.Red;
    let n = match c { Color.Red => 1, Color.Red => 2 };   // Green غير مغطّى
    print(n);
    return 0;
}
```

ثم فشل وقت التشغيل بـ `no match arm matched` عند `c == Color.Green` — أي أن
الضمانة التي يقدّمها مدقّق الأنواع كانت غير صحيحة.

**التصحيح:** يُبنى الاسم المؤهَّل `Enum.Variant` لكل متغيّر ويُتحقّق من وجود ذراع
مطابقة له، وتُذكر المتغيّرات الناقصة في رسالة الخطأ:

```rust
let missing: Vec<String> = self.enum_variant_names(enum_name)
    .unwrap_or_default()
    .into_iter()
    .filter(|variant| {
        let qualified = format!("{enum_name}.{variant}");
        !covered.iter().any(|arm| arm == &qualified)
    })
    .collect();
if !missing.is_empty() {
    return Err(MathlogError::at(
        format!("match on enum '{enum_name}' is not exhaustive: missing {}", missing.join(", ")),
        *span,
    ));
}
```

**الاختبار:** `src/lib.rs::tests::audit_17_enum_match_must_cover_every_variant_not_just_every_arm`
يتحقّق من رفض الحالة أعلاه، ومن ذكر `Green` في الرسالة، ومن أن `match` كاملاً
لا يزال يمرّ وينتج `2`.

---

## 2. `apps/mgzip_core.mlog` + `tests/mgzip_core.rs` — إضافة

منطق MGZ النقي (تسمية المدخلات، لاحقة التصادم، صياغة الأحجام، تقييم كلمة السر،
قواعد قبول ترويسة MGZ1، وبحث LZ77 عن أطول تطابق) مكتوب بلغة Mathlog، ويُثبَّت
مخرجاته باختبار Rust. هذا هو الجزء «المبرمَج بـ Mathlog» من التطبيق، ويعمل
بـ `cargo run --bin mlc -- run apps/mgzip_core.mlog`.

---

## 3. فجوات في اللغة واجهت تنفيذ التطبيق (موثّقة، لم تُعدّل)

هذه ليست أخطاء منطقية بل حدود في النواة، سجّلتُها لأنها تمنع كتابة ضغط/تشفير
كامل بلغة Mathlog اليوم:

| الفجوة | الأثر على التطبيق |
|---|---|
| لا معاملات بتّية ولا إزاحة (`&`, `\|`, `^`, `<<`, `>>`) | SHA-256/HMAC/CRC32 غير قابلة للكتابة كما هي؛ الـlexer يرفض `&` و`\|` المفردتين و`^` غير معروفة أصلاً |
| لا مصفوفات قابلة للنمو (لا `push`) | لا يمكن بناء مخزن بايتات ناتج عن الضغط |
| لا يمكن تمرير مصفوفة كوسيط (`Type` بلا `Array`) | خوارزميات الضغط تُكتب داخل `main` فقط |
| لا تحويل عدد→نص مدمج (`print` فقط) | كُتب `int_str` يدوياً داخل `apps/mgzip_core.mlog` |
| لا أهداف أندرويد في الـbackends | الواجهة والـIO والتشفير على مستوى النظام بـ Kotlin، والمنطق النقي بـ Mathlog |

مقترح الترتيب لو أردت إكمال ذلك: (١) معاملات بتّية وإزاحة في الـlexer/AST/MIR
وكل قالب خلفي، (٢) `push`/`reserve` للمصفوفات أو نوع `bytes`، (٣) نوع `Array`
في توقيعات الدوال، ثم (٤) باكند أندرويد (Kotlin/JNI) على غرار `CSharpBackend`
في `src/mir_backend.rs`.

---

## 4. ما لم يُلمس

بقية الشجرة كما هي: الـlexer، الـparser، الـMIR، الـbackends (C/JS/Rust/WASM/
C#)، وحدة `foundation::a1`، والاختبارات الأصلية. `cargo test --all-targets`
يشغّل كل اختبارات المشروع الأصلي + الاختبار المضاف، فتأكّد أن التصحيح لم يكسر
شيئاً من سلوكه الموصوف.
