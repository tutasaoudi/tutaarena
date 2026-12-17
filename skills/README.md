# مهارات الرياضيات في هذا المستودع — Math skills index

كل مجلد يحوي `SKILL.md` واحداً يتبع صيغة المهارات القياسية (front-matter:
`name` / `description`) وصالح للاستخدام مع أي مساعد يقرأ `SKILL.md`
(Claude Code, Gemini CLI, Cursor, Copilot…).

| المهارة | الملف | متى تُستخدم |
|---|---|---|
| الجبر ونظرية الأعداد | [`algebra-number-theory/SKILL.md`](algebra-number-theory/SKILL.md) | براهين، تطابقات، أولية، تحليل عوامل، RSA |
| الجبر (أولي ومجرد) | [`algebra-number-theory/SKILL.md#الجبر`](algebra-number-theory/SKILL.md) | كثيرات حدود، زمر، حلقات، حقول |
| الحساب الرمزي SymPy | [`sympy-symbolic/SKILL.md`](sympy-symbolic/SKILL.md) | تبسيط، تفاضل، تكامل، factorint، CRT |
| التحقق بطريقتين مستقلتين | [`proof-two-methods/SKILL.md`](proof-two-methods/SKILL.md) | قبل إعلان أي نتيجة نهائية |
| كتابة بحث LaTeX | [`latex-paper/SKILL.md`](latex-paper/SKILL.md) | أوراق علمية، براهين منشورة |

## كيف تُثبَّت في مساعدك

```bash
# نسخ المهارة إلى مجلد المهارات المحلي
mkdir -p .claude/skills && cp -r skills/* .claude/skills/

# أو تثبيت مهارات جاهزة من المستودعات العامة
gh skill install K-Dense-AI/scientific-agent-skills sympy --agent gemini
npx skills add k-dense-ai/scientific-agent-skills/sympy
```

## الربط بهذا المستودع

- القواعد الملزِمة هنا موصولة بالتطبيق: كل ثابت يظهر في واجهة Math Master
  يُعاد اشتقاقه في `python_reference/` ويُقارن باختبارات Kotlin.
- `python_reference/tests/test_sympy_crosscheck.py` يشغّل **SymPy** كطريقة
  تحقق مستقلة ثانية (طريقة أولى = الكود الخاص بنا، الثاني = SymPy).
- الحقيقة تُعلن فقط عند تطابق الطريقتين؛ وإلا يُكتب «غير متحقق».
