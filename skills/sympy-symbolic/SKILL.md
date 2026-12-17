---
name: sympy-symbolic-verification
description: حساب رمزي إلزامي عبر SymPy قبل عرض أي نتيجة جبرية أو تفاضلية أو عددية.
---

# مهارة الحساب الرمزي (SymPy)

## القواعد

1. لا تُخرِج نتيجة رمزية بلا تنفيذ SymPy عليها.
2. قارن دائماً **تمثيلين**: المبسَّط والموسَّع (`simplify(expand(x)) == simplify(x)`).
3. للتفاضل والتكامل: `sp.diff`, `sp.integrate`, وتحقّق عكسياً
   (`sp.diff(sp.integrate(f, x), x) - f == 0` بعد `simplify`).
4. لنظرية الأعداد: `sp.factorint`, `sp.isprime`, `sp.totient`, `sp.mod_inverse`,
   `sp.crt`, `sp.primitive_root`, `sp.discrete_log`.
5. للحقول المنتهية: `sp.Poly(f, x, domain=sp.GF(p))`.
6. للجبر الخطي: `sp.Matrix(...).eigenvals()`, `.det()`, `.rref()`,
   وأرقام صحيحة دقيقة (تجنّب Float إلا عند الحاجة).

## قالب تحقق قياسي

```python
import sympy as sp
x = sp.symbols("x")
f = x**3 - 6*x**2 + 11*x - 6
assert sp.factor(f) == (x - 1)*(x - 2)*(x - 3)
assert sorted(sp.solve(f, x)) == [1, 2, 3]
assert sp.diff(sp.integrate(f, x), x).equals(f)
```

## ربطه بالمستودع

- `python_reference/math_reference.py` = الطريقة الأولى (كودنا، stdlib فقط).
- The SymPy layer = الطريقة الثانية؛ التقاطع بينهما هو شرط إعلان النتيجة.
- التشغيل: `python -m pytest python_reference -q`.
