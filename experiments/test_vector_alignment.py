#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""اختبارات وحدة لتجربة المحاذاة المتجهية (تعمل بـ unittest دون pytest).

التشغيل من جذر المستودع:
    python -m unittest experiments.test_vector_alignment -v
أو:
    python experiments/test_vector_alignment.py
"""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import numpy as np  # noqa: E402
import vector_alignment as va  # noqa: E402


class TestArabicNormalization(unittest.TestCase):
    def test_definite_article(self):
        self.assertEqual(va.normalize_ar_token("الكلب"), "كلب")
        self.assertEqual(va.normalize_ar_token("الشمس"), "شمس")
        self.assertEqual(va.normalize_ar_token("الأب"), "اب")

    def test_pronoun_suffix(self):
        self.assertEqual(va.normalize_ar_token("يده"), "يد")
        self.assertEqual(va.normalize_ar_token("قدمه"), "قدم")

    def test_clitic_prefix(self):
        self.assertEqual(va.normalize_ar_token("بالقلم"), "قلم")

    def test_feminine_adjective_variant(self):
        self.assertEqual(va.normalize_ar_token("قوية"), "قوي")
        self.assertEqual(va.normalize_ar_token("كبيرة"), "كبير")


class TestProcrustes(unittest.TestCase):
    def test_recovers_known_rotation(self):
        rng = np.random.default_rng(7)
        X = rng.normal(size=(60, 10))
        Q, _ = np.linalg.qr(rng.normal(size=(10, 10)))
        Y = X @ Q
        W = va.fit_procrustes(X, Y)
        np.testing.assert_allclose(X @ W, Y, atol=1e-8)


class TestRetrieval(unittest.TestCase):
    def test_rank_identity_embeddings(self):
        emb = {
            "a": np.array([1.0, 0.0, 0.0]),
            "b": np.array([0.0, 1.0, 0.0]),
            "c": np.array([0.0, 0.0, 1.0]),
        }
        self.assertEqual(va.retrieval_rank(emb["b"], emb, "b"), 1)
        self.assertIsNone(va.retrieval_rank(emb["b"], emb, "missing"))

    def test_evaluate_csls_perfect_when_spaces_identical(self):
        emb = {
            "x": np.array([1.0, 0.0]),
            "y": np.array([0.0, 1.0]),
            "z": np.array([0.7, 0.7]) / np.sqrt(0.98),
        }
        m = va.evaluate_csls([("x", "x"), ("y", "y"), ("z", "z")], emb, emb, np.eye(2))
        self.assertEqual(m["p1"], 1.0)
        self.assertEqual(m["mrr"], 1.0)


class TestUncleRule(unittest.TestCase):
    def test_mother_side(self):
        self.assertEqual(
            va.disambiguate_uncle_en("uncle is the brother of the mother".split()), "خال")

    def test_father_side(self):
        self.assertEqual(
            va.disambiguate_uncle_en("uncle is the brother of the father".split()), "عم")

    def test_no_context_is_ambiguous(self):
        self.assertIsNone(va.disambiguate_uncle_en("my uncle lives abroad".split()))


class TestCorpusAndSplit(unittest.TestCase):
    def test_corpus_contains_uncle_tokens(self):
        en = va.generate_corpus("en", seed=5, scale=1)
        ar = va.generate_corpus("ar", seed=6, scale=1)
        en_tokens = {t for s in en for t in s}
        ar_tokens = {t for s in ar for t in s}
        self.assertIn("uncle", en_tokens)
        self.assertTrue({"عم", "خال"} & ar_tokens)

    def test_seed_test_split_disjoint_and_complete(self):
        seed, test = va.split_seed_test()
        self.assertTrue({s for s, _ in seed}.isdisjoint({s for s, _ in test}))
        self.assertEqual(len(seed) + len(test), len(va.CONCEPTS))


if __name__ == "__main__":
    unittest.main(verbosity=2)
