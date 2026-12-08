"""Task 0256: tests for the varied training pages, the held-out guard and the trainer's encoding.

    python -I test_labeller_train.py

The model tests build a tiny untrained ModernBERT from a config (nothing is downloaded) and are skipped when torch or
transformers is not installed (the standard-library tests always run).
"""
import math
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import varied_pages as vp  # noqa: E402
import train_labeller as tl  # noqa: E402

lp = vp.lp


def word(text, tag, left, top, width=0.04, height=0.015, conf=1.0):
    return {"text": text, "tag": tag, "box": [left, top, width, height], "conf": conf}


def tilted(words, degrees):
    """The words turned about the page's centre, as ``mess`` does."""
    a = math.radians(degrees)
    out = []
    for w in words:
        left, top, width, height = w["box"]
        cx, cy = left + width / 2 - 0.5, (top + height / 2 - 0.5) * (lp.PAGE_H / lp.PAGE_W)
        nx = cx * math.cos(a) - cy * math.sin(a) + 0.5
        ny = (cx * math.sin(a) + cy * math.cos(a)) / (lp.PAGE_H / lp.PAGE_W) + 0.5
        out.append(dict(w, box=[nx - width / 2, ny - height / 2, width, height]))
    return out


class VariedPages(unittest.TestCase):

    def test_pages_are_valid_and_made_again_exactly(self):
        first = list(vp.make_set(vp.TRAIN_SEED_BASE, 40, 101))
        again = list(vp.make_set(vp.TRAIN_SEED_BASE, 40, 101))
        self.assertEqual([vp.page_hash(r) for r in first], [vp.page_hash(r) for r in again])
        self.assertEqual(40, len({vp.page_hash(r) for r in first}), "every page differs")
        for r in first:
            self.assertEqual([], lp.check_record(r), r["code"])
            for w in r["words"]:
                self.assertTrue(0 <= w["conf"] <= 1)

    def test_v1_is_unchanged_and_v2_draws_more_header_rows_and_tables(self):
        v1 = [vp.page_hash(r) for r in vp.make_set(vp.TRAIN_SEED_BASE, 5, 101)]
        again = [vp.page_hash(r) for r in vp.make_set(vp.TRAIN_SEED_BASE, 5, 101, "v1")]
        self.assertEqual(v1, again)
        self.assertEqual((0.35, 0.52, 0.70, 0.82, 0.90), vp.MIXES["v1"], "training 1's pages can be made again")
        lo1, ab1, hd1, tb1, _ = vp.MIXES["v1"]
        lo2, ab2, hd2, tb2, _ = vp.MIXES["v2"]
        self.assertGreater(hd2 - ab2, hd1 - ab1, "more header rows")
        self.assertGreater(tb2 - hd2, tb1 - hd1, "more tables")
        for r in vp.make_set(vp.TRAIN_SEED_BASE, 20, 101, "v2"):
            self.assertEqual([], lp.check_record(r))

    def test_training_4_leaves_v1_and_v2_pages_as_they_were(self):
        # Hashes taken before mix v3 was added (7 Dec): held-out and checking pages (v1) and training 2-3's (v2) are the
        # same pages, so scores stay comparable.
        before = {("v1", 13): "199cf83969dbb639", ("v1", 1_000_003): "1f77a739ea6bff0f",
                  ("v1", 9_000_007): "445eeca79fd0877b", ("v2", 13): "c814250039915ecf",
                  ("v2", 1_000_003): "51e4f07488112b89", ("v2", 9_000_007): "a2dbeb893305ed89"}
        for (mix, seed), h in before.items():
            self.assertEqual(h, vp.page_hash(vp.mess(vp.varied_page("LVP101-007", seed, mix), seed))[:16], (mix, seed))

    def test_v3_adds_look_alikes_under_other_labels_and_pair_rows(self):
        pages = list(vp.make_set(vp.TRAIN_SEED_BASE, 120, 101, "v3"))
        for r in pages:
            self.assertEqual([], lp.check_record(r), r["code"])
        look = sum(1 for r in pages for w in r["words"] if w["tag"].endswith("OTHER_ID-VALUE"))
        v2 = sum(1 for r in vp.make_set(vp.TRAIN_SEED_BASE, 120, 101, "v2") for w in r["words"]
                 if w["tag"].endswith("OTHER_ID-VALUE"))
        self.assertGreater(look, v2 * 1.2, "more look-alike values than v2")
        # a look-alike label's words are O: no sensitive LABEL tag on a training-4 label word that no kind uses
        for r in pages:
            for w in r["words"]:
                if w["text"] in ("Promo", "Claim", "Permit", "Suite", "Qty"):
                    self.assertEqual("O", w["tag"], w["text"])
        # a spaced sensitive value: a B- then I- digit group of the same kind
        spaced = [a for r in pages for a, b in zip(r["words"], r["words"][1:])
                  if a["tag"].startswith("B-") and a["tag"].endswith("-VALUE") and b["tag"] == "I-" + a["tag"][2:]
                  and a["text"].isdigit() and b["text"].isdigit() and a["tag"][2:-6] in ("DL", "PASSPORT", "ACCOUNT")]
        self.assertTrue(spaced, "a licence, passport or account in digit groups")
        # never a date of birth cut into digit groups by the pair row (training 4's fault); pages before the mess,
        # which may split any word
        for seed in range(vp.TRAIN_SEED_BASE, vp.TRAIN_SEED_BASE + 300):
            ws = vp.varied_page("LVP101-001", seed, "v3")["words"]
            for a, b in zip(ws, ws[1:]):
                if a["text"].isdigit() and b["text"].isdigit() and b["tag"] == "I-DOB-VALUE":
                    self.fail((seed, a["text"], b["text"]))

    def test_negative_values_take_the_shapes_of_the_kinds_they_imitate(self):
        v = vp.VariedValues(7)
        self.assertEqual({3, 4}, {len(v.negative("NEG_SHORT")) for _ in range(200)}, "CVV and PIN shaped")
        nines = [v.negative("NEG_NINE") for _ in range(400)]
        self.assertTrue(any(len(n) == 10 and n[2] == "-" for n in nines), "EIN shaped")
        self.assertTrue(any(n.startswith("9") and n.count("-") == 2 for n in nines), "ITIN shaped")
        self.assertTrue(any(n.isdigit() and len(n) == 9 for n in nines), "passport shaped")
        grouped = v.spaced("D12345678")
        self.assertTrue(grouped.startswith("D") and " " in grouped and grouped.replace(" ", "") == "D12345678")
        self.assertEqual("1234", v.spaced("1234"), "too short to group")
        self.assertEqual("OTHER_ID", vp._value_tag_class("NEG_SHORT"))

    def test_training_5_leaves_v3_pages_as_they_were(self):
        # Hashes taken before mix v4 was added (7 Dec 21:00): training 4b's pages can be made again.
        before = {13: "f9d15b177034339f", 1_000_003: "e0f554e8f600541e", 1_000_011: "e336dafb1b337217",
                  9_000_007: "9f0bd2ebe96f58f8"}
        for seed, h in before.items():
            self.assertEqual(h, vp.page_hash(vp.mess(vp.varied_page("LVP101-007", seed, "v3"), seed))[:16], seed)

    def _v4_pages(self, kind, count=400):
        """Unmessed v4 pages of one of training 5's kinds (0 check, 1 W-2, 2 ID card, 3 no value)."""
        import random
        out = []
        for seed in range(vp.TRAIN_SEED_BASE, vp.TRAIN_SEED_BASE + count):
            c = random.Random(seed * 7 + 4).random()
            if c < vp.V4_PAGES[-1] and next(i for i, b in enumerate(vp.V4_PAGES) if c < b) == kind:
                out.append(vp.varied_page("LVP101-001", seed, "v4"))
        self.assertTrue(out, kind)
        return out

    def _v5_pages(self, kind, count=600):
        """Unmessed v5 pages of one of training 6's kinds (0 check v5, 1 card form, 2 last four in a sentence)."""
        import random
        out = []
        for seed in range(vp.TRAIN_SEED_BASE, vp.TRAIN_SEED_BASE + count):
            c = random.Random(seed * 11 + 5).random()
            if c < vp.V5_PAGES[-1] and next(i for i, b in enumerate(vp.V5_PAGES) if c < b) == kind:
                out.append(vp.varied_page("LVP101-001", seed, "v5"))
        self.assertTrue(out, kind)
        return out

    @staticmethod
    def _values(record, kind):
        """The tagged values of one kind, each as its words joined."""
        found, cur = [], None
        for w in record["words"]:
            if w["tag"] == f"B-{kind}-VALUE":
                cur = [w["text"]]
                found.append(cur)
            elif w["tag"] == f"I-{kind}-VALUE" and cur is not None:
                cur.append(w["text"])
            else:
                cur = None
        return [" ".join(v) for v in found]

    def test_v5_check_pages_tag_only_the_routing_and_account(self):
        for record in self._v5_pages(0):
            self.assertEqual([], lp.check_record(record))
            kinds = {w["tag"].split("-")[1] for w in record["words"] if w["tag"] != "O"}
            self.assertEqual({"ROUTING", "ACCOUNT"}, kinds, record["seed"])
            # One account, on the bottom line and maybe the slip. The bottom line's copy carries its closing mark, and
            # some mark stand-ins are digits as OCR reads them ("11"): the slip's copy is the bottom line's, less it.
            accounts = ["".join(c for c in a if c.isdigit()) for a in self._values(record, "ACCOUNT")]
            shortest = min(accounts, key=len)
            self.assertTrue(all(a.startswith(shortest) and len(a) - len(shortest) <= 2 for a in accounts),
                            record["seed"])

    def test_v5_card_forms_tag_the_card_once_and_never_its_last_four(self):
        for record in self._v5_pages(1):
            self.assertEqual([], lp.check_record(record))
            cards = self._values(record, "CARD")
            self.assertEqual(1, len(cards), record["seed"])
            last4 = "".join(c for c in cards[0] if c.isdigit())[-4:]
            for w in record["words"]:
                if ("CARD" not in w["tag"] and w["text"].endswith(last4)
                        and len("".join(c for c in w["text"] if c.isdigit())) == 4):
                    self.assertEqual("O", w["tag"], record["seed"])
            self.assertEqual(1, len(self._values(record, "CVV")), record["seed"])

    def test_v5_last_four_in_a_sentence_is_never_tagged(self):
        for record in self._v5_pages(2):
            self.assertEqual([], lp.check_record(record))
            words = record["words"]
            for i, w in enumerate(words[:-1]):
                if w["text"] == "in" and words[i - 1]["text"] == "ending":
                    self.assertEqual("O", words[i + 1]["tag"], record["seed"])
            self.assertFalse(any("X" in v for v in self._values(record, "SSN")), record["seed"])

    def test_v4_check_pages_tag_routing_and_account_on_the_bottom_line_never_the_check_number(self):
        for record in self._v4_pages(0):
            self.assertEqual([], lp.check_record(record))
            tags = {w["tag"] for w in record["words"]}
            self.assertIn("B-ROUTING-VALUE", tags)
            self.assertIn("B-ACCOUNT-VALUE", tags)
            # the check number (printed top right, and again on the bottom line) is never tagged
            words = record["words"]
            number = next(w["text"] for w in words if w["text"].isdigit() and 101 <= int(w["text"]) <= 9999)
            self.assertTrue(all(w["tag"] == "O" for w in words if w["text"] == number), record["seed"])

    def test_v4_w2_pages_tag_the_ssn_and_ein_boxes_only(self):
        for record in self._v4_pages(1):
            self.assertEqual([], lp.check_record(record))
            values = [w["tag"][2:] for w in record["words"] if w["tag"].startswith("B-") and "VALUE" in w["tag"]]
            self.assertEqual(1, values.count("SSN-VALUE"), record["seed"])
            self.assertEqual(1, values.count("EIN-VALUE"), record["seed"])
            self.assertEqual({"SSN-VALUE", "EIN-VALUE", "OTHER_ID-VALUE"}, set(values), "wage boxes are not tagged")

    def test_v4_id_cards_and_no_value_pages(self):
        for record in self._v4_pages(2):
            values = [w["tag"][2:] for w in record["words"] if w["tag"].startswith("B-") and "VALUE" in w["tag"]]
            self.assertEqual(1, values.count("DOB-VALUE"))
            self.assertEqual(2, values.count("OTHER_DATE-VALUE"), "issue and expiry beside the DOB")
        for record in self._v4_pages(3):
            self.assertEqual({"O"}, {w["tag"] for w in record["words"]}, "no value on a no-value page")

    def test_every_class_and_layout_appears(self):
        pages = list(vp.make_set(vp.TRAIN_SEED_BASE, 200, 101))
        seen = {w["tag"][2:] for r in pages for w in r["words"] if w["tag"].startswith("B-")}
        for cls in lp.KINDS:
            self.assertIn(cls + "-VALUE", seen)
            self.assertIn(cls + "-LABEL", seen)
        for cls in lp.VALUE_ONLY:
            self.assertIn(cls + "-VALUE", seen)
            self.assertNotIn(cls + "-LABEL", seen, "a look-alike's label is O (section 3)")

    def test_mess_keeps_each_tag_on_its_word(self):
        clean = vp.varied_page("LVP101-001", 77)
        messed = vp.mess(clean, 77)
        self.assertEqual([], lp.check_record(messed))
        # Spans keep their class: every value span read after mess is one of the clean page's classes.
        self.assertLessEqual({s[0] for s in lp.spans(messed)}, {s[0] for s in lp.spans(clean)})

    def test_mess_misreads_lower_the_confidence(self):
        for seed in range(1, 200):
            clean, messed = vp.varied_page("LVP101-001", seed), None
            messed = vp.mess(clean, seed)
            if len(messed["words"]) == len(clean["words"]):
                for a, b in zip(clean["words"], messed["words"]):
                    if a["text"] != b["text"]:
                        self.assertLess(b["conf"], 0.9)
                        return
        self.fail("no misread word in 200 pages")


class HeldOutGuard(unittest.TestCase):

    def manifest(self, base, count):
        return [{"seed": r["seed"], "hash": vp.page_hash(r)} for r in vp.make_set(base, count, 101)]

    def test_disjoint_sets_pass(self):
        self.assertEqual(20, vp.guard(self.manifest(vp.TRAIN_SEED_BASE, 20), self.manifest(vp.HELD_OUT_SEED_BASE, 20)))

    def test_a_shared_page_refuses(self):
        train = self.manifest(vp.TRAIN_SEED_BASE, 5)
        held = self.manifest(vp.HELD_OUT_SEED_BASE, 5)
        with self.assertRaises(vp.HeldOutMixUp):
            vp.guard(train + held[2:3], held)

    def test_a_shared_hash_under_another_seed_refuses(self):
        held = self.manifest(vp.HELD_OUT_SEED_BASE, 3)
        with self.assertRaises(vp.HeldOutMixUp):
            vp.guard([{"seed": 12, "hash": held[1]["hash"]}], held)

    def test_a_training_seed_in_the_held_out_range_refuses(self):
        with self.assertRaises(vp.HeldOutMixUp):
            vp.guard([{"seed": vp.HELD_OUT_SEED_BASE + 999_999, "hash": "x"}], [])


class ReadingOrder(unittest.TestCase):

    def test_a_tilted_header_row_keeps_labels_and_values_apart(self):
        """v6e-09's card row: "Credit Card #" left and "Exp." right, the values on the row below, turned 2.4 degrees."""
        words = tilted([
            word("Credit", "B-CARD-LABEL", 0.106, 0.231), word("Card", "I-CARD-LABEL", 0.150, 0.231, 0.03),
            word("#", "I-CARD-LABEL", 0.182, 0.231, 0.01), word("Exp.", "O", 0.562, 0.231, 0.034),
            word("4111", "B-CARD-VALUE", 0.105, 0.252), word("1111", "I-CARD-VALUE", 0.150, 0.252),
            word("1111", "I-CARD-VALUE", 0.195, 0.252), word("1111", "I-CARD-VALUE", 0.240, 0.252),
            word("09/28", "B-OTHER_DATE-VALUE", 0.562, 0.252),
        ], 2.4)
        lines = tl.reading_lines(words)
        for line in lines:
            parts = {words[i]["tag"].rsplit("-", 1)[-1] for i in line if words[i]["tag"] != "O"} | \
                    ({"LABEL"} if any(words[i]["text"] == "Exp." for i in line) else set())
            self.assertLessEqual(len(parts), 1, [words[i]["text"] for i in line])
        number = [ln for ln in lines if 4 in ln][0]
        self.assertEqual([4, 5, 6, 7], number, "the card number is one line, left to right")

    def test_a_straight_two_column_row_is_one_line(self):
        words = [word("SSN", "B-SSN-LABEL", 0.06, 0.20), word("123-45-6789", "B-SSN-VALUE", 0.12, 0.20, 0.1),
                 word("DOB", "B-DOB-LABEL", 0.55, 0.20), word("01/02/1980", "B-DOB-VALUE", 0.61, 0.20, 0.1)]
        self.assertEqual([[0, 1, 2, 3]], tl.reading_lines(words))


class Encoding(unittest.TestCase):

    @staticmethod
    def tok(text):
        return [10 + (ord(c) % 50) for c in text.strip()][:3]  # up to three tokens a word

    def test_each_words_tag_sits_on_its_first_token(self):
        record = vp.mess(vp.varied_page("LVP101-002", 5), 5)
        e = tl.encode(record, self.tok, 1, 2)
        self.assertEqual(len(e["ids"]), len(e["layout"]))
        self.assertEqual(len(e["ids"]), len(e["labels"]))
        for i, w in enumerate(record["words"]):
            f = e["first"][i]
            self.assertGreaterEqual(f, 0)
            self.assertEqual(tl.TAG_ID[w["tag"]], e["labels"][f])
        tagged = sum(1 for x in e["labels"] if x != tl.IGNORE)
        self.assertEqual(len(record["words"]), tagged, "one label per word, nothing else")

    def test_a_long_page_is_cut_and_the_cut_words_say_so(self):
        record = vp.varied_page("LVP101-003", 6)
        e = tl.encode(record, self.tok, 1, 2, max_tokens=64)
        self.assertLessEqual(len(e["ids"]), 64)
        self.assertIn(-1, e["first"])

    def test_layout_numbers_stay_in_their_tables(self):
        e = tl.encode(vp.mess(vp.varied_page("LVP101-004", 9), 9), self.tok, 1, 2)
        for place in e["layout"]:
            self.assertTrue(all(0 <= v <= tl.COORD for v in place[:4]))
            self.assertLessEqual(place[4], tl.MAX_LINES)
            self.assertLessEqual(place[5], tl.MAX_POS)
            self.assertLessEqual(place[6], 10)


class ColumnHeaders(unittest.TestCase):
    """Training 3 (design chat 14:38): each word carries its column label's line and place."""

    TABLE = [
        word("Account", "B-ACCOUNT-LABEL", 0.10, 0.10, 0.07), word("Number", "I-ACCOUNT-LABEL", 0.18, 0.10, 0.06),
        word("Member", "O", 0.50, 0.10, 0.06), word("ID", "O", 0.57, 0.10, 0.02),
        word("4471902355", "B-ACCOUNT-VALUE", 0.10, 0.13, 0.10), word("610050223", "B-OTHER_ID-VALUE", 0.50, 0.13, 0.09),
        word("4471902366", "B-ACCOUNT-VALUE", 0.10, 0.16, 0.10), word("610050224", "B-OTHER_ID-VALUE", 0.50, 0.16, 0.09),
    ]

    def headers(self, words):
        return tl.column_headers(words, tl.reading_lines(words))

    def test_a_value_under_a_header_points_at_it_past_the_values_between(self):
        h = self.headers(self.TABLE)
        self.assertIn(h[4], (0, 1), "first row, account column")
        self.assertIn(h[6], (0, 1), "second row: past the value above it")
        self.assertIn(h[5], (2, 3), "the column beside it has its own header")
        self.assertIn(h[7], (2, 3))

    def test_a_header_word_and_a_row_with_nothing_above_have_none(self):
        h = self.headers(self.TABLE)
        for i in range(4):
            self.assertNotIn(i, h, "nothing above the header row")
        lone = [word("SSN:", "B-SSN-LABEL", 0.1, 0.5), word("123-45-6789", "B-SSN-VALUE", 0.16, 0.5, 0.1)]
        self.assertEqual({}, self.headers(lone))

    def test_a_label_far_above_is_not_the_column_label(self):
        far = [word("Account", "O", 0.10, 0.10, 0.07), word("4471902355", "B-ACCOUNT-VALUE", 0.10, 0.10 + tl.HEADER_REACH + 0.05, 0.10)]
        self.assertEqual({}, self.headers(far))

    def test_the_encoding_carries_the_labels_line_and_place(self):
        record = {"words": self.TABLE}
        e = tl.encode(record, Encoding.tok, 1, 2)
        self.assertTrue(all(len(x) == tl.LAYOUT for x in e["layout"]))
        lines = tl.reading_lines(self.TABLE)
        where = {i: (n, pos) for n, line in enumerate(lines) for pos, i in enumerate(line)}
        value = e["layout"][e["first"][6]]
        header = self.headers(self.TABLE)[6]
        self.assertEqual([*where[header], 1], value[7:10])
        self.assertEqual([0, 0, 0], e["layout"][e["first"][0]][7:10], "the header word itself has none")


class Scoring(unittest.TestCase):

    def test_exact_spans_only(self):
        gold = ["B-SSN-LABEL", "B-SSN-VALUE", "O", "B-CARD-VALUE", "I-CARD-VALUE"]
        pred = ["B-SSN-LABEL", "B-SSN-VALUE", "O", "B-CARD-VALUE", "O"]
        s = tl.score([(gold, pred)])
        self.assertEqual(1.0, s["SSN-VALUE"]["recall"])
        self.assertEqual(0.0, s["CARD-VALUE"]["recall"], "half a card number is not found")
        self.assertEqual(0.0, s["CARD-VALUE"]["precision"])

    def test_a_card_split_in_two_or_its_tail_called_pin_is_still_covered(self):
        gold = ["B-CARD-VALUE", "I-CARD-VALUE", "I-CARD-VALUE", "I-CARD-VALUE"]
        split = ["B-CARD-VALUE", "I-CARD-VALUE", "B-CARD-VALUE", "B-PIN-VALUE"]
        c = tl.cover_score([(gold, split)])
        self.assertEqual(1, c["CARD"]["covered"])
        self.assertEqual(0.0, tl.score([(gold, split)])["CARD-VALUE"]["recall"], "the span score still counts it missed")

    def test_a_word_left_out_or_called_a_look_alike_is_not_covered(self):
        gold = ["B-SSN-VALUE", "O", "B-ACCOUNT-VALUE", "I-ACCOUNT-VALUE"]
        pred = ["B-OTHER_ID-VALUE", "O", "B-ACCOUNT-VALUE", "O"]
        c = tl.cover_score([(gold, pred)])
        self.assertEqual(0, c["SSN"]["covered"], "a look-alike tag leaves it readable")
        self.assertEqual(0, c["ACCOUNT"]["covered"], "one word left out leaves part of it readable")

    def test_a_look_alike_tagged_sensitive_counts_as_over_redaction(self):
        gold = ["B-OTHER_ID-VALUE", "I-OTHER_ID-VALUE", "B-OTHER_DATE-VALUE"]
        pred = ["B-SSN-VALUE", "O", "B-OTHER_DATE-VALUE"]
        c = tl.cover_score([(gold, pred)])
        self.assertEqual((1, 2), (c["OTHER_ID"]["tagged_sensitive"], c["OTHER_ID"]["words"]))
        self.assertEqual(0, c["OTHER_DATE"]["tagged_sensitive"])


class Offline(unittest.TestCase):

    def test_the_trainer_turns_the_hub_and_its_kernels_off(self):
        for key, value in tl.OFFLINE.items():
            self.assertEqual(value, os.environ.get(key), key)
        self.assertEqual("NO", tl.OFFLINE["USE_HUB_KERNELS"])


class BasePin(unittest.TestCase):

    def test_matching_files_pass_and_any_change_refuses(self):
        import hashlib
        import json
        import tempfile
        with tempfile.TemporaryDirectory() as d:
            data = b"weights"
            with open(os.path.join(d, "model.safetensors"), "wb") as f:
                f.write(data)
            pin = os.path.join(d, "pin.json")
            with open(pin, "w", encoding="utf-8") as f:
                json.dump({"name": "x", "files": {"model.safetensors": {
                    "size": len(data), "sha256": hashlib.sha256(data).hexdigest()}}}, f)
            self.assertEqual("x", tl.verify_base(d, pin)["name"])
            with open(os.path.join(d, "model.safetensors"), "wb") as f:
                f.write(b"weightz")
            with self.assertRaises(tl.BaseNotPinned):
                tl.verify_base(d, pin)
            os.remove(os.path.join(d, "model.safetensors"))
            with self.assertRaises(tl.BaseNotPinned):
                tl.verify_base(d, pin)

    def test_the_committed_pin_names_an_allowed_licence(self):
        import json
        with open(tl.BASE_PIN, encoding="utf-8") as f:
            pin = json.load(f)
        self.assertIn(pin["licence"], ("Apache-2.0", "MIT"))
        self.assertIn("model.safetensors", pin["files"])
        self.assertEqual(40, len(pin["revision"]))


try:
    import torch
    from torch import nn
    from transformers import AutoModel, ModernBertConfig
except ImportError:  # the standard-library tests still run
    torch = None


@unittest.skipIf(torch is None, "torch and transformers not installed")
class TinyModel(unittest.TestCase):

    def model(self):
        config = ModernBertConfig(vocab_size=64, hidden_size=32, intermediate_size=64, num_hidden_layers=2,
                                  num_attention_heads=2, max_position_embeddings=2048, pad_token_id=0,
                                  bos_token_id=1, cls_token_id=1, eos_token_id=2, sep_token_id=2,
                                  global_attn_every_n_layers=1)
        torch.manual_seed(0)
        return tl.build_model(None, torch, nn, AutoModel, config_only=config)

    def test_the_column_header_model_runs_and_old_models_keep_their_parameters(self):
        config = ModernBertConfig(vocab_size=64, hidden_size=32, intermediate_size=64, num_hidden_layers=2,
                                  num_attention_heads=2, max_position_embeddings=2048, pad_token_id=0,
                                  bos_token_id=1, cls_token_id=1, eos_token_id=2, sep_token_id=2,
                                  global_attn_every_n_layers=1)
        torch.manual_seed(0)
        with_header = tl.build_model(None, torch, nn, AutoModel, config_only=config, column_header=True)
        old = self.model()
        self.assertFalse(any(n.startswith("header_") for n, _ in old.named_parameters()), "trainings 1 and 2 load as before")
        self.assertTrue(any(n.startswith("header_") for n, _ in with_header.named_parameters()))
        record = vp.varied_page("LVP101-007", 13, "v2")
        enc = [tl.encode(record, Encoding.tok, 1, 2)]
        ids, layout, _, mask = tl.collate(torch, enc, [0], 0, torch.device("cpu"))
        self.assertEqual(tuple(ids.shape) + (len(tl.TAGS),), tuple(with_header(ids, layout, mask).shape))
        self.assertGreater(int(layout[..., 9].sum()), 0, "a v2 page has words under a column label")

    def test_it_learns_one_page_and_predicts_per_word(self):
        record = vp.mess(vp.varied_page("LVP101-005", 11), 11)
        enc = [tl.encode(record, Encoding.tok, 1, 2)]
        model = self.model()
        opt = torch.optim.AdamW(model.parameters(), lr=3e-3)
        loss_fn = nn.CrossEntropyLoss(ignore_index=tl.IGNORE)
        device = torch.device("cpu")
        losses = []
        for _ in range(60):
            ids, layout, labels, mask = tl.collate(torch, enc, [0], 0, device)
            loss = loss_fn(model(ids, layout, mask).view(-1, len(tl.TAGS)), labels.view(-1))
            loss.backward()
            opt.step()
            opt.zero_grad()
            losses.append(loss.item())
        self.assertLess(losses[-1], losses[0] / 3)
        pred = tl.predict(torch, model, [record], enc, 0, device, 4096)[0]
        self.assertEqual(len(record["words"]), len(pred))
        self.assertTrue(all(0 <= p <= 1 for _, p in pred))
        right = sum(t == w["tag"] for (t, _), w in zip(pred, record["words"]))
        self.assertGreater(right / len(pred), 0.9)

    def test_same_input_same_labels_on_cpu(self):
        record = vp.varied_page("LVP101-006", 12)
        enc = [tl.encode(record, Encoding.tok, 1, 2)]
        model = self.model()
        device = torch.device("cpu")
        self.assertEqual(tl.predict(torch, model, [record], enc, 0, device, 4096),
                         tl.predict(torch, model, [record], enc, 0, device, 4096))


class ReadPages(unittest.TestCase):
    """read_pages.py: the tags move from the made-up words onto the words as read (no reading service needed)."""

    @staticmethod
    def as_read(record, angle, size=(1700, 2200), pieces=None):
        """The made-up words as a reader would return them (pixels, 0-100 confidence), optionally split in two."""
        import read_pages as rp
        W, H = size
        out = []
        for i, w in enumerate(record["words"]):
            b = rp.turned(w["box"], angle)
            box = [b[0] * W, b[1] * H, b[2] * W, b[3] * H]
            if pieces and i in pieces and len(w["text"]) > 1:
                half = len(w["text"]) // 2
                out.append({"text": w["text"][:half], "left": box[0], "top": box[1], "width": box[2] / 2 - 1,
                            "height": box[3], "confidence": 90})
                out.append({"text": w["text"][half:], "left": box[0] + box[2] / 2 + 1, "top": box[1],
                            "width": box[2] / 2 - 1, "height": box[3], "confidence": 90})
            else:
                out.append({"text": w["text"], "left": box[0], "top": box[1], "width": box[2], "height": box[3],
                            "confidence": 95})
        return {"words": out}

    def test_tags_come_back_unchanged_straight_and_turned(self):
        import read_pages as rp
        record = vp.varied_page("LVP301-001", 3_000_001, "v2")
        for angle in (0.0, 2.3, -2.4):
            out = rp.labelled(record, self.as_read(record, angle), (1700, 2200), angle)
            self.assertEqual([w["tag"] for w in record["words"]], [w["tag"] for w in out], angle)
            self.assertEqual([], lp.check_record({**record, "words": out}))

    def test_a_word_read_in_two_pieces_continues_its_span(self):
        import read_pages as rp
        record = vp.varied_page("LVP301-002", 3_000_002, "v2")
        first = next(i for i, w in enumerate(record["words"]) if w["tag"].startswith("B-") and "VALUE" in w["tag"]
                     and len(w["text"]) > 1)
        out = rp.labelled(record, self.as_read(record, 0.0, pieces={first}), (1700, 2200), 0.0)
        tag = record["words"][first]["tag"]
        self.assertEqual(tag, out[first]["tag"])
        self.assertEqual("I-" + tag[2:], out[first + 1]["tag"])
        self.assertEqual([], lp.check_record({**record, "words": out}))

    def test_a_word_read_over_nothing_is_o_and_a_missing_confidence_is_unknown(self):
        import read_pages as rp
        record = vp.varied_page("LVP301-003", 3_000_003, "v2")
        answer = {"words": [{"text": "smudge", "left": 1690, "top": 5, "width": 8, "height": 8, "confidence": -1}]}
        out = rp.labelled(record, answer, (1700, 2200), 0.0)
        self.assertEqual("O", out[0]["tag"])
        self.assertEqual(1.0, out[0]["conf"])
        self.assertEqual([], lp.check_record({**record, "words": out}))

    def test_a_continuation_read_without_its_start_starts_its_own_span(self):
        import read_pages as rp
        record = {"words": [word("4923", "B-CARD-VALUE", 0.1, 0.1), word("5852", "I-CARD-VALUE", 0.15, 0.1)]}
        answer = {"words": [{"text": "5852", "left": 150, "top": 100, "width": 40, "height": 15, "confidence": 80}]}
        out = rp.labelled(record, answer, (1000, 1000), 0.0)
        self.assertEqual("B-CARD-VALUE", out[0]["tag"])

    def test_seeds_stay_apart_from_the_other_sets(self):
        import read_pages as rp
        self.assertLess(rp.OCR_SEED_BASE + 100_000, vp.CHECK_SEED_BASE)
        self.assertGreater(rp.OCR_SEED_BASE, vp.TRAIN_SEED_BASE + 100_000)

    def test_the_drawn_page_is_letter_size_at_200_dpi(self):
        try:
            import PIL  # noqa: F401
        except ImportError:
            self.skipTest("Pillow not installed (the reading service's environment has it)")
        import read_pages as rp
        page = lp.Page("LVP301-004", "varied", 3_000_004)
        page.words = rp._page_words("LVP301-004", 3_000_004)
        img, angle = rp.draw(page, 3_000_004)
        self.assertEqual((1700, 2200), img.size)
        self.assertLessEqual(abs(angle), 2.5)


if __name__ == "__main__":
    unittest.main(verbosity=1)
