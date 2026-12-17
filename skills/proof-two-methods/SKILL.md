---
name: proof-two-independent-methods
description: لا تُعلن نتيجة رياضية قبل التحقق منها بطريقتين مستقلتين على الأقل (كود المستودع + SymPy/عددي/بنية مختلفة).
---

# مهارة التحقق بطريقتين مستقلتين

## القاعدة

| النتيجة | الطريقة 1 | الطريقة 2 (مستقلة) |
|---|---|---|
| تحليل عدد | Pollard/SQUFOF/QS في `mathengine` | `sympy.factorint` |
| أولية | Miller–Rabin/BPSW/Pocklington | `sympy.isprime` + شهادة |
| ثوابت RSA | اشتقاق من $p,q$ | تحقق $e d \equiv 1$ و $a^\lambda\equiv 1$ |
| $\lambda \Rightarrow p,q$ | تعداد قواسم $\lambda$ | المعادلة التربيعية من $\varphi$ |
| تكامل | شبه منحرف عددي | `sp.integrate` رمزياً |
| مشتقة | فرق مركزي | `sp.diff` |

## شرط الإعلان

- تطابق الطريقتين ⇒ يُعرض الرقم مع وسم «متحقق بطريقتين».
- اختلاف ⇒ **لا يُعرض**؛ يُكتب «غير متحقق» ويُفتح تحقيق.
- طريقة واحدة فقط ⇒ يُعرض مع وسم «طريقة واحدة» صراحةً.

## تطبيق في هذا المستودع

- Kotlin: `mathengine` + اختبارات JUnit.
- Python: `python_reference` (stdlib) + `test_sympy_crosscheck.py` (SymPy).
- الحالات الحدية تُختبر عند $0, 1, -1, 2$ وعند $p=2$ والأعداد الزوجية.
