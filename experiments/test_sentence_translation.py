#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""اختبارات وحدة لتجربة ترجمة الجمل (Experiment 002)."""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import sentence_translation as st  # noqa: E402
import vector_alignment as va  # noqa: E402


class TestParseEn(unittest.TestCase):
    def test_basic_frame(self):
        f = st.parse_en("the big cat runs fast in the garden today".split())
        # ملاحظة: big/fast صفتان؛ الفاعل cat والفعل runs
        self.assertEqual(f["subject"], "cat")
        self.assertEqual(f["verb"], "runs")
        self.assertEqual(f["place"], 0)   # in the garden
        self.assertEqual(f["time"], 3)    # today

    def test_object_and_relative(self):
        f = st.parse_en("the child plays with the mother at home".split())
        self.assertEqual(f["subject"], "child")
        self.assertEqual(f["relative"], "mother")

    def test_uncle_def_mother_side(self):
        f = st.parse_en("uncle is the brother of the mother".split())
        self.assertEqual(f["subject"], "uncle")
        self.assertEqual(f["relative"], "mother")
        self.assertEqual(f["kind"], "uncle_def")


class TestGeneration(unittest.TestCase):
    def test_frame_to_ar_uncle_mother_is_khal(self):
        f = st.parse_en("uncle is the brother of the mother".split())
        ar, ambiguous = st.frame_to_ar(f)
        self.assertIn("الخال", ar)
        self.assertFalse(ambiguous)

    def test_frame_to_ar_uncle_without_context_ambiguous(self):
        f = st.parse_en("uncle runs fast".split())
        # بلا father/mother في الجملة: الغموض يُعلَّم لا يُخفى
        _, ambiguous = st.frame_to_ar(f)
        self.assertTrue(ambiguous)

    def test_roundtrip_preserves_slots_en_ar_en(self):
        src = "the student reads the book at school in the morning"
        f1 = st.parse_en(src.split())
        ar_str, _ = st.frame_to_ar(f1)
        f2 = st.parse_ar(va.tokenize(ar_str, "ar"))
        match, present = st.compare_frames(f1, f2)
        self.assertEqual(match, present)
        en_str, _ = st.frame_to_en(f2)
        f3 = st.parse_en(en_str.split())
        match2, present2 = st.compare_frames(f1, f3)
        self.assertEqual(match2, present2)

    def test_roundtrip_ar_en_ar(self):
        src = "القط يأكل السمكة في الحديقة اليوم"
        f1 = st.parse_ar(va.tokenize(src, "ar"))
        self.assertEqual(f1["subject"], "cat")
        self.assertEqual(f1["verb"], "eats")
        self.assertEqual(f1["object"], "fish")
        en_str, _ = st.frame_to_en(f1)
        f2 = st.parse_en(en_str.split())
        match, present = st.compare_frames(f1, f2)
        self.assertEqual(match, present)


class TestVectorBaselineSmoke(unittest.TestCase):
    def test_vector_translate_keeps_function_words(self):
        # نموذج مصغر حقيقي: متجهات من مدونة صغيرة وتحويل بذري كامل
        corpus_en = va.generate_corpus("en", seed=3, scale=1)
        corpus_ar = va.generate_corpus("ar", seed=4, scale=1)
        stop_en = {va.normalize_token(w, "en") for w in va.STOPWORDS["en"]}
        stop_ar = {va.normalize_token(w, "ar") for w in va.STOPWORDS["ar"]}
        emb_en, _ = va.build_embeddings(corpus_en, dim=8, window=3, min_count=3, stopwords=stop_en)
        emb_ar, _ = va.build_embeddings(corpus_ar, dim=8, window=3, min_count=3, stopwords=stop_ar)
        emb_en = va.center_embeddings(emb_en)
        emb_ar = va.center_embeddings(emb_ar)
        seed_pairs, _ = va.split_seed_test()
        seed_pairs = [(s, t) for s, t in seed_pairs if s in emb_en and t in emb_ar]
        import numpy as np
        W = va.fit_procrustes(np.stack([emb_en[s] for s, _ in seed_pairs]),
                              np.stack([emb_ar[t] for _, t in seed_pairs]))
        _, tgt_words, scores = va.csls_scores(emb_en, emb_ar, W)
        model = {"emb_en": emb_en, "emb_ar": emb_ar,
                 "en_src_words": list(emb_en.keys()), "ar_tgt_words": tgt_words,
                 "en_scores": scores,
                 "ar_src_words": list(emb_ar.keys()), "en_tgt_words": list(emb_en.keys()),
                 "ar_scores": scores[:len(emb_ar), :len(emb_en)] if scores.shape[0] >= len(emb_ar) else scores}
        out = st.vector_translate("the cat eats the fish in the garden".split(), "en_ar", model)
        self.assertTrue(out)
        self.assertIn("في", out)  # in -> في عبر خريطة الدوال


if __name__ == "__main__":
    unittest.main(verbosity=2)
