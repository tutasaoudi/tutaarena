#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
تجربة 003: منحنيات التعلم وبصمة المدونتين
=======================================
Structural Linguamathematics — proof of method (Experiment 003)

أسئلة التجربة:
  1. كم يكلّف تعلّم دالة التحويل؟ (حجم القاموس البذري × دقة الترجمة)
  2. كم يكلّف بناء التمثيلات؟ (حجم المدونة × دقة الترجمة)
  3. ما بصمة كل مدونة عدديًا؟ (إنتروبيا، تكرار، طول الكلمة/الجملة)
  4. عدم تناظر الترجمة: هل Loss(A→B) يساوي Loss(B→A)؟ (من التجربة 001)

المخرجات:
  - experiments/results/learning_curves.json
  - experiments/results/learning_curves.md
  - تحديث public/data.json بمفتاح exp003
"""

from __future__ import annotations

import json
import math
import random
import sys
import zlib
from collections import Counter
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import vector_alignment as va  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
RESULTS_DIR = ROOT / "experiments" / "results"
PUBLIC_DIR = ROOT / "public"

CFG = {"dim": 16, "window": 3, "min_count": 3}


def _stopwords(lang: str) -> set[str]:
    return {va.normalize_token(w, lang) for w in va.STOPWORDS[lang]}


def build_centered(corpus: list[list[str]], lang: str):
    emb, _ = va.build_embeddings(corpus, stopwords=_stopwords(lang), **CFG)
    return va.center_embeddings(emb)


# ---------------------------------------------------------------------------
# بصمة المدونة
# ---------------------------------------------------------------------------
def fingerprint(corpus: list[list[str]]) -> dict:
    tokens = [t for sent in corpus for t in sent]
    n_sent = len(corpus)
    n_tok = len(tokens)
    counts = Counter(tokens)
    # إنتروبيا أحادية
    h1 = 0.0
    for c in counts.values():
        p = c / n_tok
        h1 -= p * math.log2(p)
    # إنتروبيا شرطية ثنائية H(X2|X1)
    bigram: Counter[tuple[str, str]] = Counter()
    context: Counter[str] = Counter()
    for sent in corpus:
        for a, b in zip(sent, sent[1:]):
            bigram[(a, b)] += 1
            context[a] += 1
    h_cond = 0.0
    total_pairs = sum(bigram.values())
    for (a, _), c in bigram.items():
        p_ab = c / total_pairs
        p_b_given_a = c / context[a]
        h_cond -= p_ab * math.log2(p_b_given_a)
    text_bytes = " ".join(tokens).encode("utf-8")
    comp_ratio = len(zlib.compress(text_bytes, level=9)) / max(1, len(text_bytes))
    return {
        "sentences": n_sent,
        "tokens": n_tok,
        "types": len(counts),
        "type_token_ratio": len(counts) / n_tok if n_tok else 0.0,
        "avg_word_chars": sum(len(t) for t in tokens) / n_tok if n_tok else 0.0,
        "avg_sentence_tokens": n_tok / n_sent if n_sent else 0.0,
        "unigram_entropy_bits": h1,
        "bigram_conditional_entropy_bits": h_cond,
        # نسبة الانضغاط: كلما صغُرت زاد التكرار/القابلية للتنبؤ في النص
        "zlib_ratio": comp_ratio,
    }


# ---------------------------------------------------------------------------
# منحنى حجم القاموس البذري
# ---------------------------------------------------------------------------
def sample_seed(seed_pairs: list[tuple[str, str]], size: int, rng: random.Random):
    return rng.sample(seed_pairs, min(size, len(seed_pairs)))


def seed_size_curve(emb_en, emb_ar, seed_pairs, test_pairs_ar) -> list[dict]:
    sizes = [2, 4, 8, 16, 24, 32, 48, len(seed_pairs)]
    rows = []
    for size in sizes:
        p1s, mrrs = [], []
        for draw in range(8):
            rng = random.Random(1000 + draw * 17 + size)
            sub = sample_seed(seed_pairs, size, rng)
            W = va.fit_procrustes(np.stack([emb_en[s] for s, _ in sub]),
                                  np.stack([emb_ar[t] for _, t in sub]))
            m = va.evaluate_csls(test_pairs_ar, emb_en, emb_ar, W)
            p1s.append(m["p1"])
            mrrs.append(m["mrr"])
        rows.append({
            "seed_size": size,
            "p1_mean": float(np.mean(p1s)), "p1_std": float(np.std(p1s)),
            "mrr_mean": float(np.mean(mrrs)),
        })
    return rows


# ---------------------------------------------------------------------------
# منحنى حجم المدونة
# ---------------------------------------------------------------------------
def subsample_corpus(corpus: list[list[str]], fraction: float, seed: int) -> list[list[str]]:
    rng = random.Random(seed)
    idx = list(range(len(corpus)))
    rng.shuffle(idx)
    k = max(1, int(len(corpus) * fraction))
    return [corpus[i] for i in idx[:k]]


def corpus_size_curve(corpus_en, corpus_ar, seed_pairs, test_pairs) -> list[dict]:
    rows = []
    for frac in (0.05, 0.10, 0.25, 0.50, 1.0):
        emb_en = build_centered(subsample_corpus(corpus_en, frac, seed=42), "en")
        emb_ar = build_centered(subsample_corpus(corpus_ar, frac, seed=43), "ar")
        sp = [(s, t) for s, t in seed_pairs if s in emb_en and t in emb_ar]
        tp = [(s, t) for s, t in test_pairs if s in emb_en and t in emb_ar]
        if len(sp) < 4 or not tp:
            rows.append({"fraction": frac, "seed_usable": len(sp), "test_usable": len(tp),
                         "p1_en_ar": 0.0, "p1_ar_en": 0.0})
            continue
        W1 = va.fit_procrustes(np.stack([emb_en[s] for s, _ in sp]),
                               np.stack([emb_ar[t] for _, t in sp]))
        W2 = va.fit_procrustes(np.stack([emb_ar[t] for _, t in sp]),
                               np.stack([emb_en[s] for s, _ in sp]))
        m1 = va.evaluate_csls(tp, emb_en, emb_ar, W1)
        m2 = va.evaluate_csls([(t, s) for s, t in tp], emb_ar, emb_en, W2)
        rows.append({
            "fraction": frac, "seed_usable": len(sp), "test_usable": len(tp),
            "p1_en_ar": m1["p1"], "p1_ar_en": m2["p1"],
            "mrr_en_ar": m1["mrr"], "mrr_ar_en": m2["mrr"],
        })
    return rows


# ---------------------------------------------------------------------------
# التجربة
# ---------------------------------------------------------------------------
def run() -> dict:
    corpus_en = va.generate_corpus("en", seed=13, scale=4)
    corpus_ar = va.generate_corpus("ar", seed=29, scale=4)

    emb_en = build_centered(corpus_en, "en")
    emb_ar = build_centered(corpus_ar, "ar")
    seed_pairs, test_pairs = va.split_seed_test()
    seed_pairs = [(s, t) for s, t in seed_pairs if s in emb_en and t in emb_ar]
    test_pairs = [(s, t) for s, t in test_pairs if s in emb_en and t in emb_ar]

    seed_curve = seed_size_curve(emb_en, emb_ar, seed_pairs, test_pairs)
    corpus_curve = corpus_size_curve(corpus_en, corpus_ar, seed_pairs, test_pairs)

    # عدم تناظر الترجمة من التجربة 001
    asym = {}
    p001 = RESULTS_DIR / "alignment_report.json"
    if p001.exists():
        r1 = json.loads(p001.read_text(encoding="utf-8"))
        l12, l21 = r1["loss_en_to_ar"], r1["loss_ar_to_en"]
        asym = {
            "loss_en_ar": l12, "loss_ar_en": l21,
            "index": abs(l12 - l21) / max(l12, l21) if max(l12, l21) > 0 else 0.0,
        }

    report = {
        "experiment": "003-learning-curves-and-fingerprints",
        "fingerprints": {"en": fingerprint(corpus_en), "ar": fingerprint(corpus_ar)},
        "seed_size_curve_en_ar": seed_curve,
        "corpus_size_curve": corpus_curve,
        "translation_asymmetry": asym,
    }
    RESULTS_DIR.mkdir(parents=True, exist_ok=True)
    (RESULTS_DIR / "learning_curves.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    (RESULTS_DIR / "learning_curves.md").write_text(
        render_markdown(report), encoding="utf-8")
    update_app_data(report)
    return report


def update_app_data(report: dict) -> None:
    path = PUBLIC_DIR / "data.json"
    if not path.exists():
        return
    data = json.loads(path.read_text(encoding="utf-8"))
    data["exp003"] = {
        "seed_curve": report["seed_size_curve_en_ar"],
        "corpus_curve": report["corpus_size_curve"],
        "fingerprints": report["fingerprints"],
        "asymmetry": report["translation_asymmetry"],
    }
    path.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")


def render_markdown(r: dict) -> str:
    fp = r["fingerprints"]
    lines = [
        "# تقرير التجربة 003: منحنيات التعلم وبصمة المدونتين",
        "",
        "## منحنى حجم القاموس البذري (EN←AR، متوسط 8 سحوبات)",
        "",
        "| حجم البذرة | P@1 (متوسط ± انحراف) | MRR |",
        "|---|---|---|",
    ]
    for row in r["seed_size_curve_en_ar"]:
        lines.append(f"| {row['seed_size']} | {row['p1_mean']*100:.1f}% ± {row['p1_std']*100:.1f}% | {row['mrr_mean']:.3f} |")
    lines += [
        "",
        "## منحنى حجم المدونة",
        "",
        "| نسبة المدونة | P@1 EN←AR | P@1 AR←EN | أزواج الاختبار القابلة للقياس |",
        "|---|---|---|---|",
    ]
    for row in r["corpus_size_curve"]:
        lines.append(f"| {row['fraction']*100:.0f}% | {row['p1_en_ar']*100:.1f}% | "
                     f"{row['p1_ar_en']*100:.1f}% | {row['test_usable']} |")
    a = r["translation_asymmetry"]
    if a:
        lines += [
            "",
            "## عدم تناظر الترجمة",
            "",
            f"Loss(EN→AR) = {a['loss_en_ar']:.3f} مقابل Loss(AR→EN) = {a['loss_ar_en']:.3f}؛ "
            f"مؤشر عدم التناظر TAI = {a['index']:.3f}. الترجمة ليست متماثلة الاتجاه كما تنبأ الإطار.",
        ]
    lines += ["", "## بصمة المدونتين (مدونة اصطناعية — تفسير نسبي داخل هذا النطاق)", "",
              "| المؤشر | EN | AR |", "|---|---|---|"]
    labels = {
        "sentences": "عدد الجمل", "tokens": "عدد الرموز", "types": "عدد الأنواع",
        "type_token_ratio": "نسبة الأنواع/الرموز", "avg_word_chars": "متوسط طول الكلمة (حروف)",
        "avg_sentence_tokens": "متوسط طول الجملة (رموز)",
        "unigram_entropy_bits": "إنتروبيا أحادية (بت)",
        "bigram_conditional_entropy_bits": "إنتروبيا شرطية ثنائية (بت)",
        "zlib_ratio": "نسبة الانضغاط zlib",
    }
    for key, label in labels.items():
        ve, va_ = fp["en"][key], fp["ar"][key]
        fmt = (lambda x: f"{x:.3f}") if isinstance(ve, float) else str
        lines.append(f"| {label} | {fmt(ve)} | {fmt(va_)} |")
    lines += [
        "",
        "## حدود صريحة",
        "",
        "- المدونتان اصطناعيتان متماثلتا البنية؛ فروق البصمة تعكس قرارات التوليد والكتابة أكثر مما تعكس طبيعة اللغتين.",
        "- منحنى البذرة يقيس كلفة تعلّم *دالة المحاذاة* في هذا النطاق المغلق، لا كلفة تعلّم اللغة على الإنسان.",
        "",
    ]
    return "\n".join(lines)


def main() -> None:
    report = run()
    print("=== تجربة 003: منحنيات التعلم ===")
    sc = report["seed_size_curve_en_ar"]
    print("seed curve EN->AR: " + "، ".join(f"{r['seed_size']}:{r['p1_mean']*100:.0f}%" for r in sc))
    cc = report["corpus_size_curve"]
    print("corpus curve: " + "، ".join(
        f"{r['fraction']*100:.0f}%:EN{r['p1_en_ar']*100:.0f}%/AR{r['p1_ar_en']*100:.0f}%" for r in cc))
    a = report["translation_asymmetry"]
    if a:
        print(f"asymmetry TAI={a['index']:.3f} (Loss {a['loss_en_ar']:.3f} vs {a['loss_ar_en']:.3f})")
    print(f"التقرير: {RESULTS_DIR / 'learning_curves.md'}")


if __name__ == "__main__":
    main()
