#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""اختبارات وحدة لتجربة منحنيات التعلم (Experiment 003)."""

import math
import random
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import learning_curves as lc  # noqa: E402


class TestFingerprint(unittest.TestCase):
    def test_zero_entropy_for_constant_corpus(self):
        corpus = [["a", "a"], ["a", "a"]]
        fp = lc.fingerprint(corpus)
        self.assertAlmostEqual(fp["unigram_entropy_bits"], 0.0)
        self.assertAlmostEqual(fp["bigram_conditional_entropy_bits"], 0.0)
        self.assertEqual(fp["types"], 1)

    def test_uniform_binary_entropy_is_one_bit(self):
        corpus = [["a", "b"], ["b", "a"], ["a", "b"], ["b", "a"]]
        fp = lc.fingerprint(corpus)
        self.assertAlmostEqual(fp["unigram_entropy_bits"], 1.0, places=9)

    def test_counts(self):
        corpus = [["the", "cat"], ["the", "dog"]]
        fp = lc.fingerprint(corpus)
        self.assertEqual(fp["sentences"], 2)
        self.assertEqual(fp["tokens"], 4)
        self.assertEqual(fp["types"], 3)
        self.assertAlmostEqual(fp["avg_sentence_tokens"], 2.0)


class TestSampling(unittest.TestCase):
    def test_sample_seed_size_and_uniqueness(self):
        pairs = [(f"s{i}", f"t{i}") for i in range(20)]
        sub = lc.sample_seed(pairs, 5, random.Random(1))
        self.assertEqual(len(sub), 5)
        self.assertEqual(len(set(sub)), 5)

    def test_sample_seed_caps_at_available(self):
        pairs = [(f"s{i}", f"t{i}") for i in range(3)]
        sub = lc.sample_seed(pairs, 99, random.Random(1))
        self.assertEqual(len(sub), 3)

    def test_subsample_corpus_fraction(self):
        corpus = [[str(i)] for i in range(100)]
        sub = lc.subsample_corpus(corpus, 0.25, seed=42)
        self.assertEqual(len(sub), 25)
        # حتمية البذرة
        sub2 = lc.subsample_corpus(corpus, 0.25, seed=42)
        self.assertEqual(sub, sub2)


if __name__ == "__main__":
    unittest.main(verbosity=2)
