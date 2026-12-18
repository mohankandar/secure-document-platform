"""Tests for the turned-text pass:  python -m unittest -v test_turned_text  (in this folder). They need Pillow (installed
with docTR) and are skipped without it; the last class runs the real docTR models where READING_DOCTR_MODELS is set.
Made-up text only; the card number is a standard test number."""
import io
import os
import unittest

import reading_service as rs
from test_reading_service import FakeEngine, Running

try:
    from PIL import Image, ImageDraw, ImageFont
except ImportError:
    Image = None

import turned_text as tt


def word(text, left, top, width, height, confidence=90.0, block=1):
    return {"block": block, "paragraph": 1, "line": 1, "word": 1, "left": left, "top": top, "width": width,
            "height": height, "confidence": confidence, "text": text}


def upright_line(top=100, left=300):
    """Ordinary words: wider than tall, 40 pixels high."""
    return [word("Purchaser", left, top, 200, 40), word("Jane", left + 220, top, 90, 40),
            word("Sample", left + 330, top, 140, 40)]


def png(image):
    buffer = io.BytesIO()
    image.save(buffer, "PNG")
    return buffer.getvalue()


def margin_page(turn=90, text="Dep card 4111 1111 1111 1111 exp 09/29"):
    """A white page with an upright body line and the given text turned up (90) or down (-90) the left margin."""
    page = Image.new("RGB", (1275, 1650), "white")
    draw = ImageDraw.Draw(page)
    try:
        font = ImageFont.truetype("arial.ttf", 24)
    except OSError:
        font = ImageFont.load_default()
    draw.text((200, 100), "Down payment charged to card on file.", fill="black", font=font)
    strip = Image.new("RGB", (900, 40), "white")
    ImageDraw.Draw(strip).text((0, 4), text, fill="black", font=font)
    page.paste(strip.rotate(turn, expand=True), (40, 400))
    return page


class TurnedColumnsTest(unittest.TestCase):

    def test_upright_words_hold_no_turned_column(self):
        self.assertEqual([], tt.turned_columns(upright_line() + upright_line(200), 1275, 1650))

    def test_tall_boxes_in_one_column_make_one_area_with_a_margin(self):
        body = upright_line(100) + upright_line(200) + upright_line(300)
        words = body + [word("E", 50, 500, 22, 90), word("8", 52, 600, 20, 100), word("%", 48, 710, 24, 80)]
        # usual height 40: a margin of 80 around left 48 to 72, top 500 to 790 (held inside the page)
        self.assertEqual([(0, 420, 152, 870)], tt.turned_columns(words, 1275, 1650))

    def test_a_large_upright_title_is_not_turned_text(self):
        words = upright_line() + [word("AGREEMENT", 300, 20, 600, 90)]
        self.assertEqual([], tt.turned_columns(words, 1275, 1650))

    def test_columns_apart_stay_apart(self):
        words = upright_line() + [word("E", 50, 500, 22, 90), word("E", 1200, 500, 22, 90)]
        self.assertEqual(2, len(tt.turned_columns(words, 1275, 1650)))


@unittest.skipIf(Image is None, "needs Pillow")
class OnPageTest(unittest.TestCase):

    def test_a_box_read_turned_either_way_lands_where_it_is_on_the_page(self):
        column = (40, 300, 100, 900)
        crop = Image.new("L", (60, 600), 255)
        ImageDraw.Draw(crop).rectangle((10, 200, 29, 349), fill=0)  # page box left 50, top 500, 20 x 150
        for turn in tt.TURNS:
            turned = crop.rotate(turn, expand=True, fillcolor=255)
            x0, y0, x1, y1 = Image.eval(turned, lambda v: 255 - v).getbbox()
            back = tt.on_page(word("x", x0, y0, x1 - x0, y1 - y0), column, turn)
            self.assertEqual((50, 500, 20, 150), (back["left"], back["top"], back["width"], back["height"]),
                             "turn %d" % turn)


@unittest.skipIf(Image is None, "needs Pillow")
class RereadTest(unittest.TestCase):

    def test_the_more_confident_turn_replaces_the_columns_pieces_and_the_rest_stays(self):
        page = margin_page()
        pieces = [word("E", 45, 600, 22, 90), word("8", 45, 700, 22, 100)]
        body = upright_line()
        reads = []

        def read(image):
            reads.append(image)
            if len(reads) == 1:
                return [word("LLLL", 5, 5, 80, 30, confidence=60.0)]
            return [word("4111", 5, 5, 80, 30, confidence=99.0), word("1111", 95, 5, 80, 30, confidence=98.0)]

        words = tt.reread(png(page), body + pieces, read)
        self.assertEqual(2, len(reads), "one read for each quarter turn")
        self.assertEqual(body, words[:3], "the upright words outside the column stay as read")
        self.assertEqual(["4111", "1111"], [w["text"] for w in words[3:]])
        self.assertEqual({2}, {w["block"] for w in words[3:]}, "the turned words are a block of their own")
        self.assertEqual([1, 2], [w["word"] for w in words[3:]])
        for w in words[3:]:
            self.assertGreater(w["height"], w["width"], "a turned word stands up on the page")
            self.assertLess(w["left"] + w["width"], 200, "and lies in the margin")

    def test_an_upright_word_inside_the_column_stays_and_only_the_turned_pieces_go(self):
        page = margin_page()
        label = word("SSN", 70, 650, 90, 40)  # an upright label at the body's left edge, inside the padded column
        pieces = [word("E", 45, 600, 22, 90), word("8", 45, 700, 22, 100), word("1", 50, 820, 12, 20)]
        words = tt.reread(png(page), upright_line() + [label] + pieces,
                          lambda image: [word("4111", 5, 5, 80, 30, confidence=99.0)])
        texts = [w["text"] for w in words]
        self.assertIn("SSN", texts, "the upright label is kept")
        self.assertNotIn("E", texts)
        self.assertNotIn("1", texts, "a small piece narrower than a usual height goes")
        self.assertIn("4111", texts)

    def test_the_turn_is_weighed_by_characters(self):
        # word by word the wrong turn reads better (74.5 against 60); character by character the right one does
        wrong = [word("L", 5, 5, 20, 30, confidence=99.0), word("pueo", 30, 5, 80, 30, confidence=50.0)]
        right = [word("4111111111111111", 5, 5, 300, 30, confidence=80.0), word("x", 310, 5, 20, 30, confidence=40.0)]
        self.assertGreater(tt._confidence(right), tt._confidence(wrong))

    def test_at_most_max_columns_are_read_again_on_one_page(self):
        page = Image.new("RGB", (2550, 3300), "white")
        body = upright_line(100) + upright_line(200) + upright_line(300)
        tall = [word("E", 100 + 400 * i, 1000, 22, 120) for i in range(tt.MAX_COLUMNS + 2)]
        reads = []
        tt.reread(png(page), body + tall, lambda image: reads.append(1) or [])
        self.assertEqual(2 * tt.MAX_COLUMNS, len(reads))

    def test_a_page_with_no_turned_column_is_not_read_again(self):
        page = Image.new("RGB", (1275, 1650), "white")
        body = upright_line()
        self.assertEqual(body, tt.reread(png(page), body, lambda image: self.fail("read again")))

    def test_a_column_both_turns_read_as_nothing_keeps_the_upright_reading(self):
        page = margin_page()
        words = upright_line() + [word("E", 45, 600, 22, 90), word("8", 45, 700, 22, 100)]
        self.assertEqual(words, tt.reread(png(page), words, lambda image: []))


@unittest.skipIf(Image is None, "needs Pillow")
class UnreadInkTest(unittest.TestCase):
    """Ink no word box covers, shaped as a turned line: the upright reading saw nothing there at all."""

    def test_a_turned_line_with_no_words_on_it_is_found(self):
        page = margin_page(-90, "SSN 219-09-9999 verified").convert("L")
        found = tt.unread_columns(page, upright_line(), 40)
        self.assertEqual(1, len(found))
        left, top, right, bottom = found[0]
        self.assertTrue(left < 60 and right < 160 and bottom - top > 2 * (right - left), found)

    def test_ink_under_word_boxes_is_not_unread(self):
        page = margin_page(-90, "SSN 219-09-9999 verified").convert("L")
        x0, y0, x1, y1 = tt.unread_columns(page, upright_line(), 40)[0]
        covered = upright_line() + [word("x", x0, y0, x1 - x0, y1 - y0)]
        self.assertEqual([], tt.unread_columns(page, covered, 40))

    def test_a_thin_rule_line_and_a_wide_box_are_not_turned_lines(self):
        page = Image.new("L", (1275, 1650), 255)
        draw = ImageDraw.Draw(page)
        draw.line((60, 300, 60, 1200), fill=0, width=3)
        draw.rectangle((300, 300, 900, 500), outline=0, width=6)
        self.assertEqual([], tt.unread_columns(page, upright_line(), 40))

    def test_an_unread_turned_line_is_read_and_put_on_the_page(self):
        page = margin_page(-90, "SSN 219-09-9999 verified")
        body = upright_line()
        words = tt.reread(png(page), body, lambda image: [word("219-09-9999", 5, 5, 200, 30, confidence=99.0)])
        self.assertEqual(["219-09-9999"], [w["text"] for w in words[3:]])
        self.assertLess(words[3]["left"], 160)

    def test_a_turned_reading_below_the_floor_is_not_kept(self):
        page = margin_page(-90, "SSN 219-09-9999 verified")
        body = upright_line()
        low = [word("x7", 5, 5, 40, 30, confidence=tt.MIN_CONFIDENCE - 1)]
        self.assertEqual(body, tt.reread(png(page), body, lambda image: low))


class TurnedSwitchTest(unittest.TestCase):

    def setUp(self):
        self.engine = FakeEngine()
        self.running = Running(self.engine)

    def tearDown(self):
        self.running.close()

    def test_turned_takes_on_or_off_only(self):
        status, answer = self.running.call("/v1/read?turned=yes", _tiny())
        self.assertEqual((400, "BAD_REQUEST"), (status, answer["error"]))

    def test_turned_on_reads_a_page_as_before_when_nothing_is_turned(self):
        off = self.running.call("/v1/read", _tiny())
        on = self.running.call("/v1/read?turned=on", _tiny())
        self.assertEqual((200, off[1]["words"]), (on[0], on[1]["words"]))

    def test_a_failing_turned_read_keeps_the_upright_reading(self):
        def boom(body, words, read):
            raise RuntimeError("no")
        original = tt.reread
        tt.reread = boom
        try:
            status, answer = self.running.call("/v1/read?turned=on", _tiny())
        finally:
            tt.reread = original
        self.assertEqual(200, status)
        self.assertEqual(self.running.call("/v1/read", _tiny())[1]["words"], answer["words"])


def _tiny():
    from test_reading_service import tiny_png
    return tiny_png()


def _real_models():
    folder = os.environ.get("READING_DOCTR_MODELS", "")
    try:
        import doctr  # noqa: F401
    except ImportError:
        return None
    return folder if folder and os.path.isdir(folder) else None


@unittest.skipUnless(_real_models() and Image is not None, "needs python-doctr, Pillow and READING_DOCTR_MODELS")
class TurnedTextRealModelsTest(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.engine = rs.DoctrWithTesseractSparse(_real_models(), os.environ.get("READING_DOCTR_DEVICE", "cpu"),
                                                 rs.TesseractPassThrough("tesseract", 60), 120)

    def _read(self, page):
        body = png(page)
        words = self.engine.read_mode(body, "eng", 3, "page")
        return tt.reread(body, words, lambda image: self.engine.read_mode(image, "eng", 3, "page"))

    def test_a_card_number_up_the_margin_is_read_as_one_line(self):
        text = " ".join(w["text"] for w in self._read(margin_page(90)) if w["block"] > 1)
        self.assertIn("4111 1111 1111 1111", text)

    def test_an_ssn_down_the_margin_the_upright_reading_missed_is_read(self):
        text = " ".join(w["text"] for w in self._read(margin_page(-90, "SSN 219-09-9999 verified")) if w["block"] > 1)
        self.assertIn("219-09-9999", text)

    def test_a_card_number_down_the_margin_is_read_as_one_line(self):
        text = " ".join(w["text"] for w in self._read(margin_page(-90)) if w["block"] > 1)
        self.assertIn("4111 1111 1111 1111", text)


if __name__ == "__main__":
    unittest.main()
