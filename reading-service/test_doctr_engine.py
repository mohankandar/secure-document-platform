"""Tests for the docTR engine (task 0224):  python -m unittest -v  (in this folder).

The first class needs the standard library only. The second runs the real docTR models and is skipped unless
python-doctr is installed and READING_DOCTR_MODELS names a folder with the pinned model files (--fetch-models).
"""
import json
import os
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer
from pathlib import Path

import reading_service as rs
from test_reading_service import SAMPLE, tiny_png


class FakeTesseract:
    """Stands in for the pass-through engine the docTR engine uses for a sparse reading."""

    def __init__(self):
        self.calls = []

    def version(self):
        return "tesseract 5 (fake)"

    def read(self, image, language, psm):
        self.calls.append((language, psm))
        return [{"block": 1, "paragraph": 1, "line": 1, "word": 1, "left": 2, "top": 3, "width": 4, "height": 5,
                 "confidence": 88.0, "text": "4d"}]


def page(*words):
    """A docTR export page with one block and one line holding the given (value, geometry, confidence)."""
    return {"blocks": [{"lines": [{"words": [{"value": v, "geometry": g, "confidence": c} for v, g, c in words]}]}]}


def engine_with(predictor=None, error=None, timeout=5.0):
    """The docTR engine with a stand-in loader: no models or docTR needed."""
    def load(paths, device):
        if error:
            raise error
        return predictor

    original = rs.pinned_model_paths
    rs.pinned_model_paths = lambda models_dir: {"detection": "d", "recognition": "r"}
    try:
        return rs.DoctrWithTesseractSparse("models", "cpu", FakeTesseract(), timeout, load=load)
    finally:
        rs.pinned_model_paths = original


class DoctrEngineWithoutDoctrTest(unittest.TestCase):

    def test_words_are_pixels_of_the_image_with_tesseracts_confidence_scale(self):
        words = rs.words_from_doctr(page(("Name", ((0.10, 0.20), (0.15, 0.25)), 0.973),
                                         ("Smith", ((0.16, 0.20), (0.24, 0.25)), 0.5)), 1000, 2000)
        self.assertEqual(words[0], {"block": 1, "paragraph": 1, "line": 1, "word": 1, "left": 100, "top": 400,
                                    "width": 50, "height": 100, "confidence": 97.3, "text": "Name"})
        self.assertEqual((words[1]["word"], words[1]["left"], words[1]["width"], words[1]["confidence"]),
                         (2, 160, 80, 50.0))

    def test_numbering_follows_blocks_and_lines_one_paragraph_per_block(self):
        exported = {"blocks": [
            {"lines": [{"words": [{"value": "a", "geometry": ((0, 0), (0.1, 0.1)), "confidence": 1.0}]},
                       {"words": [{"value": "b", "geometry": ((0, 0.2), (0.1, 0.3)), "confidence": 1.0},
                                  {"value": "c", "geometry": ((0.2, 0.2), (0.3, 0.3)), "confidence": 1.0}]}]},
            {"lines": [{"words": [{"value": "d", "geometry": ((0, 0.5), (0.1, 0.6)), "confidence": 1.0}]}]}]}
        got = [(w["block"], w["paragraph"], w["line"], w["word"], w["text"])
               for w in rs.words_from_doctr(exported, 100, 100)]
        self.assertEqual(got, [(1, 1, 1, 1, "a"), (1, 1, 2, 1, "b"), (1, 1, 2, 2, "c"), (2, 1, 1, 1, "d")])

    def test_boxes_stay_inside_the_image_and_words_hold_no_tab_or_line_break(self):
        words = rs.words_from_doctr(page(("a\tb\nc", ((-0.1, -0.2), (1.3, 1.1)), 0.9),
                                         ("  ", ((0.1, 0.1), (0.2, 0.2)), 0.9),
                                         ("x", ((0.5, 0.5), (0.4, 0.4)), None)), 200, 100)
        self.assertEqual(len(words), 2, "a blank word is left out")
        self.assertEqual((words[0]["left"], words[0]["top"], words[0]["width"], words[0]["height"]), (0, 0, 200, 100))
        self.assertEqual(words[0]["text"], "a b c")
        self.assertEqual((words[1]["width"], words[1]["height"], words[1]["confidence"]), (0, 0, -1))

    def test_a_sparse_reading_is_tesseracts_mode_11(self):
        engine = engine_with(predictor=object())
        words = engine.read_mode(tiny_png(), "eng", 3, "sparse")
        self.assertEqual(engine.sparse.calls, [("eng", 11)])
        self.assertEqual(words[0]["text"], "4d")
        self.assertIn("sparse tesseract 5 (fake)", engine.version())
        self.assertEqual(engine.name, "doctr+tesseract-sparse")

    def test_a_page_reading_goes_through_docTR_not_tesseract(self):
        engine = engine_with(predictor=object())
        engine._page = lambda image: [{"text": "from-doctr"}]
        self.assertEqual(engine.read_mode(tiny_png(), "eng", 3, "page"), [{"text": "from-doctr"}])
        self.assertEqual(engine.sparse.calls, [])

    def test_models_missing_or_not_pinned_leave_the_engine_not_ready(self):
        with tempfile.TemporaryDirectory() as empty:
            with self.assertRaises(rs.ReadingError) as missing:
                rs.pinned_model_paths(empty)
            self.assertEqual((missing.exception.status, missing.exception.code), (503, "ENGINE_NOT_READY"))
            pin = rs.DOCTR_MODELS["detection"]
            Path(empty, pin["file"]).write_bytes(b"\0" * 16)
            with self.assertRaises(rs.ReadingError):
                rs.pinned_model_paths(empty)
            engine = rs.DoctrWithTesseractSparse(empty, "cpu", FakeTesseract(), 5, load=lambda p, d: object())
        for call in (engine.version, lambda: engine.read_mode(tiny_png(), "eng", 3, "page"),
                     lambda: engine.read_mode(tiny_png(), "eng", 3, "sparse")):
            with self.assertRaises(rs.ReadingError) as e:
                call()
            self.assertEqual(e.exception.code, "ENGINE_NOT_READY")

    def test_a_failing_load_is_not_ready_and_logs_its_type_only(self):
        with self.assertLogs("reading-service", level="ERROR") as logs:
            engine = engine_with(error=RuntimeError("page text could be here 123-45-6789"))
        self.assertTrue(all("123-45-6789" not in line and "page text" not in line for line in logs.output))
        with self.assertRaises(rs.ReadingError) as e:
            engine.version()
        self.assertEqual((e.exception.status, e.exception.code), (503, "ENGINE_NOT_READY"))

    def test_a_page_over_the_timeout_answers_504(self):
        engine = engine_with(predictor=object(), timeout=0.2)
        release = threading.Event()
        engine._page = lambda image: release.wait(5) or []
        try:
            with self.assertRaises(rs.ReadingError) as e:
                engine.read_mode(tiny_png(), "eng", 3, "page")
            self.assertEqual((e.exception.status, e.exception.code), (504, "ENGINE_TIMEOUT"))
        finally:
            release.set()

    def test_through_http_the_answer_names_the_engine_and_a_sparse_call_reaches_tesseract(self):
        engine = engine_with(predictor=object())
        engine._page = lambda image: rs.words_from_doctr(page(("Name", ((0.0, 0.0), (0.5, 0.5)), 0.9)), 3, 2)
        server = ThreadingHTTPServer(("127.0.0.1", 0), rs.handler_for(rs.Service(engine, 2)))
        threading.Thread(target=server.serve_forever, daemon=True).start()
        url = "http://127.0.0.1:%d" % server.server_address[1]
        try:
            for mode, text in (("page", "Name"), ("sparse", "4d")):
                request = urllib.request.Request(url + "/v1/read?mode=" + mode, data=tiny_png(), method="POST")
                request.add_header("Content-Type", "image/png")
                with urllib.request.urlopen(request, timeout=5) as answer:
                    body = json.loads(answer.read())
                self.assertEqual((body["engine"], body["mode"], body["width"], body["height"]),
                                 ("doctr+tesseract-sparse", mode, 3, 2))
                self.assertEqual(body["words"][0]["text"], text)
            self.assertEqual(engine.sparse.calls, [("eng", 11)])
        finally:
            server.shutdown()
            server.server_close()

    def test_the_command_line_defaults_pass_through_4_reads_doctr_cpu_16_reads(self):
        engines = []
        original_service, original_doctr = rs.Service, rs.DoctrWithTesseractSparse

        class Stop(Exception):
            pass

        steps = []

        def capture(engine, max_reads, wait_seconds=30.0, cleanup_steps=None):
            engines.append((engine, max_reads))
            steps.append(cleanup_steps)
            raise Stop()

        rs.Service = capture
        rs.DoctrWithTesseractSparse = lambda models, device, sparse, timeout: ("doctr", device, sparse.name)
        try:
            for argv in (["--port", "0"], ["--port", "0", "--engine", "doctr"],
                         ["--port", "0", "--engine", "doctr", "--max-reads", "2"],
                         ["--port", "0", "--clean-up-steps", "deskew,despeckle"]):
                with self.assertRaises(Stop):
                    rs.main(argv)
        finally:
            rs.Service, rs.DoctrWithTesseractSparse = original_service, original_doctr
        self.assertEqual((engines[0][0].name, engines[0][1]), ("tesseract-passthrough", 4))
        # docTR takes 16 pages at once by default (one read, the rest in line), so the app's parallel reads are not BUSY.
        self.assertEqual(engines[1], (("doctr", "cpu", "tesseract-passthrough"), 16))
        self.assertEqual(engines[2][1], 2, "a given --max-reads wins")
        # Task 0266: all clean-up steps unless --clean-up-steps names some (None: image_cleanup.STEPS).
        self.assertEqual([None, None, None, ["deskew", "despeckle"]], steps)


def _real_models():
    folder = os.environ.get("READING_DOCTR_MODELS", "")
    try:
        import doctr  # noqa: F401
    except ImportError:
        return None
    return folder if folder and os.path.isdir(folder) else None


@unittest.skipUnless(_real_models(), "needs python-doctr and READING_DOCTR_MODELS (the pinned model files)")
class DoctrEngineRealModelsTest(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.engine = rs.DoctrWithTesseractSparse(_real_models(), os.environ.get("READING_DOCTR_DEVICE", "cpu"),
                                                 rs.TesseractPassThrough("tesseract", 60), 120)

    def test_the_engine_is_ready_from_the_pinned_files_only(self):
        self.assertIn("fast_base-688a8b34 crnn_vgg16_bn-0417f351", self.engine.version())

    def test_a_page_is_read_into_contract_words(self):
        image = SAMPLE.read_bytes()
        width, height = rs.png_size(image)
        start = time.perf_counter()
        words = self.engine.read_mode(image, "eng", 3, "page")
        seconds = time.perf_counter() - start
        self.assertGreater(len(words), 10)
        for w in words:
            self.assertTrue(w["text"] and "\t" not in w["text"] and "\n" not in w["text"])
            self.assertTrue(0 <= w["left"] <= w["left"] + w["width"] <= width)
            self.assertTrue(0 <= w["top"] <= w["top"] + w["height"] <= height)
            self.assertTrue(0 <= w["confidence"] <= 100)
        print("docTR page: %d words, %.2f s" % (len(words), seconds))

    def test_the_same_words_as_doctrs_own_pretrained_predictor(self):
        """The local pinned load reads as docTR's own download would (same models, same settings)."""
        from doctr.io import DocumentFile
        from doctr.models import ocr_predictor
        cache = os.environ.get("DOCTR_CACHE_DIR", "")
        if not all(os.path.isfile(os.path.join(cache, "models", pin["file"])) for pin in rs.DOCTR_MODELS.values()):
            # docTR's own predictor would download them: this test never does.
            self.skipTest("set DOCTR_CACHE_DIR to a folder already holding docTR's own downloads")
        own = ocr_predictor(pretrained=True)
        pages = DocumentFile.from_images(SAMPLE.read_bytes())
        expected = rs.words_from_doctr(own(pages).export()["pages"][0], pages[0].shape[1], pages[0].shape[0])
        self.assertEqual(self.engine.read_mode(SAMPLE.read_bytes(), "eng", 3, "page"), expected)


if __name__ == "__main__":
    unittest.main()
