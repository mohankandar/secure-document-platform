"""Tests for ts_traps.py's pure parts (no poppler, no tesseract): python ts_traps_test.py"""
import json, os, sys, tempfile, unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ts_traps as T  # noqa: E402


def w(text, x0, y0, x1=None, y1=None):
    return (text, x0, y0, x1 if x1 is not None else x0 + 0.05, y1 if y1 is not None else y0 + 0.01)


class Matching(unittest.TestCase):
    def test_distance(self):
        self.assertEqual(T.distance('123456789', '123456789'), 0)
        self.assertEqual(T.distance('123456789', '123A56789'), 1)
        self.assertEqual(T.distance('123456789', '12345678'), 1)

    def test_value_split_over_words_on_one_line(self):
        words = [w('SSN:', 0.1, 0.2), w('900-12', 0.2, 0.2), w('-3456', 0.3, 0.2)]
        box = T.place(words, '900-12-3456', False)
        self.assertIsNotNone(box)
        self.assertAlmostEqual(box[0], 0.2 - T.PAD, places=4)

    def test_words_on_another_line_do_not_join(self):
        words = [w('900-12', 0.2, 0.2), w('-3456', 0.3, 0.5)]
        self.assertIsNone(T.place(words, '900-12-3456', False))

    def test_text_layer_is_exact_ocr_allows_one_in_eight(self):
        words = [w('4111 1111 1111 1I1X', 0.1, 0.1)]
        self.assertIsNone(T.place(words, '4111111111111111', False))
        self.assertIsNotNone(T.place(words, '4111111111111111', True))

    def test_ocr_slack_is_not_unlimited(self):
        self.assertIsNone(T.place([w('4111XX11X1111111', 0.1, 0.1)], '4111111111111111', True))

    def test_short_values_are_never_matched_loosely(self):
        self.assertIsNone(T.place([w('124', 0.1, 0.1)], '123', True))
        self.assertIsNotNone(T.place([w('123', 0.1, 0.1)], '123', True))

    def test_box_stays_on_the_page(self):
        box = T.place([w('123456789', 0.0, 0.0, 1.0, 0.02)], '123456789', False)
        self.assertTrue(all(0 <= v <= 1 for v in box))
        self.assertLessEqual(box[0] + box[2], 1.0)


class HeldBack(unittest.TestCase):
    def test_held_back_part_is_refused(self):
        with tempfile.TemporaryDirectory() as tmp:
            with open(os.path.join(tmp, '_index.json'), 'w', encoding='utf-8') as f:
                json.dump(dict(set='ts1h', contracts=[], documents=[]), f)
            with self.assertRaises(SystemExit):
                T.pick(tmp)


if __name__ == '__main__':
    unittest.main(argv=[sys.argv[0]])
