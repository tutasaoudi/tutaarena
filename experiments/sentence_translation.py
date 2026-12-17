#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
تجربة 002: الترجمة على مستوى الجملة وقياس الفقد الدلالي بالخانات
====================================================================
Structural Linguamathematics — proof of method (Experiment 002)

مقارنة طريقتين لتحويل الجملة بين الإنجليزية والعربية:

1. **مترجم إطاري (frame translator)**: يحلل الجملة إلى إطار دلالي
   (فاعل، صفة، فعل، مفعول، قريب، مكان، زمان) ثم يولّد الجملة الهدف
   بقواعد اللغة الهدف (تقديم الصفة للاسم في الإنجليزية وتأخيرها في العربية،
   وحسم العم/الخال بالسياق). هذا تجسيد لدالة التحويل T = E2 ∘ Φ ∘ D1.

2. **خط أساس متجهي (vector baseline)**: يترجم كل كلمة على حدة بأقرب جار
   في فضاء المحاذاة من التجربة 001 دون أي إعادة ترتيب.

القياس: تحليل الترجمة الناتجة مرة أخرى واستخراج إطارها، ثم مقارنة كل خانة
بإطار الأصل. الفقد الدلالي للجملة = نسبة الخانات المفقودة/المغايرة.

المخرجات:
  - experiments/results/sentence_report.json
  - experiments/results/sentence_report.md
  - public/data.json  (بيانات تطبيق الويب)
"""

from __future__ import annotations

import json
import sys
from collections import Counter, defaultdict
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import vector_alignment as va  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
RESULTS_DIR = ROOT / "experiments" / "results"
PUBLIC_DIR = ROOT / "public"

# ---------------------------------------------------------------------------
# معجم موسّع: مفاهيم + كلمات حشو من جمل الحقائق
# ---------------------------------------------------------------------------
FILLER_NOUNS = {"wool": "صوف", "carrot": "جزر", "wheat": "قمح",
                "night": "ليل", "ice": "ثلج", "road": "طريق", "field": "حقل"}
FILLER_VERBS = {"guards": "يحرس", "sings": "يغني", "swims": "يسبح",
                "climbs": "يتسلق", "hunts": "يصطاد", "gives": "يعطي",
                "comes": "يأتي", "appears": "يظهر", "falls": "ينزل",
                "rings": "يرن", "opens": "يفتح", "holds": "يحمل",
                "sees": "يرى", "beats": "يدق", "thinks": "يفكر",
                "goes": "يذهب", "has": "فيه"}

EN2AR_ALL = {en: ar for en, ar, _ in va.CONCEPTS}
EN2AR_ALL.update(FILLER_NOUNS)
EN2AR_ALL.update(FILLER_VERBS)
AR2EN_ALL = {va.normalize_token(ar, "ar"): en for en, ar in EN2AR_ALL.items()}

EN_NOUNS = {en for en, _, d in va.CONCEPTS if d not in ("verb", "adj")} | set(FILLER_NOUNS)
EN_VERBS = {en for en, _, d in va.CONCEPTS if d == "verb"} | set(FILLER_VERBS)
EN_ADJS = {en for en, _, d in va.CONCEPTS if d == "adj"}
AR_NOUNS = {va.normalize_token(EN2AR_ALL[e], "ar") for e in EN_NOUNS}
AR_VERBS = {va.normalize_token(EN2AR_ALL[e], "ar") for e in EN_VERBS}
AR_ADJS = {va.normalize_token(EN2AR_ALL[e], "ar") for e in EN_ADJS}

FN_EN = {"the", "a", "an", "is", "there", "with", "in", "at", "on", "near",
         "under", "to", "of", "every", "his", "her", "my"}
FN_AR = {va.normalize_token(w, "ar") for w in
         ["في", "مع", "على", "تحت", "قرب", "كل", "هو", "يوجد", "من", "إلى"]}

AM = va.normalize_token("عم", "ar")
KHAL = va.normalize_token("خال", "ar")
FATHER_AR = va.normalize_token("أب", "ar")
MOTHER_AR = va.normalize_token("أم", "ar")
BROTHER_AR = va.normalize_token("أخ", "ar")

SLOTS = ["kind", "subject", "adjective", "verb", "object", "relative", "place", "time"]


def _find_subseq(tokens: list[str], phrase: list[str]) -> int:
    if not phrase:
        return -1
    for i in range(len(tokens) - len(phrase) + 1):
        if tokens[i:i + len(phrase)] == phrase:
            return i
    return -1


def _extract_place_time(tokens: list[str], lang: str):
    consumed: set[int] = set()
    place = time = None
    phrases = va.PLACES if lang == "en" else va.PLACES
    for idx, pair in enumerate(phrases):
        pt = va.tokenize(pair[0] if lang == "en" else pair[1], lang)
        start = _find_subseq(tokens, pt)
        if start >= 0:
            place = idx
            consumed.update(range(start, start + len(pt)))
            break
    for idx, pair in enumerate(va.TIMES):
        pt = va.tokenize(pair[0] if lang == "en" else pair[1], lang)
        start = _find_subseq(tokens, pt)
        if start >= 0:
            time = idx
            consumed.update(range(start, start + len(pt)))
            break
    return place, time, consumed


def _first_index(tokens: list[str], vocab: set[str], consumed: set[int],
                 start: int = 0) -> int | None:
    for i in range(start, len(tokens)):
        if i not in consumed and tokens[i] in vocab:
            return i
    return None


def _extras(tokens: list[str], consumed: set[int], recognized: set[str],
            fn: set[str]) -> list[str]:
    return [t for i, t in enumerate(tokens)
            if i not in consumed and t not in recognized and t not in fn]


def parse_en(tokens: list[str]) -> dict:
    tokens = [va.normalize_token(t, "en") for t in tokens]
    place, time, consumed = _extract_place_time(tokens, "en")
    frame: dict = {"subject": None, "adjective": None, "verb": None, "object": None,
                   "relative": None, "place": place, "time": time,
                   "kind": "normal", "extras": []}
    if "uncle" in tokens:
        frame["subject"] = "uncle"
        side = "father" if "father" in tokens else ("mother" if "mother" in tokens else None)
        frame["relative"] = side
        frame["kind"] = "uncle_def" if "brother" in tokens else "uncle_verb"
        vi = _first_index(tokens, EN_VERBS, consumed)
        frame["verb"] = tokens[vi] if vi is not None else None
        frame["extras"] = _extras(tokens, consumed, EN_NOUNS | EN_VERBS | EN_ADJS | {"uncle"}, FN_EN)
        return frame

    existential = tokens[:3] == ["there", "is", "a"]
    frame["kind"] = "existential" if existential else "normal"
    si = _first_index(tokens, EN_NOUNS, consumed)
    if si is not None:
        frame["subject"] = tokens[si]
    ai = _first_index(tokens, EN_ADJS, consumed)
    if ai is not None:
        frame["adjective"] = tokens[ai]
    vi = _first_index(tokens, EN_VERBS, consumed)
    if vi is not None:
        frame["verb"] = tokens[vi]
    if "is" in tokens and frame["verb"] is None and frame["adjective"] is not None and not existential:
        frame["kind"] = "copula"
    if vi is not None:
        oi = _first_index(tokens, EN_NOUNS, consumed, start=vi + 1)
        if oi is not None and tokens[oi] != frame["subject"]:
            frame["object"] = tokens[oi]
    elif not existential and si is not None:
        oi = _first_index(tokens, EN_NOUNS, consumed, start=si + 1)
        if oi is not None:
            frame["object"] = tokens[oi]
    if "with" in tokens:
        wi = tokens.index("with")
        ri = _first_index(tokens, EN_NOUNS, consumed, start=wi + 1)
        if ri is not None:
            frame["relative"] = tokens[ri]
            if frame["object"] == frame["relative"]:
                frame["object"] = None
    frame["extras"] = _extras(tokens, consumed, EN_NOUNS | EN_VERBS | EN_ADJS, FN_EN)
    return frame


def parse_ar(tokens_raw: list[str]) -> dict:
    tokens = [va.normalize_token(t, "ar") for t in tokens_raw]
    place, time, consumed = _extract_place_time(tokens, "ar")
    frame: dict = {"subject": None, "adjective": None, "verb": None, "object": None,
                   "relative": None, "place": place, "time": time,
                   "kind": "normal", "extras": []}
    if AM in tokens or KHAL in tokens:
        frame["subject"] = "uncle"
        frame["uncle_word"] = AM if AM in tokens else KHAL
        side = "father" if FATHER_AR in tokens else ("mother" if MOTHER_AR in tokens else None)
        frame["relative"] = side
        frame["kind"] = "uncle_def" if BROTHER_AR in tokens else "uncle_verb"
        vi = _first_index(tokens, AR_VERBS, consumed)
        frame["verb"] = AR2EN_ALL.get(tokens[vi]) if vi is not None else None
        frame["extras"] = _extras(tokens, consumed, AR_NOUNS | AR_VERBS | AR_ADJS, FN_AR)
        return frame

    existential = bool(tokens) and tokens[0] == va.normalize_token("يوجد", "ar")
    frame["kind"] = "existential" if existential else "normal"
    si = _first_index(tokens, AR_NOUNS, consumed)
    if si is not None:
        frame["subject"] = AR2EN_ALL.get(tokens[si])
    ai = _first_index(tokens, AR_ADJS, consumed)
    if ai is not None:
        frame["adjective"] = AR2EN_ALL.get(tokens[ai])
    vi = _first_index(tokens, AR_VERBS, consumed)
    if vi is not None:
        frame["verb"] = AR2EN_ALL.get(tokens[vi])
    if frame["verb"] is None and frame["adjective"] is not None and not existential:
        frame["kind"] = "copula"
    if vi is not None:
        oi = _first_index(tokens, AR_NOUNS, consumed, start=vi + 1)
        if oi is not None:
            cand = AR2EN_ALL.get(tokens[oi])
            if cand != frame["subject"]:
                frame["object"] = cand
    elif not existential and si is not None:
        oi = _first_index(tokens, AR_NOUNS, consumed, start=si + 1)
        if oi is not None:
            frame["object"] = AR2EN_ALL.get(tokens[oi])
    if va.normalize_token("مع", "ar") in tokens:
        wi = tokens.index(va.normalize_token("مع", "ar"))
        ri = _first_index(tokens, AR_NOUNS, consumed, start=wi + 1)
        if ri is not None:
            frame["relative"] = AR2EN_ALL.get(tokens[ri])
            if frame["object"] == frame["relative"]:
                frame["object"] = None
    frame["extras"] = _extras(tokens, consumed, AR_NOUNS | AR_VERBS | AR_ADJS, FN_AR)
    return frame


def _place_time_tokens(frame: dict, lang: str) -> list[str]:
    toks: list[str] = []
    if frame.get("place") is not None:
        toks += va.PLACES[frame["place"]][0 if lang == "en" else 1].split()
    if frame.get("time") is not None:
        toks += va.TIMES[frame["time"]][0 if lang == "en" else 1].split()
    return toks


def _def_ar(en_word: str) -> str:
    return "ال" + EN2AR_ALL[en_word]


def frame_to_ar(frame: dict) -> tuple[str, bool]:
    """توليد عربي من الإطار. تُرجع (الجملة، هل فيها غموض عم/خال غير محلول)."""
    ambiguous = False
    kind = frame["kind"]
    if kind in ("uncle_def", "uncle_verb"):
        side = frame.get("relative")
        if side not in ("father", "mother"):
            ambiguous = True
            side = "father"
        uncle_def = "العم" if side == "father" else "الخال"
        if kind == "uncle_def":
            toks = [uncle_def, "هو", "أخ", _def_ar(side)]
        else:
            toks = [uncle_def]
            if frame.get("verb"):
                toks.append(EN2AR_ALL[frame["verb"]])
            toks += ["مع", _def_ar(side)]
        return " ".join(toks + frame.get("extras", []) + _place_time_tokens(frame, "ar")), ambiguous

    if kind == "existential":
        toks = ["يوجد", EN2AR_ALL[frame["subject"]]]
        if frame.get("adjective"):
            toks.append(EN2AR_ALL[frame["adjective"]])
    elif kind == "copula":
        toks = [_def_ar(frame["subject"]), EN2AR_ALL[frame["adjective"]]]
    else:
        toks = [_def_ar(frame["subject"])]
        if frame.get("adjective"):
            toks.append(EN2AR_ALL[frame["adjective"]])
        if frame.get("verb"):
            toks.append(EN2AR_ALL[frame["verb"]])
        if frame.get("object"):
            toks.append(_def_ar(frame["object"]))
        if frame.get("relative"):
            toks += ["مع", _def_ar(frame["relative"])]
    return " ".join(toks + frame.get("extras", []) + _place_time_tokens(frame, "ar")), ambiguous


def frame_to_en(frame: dict) -> tuple[str, bool]:
    kind = frame["kind"]
    if kind in ("uncle_def", "uncle_verb"):
        side = frame.get("relative") or "father"
        if kind == "uncle_def":
            toks = ["uncle", "is", "the", "brother", "of", "the", side]
        else:
            toks = ["uncle"]
            if frame.get("verb"):
                toks.append(frame["verb"])
            toks += ["with", "the", side]
        return " ".join(toks + frame.get("extras", []) + _place_time_tokens(frame, "en")), False

    if kind == "existential":
        toks = ["there", "is", "a"]
        if frame.get("adjective"):
            toks.append(frame["adjective"])
        toks.append(frame["subject"])
    elif kind == "copula":
        toks = ["the", frame["subject"], "is", frame["adjective"]]
    else:
        toks = ["the"]
        if frame.get("adjective"):
            toks.append(frame["adjective"])
        toks.append(frame["subject"])
        if frame.get("verb"):
            toks.append(frame["verb"])
        if frame.get("object"):
            toks += ["the", frame["object"]]
        if frame.get("relative"):
            toks += ["with", "the", frame["relative"]]
    return " ".join(toks + frame.get("extras", []) + _place_time_tokens(frame, "en")), False


def compare_frames(src: dict, dst: dict) -> tuple[int, int]:
    """(مطابقات، خانات حاضرة في الأصل) على الخانات الدلالية."""
    present = match = 0
    for slot in SLOTS:
        if src.get(slot) is not None:
            present += 1
            if dst.get(slot) == src.get(slot):
                match += 1
    return match, present


# ---------------------------------------------------------------------------
# خط الأساس المتجهي (من التجربة 001)
# ---------------------------------------------------------------------------
FN_EN2AR = {"the": "", "a": "", "an": "", "in": "في", "at": "في", "on": "على",
            "near": "قرب", "under": "تحت", "with": "مع", "is": "يكون",
            "there": "هناك", "every": "كل", "of": "", "has": "فيه"}
FN_AR2EN = {va.normalize_token("في", "ar"): "in", va.normalize_token("مع", "ar"): "with",
            va.normalize_token("على", "ar"): "on", va.normalize_token("تحت", "ar"): "under",
            va.normalize_token("قرب", "ar"): "near", va.normalize_token("كل", "ar"): "every",
            va.normalize_token("هو", "ar"): "is", va.normalize_token("يوجد", "ar"): "there"}


def train_alignment():
    corpus_en = va.generate_corpus("en", seed=13, scale=4)
    corpus_ar = va.generate_corpus("ar", seed=29, scale=4)
    stop_en = {va.normalize_token(w, "en") for w in va.STOPWORDS["en"]}
    stop_ar = {va.normalize_token(w, "ar") for w in va.STOPWORDS["ar"]}
    emb_en, _ = va.build_embeddings(corpus_en, dim=16, window=3, min_count=3, stopwords=stop_en)
    emb_ar, _ = va.build_embeddings(corpus_ar, dim=16, window=3, min_count=3, stopwords=stop_ar)
    emb_en = va.center_embeddings(emb_en)
    emb_ar = va.center_embeddings(emb_ar)
    seed_pairs, _ = va.split_seed_test()
    seed_pairs = [(s, t) for s, t in seed_pairs if s in emb_en and t in emb_ar]
    W_en_ar = va.fit_procrustes(np.stack([emb_en[s] for s, _ in seed_pairs]),
                                np.stack([emb_ar[t] for _, t in seed_pairs]))
    W_ar_en = va.fit_procrustes(np.stack([emb_ar[t] for _, t in seed_pairs]),
                                np.stack([emb_en[s] for s, _ in seed_pairs]))
    _, tgt_words_ar, scores_en_ar = va.csls_scores(emb_en, emb_ar, W_en_ar)
    _, tgt_words_en, scores_ar_en = va.csls_scores(emb_ar, emb_en, W_ar_en)
    return {
        "emb_en": emb_en, "emb_ar": emb_ar,
        "en_src_words": list(emb_en.keys()), "ar_tgt_words": tgt_words_ar,
        "en_scores": scores_en_ar,
        "ar_src_words": list(emb_ar.keys()), "en_tgt_words": tgt_words_en,
        "ar_scores": scores_ar_en,
    }


def vector_translate(tokens: list[str], direction: str, model: dict) -> list[str]:
    out: list[str] = []
    if direction == "en_ar":
        s_idx = {w: i for i, w in enumerate(model["en_src_words"])}
        for tok in tokens:
            tok = va.normalize_token(tok, "en")
            if tok in FN_EN2AR:
                if FN_EN2AR[tok]:
                    out.append(FN_EN2AR[tok])
            elif tok in s_idx:
                best = int(np.argmax(model["en_scores"][s_idx[tok]]))
                out.append(model["ar_tgt_words"][best])
            else:
                out.append(tok)
    else:
        s_idx = {w: i for i, w in enumerate(model["ar_src_words"])}
        for tok in tokens:
            tok = va.normalize_token(tok, "ar")
            if tok in FN_AR2EN:
                out.append(FN_AR2EN[tok])
            elif tok in s_idx:
                best = int(np.argmax(model["ar_scores"][s_idx[tok]]))
                out.append(model["en_tgt_words"][best])
            else:
                out.append(tok)
    return out


# ---------------------------------------------------------------------------
# التجربة
# ---------------------------------------------------------------------------
def evaluate_direction(sentences: list[list[str]], direction: str, model: dict) -> dict:
    parse_src = parse_en if direction == "en_ar" else parse_ar
    parse_dst = parse_ar if direction == "en_ar" else parse_en
    gen_dst = frame_to_ar if direction == "en_ar" else frame_to_en

    def run_method(method: str):
        tot_match = tot_present = exact = 0
        slot_match: Counter[str] = Counter()
        slot_present: Counter[str] = Counter()
        examples = []
        for toks in sentences:
            src_frame = parse_src(toks)
            if method == "frame":
                dst_str, ambiguous = gen_dst(src_frame)
                dst_tokens = dst_str.split()
            else:
                dst_tokens = vector_translate(toks, direction, model)
                dst_str = " ".join(dst_tokens)
                ambiguous = False
            dst_frame = parse_dst(dst_tokens)
            m, p = compare_frames(src_frame, dst_frame)
            tot_match += m
            tot_present += p
            if p > 0 and m == p:
                exact += 1
            for slot in SLOTS:
                if src_frame.get(slot) is not None:
                    slot_present[slot] += 1
                    if dst_frame.get(slot) == src_frame.get(slot):
                        slot_match[slot] += 1
            if len(examples) < 8 and p >= 4:
                examples.append({
                    "source": " ".join(toks), "translation": dst_str,
                    "slots_matched": m, "slots_present": p, "ambiguous": ambiguous,
                })
        n = len(sentences)
        return {
            "n_sentences": n,
            "exact_frame_preservation": exact / n if n else 0.0,
            "slot_accuracy": tot_match / tot_present if tot_present else 0.0,
            "semantic_loss": 1.0 - (tot_match / tot_present if tot_present else 0.0),
            "per_slot_accuracy": {s: (slot_match[s] / slot_present[s] if slot_present[s] else None)
                                  for s in SLOTS},
            "examples": examples,
        }

    return {"frame": run_method("frame"), "vector_baseline": run_method("vector")}


def run() -> dict:
    en_test = va.generate_corpus("en", seed=777, scale=1)[:600]
    ar_test = va.generate_corpus("ar", seed=888, scale=1)[:600]
    model = train_alignment()

    en_ar = evaluate_direction(en_test, "en_ar", model)
    ar_en = evaluate_direction(ar_test, "ar_en", model)

    report = {
        "experiment": "002-sentence-translation-ar-en",
        "note": "Closed-domain synthetic sentences; slot loss measured by re-parsing translations.",
        "directions": {"en_ar": en_ar, "ar_en": ar_en},
    }
    RESULTS_DIR.mkdir(parents=True, exist_ok=True)
    (RESULTS_DIR / "sentence_report.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    (RESULTS_DIR / "sentence_report.md").write_text(
        render_markdown(report), encoding="utf-8")

    export_app_data(report, model)
    return report


def export_app_data(sentence_report: dict, model: dict) -> None:
    """تصدير بيانات تطبيق الويب: المعجم + ترشيحات المتجهات + الأمثلة + المقاييس."""
    PUBLIC_DIR.mkdir(parents=True, exist_ok=True)
    metrics001 = {}
    p001 = RESULTS_DIR / "alignment_report.json"
    if p001.exists():
        r1 = json.loads(p001.read_text(encoding="utf-8"))
        metrics001 = {
            "en_ar": r1["en_to_ar"]["test"], "ar_en": r1["ar_to_en"]["test"],
            "loss_en_ar": r1["loss_en_to_ar"], "loss_ar_en": r1["loss_ar_to_en"],
            "config": r1["config"], "uncle": r1["uncle_analysis"],
            "per_domain": r1["per_domain_test_en_ar"],
        }
    s_idx = {w: i for i, w in enumerate(model["en_src_words"])}
    concepts = []
    for en, ar, dom in va.CONCEPTS:
        ar_norm = va.normalize_token(ar, "ar")
        vec_top1 = None
        if en in s_idx:
            best = int(np.argmax(model["en_scores"][s_idx[en]]))
            vec_top1 = model["ar_tgt_words"][best]
        concepts.append({
            "en": en, "ar": ar, "ar_norm": ar_norm, "domain": dom,
            "pos": "verb" if dom == "verb" else ("adj" if dom == "adj" else "noun"),
            "vector_top1_ar": vec_top1,
            "vector_correct": (vec_top1 == ar_norm),
        })
    examples = []
    for ex in sentence_report["directions"]["en_ar"]["frame"]["examples"]:
        examples.append({"en": ex["source"], "ar": ex["translation"]})
    for ex in sentence_report["directions"]["ar_en"]["frame"]["examples"]:
        examples.append({"ar": ex["source"], "en": ex["translation"]})

    data = {
        "metrics001": metrics001,
        "sentence_metrics": {
            d: {m: {k: v for k, v in res.items() if k != "examples"}
                for m, res in dirs.items()}
            for d, dirs in sentence_report["directions"].items()
        },
        "concepts": concepts,
        "filler_nouns": FILLER_NOUNS, "filler_verbs": FILLER_VERBS,
        "places": va.PLACES, "times": va.TIMES,
        "examples": examples,
        "fn_en2ar": FN_EN2AR,
    }
    (PUBLIC_DIR / "data.json").write_text(
        json.dumps(data, ensure_ascii=False), encoding="utf-8")


def render_markdown(r: dict) -> str:
    lines = [
        "# تقرير التجربة 002: ترجمة الجمل والفقد الدلالي بالخانات",
        "",
        "جمل اختبار مولّدة ببذور لم تُستخدم في التدريب (600 جملة لكل اتجاه). "
        "الفقد الدلالي = نسبة الخانات الدلالية (فاعل/صفة/فعل/مفعول/قريب/مكان/زمان/نوع) "
        "التي لا تطابق بين الأصل والترجمة بعد إعادة تحليلها.",
        "",
        "| الاتجاه | الطريقة | حفظ الإطار كاملًا | دقة الخانات | Loss الدلالي |",
        "|---|---|---|---|---|",
    ]
    for d, label in (("en_ar", "إنجليزي ← عربي"), ("ar_en", "عربي ← إنجليزي")):
        for method, mlabel in (("frame", "إطاري"), ("vector_baseline", "متجهي كلمة-بكلمة")):
            m = r["directions"][d][method]
            lines.append(
                f"| {label} | {mlabel} | {m['exact_frame_preservation']*100:.1f}% | "
                f"{m['slot_accuracy']*100:.1f}% | {m['semantic_loss']:.3f} |")
    lines += ["", "## دقة كل خانة (EN→AR)", ""]
    fa = r["directions"]["en_ar"]["frame"]["per_slot_accuracy"]
    va_ = r["directions"]["en_ar"]["vector_baseline"]["per_slot_accuracy"]
    lines += ["| الخانة | إطاري | متجهي |", "|---|---|---|"]
    for slot in SLOTS:
        def fmt(x):
            return "—" if x is None else f"{x*100:.0f}%"
        lines.append(f"| {slot} | {fmt(fa.get(slot))} | {fmt(va_.get(slot))} |")
    lines += ["", "## أمثلة (EN→AR بالمترجم الإطاري)", ""]
    for ex in r["directions"]["en_ar"]["frame"]["examples"][:6]:
        lines.append(f"- `{ex['source']}` ← `{ex['translation']}` "
                     f"({ex['slots_matched']}/{ex['slots_present']} خانات)")
    lines += [
        "",
        "## حدود صريحة",
        "",
        "- مجال مغلق اصطناعي بأنماط جمل محدودة؛ المترجم الإطاري يعرف بنى النمط لا العالم المفتوح.",
        "- حفظ الخانات كاملًا متوقع بنيويًا لأن التحليل والتوليد متعاكسان في هذا المجال المغلق؛ "
        "ومقياس الخانات لا يقيس السلامة النحوية الدقيقة (الاتفاق والتذكير وحروف الجر)، "
        "كما تظهر الأمثلة. القيمة العلمية في المقارنة مع خط الأساس المتجهي وفي مواضع ضعفه بالخانة.",
        "- خط الأساس المتجهي بلا إعادة ترتيب؛ الفجوة بين الطريقتين تقيس قيمة البنية والسياق لا ذكاء أي منهما مطلقًا.",
        "- العم/الخال يُحسمان بالسياق النصي (father/mother) عند وجوده، وإلا يُعلَّم الغموض.",
        "",
    ]
    return "\n".join(lines)


def main() -> None:
    report = run()
    print("=== تجربة 002: ترجمة الجمل ===")
    for d, label in (("en_ar", "EN→AR"), ("ar_en", "AR→EN")):
        for method, mlabel in (("frame", "frame"), ("vector_baseline", "vector")):
            m = report["directions"][d][method]
            print(f"{label} [{mlabel}]: exact={m['exact_frame_preservation']*100:.1f}% "
                  f"slot_acc={m['slot_accuracy']*100:.1f}% loss={m['semantic_loss']:.3f}")
    print(f"التقرير: {RESULTS_DIR / 'sentence_report.md'}")
    print(f"بيانات التطبيق: {PUBLIC_DIR / 'data.json'}")


if __name__ == "__main__":
    main()
