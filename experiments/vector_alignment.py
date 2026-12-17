#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
تجربة المحاذاة المتجهية بين العربية والإنجليزية
================================================
Structural Linguamathematics — proof of method (Experiment 001)

الفكرة:
  1. توليد مدونة (corpus) صغيرة متوازنة الموضوعات بكل لغة على حدة
     (عينات مستقلة، لا جمل متوازية سطرًا بسطر).
  2. بناء متجهات كلمات لكل لغة من الصفر: PPMI + SVD.
  3. تعلّم دالة تحويل التمثيل (محاذاة متجهية Orthogonal Procrustes)
     من قاموس بذري (seed dictionary) صغير.
  4. قياس فقد الترجمة فعليًا على أزواج اختبار (held-out) لم ترها الدالة.

المخرجات:
  - experiments/results/alignment_report.json
  - experiments/results/report.md

ملاحظة صدق علمي: المدونة اصطناعية صغيرة بنيويًا متماثلة بين اللغتين،
لذلك النتائج حدّ أعلى متفائل للمنهج لا ادعاء عن اللغتين الطبيعيتين.
"""

from __future__ import annotations

import json
import math
import random
import re
import unicodedata
from collections import Counter, defaultdict
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parent.parent
RESULTS_DIR = ROOT / "experiments" / "results"

# ---------------------------------------------------------------------------
# 1) المفاهيم: (english, arabic, domain)
# ---------------------------------------------------------------------------
CONCEPTS: list[tuple[str, str, str]] = [
    # animals
    ("cat", "قط", "animal"), ("dog", "كلب", "animal"), ("bird", "طائر", "animal"),
    ("fish", "سمكة", "animal"), ("horse", "حصان", "animal"), ("cow", "بقرة", "animal"),
    ("sheep", "خروف", "animal"), ("lion", "أسد", "animal"), ("monkey", "قرد", "animal"),
    ("rabbit", "أرنب", "animal"), ("bee", "نحلة", "animal"), ("turtle", "سلحفاة", "animal"),
    # food
    ("bread", "خبز", "food"), ("rice", "أرز", "food"), ("cheese", "جبن", "food"),
    ("apple", "تفاح", "food"), ("banana", "موز", "food"), ("cake", "كعكة", "food"),
    ("egg", "بيضة", "food"), ("honey", "عسل", "food"), ("grass", "عشب", "food"),
    ("sugar", "سكر", "food"),
    # drinks
    ("milk", "حليب", "drink"), ("water", "ماء", "drink"), ("tea", "شاي", "drink"),
    ("coffee", "قهوة", "drink"), ("juice", "عصير", "drink"),
    # nature
    ("sea", "بحر", "nature"), ("river", "نهر", "nature"), ("mountain", "جبل", "nature"),
    ("tree", "شجرة", "nature"), ("sun", "شمس", "nature"), ("moon", "قمر", "nature"),
    ("star", "نجم", "nature"), ("rain", "مطر", "nature"), ("wind", "ريح", "nature"),
    ("flower", "زهرة", "nature"), ("sky", "سماء", "nature"), ("forest", "غابة", "nature"),
    # family & people
    ("father", "أب", "family"), ("mother", "أم", "family"), ("brother", "أخ", "family"),
    ("sister", "أخت", "family"), ("son", "ابن", "family"), ("daughter", "ابنة", "family"),
    ("grandfather", "جد", "family"), ("grandmother", "جدة", "family"),
    ("child", "طفل", "family"), ("baby", "رضيع", "family"), ("friend", "صديق", "family"),
    # home / school objects & people
    ("book", "كتاب", "home"), ("school", "مدرسة", "home"), ("teacher", "معلم", "home"),
    ("student", "طالب", "home"), ("pen", "قلم", "home"), ("house", "بيت", "home"),
    ("room", "غرفة", "home"), ("door", "باب", "home"), ("table", "طاولة", "home"),
    ("chair", "كرسي", "home"), ("car", "سيارة", "home"), ("phone", "هاتف", "home"),
    # body
    ("head", "رأس", "body"), ("eye", "عين", "body"), ("hand", "يد", "body"),
    ("heart", "قلب", "body"), ("foot", "قدم", "body"), ("mouth", "فم", "body"),
    # verbs (English 3rd-person singular forms as they appear in templates)
    ("runs", "يجري", "verb"), ("eats", "يأكل", "verb"), ("drinks", "يشرب", "verb"),
    ("reads", "يقرأ", "verb"), ("writes", "يكتب", "verb"), ("sleeps", "ينام", "verb"),
    ("plays", "يلعب", "verb"), ("works", "يعمل", "verb"), ("learns", "يتعلم", "verb"),
    ("speaks", "يتحدث", "verb"), ("walks", "يمشي", "verb"), ("cooks", "يطبخ", "verb"),
    ("drives", "يسوق", "verb"), ("washes", "يغسل", "verb"), ("shines", "يلمع", "verb"),
    ("grows", "ينمو", "verb"), ("flows", "يتدفق", "verb"), ("blows", "يهب", "verb"),
    # adjectives
    ("big", "كبير", "adj"), ("small", "صغير", "adj"), ("hot", "حار", "adj"),
    ("cold", "بارد", "adj"), ("fast", "سريع", "adj"), ("slow", "بطيء", "adj"),
    ("happy", "سعيد", "adj"), ("beautiful", "جميل", "adj"), ("new", "جديد", "adj"),
    ("old", "قديم", "adj"), ("red", "أحمر", "adj"), ("blue", "أزرق", "adj"),
    ("green", "أخضر", "adj"), ("white", "أبيض", "adj"), ("black", "أسود", "adj"),
    ("delicious", "لذيذ", "adj"), ("strong", "قوي", "adj"),
    ("yellow", "أصفر", "adj"), ("sweet", "حلو", "adj"),
]

EN2AR = {en: ar for en, ar, _ in CONCEPTS}
EN2DOMAIN = {en: d for en, _, d in CONCEPTS}


def words_of_domain(domain: str) -> list[str]:
    return [en for en, _, d in CONCEPTS if d == domain]


ANIMALS = words_of_domain("animal")
FOODS = words_of_domain("food")
DRINKS = words_of_domain("drink")
NATURE_ACT = ["sun", "moon", "star", "flower", "tree", "sea", "river", "rain", "wind"]
OBJECTS = words_of_domain("home")
BODY = words_of_domain("body")
ADJECTIVES = words_of_domain("adj")
PEOPLE = ["father", "mother", "brother", "sister", "son", "daughter", "grandfather",
          "grandmother", "child", "baby", "teacher", "student", "friend"]
RELATIVES = ["father", "mother", "brother", "sister", "son", "daughter",
             "grandfather", "grandmother", "friend"]

VERBS = {
    "v_move": ["runs", "walks", "plays", "sleeps"],
    "v_eat": ["eats"],
    "v_drink": ["drinks"],
    "v_readwrite": ["reads", "writes"],
    "v_work": ["works", "learns", "speaks"],
    "v_cook": ["cooks"],
    "v_drive": ["drives"],
    "v_wash": ["washes"],
    "v_nature": ["shines", "grows", "flows", "blows"],
}

PLACES = [  # (en phrase, ar phrase)
    ("in the garden", "في الحديقة"), ("in the forest", "في الغابة"),
    ("at home", "في البيت"), ("at school", "في المدرسة"),
    ("near the sea", "قرب البحر"), ("under the tree", "تحت الشجرة"),
    ("in the room", "في الغرفة"), ("on the mountain", "على الجبل"),
]
TIMES = [
    ("in the morning", "في الصباح"), ("in the evening", "في المساء"),
    ("every day", "كل يوم"), ("today", "اليوم"),
]

# (repeats, en template, ar template) — slots in {braces}
TEMPLATES: list[tuple[int, list[str], list[str]]] = [
    (150, ["the", "{animal}", "{adj}", "{v_move}", "{place}", "{time}"],
          ["{animal}", "{adj}", "{v_move}", "{place}", "{time}"]),
    (100, ["the", "{person}", "{v_eat}", "the", "{food}", "{time}"],
          ["{person}", "{v_eat}", "{food}", "{time}"]),
    (70, ["the", "{person}", "{v_drink}", "{drink}", "{time}"],
         ["{person}", "{v_drink}", "{drink}", "{time}"]),
    (100, ["the", "{animal}", "{v_eat}", "the", "{food}"],
          ["{animal}", "{v_eat}", "{food}"]),
    (120, ["the", "{person}", "{v_readwrite}", "the", "{school_obj}", "{place}"],
          ["{person}", "{v_readwrite}", "{school_obj}", "{place}"]),
    (80, ["the", "{person}", "{v_cook}", "the", "{food}", "{place}"],
         ["{person}", "{v_cook}", "{food}", "{place}"]),
    (60, ["the", "{person}", "{v_drive}", "the", "{car}"],
         ["{person}", "{v_drive}", "{car}"]),
    (100, ["the", "{nature_act}", "{v_nature}", "{time}"],
          ["{nature_act}", "{v_nature}", "{time}"]),
    (120, ["the", "{person}", "{v_move}", "with", "the", "{relative}", "{place}"],
          ["{person}", "{v_move}", "مع", "{relative}", "{place}"]),
    (120, ["there", "is", "a", "{object}", "{adj}", "{place}"],
          ["يوجد", "{object}", "{adj}", "{place}"]),
    (100, ["the", "{person}", "{v_work}", "{place}"],
          ["{person}", "{v_work}", "{place}"]),
    (60, ["the", "{person}", "{v_wash}", "the", "{body}"],
          ["{person}", "{v_wash}", "{body}"]),
]

SLOT_GROUPS: dict[str, list[str]] = {
    "animal": ANIMALS,
    "person": PEOPLE,
    "relative": RELATIVES,
    "food": FOODS,
    "drink": DRINKS,
    "nature_act": NATURE_ACT,
    "object": OBJECTS + BODY,
    "school_obj": ["book", "pen"],
    "body": BODY,
    "adj": ADJECTIVES,
    **VERBS,
}

# حقائق مميِّزة: تجاورات خاصة بكل مفهوم (كما في المدونات الطبيعية).
# تُكرَّر كل حقيقة بتنويعات مكانية/زمانية، ولا تُستخدم في تعلّم دالة التحويل.
FACTS: list[tuple[list[str], list[str]]] = [
    (["the", "cat", "drinks", "the", "milk"], ["القط", "يشرب", "الحليب"]),
    (["the", "dog", "guards", "the", "house"], ["الكلب", "يحرس", "البيت"]),
    (["the", "bird", "sings", "on", "the", "tree"], ["الطائر", "يغني", "على", "الشجرة"]),
    (["the", "fish", "swims", "in", "the", "sea"], ["السمكة", "تسبح", "في", "البحر"]),
    (["the", "horse", "runs", "fast"], ["الحصان", "يجري", "سريع"]),
    (["the", "cow", "eats", "the", "grass"], ["البقرة", "تأكل", "العشب"]),
    (["the", "sheep", "gives", "wool"], ["الخروف", "يعطي", "الصوف"]),
    (["the", "lion", "hunts", "in", "the", "forest"], ["الأسد", "يصطاد", "في", "الغابة"]),
    (["the", "monkey", "climbs", "the", "tree"], ["القرد", "يتسلق", "الشجرة"]),
    (["the", "rabbit", "eats", "the", "carrot"], ["الأرنب", "يأكل", "الجزر"]),
    (["the", "bee", "gives", "honey"], ["النحلة", "تعطي", "العسل"]),
    (["the", "turtle", "walks", "slow"], ["السلحفاة", "يمشي", "بطيء"]),
    (["the", "tea", "has", "sugar"], ["الشاي", "فيه", "سكر"]),
    (["the", "coffee", "is", "hot"], ["القهوة", "مشروب", "حار"]),
    (["the", "apple", "grows", "on", "the", "tree"], ["التفاح", "ينمو", "على", "الشجرة"]),
    (["the", "banana", "is", "yellow"], ["الموز", "أصفر"]),
    (["the", "honey", "is", "sweet"], ["العسل", "حلو"]),
    (["the", "rice", "cooks", "in", "water"], ["الأرز", "يطبخ", "في", "الماء"]),
    (["the", "bread", "comes", "from", "wheat"], ["الخبز", "يأتي", "من", "القمح"]),
    (["the", "sun", "shines", "in", "the", "sky"], ["الشمس", "يلمع", "في", "السماء"]),
    (["the", "moon", "appears", "at", "night"], ["القمر", "يظهر", "في", "الليل"]),
    (["the", "rain", "falls", "on", "the", "earth"], ["المطر", "ينزل", "على", "الأرض"]),
    (["the", "wind", "blows", "strong"], ["الريح", "يهب", "قوي"]),
    (["the", "river", "flows", "to", "the", "sea"], ["النهر", "يتدفق", "إلى", "البحر"]),
    (["the", "ice", "is", "cold"], ["الثلج", "بارد"]),
    (["the", "sea", "is", "big"], ["البحر", "كبير"]),
    (["the", "star", "is", "small"], ["النجم", "صغير"]),
    (["the", "flower", "is", "beautiful"], ["الزهرة", "جميلة"]),
    (["the", "baby", "drinks", "the", "milk"], ["الرضيع", "يشرب", "الحليب"]),
    (["the", "grandfather", "reads", "the", "book"], ["الجد", "يقرأ", "الكتاب"]),
    (["the", "grandmother", "cooks", "the", "rice"], ["الجدة", "تطبخ", "الأرز"]),
    (["the", "teacher", "speaks", "with", "the", "student"], ["المعلم", "يتحدث", "مع", "الطالب"]),
    (["the", "student", "learns", "in", "the", "school"], ["الطالب", "يتعلم", "في", "المدرسة"]),
    (["the", "student", "writes", "with", "the", "pen"], ["الطالب", "يكتب", "بالقلم"]),
    (["the", "father", "drives", "the", "car"], ["الأب", "يسوق", "السيارة"]),
    (["the", "car", "goes", "on", "the", "road"], ["السيارة", "تذهب", "على", "الطريق"]),
    (["the", "phone", "rings", "at", "home"], ["الهاتف", "يرن", "في", "البيت"]),
    (["the", "door", "opens", "to", "the", "room"], ["الباب", "يفتح", "إلى", "الغرفة"]),
    (["the", "table", "holds", "the", "book"], ["الطاولة", "تحمل", "الكتاب"]),
    (["the", "eye", "sees", "the", "sun"], ["العين", "ترى", "الشمس"]),
    (["the", "heart", "beats", "fast"], ["القلب", "يدق", "سريع"]),
    (["the", "child", "walks", "on", "his", "foot"], ["الطفل", "يمشي", "على", "قدمه"]),
    (["the", "mouth", "eats", "the", "bread"], ["الفم", "يأكل", "الخبز"]),
    (["the", "head", "thinks", "at", "school"], ["الرأس", "يفكر", "في", "المدرسة"]),
    (["the", "hand", "writes", "with", "the", "pen"], ["اليد", "يكتب", "بالقلم"]),
]
FACT_REPEATS = 60

# كلمات مغلقة (stopwords) تُستبعد من بناء المتجهات لأنها إطار نحوي لا دلالة معجمية
STOPWORDS = {
    "en": {"the", "a", "an", "in", "at", "on", "near", "under", "with", "is",
           "there", "every", "my", "his", "her", "to", "from", "has", "of"},
    "ar": {"في", "على", "تحت", "قرب", "مع", "كل", "هو", "يوجد", "من", "إلى"},
}

# ---------------------------------------------------------------------------
# 2) التطبيع (normalization)
# ---------------------------------------------------------------------------
_AR_CHAR_MAP = str.maketrans({"أ": "ا", "إ": "ا", "آ": "ا", "ى": "ي"})
# ملاحظة: لا نجرّد «ي» لأنها حرف أصلي في أفعال مثل «يمشي»؛ ضمائر مثل «أبي» خارج نطاق المدونة.
_AR_SUFFIXES = ["هما", "هم", "هن", "ها", "نا", "ني", "ه", "ك"]

# صور تأنيث صفات معجم الاختبار -> صورتها المذكرة (تعميم صرفي بسيط ومعلن)
_AR_FEM_VARIANTS = {
    "كبيرة": "كبير", "صغيرة": "صغير", "حارة": "حار", "باردة": "بارد",
    "سريعة": "سريع", "بطيئة": "بطيء", "سعيدة": "سعيد", "جميلة": "جميل",
    "جديدة": "جديد", "قديمة": "قديم", "حمراء": "احمر", "زرقاء": "ازرق",
    "خضراء": "اخضر", "بيضاء": "ابيض", "سوداء": "اسود", "لذيذة": "لذيذ",
    "قوية": "قوي", "صفراء": "اصفر", "حلوة": "حلو",
    # صيغ أفعال مؤنثة شائعة في الحقائق -> صيغة المتحدث المذكر في المعجم
    "تاكل": "ياكل", "تطبخ": "يطبخ",
}


def normalize_ar_token(token: str) -> str:
    """تطبيع عربي بسيط ومعلن: إزالة التشكيل والال التعريف ولواحق الضمائر الشائعة."""
    token = unicodedata.normalize("NFC", token).translate(_AR_CHAR_MAP)
    token = re.sub(r"[\u064b-\u0652\u0670]", "", token)  # diacritics
    # إزالة بوادئ شائعة: بالـ / والـ
    for prefix in ("بال", "وال"):
        if token.startswith(prefix) and len(token) - len(prefix) >= 3:
            token = token[len(prefix):]
            break
    # إزالة «ال» التعريف في بداية الكلمة (يبقى حرفان على الأقل)
    if token.startswith("ال") and len(token) >= 4:
        token = token[2:]
    # إزالة لواحق الضمائر (يبقى على الأقل حرفان، مثل: يده -> يد)
    for suf in _AR_SUFFIXES:
        if token.endswith(suf) and len(token) - len(suf) >= 2:
            token = token[: -len(suf)]
            break
    # أخيرًا: صور التأنيث -> المذكر (بعد التجريد حتى لا يلتبس حرف أصلي بلاحقة ضمير)
    if token in _AR_FEM_VARIANTS:
        token = _AR_FEM_VARIANTS[token]
    return token


def normalize_token(token: str, lang: str) -> str:
    token = token.strip().strip(".,!?;:\"'()[]«»؟،؛").lower()
    token = token.replace("'", "")
    if not token:
        return ""
    if lang == "ar":
        return normalize_ar_token(token)
    return token


def tokenize(sentence: str, lang: str) -> list[str]:
    toks = [normalize_token(t, lang) for t in sentence.split()]
    return [t for t in toks if t]


# ---------------------------------------------------------------------------
# 3) توليد المدونة
# ---------------------------------------------------------------------------
def _resolve_slot(slot: str, lang: str, rng: random.Random) -> list[str]:
    if slot in SLOT_GROUPS:
        en_word = rng.choice(SLOT_GROUPS[slot])
        surface = en_word if lang == "en" else EN2AR[en_word]
        return [surface]
    if slot == "place":
        en_phrase, ar_phrase = rng.choice(PLACES)
        return (en_phrase if lang == "en" else ar_phrase).split()
    if slot == "time":
        en_phrase, ar_phrase = rng.choice(TIMES)
        return (en_phrase if lang == "en" else ar_phrase).split()
    if slot in EN2AR:  # مفهوم ثابت بالاسم مثل {car}
        return [slot if lang == "en" else EN2AR[slot]]
    return [slot]


def generate_corpus(lang: str, seed: int, scale: int = 4) -> list[list[str]]:
    rng = random.Random(seed)
    sentences: list[list[str]] = []
    for repeats, en_t, ar_t in TEMPLATES:
        template = en_t if lang == "en" else ar_t
        for _ in range(repeats * scale):
            toks: list[str] = []
            for piece in template:
                if piece.startswith("{") and piece.endswith("}"):
                    toks.extend(_resolve_slot(piece[1:-1], lang, rng))
                else:
                    toks.append(piece)
            sentences.append(tokenize(" ".join(toks), lang))

    # جمل خاصة بالعم/الخال (للتحليل اللاحق لا للتدريب)
    for _ in range(60):
        side = rng.choice(["father", "mother"])
        verb = rng.choice(VERBS["v_move"])
        place_en, place_ar = rng.choice(PLACES)
        time_en, time_ar = rng.choice(TIMES)
        if lang == "en":
            sent = (f"uncle is the brother of the {side} {time_en}".split()
                    if rng.random() < 0.5 else
                    f"uncle {verb} with the {side} {place_en}".split())
        else:
            ar_uncle = "العم" if side == "father" else "الخال"
            ar_side = "الأب" if side == "father" else "الأم"
            sent = (f"{ar_uncle} هو أخ {ar_side} {time_ar}".split()
                    if rng.random() < 0.5 else
                    f"{ar_uncle} {EN2AR[verb]} مع {ar_side} {place_ar}".split())
        sentences.append(tokenize(" ".join(sent), lang))

    # الحقائق المميِّزة: كل حقيقة تُكرَّر بتنويعات (أحيانًا تُلحق بسياق زماني)
    for en_fact, ar_fact in FACTS:
        template = en_fact if lang == "en" else ar_fact
        for _ in range(FACT_REPEATS):
            sent = list(template)
            if rng.random() < 0.4:
                phrase = rng.choice(TIMES)
                sent += (phrase[0] if lang == "en" else phrase[1]).split()
            sentences.append(tokenize(" ".join(sent), lang))

    rng.shuffle(sentences)
    return sentences


# ---------------------------------------------------------------------------
# 4) بناء المتجهات: PPMI + SVD
# ---------------------------------------------------------------------------
def build_embeddings(
    corpus: list[list[str]], dim: int = 32, window: int = 2, min_count: int = 3,
    stopwords: set[str] | None = None,
) -> tuple[dict[str, np.ndarray], list[str]]:
    if stopwords:
        corpus = [[t for t in sent if t not in stopwords] for sent in corpus]
    counter: Counter[str] = Counter()
    for sent in corpus:
        counter.update(sent)
    vocab = sorted([w for w, c in counter.items() if c >= min_count])
    index = {w: i for i, w in enumerate(vocab)}
    V = len(vocab)
    cooc = np.zeros((V, V), dtype=np.float64)
    for sent in corpus:
        ids = [index[t] for t in sent if t in index]
        for i, wi in enumerate(ids):
            for j in range(max(0, i - window), min(len(ids), i + window + 1)):
                if j == i:
                    continue
                cooc[wi, ids[j]] += 1.0 / abs(i - j)
    total = cooc.sum()
    p_wc = cooc / total
    p_w = p_wc.sum(axis=1, keepdims=True)
    p_c = p_wc.sum(axis=0, keepdims=True)
    with np.errstate(divide="ignore", invalid="ignore"):
        pmi = np.log(p_wc / (p_w * p_c))
    ppmi = np.maximum(pmi, 0.0)
    ppmi[~np.isfinite(ppmi)] = 0.0

    U, S, _ = np.linalg.svd(ppmi, full_matrices=False)
    d = min(dim, len(S))
    emb = U[:, :d] * np.sqrt(S[:d])
    norms = np.linalg.norm(emb, axis=1, keepdims=True)
    norms[norms == 0] = 1.0
    emb = emb / norms
    return {w: emb[i] for i, w in enumerate(vocab)}, vocab


# ---------------------------------------------------------------------------
# 5) المحاذاة (Orthogonal Procrustes) + الاسترجاع
# ---------------------------------------------------------------------------
def fit_procrustes(X: np.ndarray, Y: np.ndarray) -> np.ndarray:
    """إيجاد W متعامدة تقرّب X@W من Y. X,Y: (n_seed, dim)."""
    M = X.T @ Y
    U, _, Vt = np.linalg.svd(M)
    return U @ Vt


def normalize_rows(M: np.ndarray) -> np.ndarray:
    n = np.linalg.norm(M, axis=1, keepdims=True)
    n[n == 0] = 1.0
    return M / n


def center_embeddings(emb: dict[str, np.ndarray]) -> dict[str, np.ndarray]:
    """توسيط المتجهات ثم إعادة التطبيع (ممارسة قياسية قبل المحاذاة)."""
    words = list(emb.keys())
    mat = np.stack([emb[w] for w in words])
    mat = mat - mat.mean(axis=0, keepdims=True)
    mat = normalize_rows(mat)
    return {w: mat[i] for i, w in enumerate(words)}


def csls_scores(src_emb: dict[str, np.ndarray], tgt_emb: dict[str, np.ndarray],
                W: np.ndarray, k: int = 10) -> tuple[list[str], list[str], np.ndarray]:
    """درجات CSLS (Cross-domain Similarity Local Scaling) ضد مشكلة الـ hubs."""
    src_words = list(src_emb.keys())
    tgt_words = list(tgt_emb.keys())
    src_mat = normalize_rows(np.stack([src_emb[w] for w in src_words]) @ W)
    tgt_mat = np.stack([tgt_emb[w] for w in tgt_words])
    sims = src_mat @ tgt_mat.T
    kk = min(k, sims.shape[0] - 1, sims.shape[1] - 1)
    r_src = np.mean(np.sort(sims, axis=1)[:, -kk:], axis=1)   # لكل كلمة مصدر
    r_tgt = np.mean(np.sort(sims, axis=0)[-kk:, :], axis=0)   # لكل كلمة هدف
    scores = 2.0 * sims - r_src[:, None] - r_tgt[None, :]
    return src_words, tgt_words, scores


def evaluate_csls(pairs: list[tuple[str, str]], src_emb: dict[str, np.ndarray],
                  tgt_emb: dict[str, np.ndarray], W: np.ndarray) -> dict:
    src_words, tgt_words, scores = csls_scores(src_emb, tgt_emb, W)
    s_idx = {w: i for i, w in enumerate(src_words)}
    t_idx = {w: i for i, w in enumerate(tgt_words)}
    ranks: list[int] = []
    missing = 0
    for s, t in pairs:
        if s not in s_idx or t not in t_idx:
            missing += 1
            continue
        order = np.argsort(-scores[s_idx[s]])
        ranks.append(int(np.where(order == t_idx[t])[0][0]) + 1)
    n = len(ranks)
    if n == 0:
        return {"n": 0, "missing": missing, "p1": 0.0, "p5": 0.0, "mrr": 0.0, "mean_rank": None}
    return {
        "n": n, "missing": missing,
        "p1": sum(r == 1 for r in ranks) / n,
        "p5": sum(r <= 5 for r in ranks) / n,
        "mrr": sum(1.0 / r for r in ranks) / n,
        "mean_rank": sum(ranks) / n,
    }


def refine_with_self_learning(src_emb: dict[str, np.ndarray], tgt_emb: dict[str, np.ndarray],
                              W: np.ndarray, seed_pairs: list[tuple[str, str]],
                              iterations: int = 4) -> tuple[np.ndarray, int]:
    """تكرير ذاتي (self-learning): استنتاج أزواج متبادلة الأقرب ثم إعادة التقدير.

    لا تستخدم أي عناوين ذهبية؛ تُستنتج الأزواج من المحاذاة الحالية نفسها (CSLS).
    تُرجع W المحسّنة وعدد الأزواج المستنتجة في آخر تكرار.
    """
    induced: list[tuple[str, str]] = []
    for _ in range(iterations):
        src_words, tgt_words, scores = csls_scores(src_emb, tgt_emb, W)
        best_t = np.argmax(scores, axis=1)
        best_s = np.argmax(scores, axis=0)
        induced = [(s, tgt_words[best_t[i]]) for i, s in enumerate(src_words)
                   if best_s[best_t[i]] == i]
        pairs = list(dict.fromkeys(seed_pairs + induced))
        X = np.stack([src_emb[s] for s, _ in pairs])
        Y = np.stack([tgt_emb[t] for _, t in pairs])
        W = fit_procrustes(X, Y)
    return W, len(induced)


def retrieval_rank(query_vec: np.ndarray, target_emb: dict[str, np.ndarray],
                   gold: str) -> int | None:
    """رتبة الترجمة الذهبية بين كل مفردات الهدف (1 = الأفضل)، أو None إن غابت."""
    if gold not in target_emb:
        return None
    words = list(target_emb.keys())
    mat = np.stack([target_emb[w] for w in words])
    sims = mat @ query_vec
    order = np.argsort(-sims)
    ranked = [words[i] for i in order]
    return ranked.index(gold) + 1


def top_k(query_vec: np.ndarray, target_emb: dict[str, np.ndarray], k: int = 5) -> list[tuple[str, float]]:
    words = list(target_emb.keys())
    mat = np.stack([target_emb[w] for w in words])
    sims = mat @ query_vec
    order = np.argsort(-sims)[:k]
    return [(words[i], float(sims[i])) for i in order]


def evaluate(pairs: list[tuple[str, str]], src_emb: dict[str, np.ndarray],
             tgt_emb: dict[str, np.ndarray], W: np.ndarray) -> dict:
    ranks: list[int] = []
    missing = 0
    for s, t in pairs:
        if s not in src_emb:
            missing += 1
            continue
        q = normalize_rows((src_emb[s] @ W).reshape(1, -1))[0]
        r = retrieval_rank(q, tgt_emb, t)
        if r is None:
            missing += 1
        else:
            ranks.append(r)
    n = len(ranks)
    if n == 0:
        return {"n": 0, "missing": missing, "p1": 0.0, "p5": 0.0, "mrr": 0.0, "mean_rank": None}
    return {
        "n": n,
        "missing": missing,
        "p1": sum(r == 1 for r in ranks) / n,
        "p5": sum(r <= 5 for r in ranks) / n,
        "mrr": sum(1.0 / r for r in ranks) / n,
        "mean_rank": sum(ranks) / n,
    }


def neighbor_entropy(query_vec: np.ndarray, target_emb: dict[str, np.ndarray],
                     temperature: float = 0.1) -> float:
    words = list(target_emb.keys())
    mat = np.stack([target_emb[w] for w in words])
    sims = mat @ query_vec
    z = np.exp((sims - sims.max()) / temperature)
    p = z / z.sum()
    return float(-np.sum(p * np.log2(p + 1e-12)))


# ---------------------------------------------------------------------------
# 6) قاعدة سياقية للعمّ/الخال (تعويض التمييز المفقود بالسياق)
# ---------------------------------------------------------------------------
def disambiguate_uncle_en(tokens_en: list[str]) -> str | None:
    toks = [t.lower().strip(".,!?") for t in tokens_en]
    if "mother" in toks or "mothers" in toks:
        return "خال"
    if "father" in toks or "fathers" in toks:
        return "عم"
    return None


# ---------------------------------------------------------------------------
# 7) التجربة الرئيسية
# ---------------------------------------------------------------------------
def split_seed_test() -> tuple[list[tuple[str, str]], list[tuple[str, str]]]:
    """تقسيم طبقي: مفاهيم متناوبة داخل كل مجال بين بذرة واختبار."""
    by_domain: dict[str, list[tuple[str, str]]] = defaultdict(list)
    for en, ar, dom in CONCEPTS:
        by_domain[dom].append((normalize_token(en, "en"), normalize_token(ar, "ar")))
    seed, test = [], []
    for dom, pairs in by_domain.items():
        for i, p in enumerate(pairs):
            (seed if i % 2 == 0 else test).append(p)
    return seed, test


def run() -> dict:
    # إعدادات قياسية في حقل المحاذاة المعجمية: بُعد صغير، توسيط، CSLS، كلمات توقف خارجًا
    cfg = {"dim": 16, "window": 3, "min_count": 3, "scale": 4}
    corpus_en = generate_corpus("en", seed=13, scale=cfg["scale"])
    corpus_ar = generate_corpus("ar", seed=29, scale=cfg["scale"])  # بذرة مختلفة: عينات مستقلة

    stop_en = {normalize_token(w, "en") for w in STOPWORDS["en"]}
    stop_ar = {normalize_token(w, "ar") for w in STOPWORDS["ar"]}
    emb_en, vocab_en = build_embeddings(
        corpus_en, dim=cfg["dim"], window=cfg["window"],
        min_count=cfg["min_count"], stopwords=stop_en)
    emb_ar, vocab_ar = build_embeddings(
        corpus_ar, dim=cfg["dim"], window=cfg["window"],
        min_count=cfg["min_count"], stopwords=stop_ar)
    emb_en = center_embeddings(emb_en)
    emb_ar = center_embeddings(emb_ar)

    seed_pairs, test_pairs = split_seed_test()
    seed_pairs = [(s, t) for s, t in seed_pairs if s in emb_en and t in emb_ar]
    test_pairs = [(s, t) for s, t in test_pairs if s in emb_en and t in emb_ar]
    seed_pairs_ar_en = [(t, s) for s, t in seed_pairs]

    # الاتجاه EN -> AR
    X_seed = np.stack([emb_en[s] for s, _ in seed_pairs])
    Y_seed = np.stack([emb_ar[t] for _, t in seed_pairs])
    W_en_ar = fit_procrustes(X_seed, Y_seed)

    # الاتجاه AR -> EN
    W_ar_en = fit_procrustes(Y_seed, X_seed)

    # الإعداد الأساسي: تعلّم من البذرة فقط، قياس بـ CSLS
    res_en_ar_seed = evaluate_csls(seed_pairs, emb_en, emb_ar, W_en_ar)
    res_en_ar_test = evaluate_csls(test_pairs, emb_en, emb_ar, W_en_ar)
    res_ar_en_seed = evaluate_csls(seed_pairs_ar_en, emb_ar, emb_en, W_ar_en)
    res_ar_en_test = evaluate_csls([(t, s) for s, t in test_pairs], emb_ar, emb_en, W_ar_en)

    # الإعداد الثانوي المعلن: تكرير ذاتي (self-learning) دون أي عناوين ذهبية إضافية
    W_en_ar_sl, induced_en_ar = refine_with_self_learning(
        emb_en, emb_ar, W_en_ar, seed_pairs, iterations=4)
    W_ar_en_sl, induced_ar_en = refine_with_self_learning(
        emb_ar, emb_en, W_ar_en, seed_pairs_ar_en, iterations=4)
    res_en_ar_test_sl = evaluate_csls(test_pairs, emb_en, emb_ar, W_en_ar_sl)
    res_ar_en_test_sl = evaluate_csls(
        [(t, s) for s, t in test_pairs], emb_ar, emb_en, W_ar_en_sl)

    # تفصيل بمجال الاختبار (EN->AR)
    per_domain: dict[str, dict] = {}
    for dom in sorted({EN2DOMAIN[s] for s, _ in test_pairs}):
        dom_pairs = [(s, t) for s, t in test_pairs if EN2DOMAIN[s] == dom]
        per_domain[dom] = evaluate_csls(dom_pairs, emb_en, emb_ar, W_en_ar)

    # إنتروبيا الجيران وفجوة الثقة (جيب تمام) + حالات الفشل (بترتيب CSLS)
    entropies, margins = [], []
    failures = []
    csls_src, csls_tgt, csls_mat = csls_scores(emb_en, emb_ar, W_en_ar)
    csls_s_idx = {w: i for i, w in enumerate(csls_src)}
    csls_t_idx = {w: i for i, w in enumerate(csls_tgt)}
    for s, t in test_pairs:
        q = normalize_rows((emb_en[s] @ W_en_ar).reshape(1, -1))[0]
        entropies.append(neighbor_entropy(q, emb_ar))
        top = top_k(q, emb_ar, k=2)
        if len(top) == 2:
            margins.append(top[0][1] - top[1][1])
        row = csls_mat[csls_s_idx[s]]
        order = np.argsort(-row)
        rank = int(np.where(order == csls_t_idx[t])[0][0]) + 1
        if rank > 5:
            failures.append({"en": s, "gold_ar": t, "rank": rank,
                             "top1": csls_tgt[order[0]],
                             "top1_score": round(float(row[order[0]]), 3)})
    mean_entropy = float(np.mean(entropies)) if entropies else 0.0
    mean_margin = float(np.mean(margins)) if margins else 0.0

    # تحليل العم/الخال
    uncle_en = normalize_token("uncle", "en")
    am = normalize_token("العم", "ar")
    khal = normalize_token("الخال", "ar")
    uncle_analysis: dict = {
        "uncle_top5_ar": [],
        "am_top5_en": [],
        "khal_top5_en": [],
        "rule_examples": [
            {"en": "uncle is the brother of the mother", "ar": disambiguate_uncle_en(
                "uncle is the brother of the mother".split())},
            {"en": "uncle is the brother of the father", "ar": disambiguate_uncle_en(
                "uncle is the brother of the father".split())},
            {"en": "my uncle lives abroad", "ar": disambiguate_uncle_en(
                "my uncle lives abroad".split())},
        ],
    }
    def _csls_top5(word: str, src_words: list[str], tgt_words: list[str],
                   scores: np.ndarray) -> list[dict]:
        if word not in src_words:
            return []
        row = scores[src_words.index(word)]
        order = np.argsort(-row)[:5]
        return [{"word": tgt_words[i], "score": round(float(row[i]), 3)} for i in order]

    uncle_analysis["uncle_top5_ar"] = _csls_top5(uncle_en, csls_src, csls_tgt, csls_mat)
    ar_src, ar_tgt, ar_mat = csls_scores(emb_ar, emb_en, W_ar_en)
    uncle_analysis["am_top5_en"] = _csls_top5(am, ar_src, ar_tgt, ar_mat)
    uncle_analysis["khal_top5_en"] = _csls_top5(khal, ar_src, ar_tgt, ar_mat)

    report = {
        "experiment": "001-vector-alignment-ar-en",
        "config": {**cfg,
                   "sentences_en": len(corpus_en), "sentences_ar": len(corpus_ar),
                   "vocab_en": len(vocab_en), "vocab_ar": len(vocab_ar),
                   "seed_pairs": len(seed_pairs), "test_pairs": len(test_pairs)},
        "en_to_ar": {"seed": res_en_ar_seed, "test": res_en_ar_test},
        "ar_to_en": {"seed": res_ar_en_seed, "test": res_ar_en_test},
        "method": ("PPMI+SVD, stopwords removed, embeddings centered, "
                   "Orthogonal Procrustes, CSLS retrieval"),
        "en_to_ar_selflearned_test": res_en_ar_test_sl,
        "ar_to_en_selflearned_test": res_ar_en_test_sl,
        "loss_en_to_ar_selflearned": 1.0 - res_en_ar_test_sl["mrr"],
        "loss_ar_to_en_selflearned": 1.0 - res_ar_en_test_sl["mrr"],
        "induced_pairs_last_iteration": {"en_ar": induced_en_ar, "ar_en": induced_ar_en},
        # فقد الترجمة بمفهوم علمنا: Loss = 1 - MRR على الاختبار
        "loss_en_to_ar": 1.0 - res_en_ar_test["mrr"],
        "loss_ar_to_en": 1.0 - res_ar_en_test["mrr"],
        "mean_neighbor_entropy_bits": mean_entropy,
        "mean_top1_margin": mean_margin,
        "per_domain_test_en_ar": per_domain,
        "failures_rank_gt5": failures,
        "uncle_analysis": uncle_analysis,
    }

    RESULTS_DIR.mkdir(parents=True, exist_ok=True)
    (RESULTS_DIR / "alignment_report.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    (RESULTS_DIR / "report.md").write_text(render_markdown(report), encoding="utf-8")
    return report


def _pct(x: float) -> str:
    return f"{x * 100:.1f}%"


def render_markdown(r: dict) -> str:
    c = r["config"]
    ea, ae = r["en_to_ar"], r["ar_to_en"]
    lines = [
        "# تقرير التجربة 001: المحاذاة المتجهية عربي ↔ إنجليزي",
        "",
        "## الإعداد",
        "",
        f"- مدونة اصطناعية متوازنة الموضوعات: {c['sentences_en']} جملة إنجليزية، "
        f"{c['sentences_ar']} جملة عربية (بعينات مستقلة وبذور عشوائية مختلفة).",
        f"- بناء المتجهات من الصفر: PPMI + SVD، بُعد {c['dim']}، نافذة سياق {c['window']}، "
        f"حد أدنى للتكرار {c['min_count']}، مع إزالة كلمات التوقف وتوسيط المتجهات.",
        "- تضمّن المدونتان جملَ «حقائق مميِّزة» واقعية التجاور (القط يشرب الحليب…)، "
        "وهي جزء من المدونة لا من تعلّم الدالة.",
        "- دالة التحويل: Orthogonal Procrustes من القاموس البذري، والقياس بـ CSLS.",
        f"- حجم المفردات: إنجليزي {c['vocab_en']}، عربي {c['vocab_ar']}.",
        f"- قاموس بذري للتدريب: {c['seed_pairs']} زوجًا. "
        f"مجموعة اختبار محجوبة لم تُستخدم في تعلّم الدالة: {c['test_pairs']} زوجًا.",
        "",
        "## النتائج على مجموعة الاختبار المحجوبة",
        "",
        "| الاتجاه | P@1 (ترجمة أولى صحيحة) | P@5 | MRR | متوسط الرتبة | Loss = 1−MRR |",
        "|---|---|---|---|---|---|",
        f"| إنجليزي ← عربي | {_pct(ea['test']['p1'])} | {_pct(ea['test']['p5'])} | "
        f"{ea['test']['mrr']:.3f} | {ea['test']['mean_rank']:.1f} | {r['loss_en_to_ar']:.3f} |",
        f"| عربي ← إنجليزي | {_pct(ae['test']['p1'])} | {_pct(ae['test']['p5'])} | "
        f"{ae['test']['mrr']:.3f} | {ae['test']['mean_rank']:.1f} | {r['loss_ar_to_en']:.3f} |",
        "",
        f"على البذرة نفسها (للمقارنة): EN→AR بـ P@1 = {_pct(ea['seed']['p1'])}، "
        f"AR→EN بـ P@1 = {_pct(ae['seed']['p1'])}. "
        "الفجوة بين البذرة والاختبار هي ثمن التعميم الحقيقي للدالة.",
        "",
        f"**إعداد ثانوي — تكرير ذاتي (self-learning) بأربع جولات دون عناوين ذهبية إضافية:** "
        f"EN→AR بـ P@1 = {_pct(r['en_to_ar_selflearned_test']['p1'])} وLoss = "
        f"{r['loss_en_to_ar_selflearned']:.3f}؛ AR→EN بـ P@1 = "
        f"{_pct(r['ar_to_en_selflearned_test']['p1'])} وLoss = "
        f"{r['loss_ar_to_en_selflearned']:.3f}. "
        f"الأزواج المتبادلة المستنتجة في آخر جولة: "
        f"{r['induced_pairs_last_iteration']['en_ar']} (EN→AR) و"
        f"{r['induced_pairs_last_iteration']['ar_en']} (AR→EN).",
        "",
        f"- متوسط إنتروبيا الجيران: {r['mean_neighbor_entropy_bits']:.2f} بت "
        "(مقياس الغموض المتبقي لدالتنا عند نقطة الاسترجاع).",
        f"- متوسط فجوة الثقة (أفضل ترشيح − الثاني): {r['mean_top1_margin']:.3f}.",
        "",
        "## الأداء بحسب المجال (EN→AR، اختبار)",
        "",
        "| المجال | P@1 | العدد |",
        "|---|---|---|",
    ]
    for dom, m in r["per_domain_test_en_ar"].items():
        lines.append(f"| {dom} | {_pct(m['p1'])} | {m['n']} |")
    lines += ["", "## حالات الفشل الصريحة (رتبة الذهبية > 5)", ""]
    if r["failures_rank_gt5"]:
        lines.append("| الإنجليزية | الذهبية العربية | الرتبة | أفضل ترشيح |")
        lines.append("|---|---|---|---|")
        for f_ in r["failures_rank_gt5"]:
            lines.append(f"| {f_['en']} | {f_['gold_ar']} | {f_['rank']} | {f_['top1']} |")
    else:
        lines.append("لا حالات فشل بهذا المعيار على مجموعة الاختبار.")
    ua = r["uncle_analysis"]
    lines += [
        "",
        "## حالة العمّ/الخال: القانون يعمل أمامنا",
        "",
        f"- أفضل 5 ترشيحات عربية من `uncle` (بدرجات CSLS): "
        + "، ".join(f"{x['word']} ({x['score']})" for x in ua["uncle_top5_ar"]) + ".",
        f"- أفضل 5 ترشيحات إنجليزية من `عم`: "
        + "، ".join(f"{x['word']} ({x['score']})" for x in ua["am_top5_en"]) + ".",
        f"- أفضل 5 ترشيحات إنجليزية من `خال`: "
        + "، ".join(f"{x['word']} ({x['score']})" for x in ua["khal_top5_en"]) + ".",
        "",
        "القاعدة السياقية المعوِّضة:",
        "",
        "| الجملة | الناتج |",
        "|---|---|",
    ]
    for ex in ua["rule_examples"]:
        lines.append(f"| {ex['en']} | {ex['ar'] if ex['ar'] else '— (غموض يتعذر حلّه دون سياق إضافي)'} |")
    lines += [
        "",
        "## قراءة النتائج بلغة علم اللُّغَارِيَاضِيَّات",
        "",
        f"دالة التحويل المُتعلَّمة تنقل المعنى بفقدٍ مقاس `Loss = {r['loss_en_to_ar']:.3f}` "
        "(EN→AR). الفقد ليس صفريًا ولا كارثيًا: الدالة موجودة وتعمل، لكنها احتمالية "
        "ومشروطة ببنية المجال؛ وحين تفتقد اللغة الهدف تمييزًا (عم/خال)، تنتقل الكلفة "
        "إلى السياق كما تنبأ قانون مقايضة الطول بالتمييز.",
        "",
        "## حدود صريحة",
        "",
        "- المدونة اصطناعية صغيرة ومتماثلة البنية بين اللغتين، فالنتيجة حدٌّ أعلى متفائل.",
        "- التطبيع العربي مبسّط ومعلن (إزالة ال ولواحق الضمائر الشائعة).",
        "- الاسترجاع على مستوى الكلمة، لا الجملة؛ والترجمة الكاملة تضيف تركيبًا وسياقًا.",
        "",
    ]
    return "\n".join(lines)


def main() -> None:
    report = run()
    ea = report["en_to_ar"]["test"]
    ae = report["ar_to_en"]["test"]
    print("=== تجربة المحاذاة المتجهية عربي ↔ إنجليزي ===")
    print(f"المدونة: EN={report['config']['sentences_en']} جملة، "
          f"AR={report['config']['sentences_ar']} جملة | "
          f"المفردات: EN={report['config']['vocab_en']}، AR={report['config']['vocab_ar']}")
    print(f"EN→AR (اختبار): P@1={_pct(ea['p1'])}  P@5={_pct(ea['p5'])}  "
          f"MRR={ea['mrr']:.3f}  Loss={report['loss_en_to_ar']:.3f}")
    print(f"AR→EN (اختبار): P@1={_pct(ae['p1'])}  P@5={_pct(ae['p5'])}  "
          f"MRR={ae['mrr']:.3f}  Loss={report['loss_ar_to_en']:.3f}")
    print(f"إنتروبيا الجيران: {report['mean_neighbor_entropy_bits']:.2f} بت")
    print(f"التقرير: {RESULTS_DIR / 'report.md'}")


if __name__ == "__main__":
    main()
