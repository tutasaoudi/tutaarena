# tutaarena

## اللُّغَارِيَاضِيَّات البِنْيَوِيَّة — Structural Linguamathematics

علمٌ مقترح لقياس اللغات كما تُقاس الأنظمة الرياضية: بصمة عددية لكل لغة،
وقوانين لمقايضة الطول بالتمييز، ونظرية في إمكان دالة التحويل بين اللغات وحدودها.

- **الوثيقة التأسيسية:** [`docs/linguamathematics-ar.md`](docs/linguamathematics-ar.md)
- **التجربة العملية 001:** محاذاة متجهية عربي ↔ إنجليزية في [`experiments/`](experiments/)

### ملخص نتيجة التجربة الأولى

مدونة اصطناعية، متجهات PPMI+SVD من الصفر، دالة تحويل Orthogonal Procrustes
تُتعلَّم من 54 زوجًا بذريًا وتُقاس على 51 زوج اختبار محجوبًا بـ CSLS:

| الاتجاه | P@1 | P@5 | Loss = 1−MRR |
|---|---|---|---|
| إنجليزي ← عربي | 55% | 84% | 0.319 |
| عربي ← إنجليزي | 59% | 88% | 0.290 |

التقرير الكامل: [`experiments/results/report.md`](experiments/results/report.md)

### التجربة 002 — ترجمة الجمل

مترجم إطاري (بنية + سياق) مقابل خط أساس متجهي كلمة-بكلمة، والفقد الدلالي
يُقاس بالخانات بعد إعادة تحليل الترجمة:

| الاتجاه | إطاري (Loss) | متجهي (Loss) |
|---|---|---|
| إنجليزي ← عربي | 0.000 | 0.328 |
| عربي ← إنجليزي | 0.000 | 0.356 |

التقرير: [`experiments/results/sentence_report.md`](experiments/results/sentence_report.md)

### تطبيق الويب (Vercel)

واجهة ساكنة في `public/` — مترجم فوري EN↔AR، أقسام العلم، لوحة النتائج،
ومعجم تفاعلي. للنشر على Vercel اجعل جذر المشروع `public`، أو انشر ملفات
`public/` مباشرة. التطوير المحلي:

```bash
python3 -m http.server 8080 --directory public
```

### التشغيل

```bash
python3 -m venv .venv
.venv/bin/pip install numpy
.venv/bin/python experiments/vector_alignment.py
.venv/bin/python experiments/sentence_translation.py   # يصدّر أيضًا public/data.json
.venv/bin/python -m unittest experiments.test_vector_alignment experiments.test_sentence_translation
```
