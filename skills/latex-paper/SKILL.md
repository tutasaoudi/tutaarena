---
name: math-paper-latex
description: كتابة أوراق وبراهين رياضية بصيغة LaTeX داخل المستودع، مع أرقام مولّدة من الكود لا منسوخة يدوياً.
---

# مهارة كتابة الأوراق الرياضية (LaTeX)

## البنية

```latex
\documentclass[11pt]{article}
\usepackage{amsmath,amsthm,amssymb,booktabs}
\newtheorem{theorem}{Theorem}[section]
\newtheorem{lemma}[theorem]{Lemma}
\newtheorem{definition}[theorem]{Definition}
\begin{document}
\title{…}\author{…}\maketitle
\section{Setup}    % الفرضيات والرموز والمجال
\section{Results}  % theorem + proof
\section{Numerics} % جداول مولّدة من الكود
\appendix\section{Reproduction} % الأوامر التي تعيد كل رقم
\end{document}
```

## قواعد صارمة

1. كل جدول أرقام يحمل سطر مصدر: اسم السكربت والأمر الذي يعيد توليده.
2. لا رقم مكتوب يدوياً؛ يُولَّد بـ `python_reference` أو اختبار Kotlin.
3. البرهان: `\begin{proof}` … `\end{proof}` مع ذكر المبرهنة المستخدمة في كل
   خطوة، ووسم ما هو احتمالي (`probabilistic`) صراحةً.
4. الرموز معرّفة في جدول رموز موحّد؛ نفس الترميز في الكود والتعليقات.
5. الأخطاء العددية تُذكر (فرق مركزي $h$، عدد شرائح شبه المنحرف).

## ربط بالمستودع

- `docs/` للمسودات، `python_reference/` لتوليد الجداول،
  `.github/workflows/math-verify.yml` للتحقق الآلي عند كل دفع.
