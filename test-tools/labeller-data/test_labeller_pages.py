"""Task 0226: the page generator's label files and page codes. Run: python -I -m unittest test_labeller_pages (here)."""
import json
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import labeller_pages as lp  # noqa: E402
import make_pages  # noqa: E402


class PageCodes(unittest.TestCase):

    def test_round_trip(self):
        for pack, n in [(1, 1), (1, 37), (2, 100), (12, 999)]:
            self.assertEqual((pack, n), lp.parse_page_code(lp.page_code(pack, n)))
        self.assertEqual("LVP1-037", lp.page_code(1, 37))

    def test_read_as_ocr_reads_it(self):
        self.assertEqual((1, 37), lp.parse_page_code(" lvp1-O37 "))
        self.assertEqual((1, 101), lp.parse_page_code("LVPI-1O1"))
        self.assertEqual((1, 37), lp.parse_page_code("LVP 1-037"))

    def test_anything_else_is_no_page_code(self):
        for text in [None, "", "LVP1-37", "LVX1-037", "Loan No. 1-037", "LVP1-0377"]:
            self.assertIsNone(lp.parse_page_code(text), text)

    def test_out_of_range_is_refused(self):
        for pack, n in [(0, 1), (1, 0), (1, 1000)]:
            with self.assertRaises(ValueError):
                lp.page_code(pack, n)


class LabelFiles(unittest.TestCase):

    def test_every_form_gives_a_clean_record_with_values_and_their_labels(self):
        for i, form in enumerate(lp.FORMS):
            record = lp.make_page(1, i + 1, form, 100 + i).label_record()
            self.assertEqual([], lp.check_record(record), form)
            parts = {(c, p) for c, p, _ in lp.spans(record)}
            values = {c for c, p in parts if p == "VALUE" and c in lp.KINDS}
            self.assertTrue(values, f"{form}: at least one sensitive value")
            for c in values:
                self.assertIn((c, "LABEL"), parts, f"{form}: {c} has its label words tagged too")

    def test_look_alikes_are_value_only(self):
        record = lp.make_page(1, 1, "loan-application", 7).label_record()
        spans = lp.spans(record)
        self.assertIn("OTHER_ID", {c for c, _, _ in spans})
        self.assertIn("OTHER_DATE", {c for c, _, _ in spans})
        self.assertFalse([s for s in spans if s[0] in lp.VALUE_ONLY and s[1] == "LABEL"], "no LABEL for look-alikes")

    def test_the_footer_and_the_page_code_are_on_every_page_and_tagged_O(self):
        record = lp.make_page(3, 42, "paystub", 9).label_record()
        text = " ".join(w["text"] for w in record["words"])
        self.assertIn(lp.FOOTER, text)
        code = [w for w in record["words"] if w["text"] == "LVP3-042"]
        self.assertEqual(1, len(code))
        self.assertEqual("O", code[0]["tag"])
        self.assertGreater(code[0]["box"][0], 0.8, "bottom right")
        self.assertGreater(code[0]["box"][1], 0.9, "bottom right")

    def test_a_label_file_round_trips(self):
        record = lp.make_page(1, 5, "bank-statement", 11).label_record()
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, record["code"] + ".json")
            lp.write_label_file(record, path)
            self.assertEqual(record, lp.read_label_file(path))

    def test_the_same_seed_gives_the_same_page(self):
        a = lp.make_page(1, 2, "wage-statement", 55).label_record()
        b = lp.make_page(1, 2, "wage-statement", 55).label_record()
        c = lp.make_page(1, 2, "wage-statement", 56).label_record()
        self.assertEqual(a, b)
        self.assertNotEqual(a["words"], c["words"])

    def test_a_broken_record_is_reported(self):
        record = lp.make_page(1, 1, "paystub", 3).label_record()
        record["words"][0]["tag"] = "I-SSN-VALUE"
        record["words"][1]["tag"] = "B-NAME-VALUE"
        record["words"][2]["box"] = [0.99, 0.5, 0.05, 0.01]
        problems = lp.check_record(record)
        self.assertEqual(3, len(problems), problems)

    def test_word_boxes_match_the_courier_advance(self):
        page = lp.Page("LVP1-001", "t", 1)
        page.text(100, 200, "Date of Birth", 10)
        boxes = [w["box"] for w in page.label_record()["words"]]
        self.assertAlmostEqual(100 / lp.PAGE_W, boxes[0][0], places=4)
        self.assertAlmostEqual(4 * 6 / lp.PAGE_W, boxes[0][2], places=4)    # "Date": 4 letters of 6 points
        self.assertAlmostEqual((100 + 5 * 6) / lp.PAGE_W, boxes[1][0], places=4)


class Values(unittest.TestCase):

    def test_made_up_values_have_their_kinds_shapes(self):
        v = lp.Values(20261205)
        for _ in range(200):
            ssn = v.ssn()
            self.assertRegex(ssn, r"^\d{3}-\d{2}-\d{4}$")
            self.assertNotIn(ssn[:3], ("000", "666"))
            self.assertFalse(ssn.startswith("9"), "an SSN is never 9xx (that's an ITIN)")
            self.assertTrue(v.itin().startswith("9"))
            self.assertTrue(lp.aba_valid(v.routing()))
            self.assertTrue(lp.luhn_valid(v.card()))


class Pack(unittest.TestCase):

    def test_a_pack_writes_the_pdf_a_label_file_per_page_and_its_index(self):
        with tempfile.TemporaryDirectory() as d:
            index = make_pages.make_pack(d, 1, 8, 4)
            self.assertEqual(8, len(index))
            with open(os.path.join(d, "print-pack-1.pdf"), "rb") as f:
                pdf = f.read()
            self.assertTrue(pdf.startswith(b"%PDF-1.4") and pdf.rstrip().endswith(b"%%EOF"))
            self.assertEqual(8, pdf.count(b"/Type /Page "))
            for entry in index:
                record = lp.read_label_file(os.path.join(d, "labels", entry["code"] + ".json"))
                self.assertEqual(entry["form"], record["form"])
                self.assertEqual(entry["seed"], record["seed"])
                self.assertIn(("(" + entry["code"] + ")").encode(), pdf, "the code is printed on its page")
            with open(os.path.join(d, "pack.json"), encoding="utf-8") as f:
                self.assertEqual(index, json.load(f)["pages"])


if __name__ == "__main__":
    unittest.main()
