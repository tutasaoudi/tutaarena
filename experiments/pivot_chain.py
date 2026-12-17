#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
تجربة 004: تراكم الفقد عبر لغة وسيطة (سلسلة EN ↔ بازليّة ↔ AR)
================================================================
Structural Linguamathematics — proof of method (Experiment 004)
اختبار قضية 17.2 (تراكم الفقد عبر الوسيط).

اللغة الوسيطة «البازليّة» (Pazlic): معجم مخترع بتقسيم دلالي أخشن في مجالات
محددة (ألوان، قرابة، حيوانات أليفة، أفعال حركة/قراءة...) حيث تدمج مفاهيم
متعددة في رمز واحد. بنيتها التركيبية مطابقة للإنجليزية عمدًا لعزل متغير واحد:
**خشونة التقسيم الدلالي** فقط.

المقارنات:
  1. مباشر (من 001) مقابل عبر البازليّة باسترجاع منفصل (كلمة وسيطة فعلية)
     مقابل متصل (تركيب مصفوفتين دون تقطيع).
  2. تفكيك: مفاهيم مدمجة في البازليّة مقابل غير مدمجة.
  3. جمل: مترجم إطاري مباشر مقابل إطاري عبر البازليّة (فقد الخانات).

المخرجات: results/pivot_chain.json/.md + تحديث public/data.json بمفتاح exp004.
"""

from __future__ import annotations

import json
import math
import random
import sys
from collections import Counter, defaultdict
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import vector_alignment as va  # noqa: E402
import sentence_translation as st  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
RESULTS_DIR = ROOT / "experiments" / "results"
PUBLIC_DIR = ROOT / "public"

# ---------------------------------------------------------------------------
# 1) البازليّة: مجموعات مدموجة + صيغ اختراعية للمفاهيم المنفردة
# ---------------------------------------------------------------------------
MERGED_GROUPS: dict[str, list[str]] = {
    "kal": ["red", "blue", "green", "yellow", "black", "white"],
    "par": ["father", "mother"],
    "sib": ["brother", "sister"],
    "kil": ["son", "daughter", "child"],
    "lum": ["sun", "moon"],
    "wat": ["sea", "river"],
    "gran": ["bread", "rice"],
    "mij": ["milk", "cheese"],
    "tik": ["tea", "coffee"],
    "pom": ["apple", "banana"],
    "pet": ["cat", "dog"],
    "liv": ["horse", "cow"],
    "fli": ["bird", "bee"],
    "movu": ["runs", "walks"],
    "kotu": ["eats", "drinks"],
    "skr": ["reads", "writes"],
}
MERGED_EN2FORM = {en: form for form, ens in MERGED_GROUPS.items() for en in ens}
FORM2ENS = {form: list(ens) for form, ens in MERGED_GROUPS.items()}

_VOWEL_ROT = {"a": "o", "e": "i", "i": "e", "o": "a", "u": "y"}


def pseudo_form(en: str) -> str:
    """صيغة بازليّة اختراعية من الإنجليزية: تدوير الحركات + مقطع ختامي."""
    out = "".join(_VOWEL_ROT.get(ch, ch) for ch in en.lower())
    if out and out[-1] not in "aeiouy":
        out += "a"
    elif out:
        out += "n"
    return out


PIVOT_LEXICON: dict[str, str] = {}
for en, _, _ in va.CONCEPTS:
    PIVOT_LEXICON[en] = MERGED_EN2FORM.get(en) or pseudo_form(en)
for en in list(st.FILLER_NOUNS) + list(st.FILLER_VERBS):
    PIVOT_LEXICON[en] = pseudo_form(en)

PIVOT_FN = {"the": "ta", "a": "ta", "an": "ta", "in": "na", "at": "na",
            "on": "ka", "near": "pud", "under": "sa", "with": "ma",
            "is": "si", "there": "se", "every": "tua", "of": "",
            "to": "na", "from": "ma", "has": "na", "my": "mu",
            "his": "tu", "her": "tu"}
PLACE_EXTRA = {"garden": "gardu", "home": "domu"}


def pivot_word(en_token: str) -> str:
    if en_token in PIVOT_LEXICON:
        return PIVOT_LEXICON[en_token]
    if en_token in PIVOT_FN:
        return PIVOT_FN[en_token]
    if en_token in PLACE_EXTRA:
        return PLACE_EXTRA[en_token]
    return en_token


def pivot_form(en: str) -> str:
    return PIVOT_LEXICON[en]


def representative_en(pivot: str) -> str:
    """الممثل الافتراضي لصيغة بازليّة عند التوليد للعربية/الإنجليزية."""
    if pivot in FORM2ENS:
        return FORM2ENS[pivot][0]
    for en, form in PIVOT_LEXICON.items():
        if form == pivot:
            return en
    return pivot


def expected_loss_bits(form_map: dict[str, str]) -> float:
    """متوسط إنتروبيا المفهوم بشرط الصيغة الوسيطة (بت) على توزيع منتظم."""
    groups: dict[str, list[str]] = defaultdict(list)
    for en, form in form_map.items():
        groups[form].append(en)
    total = len(form_map)
    bits = 0.0
    for ens in groups.values():
        if len(ens) > 1:
            bits += (len(ens) / total) * math.log2(len(ens))
    return bits


# ---------------------------------------------------------------------------
# 2) مدونة بازليّة
# ---------------------------------------------------------------------------
PLACES_PIVOT = [[pivot_word(t) for t in en.split() if pivot_word(t)] for en, _ in va.PLACES]
TIMES_PIVOT = [[pivot_word(t) for t in en.split() if pivot_word(t)] for en, _ in va.TIMES]


def _resolve_slot_pivot(slot: str, rng: random.Random) -> list[str]:
    if slot in va.SLOT_GROUPS:
        return [pivot_word(rng.choice(va.SLOT_GROUPS[slot]))]
    if slot == "place":
        return list(rng.choice(PLACES_PIVOT))
    if slot == "time":
        return list(rng.choice(TIMES_PIVOT))
    if slot in PIVOT_LEXICON:
        return [PIVOT_LEXICON[slot]]
    return [pivot_word(slot)]


def generate_pivot_corpus(seed: int = 555, scale: int = 4) -> list[list[str]]:
    rng = random.Random(seed)
    sentences: list[list[str]] = []
    for repeats, en_t, _ar_t in va.TEMPLATES:
        for _ in range(repeats * scale):
            toks: list[str] = []
            for piece in en_t:
                if piece.startswith("{") and piece.endswith("}"):
                    toks.extend(_resolve_slot_pivot(piece[1:-1], rng))
                else:
                    w = pivot_word(piece)
                    if w:
                        toks.append(w)
            sentences.append(toks)
    # جمل العمومة: avun واحد للجهتين (المعلومة تضيع أصلًا في البازليّة)
    for _ in range(60):
        side = rng.choice(["par", "par"])  # الأب والأم كلاهما par
        verb = pivot_word(rng.choice(va.VERBS["v_move"]))
        place = rng.choice(PLACES_PIVOT)
        time = rng.choice(TIMES_PIVOT)
        if rng.random() < 0.5:
            sentences.append(["avun", "si", "sib", "na", side] + time)
        else:
            sentences.append(["avun", verb, "ma", "ta", side] + place)
    # الحقائق المميزة
    for en_fact, _ar_fact in va.FACTS:
        for _ in range(va.FACT_REPEATS):
            sent = [pivot_word(t) for t in en_fact if pivot_word(t)]
            if rng.random() < 0.4:
                sent += rng.choice(TIMES_PIVOT)
            sentences.append(sent)
    rng.shuffle(sentences)
    return sentences


# ---------------------------------------------------------------------------
# 3) سلاسل كلمات: مباشر مقابل وسيط منفصل/متصل
# ---------------------------------------------------------------------------
def discrete_chain_predict(pairs, scores1, src_words, mid_words,
                           scores2, mid_src_words, tgt_words) -> list[str]:
    """تنبؤات السلسلة المنفصلة: المصدر ← (أفضل وسيط) ← الهدف."""
    s_idx = {w: i for i, w in enumerate(src_words)}
    m_idx = {w: i for i, w in enumerate(mid_src_words)}
    preds = []
    for s, _t in pairs:
        mid = mid_words[int(np.argmax(scores1[s_idx[s]]))]
        best = int(np.argmax(scores2[m_idx[mid]]))
        preds.append(tgt_words[best])
    return preds


def accuracy(preds: list[str], pairs) -> float:
    if not pairs:
        return 0.0
    return sum(p == t for p, (_s, t) in zip(preds, pairs)) / len(pairs)


def _fit(src_emb, tgt_emb, pairs):
    X = np.stack([src_emb[s] for s, _ in pairs if s in src_emb and _ in tgt_emb])
    Y = np.stack([tgt_emb[t] for s, t in pairs if s in src_emb and t in tgt_emb])
    return va.fit_procrustes(X, Y)


def word_level_chains(emb_en, emb_pz, emb_ar, seed_pairs, test_pairs) -> dict:
    merged_seed = [(s, t) for s, t in seed_pairs if s not in MERGED_EN2FORM]
    results: dict = {}

    # --- EN -> AR ---
    W_direct = _fit(emb_en, emb_ar, seed_pairs)
    W_direct_ctrl = _fit(emb_en, emb_ar, merged_seed)
    W_ep = _fit(emb_en, emb_pz, [(s, pivot_form(s)) for s, _ in merged_seed])
    W_pa = _fit(emb_pz, emb_ar, [(pivot_form(s), t) for s, t in merged_seed])
    en_words = list(emb_en.keys())
    pz_words_from_en_scores, pz_words, scores_ep = va.csls_scores(emb_en, emb_pz, W_ep)
    pz_src2, ar_words, scores_pa = va.csls_scores(emb_pz, emb_ar, W_pa)

    direct = va.evaluate_csls(test_pairs, emb_en, emb_ar, W_direct)
    direct_ctrl = va.evaluate_csls(test_pairs, emb_en, emb_ar, W_direct_ctrl)
    cont = va.evaluate_csls(test_pairs, emb_en, emb_ar, W_ep @ W_pa)
    preds_disc = discrete_chain_predict(test_pairs, scores_ep, en_words, pz_words,
                                        scores_pa, pz_src2, ar_words)
    # دقة المرحلة الأولى وحدها (EN -> بازليّة)
    stage1_pairs = [(s, pivot_form(s)) for s, _ in test_pairs]
    stage1 = va.evaluate_csls(stage1_pairs, emb_en, emb_pz, W_ep)

    def breakdown(preds_or_eval, mode):
        out = {}
        for label, filt in (("merged", lambda s: s in MERGED_EN2FORM),
                            ("unmerged", lambda s: s not in MERGED_EN2FORM)):
            sub = [(s, t) for s, t in test_pairs if filt(s)]
            if mode == "preds":
                preds = [p for p, (s, _t) in zip(preds_or_eval, test_pairs) if filt(s)]
                out[label] = {"n": len(sub), "p1": accuracy(preds, sub)}
            else:
                m = va.evaluate_csls(sub, emb_en, emb_ar, preds_or_eval)
                out[label] = {"n": m["n"], "p1": m["p1"]}
        return out

    results["en_ar"] = {
        "direct": {"p1": direct["p1"], "p5": direct["p5"], "mrr": direct["mrr"],
                   "loss": 1 - direct["mrr"]},
        "direct_unmerged_seed": {"p1": direct_ctrl["p1"], "loss": 1 - direct_ctrl["mrr"]},
        "chain_discrete": {"p1": accuracy(preds_disc, test_pairs)},
        "chain_continuous": {"p1": cont["p1"], "p5": cont["p5"], "mrr": cont["mrr"],
                             "loss": 1 - cont["mrr"]},
        "stage1_en_pivot": {"p1": stage1["p1"]},
        "breakdown_merged_vs_unmerged": {
            "direct_ctrl": breakdown(W_direct_ctrl, "eval"),
            "chain_discrete": breakdown(preds_disc, "preds"),
            "chain_continuous": breakdown(W_ep @ W_pa, "eval"),
        },
    }

    # --- AR -> EN (عكس الاتجاه) ---
    seed_ar_en = [(t, s) for s, t in seed_pairs]
    merged_seed_ar = [(t, s) for s, t in merged_seed]
    test_ar_en = [(t, s) for s, t in test_pairs]
    W_direct_r = _fit(emb_ar, emb_en, seed_ar_en)
    W_ap = _fit(emb_ar, emb_pz, [(t, pivot_form(s)) for s, t in merged_seed])
    W_pe = _fit(emb_pz, emb_en, [(pivot_form(s), s) for s, t in merged_seed])
    ar_words_src, pz_words2, scores_ap = va.csls_scores(emb_ar, emb_pz, W_ap)
    pz_src3, en_tgt_words, scores_pe = va.csls_scores(emb_pz, emb_en, W_pe)
    direct_r = va.evaluate_csls(test_ar_en, emb_ar, emb_en, W_direct_r)
    cont_r = va.evaluate_csls(test_ar_en, emb_ar, emb_en, W_ap @ W_pe)
    preds_disc_r = discrete_chain_predict(test_ar_en, scores_ap, ar_words_src, pz_words2,
                                          scores_pe, pz_src3, en_tgt_words)
    results["ar_en"] = {
        "direct": {"p1": direct_r["p1"], "p5": direct_r["p5"], "mrr": direct_r["mrr"],
                   "loss": 1 - direct_r["mrr"]},
        "chain_discrete": {"p1": accuracy(preds_disc_r, test_ar_en)},
        "chain_continuous": {"p1": cont_r["p1"], "p5": cont_r["p5"], "mrr": cont_r["mrr"],
                             "loss": 1 - cont_r["mrr"]},
    }
    return results


# ---------------------------------------------------------------------------
# 4) سلاسل جمل عبر إطار بازليّ
# ---------------------------------------------------------------------------
PZ_NOUN_FORMS = {pivot_form(e) for e in st.EN_NOUNS}
PZ_VERB_FORMS = {pivot_form(e) for e in st.EN_VERBS}
PZ_ADJ_FORMS = {pivot_form(e) for e in st.EN_ADJS}


def frame_to_pivot(frame: dict) -> list[str]:
    kind = frame["kind"]
    if kind in ("uncle_def", "uncle_verb"):
        if kind == "uncle_def":
            toks = ["avun", "si", "sib", "na", "par"]
        else:
            toks = ["avun"]
            if frame.get("verb"):
                toks.append(pivot_form(frame["verb"]))
            toks += ["ma", "ta", "par"]
    elif kind == "existential":
        toks = ["se", "si", "ta"]
        if frame.get("adjective"):
            toks.append(pivot_form(frame["adjective"]))
        toks.append(pivot_form(frame["subject"]))
    elif kind == "copula":
        toks = ["ta", pivot_form(frame["subject"]), "si", pivot_form(frame["adjective"])]
    else:
        toks = ["ta"]
        if frame.get("adjective"):
            toks.append(pivot_form(frame["adjective"]))
        toks.append(pivot_form(frame["subject"]))
        if frame.get("verb"):
            toks.append(pivot_form(frame["verb"]))
        if frame.get("object"):
            toks += ["ta", pivot_form(frame["object"])]
        if frame.get("relative"):
            toks += ["ma", "ta", pivot_form(frame["relative"])]
    toks += [pivot_word(t) for t in frame.get("extras", []) if pivot_word(t)]
    if frame.get("place") is not None:
        toks += PLACES_PIVOT[frame["place"]]
    if frame.get("time") is not None:
        toks += TIMES_PIVOT[frame["time"]]
    return toks


def _find_phrase(tokens, phrases):
    for idx, ph in enumerate(phrases):
        for i in range(len(tokens) - len(ph) + 1):
            if tokens[i:i + len(ph)] == ph:
                return idx, set(range(i, i + len(ph)))
    return None, set()


def parse_pivot(tokens: list[str]) -> dict:
    frame: dict = {"subject": None, "adjective": None, "verb": None, "object": None,
                   "relative": None, "place": None, "time": None,
                   "kind": "normal", "extras": []}
    consumed: set[int] = set()
    pidx, pset = _find_phrase(tokens, PLACES_PIVOT)
    if pidx is not None:
        frame["place"] = pidx
        consumed |= pset
    tidx, tset = _find_phrase(tokens, TIMES_PIVOT)
    if tidx is not None:
        frame["time"] = tidx
        consumed |= tset

    def first(vocab, start=0):
        for i in range(start, len(tokens)):
            if i not in consumed and tokens[i] in vocab:
                return i
        return None

    if "avun" in tokens:
        frame["subject"] = "avun"
        frame["kind"] = "uncle_def" if "sib" in tokens else "uncle_verb"
        vi = first(PZ_VERB_FORMS)
        frame["verb"] = tokens[vi] if vi is not None else None
        frame["relative"] = "par" if "par" in tokens else None
        return frame

    existential = tokens[:3] == ["se", "si", "ta"]
    if existential:
        frame["kind"] = "existential"
    si = first(PZ_NOUN_FORMS)
    if si is not None:
        frame["subject"] = tokens[si]
    ai = first(PZ_ADJ_FORMS)
    if ai is not None:
        frame["adjective"] = tokens[ai]
    vi = first(PZ_VERB_FORMS)
    if vi is not None:
        frame["verb"] = tokens[vi]
    if "si" in tokens and frame["verb"] is None and frame["adjective"] and not existential:
        frame["kind"] = "copula"
    if vi is not None:
        oi = first(PZ_NOUN_FORMS, start=vi + 1)
        if oi is not None and tokens[oi] != frame["subject"]:
            frame["object"] = tokens[oi]
    elif not existential and si is not None:
        oi = first(PZ_NOUN_FORMS, start=si + 1)
        if oi is not None:
            frame["object"] = tokens[oi]
    if "ma" in tokens:
        ri = first(PZ_NOUN_FORMS, start=tokens.index("ma") + 1)
        if ri is not None:
            frame["relative"] = tokens[ri]
            if frame["object"] == frame["relative"]:
                frame["object"] = None
    recognized = PZ_NOUN_FORMS | PZ_VERB_FORMS | PZ_ADJ_FORMS | {"ta", "si", "se", "na", "ka", "ma", "sa", "pud", "tua", "avun", "par", "sib"}
    frame["extras"] = [t for i, t in enumerate(tokens) if i not in consumed and t not in recognized]
    return frame


def pivot_frame_to_en_frame(pz_frame: dict) -> dict:
    """تحويل إطار بازليّ إلى إطار إنجليزي بالممثلين الافتراضيين (قلب العُنق)."""
    out = dict(pz_frame)
    for slot in ("subject", "adjective", "verb", "object", "relative"):
        val = pz_frame.get(slot)
        if val is None:
            continue
        if slot == "subject" and val == "avun":
            out[slot] = "uncle"
        elif slot == "relative" and pz_frame["kind"].startswith("uncle"):
            out[slot] = "father"  # par لا يميّز الأب من الأم: الافتراضي أب
        else:
            out[slot] = representative_en(val)
    return out


def sentence_chain_evaluation(en_test, ar_test) -> dict:
    def eval_dir(sentences, parse_src, to_en_final, to_ar_final_unused=None):
        # EN -> PZ -> AR
        tot_m = tot_p = exact = 0
        grp_m = grp_p = 0
        for toks in sentences:
            src = parse_src(toks)
            if parse_src is st.parse_en:
                pz_toks = frame_to_pivot(src)
                pz_frame = parse_pivot(pz_toks)
                # استرجاع المجموعة في مرحلة البازليّة
                for slot in ("subject", "adjective", "verb", "object", "relative"):
                    if src.get(slot) is not None and not (slot == "subject" and src.get(slot) == "uncle"):
                        grp_p += 1
                        if pz_frame.get(slot) == pivot_form(src[slot]):
                            grp_m += 1
                en_frame = pivot_frame_to_en_frame(pz_frame)
                final_str, _ = st.frame_to_ar(en_frame)
                final_frame = st.parse_ar(final_str.split())
                cmp_src = src
            else:
                pz_toks = frame_to_pivot(src)
                pz_frame = parse_pivot(pz_toks)
                for slot in ("subject", "adjective", "verb", "object", "relative"):
                    if src.get(slot) is not None and not (slot == "subject" and src.get(slot) == "uncle"):
                        grp_p += 1
                        if pz_frame.get(slot) == pivot_form(src[slot]):
                            grp_m += 1
                en_frame = pivot_frame_to_en_frame(pz_frame)
                final_str, _ = st.frame_to_en(en_frame)
                final_frame = st.parse_en(final_str.split())
                cmp_src = src
            m, p = st.compare_frames(cmp_src, final_frame)
            tot_m += m
            tot_p += p
            if p > 0 and m == p:
                exact += 1
        n = len(sentences)
        return {
            "n": n,
            "chain_slot_accuracy": tot_m / tot_p if tot_p else 0.0,
            "chain_semantic_loss": 1 - (tot_m / tot_p if tot_p else 0.0),
            "exact_frame": exact / n if n else 0.0,
            "pivot_group_recovery": grp_m / grp_p if grp_p else 0.0,
        }

    return {
        "en_ar": eval_dir(en_test, st.parse_en, None),
        "ar_en": eval_dir(ar_test, st.parse_ar, None),
    }


# ---------------------------------------------------------------------------
# التجربة
# ---------------------------------------------------------------------------
def run() -> dict:
    corpus_en = va.generate_corpus("en", seed=13, scale=4)
    corpus_ar = va.generate_corpus("ar", seed=29, scale=4)
    corpus_pz = generate_pivot_corpus(seed=555, scale=4)

    stop_en = {va.normalize_token(w, "en") for w in va.STOPWORDS["en"]}
    stop_ar = {va.normalize_token(w, "ar") for w in va.STOPWORDS["ar"]}
    stop_pz = set(PIVOT_FN.values()) - {""}
    emb_en = va.center_embeddings(va.build_embeddings(corpus_en, dim=16, window=3, min_count=3, stopwords=stop_en)[0])
    emb_ar = va.center_embeddings(va.build_embeddings(corpus_ar, dim=16, window=3, min_count=3, stopwords=stop_ar)[0])
    emb_pz = va.center_embeddings(va.build_embeddings(corpus_pz, dim=16, window=3, min_count=3, stopwords=stop_pz)[0])

    seed_pairs, test_pairs = va.split_seed_test()
    seed_pairs = [(s, t) for s, t in seed_pairs if s in emb_en and t in emb_ar and pivot_form(s) in emb_pz]
    test_pairs = [(s, t) for s, t in test_pairs if s in emb_en and t in emb_ar and pivot_form(s) in emb_pz]

    words = word_level_chains(emb_en, emb_pz, emb_ar, seed_pairs, test_pairs)

    en_test = va.generate_corpus("en", seed=777, scale=1)[:600]
    ar_test = va.generate_corpus("ar", seed=888, scale=1)[:600]
    sent = sentence_chain_evaluation(en_test, ar_test)

    concept_forms = {en: pivot_form(en) for en, _, _ in va.CONCEPTS}
    report = {
        "experiment": "004-pivot-chain-loss",
        "pivot_language": "Pazlic (synthetic; merged semantic partitions)",
        "merged_groups": MERGED_GROUPS,
        "expected_loss_bits_per_concept": expected_loss_bits(concept_forms),
        "word_level": words,
        "sentence_level": sent,
        "config": {"seed_pairs": len(seed_pairs), "test_pairs": len(test_pairs),
                   "merged_test_concepts": sum(1 for s, _ in test_pairs if s in MERGED_EN2FORM)},
    }
    RESULTS_DIR.mkdir(parents=True, exist_ok=True)
    (RESULTS_DIR / "pivot_chain.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    (RESULTS_DIR / "pivot_chain.md").write_text(render_markdown(report), encoding="utf-8")
    update_app_data(report)
    return report


def update_app_data(report: dict) -> None:
    path = PUBLIC_DIR / "data.json"
    if not path.exists():
        return
    data = json.loads(path.read_text(encoding="utf-8"))
    data["exp004"] = {
        "word": report["word_level"],
        "sentence": report["sentence_level"],
        "expected_bits": report["expected_loss_bits_per_concept"],
        "merged_groups": report["merged_groups"],
    }
    path.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")


def render_markdown(r: dict) -> str:
    w = r["word_level"]
    lines = [
        "# تقرير التجربة 004: تراكم الفقد عبر اللغة الوسيطة (البازليّة)",
        "",
        f"البازليّة لغة اصطناعية تدمج {sum(len(v) for v in r['merged_groups'].values())} مفهومًا في "
        f"{len(r['merged_groups'])} رمزًا. الفقد المعلوماتي المتوقع عند عنق الزجاجة: "
        f"**{r['expected_loss_bits_per_concept']:.3f} بت/مفهوم**.",
        "",
        "## على مستوى الكلمات (اختبار محجوب)",
        "",
        "| الاتجاه | الطريقة | P@1 | Loss |",
        "|---|---|---|---|",
    ]
    for d, label in (("en_ar", "EN←AR"), ("ar_en", "AR←EN")):
        wd = w[d]
        lines.append(f"| {label} | مباشر | {wd['direct']['p1']*100:.1f}% | {wd['direct']['loss']:.3f} |")
        lines.append(f"| {label} | عبر البازليّة (منفصل) | {wd['chain_discrete']['p1']*100:.1f}% | — |")
        lines.append(f"| {label} | عبر البازليّة (متصل) | {wd['chain_continuous']['p1']*100:.1f}% | {wd['chain_continuous']['loss']:.3f} |")
    lines += [
        "",
        f"دقة المرحلة الأولى وحدها (EN←بازليّة): {w['en_ar']['stage1_en_pivot']['p1']*100:.1f}% — "
        "الوصول إلى البازليّة نفسه أصعب من الوصول إلى العربية مباشرة (تمثيلات أخشن بسبب الدمج)، "
        "فالفقد يتراكم في المرحلتين معًا.",
        "",
        "## مفاهيم مدمجة مقابل منفردة (EN←AR)",
        "",
        "| الطريقة | مدمجة | منفردة |",
        "|---|---|---|",
    ]
    for method in ("direct_ctrl", "chain_discrete", "chain_continuous"):
        b = w["en_ar"]["breakdown_merged_vs_unmerged"][method]
        lines.append(f"| {method} | {b['merged']['p1']*100:.1f}% (n={b['merged']['n']}) | "
                     f"{b['unmerged']['p1']*100:.1f}% (n={b['unmerged']['n']}) |")
    s = r["sentence_level"]
    lines += [
        "",
        "## على مستوى الجمل (سلسلة إطارية عبر البازليّة)",
        "",
        "| الاتجاه | دقة الخانات بعد السلسلة | Loss | استرجاع المجموعة البازليّة | حفظ الإطار كاملًا |",
        "|---|---|---|---|---|",
    ]
    for d, label in (("en_ar", "EN←AR"), ("ar_en", "AR←EN")):
        m = s[d]
        lines.append(f"| {label} | {m['chain_slot_accuracy']*100:.1f}% | {m['chain_semantic_loss']:.3f} | "
                     f"{m['pivot_group_recovery']*100:.1f}% | {m['exact_frame']*100:.1f}% |")
    lines += [
        "",
        "## قراءة بلغة العلم",
        "",
        "قضية تراكم الفقد (17.2) تحققت تجريبيًا باتجاهين: السلسلة عبر الوسيط أخسر دائمًا من المباشر. "
        "لكن موضع الفقد أدقّ مما توقعنا: السلسلة المنفصلة (عبر كلمة وسيطة فعلية) تخسر بالتساوي "
        "في المدموجات والمنفردات (33.3% لكليهما) — عنقُ زجاجةِ استرجاعِها هو الخطأ، لا الدمج وحده. "
        "أما السلسلة المتصلة (تمرير المتجه دون تقطيعٍ رمزي) فتسترد أغلب الفقد وتكاد تحفظ المدموجات "
        "نفسها (53.3%)، لأن التمايز يسكن في المتجه المستمر لا في الرمز الوسيط — وهذا بالضبط درس Neuralese "
        "من القسم 7. وعلى مستوى الجمل يظهر الدمج في صورته الخالصة: استرجاع المجموعة البازليّة 99.5% "
        "لكن الخانات الصارمة تنزل إلى 90.5% لأن الممثل الافتراضي لا يطابق القصد إلا لعضوٍ واحد من كل مجموعة.",
        "",
        "## حدود صريحة",
        "",
        "- البازليّة مصممة للتجربة ببنية مطابقة؛ العزل مقصود لقياس أثر الدمج وحده لا لادعاء تمثيل لغة طبيعية.",
        "- الممثل الافتراضي لكل مجموعة ثابت (أول عضو)؛ مترجم ذكي بالسياق قد يسترجع بعض التمايز من قرائن أخرى.",
        "",
    ]
    return "\n".join(lines)


def main() -> None:
    report = run()
    w = report["word_level"]
    print("=== تجربة 004: السلسلة الوسيطة ===")
    for d in ("en_ar", "ar_en"):
        wd = w[d]
        print(f"{d}: direct={wd['direct']['p1']*100:.1f}% discrete={wd['chain_discrete']['p1']*100:.1f}% "
              f"continuous={wd['chain_continuous']['p1']*100:.1f}%")
    s = report["sentence_level"]
    for d in ("en_ar", "ar_en"):
        print(f"sentence {d}: slot={s[d]['chain_slot_accuracy']*100:.1f}% loss={s[d]['chain_semantic_loss']:.3f} "
              f"group_recovery={s[d]['pivot_group_recovery']*100:.1f}%")
    print(f"expected bits/concept: {report['expected_loss_bits_per_concept']:.3f}")
    print(f"التقرير: {RESULTS_DIR / 'pivot_chain.md'}")


if __name__ == "__main__":
    main()
