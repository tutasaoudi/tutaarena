# ماتلوق — خطة المراحل (Self-hosted / تطبيقات و OS / AI)

الحالة الحالية: مفسّر bootstrap (Rust) + قابمان مُختبران (C native عبر gcc و
JS/Node للويب) فوق نفس MIR، مع اختبارات تساوي خرجاتهم للمفسّر على كل الأمثلة
(39 + 3 اختبارات قوابم). غير منفذ بعد: LLVM، self-hosting، borrow checker،
modules/use، FFI، AI، وstruct/enum في MIR (المفسّر فقط).

الهدف: لغة self-hosted تبرمج تطبيقات وأنظمة تشغيل وتشغل نماذج AI — بمراحل،
كل مرحلة متحققة (build + tests + benchmarks) ومُبلَّغ عنها.

## المرحلة 1 — Backend native + أداء (الأساس)
- 1.1 تقييم الأدوات (LLVM أم backend مخصص).
- 1.2 إطار benchmarks (يقيس المفسّر والـnative).
- 1.3 codegen MIR → native (ابدأ بمجموعة صغيرة، وسّع تدريجياً).
- 1.4 تحقق: build + tests + benchmarks (أثبت الأداء).

## المرحلة 2 — دعم الأنظمة (تطبيقات/OS)
- 2.1 modules/use + إسناد عناصر المصفوفة (يفتح مساراً).
- 2.2 ownership/borrow checker (أو manual memory) — كبير.
- 2.3 FFI/syscalls + وقت تشغيل للـOS/bare-metal + stdlib.

## المرحلة 3 — دعم AI
- 3.1 أنواع رقمية/تنسورات (f32/f64/tensors).
- 3.2 ربط GPU/accelerator + ذاكرة فعالة.
- 3.3 أداء (native + opt/JIT) للاستدلال.

## المرحلة 4 — Self-hosting
- 4.1 اكتب المترجم بلغة ماتلوق.
- 4.2 bootstrap (ماتلوق يترجم مترجمه).
- 4.3 تحقق self-host (المترجم المُترجم يعمل).

ملاحظة: كل مرحلة كبيرة؛ نعملها مرحلة مرحلة مع تحقق وبلاغ. الهدف الكلي طويل الأمد.