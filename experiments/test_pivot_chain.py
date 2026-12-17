#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""اختبارات وحدة لتجربة السلسلة الوسيطة (Experiment 004)."""

import math
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import numpy as np  # noqa: E402
import pivot_chain as pc  # noqa: E402
import sentence_translation as st  # noqa: E402


class TestPivotLexicon(unittest.TestCase):
    def test_merged_concepts_share_form(self):
        self.assertEqual(pc.pivot_form("cat"), pc.pivot_form("dog"))
        self.assertEqual(pc.pivot_form("father"), pc.pivot_form("mother"))
        self.assertEqual(pc.pivot_form("red"), pc.pivot_form("blue"))
        self.assertEqual(pc.pivot_form("blue"), pc.pivot_form("white"))

    def test_unmerged_forms_unique(self):
        enrol = [pc.pivot_form(en) for en in pc.PIVOT_LEXICON if en not in pc.MERGED_EN2FORM]
        self.assertEqual(len(enrol), len(set(enrol)))

    def test_expected_bits_pair_group(self):
        bits = pc.expected_loss_bits({"a": "x", "b": "x", "c": "y", "d": "y"})
        self.assertAlmostEqual(bits, 1.0)

    def test_expected_bits_color_group(self):
        form_map = {c: "k" for c in ["r", "g", "b", "w", "k", "y"]}
        form_map.update({"u1": "u1f", "u2": "u2f"})
        expected = (6 / 8) * math.log2(6)
        self.assertAlmostEqual(pc.expected_loss_bits(form_map), expected)

    def test_representative_is_first_group_member(self):
        self.assertEqual(pc.representative_en(pc.pivot_form("dog")), "cat")
        self.assertEqual(pc.representative_en(pc.pivot_form("mother")), "father")


class TestPivotFrames(unittest.TestCase):
    def test_frame_to_pivot_and_parse_group_recovery(self):
        f = st.parse_en("the student reads the book at school".split())
        pz_toks = pc.frame_to_pivot(f)
        pz = pc.parse_pivot(pz_toks)
        self.assertEqual(pz["subject"], pc.pivot_form("student"))
        self.assertEqual(pz["verb"], pc.pivot_form("reads"))  # skr المدموجة (reads/writes)
        self.assertEqual(pz["object"], pc.pivot_form("book"))

    def test_uncle_side_lost_in_pivot(self):
        f = st.parse_en("uncle is the brother of the mother".split())
        pz = pc.parse_pivot(pc.frame_to_pivot(f))
        self.assertEqual(pz["relative"], "par")  # الأب والأم كلاهما par
        en_frame = pc.pivot_frame_to_en_frame(pz)
        self.assertEqual(en_frame["relative"], "father")  # الافتراضي يخسر جهة الأم

    def test_corpus_generation_returns_tokens(self):
        corpus = pc.generate_pivot_corpus(seed=1, scale=1)
        self.assertTrue(corpus)
        flat = {t for s in corpus for t in s}
        self.assertIn(pc.pivot_form("cat"), flat)
        self.assertIn("avun", flat)


class TestDiscreteChainToy(unittest.TestCase):
    def test_identity_chain_is_perfect(self):
        words = ["a", "b", "c"]
        vec = {w: np.eye(3)[i] for i, w in enumerate(words)}
        pairs = [(w, w) for w in words]
        scores = np.eye(3)
        preds = pc.discrete_chain_predict(pairs, scores, words, words,
                                          scores, words, words)
        self.assertEqual(pc.accuracy(preds, pairs), 1.0)
        _ = vec  # (توثيق أن المتجهات وحدوية)


if __name__ == "__main__":
    unittest.main(verbosity=2)
