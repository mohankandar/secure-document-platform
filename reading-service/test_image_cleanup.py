"""Task 0266: the image clean-up and the switch in the service. The clean-up tests need numpy and OpenCV (installed with
python-doctr) and are skipped without them; the switch tests use a fake cleaner and need the standard library only.

    python -m unittest -v test_image_cleanup      (in this folder)
"""
import math
import unittest

import reading_service as rs
from test_reading_service import FakeEngine, Running, tiny_png

try:
    import cv2
    import numpy as np

    import image_cleanup as ic
except ImportError:  # pragma: no cover - the switch tests below still run
    cv2 = None


def page(width=1200, height=1600):
    """A white page with lines of dark text and one black square, the 'value' (found again by its shape)."""
    image = np.full((height, width), 255, np.uint8)
    for row in range(14):
        y = 160 + row * 80
        cv2.putText(image, "Contract 7399 0510 0172 member 0042 balance due", (90, y), cv2.FONT_HERSHEY_SIMPLEX,
                    1.0, 20, 2, cv2.LINE_AA)
    x, y = int(width * 0.58), int(height * 0.84)
    cv2.rectangle(image, (x, y), (x + 120, y + 70), 0, -1)
    return image


def square(image):
    """The bounding box (left, top, width, height) of the largest dark shape: the black square."""
    _, binary = cv2.threshold(image, 100, 255, cv2.THRESH_BINARY_INV)
    contours, _ = cv2.findContours(binary, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    return cv2.boundingRect(max(contours, key=cv2.contourArea))


def png(image):
    ok, data = cv2.imencode(".png", image)
    assert ok
    return data.tobytes()


def turned(image, degrees):
    """The page turned on a canvas that keeps all of it, as a skewed scan."""
    return ic.rotate(image, degrees)[0]


def covers(outer, inner, slack=3):
    ox, oy, ow, oh = outer
    ix, iy, iw, ih = inner
    return ox <= ix + slack and oy <= iy + slack and ox + ow >= ix + iw - slack and oy + oh >= iy + ih - slack


def overlap(a, b):
    ax, ay, aw, ah = a
    bx, by, bw, bh = b
    w = max(0, min(ax + aw, bx + bw) - max(ax, bx))
    h = max(0, min(ay + ah, by + bh) - max(ay, by))
    return w * h / float(aw * ah + bw * bh - w * h)


@unittest.skipIf(cv2 is None, "numpy and OpenCV are not installed")
class CleanUpTest(unittest.TestCase):

    def assertBackOnTheValue(self, sent):
        """Read the square on the cleaned page; its box, mapped back, lands on the square of the page sent."""
        cleaned = ic.clean(png(sent))
        on_cleaned = square(ic.decode(cleaned.png))
        back = cleaned.box_on_original(*on_cleaned)
        on_sent = square(sent)
        self.assertTrue(covers(back, on_sent), (back, on_sent))
        self.assertGreater(overlap(back, on_sent), 0.75, (back, on_sent))
        return cleaned

    def test_a_straight_clean_page_is_left_as_it_is(self):
        cleaned = ic.clean(png(page()))
        self.assertEqual([], cleaned.steps)
        self.assertEqual((10, 20, 30, 40), cleaned.box_on_original(10, 20, 30, 40))

    def test_a_page_turned_either_way_is_straightened_and_its_boxes_land_on_the_page_sent(self):
        for degrees in (4.0, -4.0, 1.5, -6.5):
            sent = turned(page(), degrees)
            cleaned = self.assertBackOnTheValue(sent)
            self.assertIn("deskew", cleaned.steps, degrees)
            self.assertAlmostEqual(-degrees, ic.skew_degrees(ic.decode(png(sent))), delta=0.3)

    def test_the_way_back_is_the_inverse_of_the_way_there(self):
        sent = turned(page(), 3.0)
        cleaned = ic.clean(png(sent))
        value = square(sent)
        # The value's corners taken to the cleaned page and back again: the same box (to the pixel, rounded outwards).
        corners = np.array([[value[0], value[1]], [value[0] + value[2], value[1] + value[3]]], np.float64)
        there = cv2.perspectiveTransform(corners.reshape(-1, 1, 2), cleaned.to_cleaned).reshape(-1, 2)
        again = cv2.perspectiveTransform(there.reshape(-1, 1, 2), cleaned.to_original).reshape(-1, 2)
        self.assertTrue(np.allclose(corners, again, atol=1e-6))

    def test_nothing_is_cut_off_when_a_page_is_straightened(self):
        sent = turned(page(), 5.0)
        cleaned = ic.clean(png(sent))
        flat = ic.decode(cleaned.png)
        corners = np.array([[0, 0], [sent.shape[1], 0], [0, sent.shape[0]], [sent.shape[1], sent.shape[0]]],
                           np.float64).reshape(-1, 1, 2)
        there = cv2.perspectiveTransform(corners, cleaned.to_cleaned).reshape(-1, 2)
        self.assertTrue((there >= -1).all() and (there[:, 0] <= flat.shape[1] + 1).all()
                        and (there[:, 1] <= flat.shape[0] + 1).all())

    def test_a_photographed_page_is_flattened_and_its_boxes_land_on_the_photo(self):
        flat = page(900, 1200)
        corners = np.float32([[0, 0], [899, 0], [899, 1199], [0, 1199]])
        photo_corners = np.float32([[180, 140], [1020, 210], [1080, 1390], [120, 1330]])
        matrix = cv2.getPerspectiveTransform(corners, photo_corners)
        photo = cv2.warpPerspective(flat, matrix, (1200, 1500), borderValue=110)
        cleaned = self.assertBackOnTheValue(photo)
        self.assertIn("perspective", cleaned.steps)

    def test_a_photo_with_ink_outside_the_page_is_not_cut(self):
        flat = page(900, 1200)
        corners = np.float32([[0, 0], [899, 0], [899, 1199], [0, 1199]])
        photo_corners = np.float32([[180, 140], [1020, 210], [1080, 1390], [120, 1330]])
        photo = cv2.warpPerspective(flat, cv2.getPerspectiveTransform(corners, photo_corners), (1200, 1500),
                                    borderValue=230)
        cv2.putText(photo, "SSN 123-45-6789", (30, 1470), cv2.FONT_HERSHEY_SIMPLEX, 1.0, 0, 2)
        cleaned = ic.clean(png(photo))
        self.assertNotIn("perspective", cleaned.steps)

    def test_a_faded_page_is_stretched_and_a_pale_watermark_faded(self):
        faded = (page().astype(np.float32) * (90.0 / 255.0) + 150).astype(np.uint8)
        cleaned = ic.clean(png(faded))
        self.assertIn("contrast", cleaned.steps)
        self.assertLess(int(ic.decode(cleaned.png).min()), 30)
        marked = page()
        cv2.putText(marked, "TEST - NOT FOR PRODUCTION USE", (100, 900), cv2.FONT_HERSHEY_SIMPLEX, 2.0, 225, 8)
        cleaned = ic.clean(png(marked))
        self.assertIn("watermark", cleaned.steps)
        out = ic.decode(cleaned.png)
        # Every watermark pixel away from the letters is faded; the soft edges of the letters are kept.
        near_text = cv2.dilate((marked < 128).astype(np.uint8), np.ones((7, 7), np.uint8)) > 0
        pale = (marked > ic.WATERMARK_LIGHTEST_KEPT) & (marked < 250)
        self.assertGreater(int((pale & ~near_text).sum()), 10000)
        self.assertEqual(0, int((pale & ~near_text & (out < 250)).sum()))
        self.assertEqual(square(marked), square(out))

    def test_a_fax_loses_its_specks_and_keeps_its_strokes(self):
        clean_page = page()
        speckled = clean_page.copy()
        rng = np.random.default_rng(7)
        ys, xs = rng.integers(0, speckled.shape[0], 30000), rng.integers(0, speckled.shape[1], 30000)
        speckled[ys, xs] = 0
        cleaned = ic.clean(png(speckled))
        self.assertIn("despeckle", cleaned.steps)
        out = ic.decode(cleaned.png)
        lone = (clean_page > 200) & (out < 100)
        self.assertLess(int(lone.sum()), 2000)
        strokes = clean_page < 100
        self.assertGreater(float((out[strokes] < 100).mean()), 0.97)

    def test_each_step_runs_only_when_asked(self):
        sent = turned(page(), 4.0)
        self.assertEqual([], ic.clean(png(sent), steps=("contrast",)).steps)
        self.assertEqual(["deskew"], ic.clean(png(sent), steps=("deskew",)).steps)


class FakeCleaned:
    def __init__(self, image):
        self.png = image
        self.steps = ["deskew"]

    def words_on_original(self, words):
        return [{**w, "left": w["left"] + 100, "top": w["top"] + 200} for w in words]


class SwitchTest(unittest.TestCase):
    """The switch in both positions: off reads the page as sent and says nothing; on reads the cleaned page and
    answers its words on the page as sent; a failing clean-up reads the page as sent and says so."""

    def setUp(self):
        self.engine = FakeEngine()
        self.cleaned = []

        def cleaner(image):
            self.cleaned.append(image)
            return FakeCleaned(b"cleaned:" + image)

        self.running = Running(self.engine)
        self.running.service.cleaner = cleaner

    def tearDown(self):
        self.running.close()

    def test_off_reads_the_page_as_sent(self):
        for query in ("", "&cleanup=off"):
            status, body = self.running.call("/v1/read?mode=page" + query, tiny_png())
            self.assertEqual(200, status)
            self.assertNotIn("cleanup", body)
            self.assertEqual((1, 1), (body["words"][0]["left"], body["words"][0]["top"]))
        self.assertEqual([], self.cleaned)

    def test_on_reads_the_cleaned_page_and_answers_boxes_on_the_page_sent(self):
        images = []
        self.engine.read = lambda image, language, psm: images.append(image) or [
            {"block": 1, "paragraph": 1, "line": 1, "word": 1, "left": 1, "top": 1, "width": 1, "height": 1,
             "confidence": 90.0, "text": "word"}]
        status, body = self.running.call("/v1/read?mode=page&cleanup=on", tiny_png(3, 2))
        self.assertEqual(200, status)
        self.assertEqual(("on", ["deskew"]), (body["cleanup"], body["cleanupSteps"]))
        self.assertEqual([b"cleaned:" + tiny_png(3, 2)], images)
        self.assertEqual((101, 201), (body["words"][0]["left"], body["words"][0]["top"]))
        self.assertEqual((3, 2), (body["width"], body["height"]))

    def test_a_failing_clean_up_reads_the_page_as_sent(self):
        def broken(image):
            raise ValueError("no")
        self.running.service.cleaner = broken
        status, body = self.running.call("/v1/read?mode=page&cleanup=on", tiny_png())
        self.assertEqual(200, status)
        self.assertEqual(("failed", []), (body["cleanup"], body["cleanupSteps"]))
        self.assertEqual((1, 1), (body["words"][0]["left"], body["words"][0]["top"]))

    def test_another_value_is_400(self):
        status, body = self.running.call("/v1/read?cleanup=yes", tiny_png())
        self.assertEqual((400, "BAD_REQUEST"), (status, body["error"]))

    @unittest.skipIf(cv2 is None, "numpy and OpenCV are not installed")
    def test_the_real_cleaner_is_used_when_none_is_given(self):
        service = rs.Service(FakeEngine(), 1, cleanup_steps=("deskew",))
        answer = service.read({"cleanup": ["on"]}, "image/png", png(turned(page(), 4.0)))
        self.assertEqual(("on", ["deskew"]), (answer["cleanup"], answer["cleanupSteps"]))


if __name__ == "__main__":
    unittest.main()
