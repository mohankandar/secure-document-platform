"""Tests for the table-cell source (task 0295). Standard library only:  python -m unittest -v  (in this folder).

The Docling test runs only where Docling and its weights are installed (READING_REGIONS_MODELS names the folder)."""
import os
import threading
import unittest
import urllib.error
import urllib.request
import json
from pathlib import Path

import page_regions as pr
import reading_service as rs
from test_reading_service import FakeEngine

PDF = b"%PDF-1.7\n% a one-page PDF stands here\n"


class Box:
    def __init__(self, l, t, r, b):
        self.l, self.t, self.r, self.b = l, t, r, b

    def to_top_left_origin(self, page_height):
        return self


class Cell:
    def __init__(self, row, col, box, column_header=False, row_header=False, rows=1, cols=1, text="SSN 412-55-7531"):
        self.start_row_offset_idx, self.end_row_offset_idx = row, row + rows
        self.start_col_offset_idx, self.end_col_offset_idx = col, col + cols
        self.bbox, self.column_header, self.row_header, self.text = box, column_header, row_header, text


class Ns:
    def __init__(self, **kw):
        self.__dict__.update(kw)


def document(cells):
    table = Ns(prov=[Ns(page_no=1)], data=Ns(table_cells=cells))
    return Ns(tables=[table], pages={1: Ns(size=Ns(width=600.0, height=800.0))})


class FakeRegions:
    name = "fake-regions"

    def __init__(self):
        self.calls = 0

    def version(self):
        return "fake-regions 1"

    def cells(self, pdf):
        self.calls += 1
        return [{"table": 0, "row": 0, "col": 0, "rowSpan": 1, "colSpan": 1, "columnHeader": True, "rowHeader": False,
                 "left": 0.1, "top": 0.1, "width": 0.2, "height": 0.05}]


class Running:
    def __init__(self, regions):
        self.service = rs.Service(FakeEngine(), 2, 5.0, regions=regions)
        self.server = rs.ReadingServer(("127.0.0.1", 0), rs.handler_for(self.service))
        self.url = "http://127.0.0.1:%d" % self.server.server_address[1]
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def call(self, path, body=None, content_type="application/pdf"):
        request = urllib.request.Request(self.url + path, data=body, method="POST" if body is not None else "GET")
        if body is not None:
            request.add_header("Content-Type", content_type)
        try:
            with urllib.request.urlopen(request, timeout=10) as answer:
                return answer.status, json.loads(answer.read())
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read())

    def close(self):
        self.server.shutdown()
        self.server.server_close()


class RegionsRouteTest(unittest.TestCase):
    def test_off_by_default_answers_404_regions_off(self):
        running = Running(None)
        try:
            self.assertEqual((404, {"contract": "1", "error": "REGIONS_OFF"}), running.call("/v1/regions", PDF))
            self.assertEqual("off", running.call("/v1/health")[1]["regions"])
        finally:
            running.close()

    def test_on_answers_cells_and_names_the_source(self):
        regions = FakeRegions()
        running = Running(regions)
        try:
            status, body = running.call("/v1/regions", PDF)
            self.assertEqual(200, status)
            self.assertEqual(("1", "fake-regions", 1), (body["contract"], body["regions"], len(body["cells"])))
            self.assertEqual("fake-regions", running.call("/v1/health")[1]["regions"])
        finally:
            running.close()

    def test_not_a_pdf_is_400_and_never_converted(self):
        regions = FakeRegions()
        running = Running(regions)
        try:
            self.assertEqual((400, "NOT_A_PDF"), (lambda r: (r[0], r[1]["error"]))(running.call("/v1/regions", b"png")))
            self.assertEqual(400, running.call("/v1/regions", PDF, content_type="image/png")[0])
            self.assertEqual(0, regions.calls)
        finally:
            running.close()


class CellsOfTest(unittest.TestCase):
    def test_boxes_in_page_fractions_with_rows_columns_spans_and_headers_and_no_text(self):
        cells = pr.cells_of(document([Cell(0, 0, Box(60, 80, 180, 120), column_header=True),
                                      Cell(1, 0, Box(60, 120, 180, 160), cols=2)]))
        self.assertEqual(2, len(cells))
        first, second = cells
        self.assertAlmostEqual(0.1, first["left"])
        self.assertAlmostEqual(0.1, first["top"])
        self.assertAlmostEqual(0.2, first["width"])
        self.assertAlmostEqual(0.05, first["height"])
        self.assertEqual((True, False), (first["columnHeader"], first["rowHeader"]))
        self.assertEqual((1, 0, 1, 2), (second["row"], second["col"], second["rowSpan"], second["colSpan"]))
        self.assertNotIn("412", json.dumps(cells))

    def test_a_cell_without_a_box_or_with_no_area_is_left_out(self):
        self.assertEqual([], pr.cells_of(document([Cell(0, 0, None), Cell(0, 1, Box(60, 80, 60, 120))])))


class PinnedWeightsTest(unittest.TestCase):
    def test_missing_weights_stop_the_start(self):
        import tempfile
        with tempfile.TemporaryDirectory() as empty:
            with self.assertLogs("reading-service"):
                self.assertRaises(RuntimeError, pr.DoclingRegions, empty, 1)


MODELS = os.environ.get("READING_REGIONS_MODELS", "")
SAMPLE = os.environ.get("READING_REGIONS_SAMPLE_PDF", "")


@unittest.skipUnless(MODELS and SAMPLE and Path(SAMPLE).is_file(), "Docling, its weights or a sample PDF is not here")
class DoclingTest(unittest.TestCase):
    """A one-page PDF with a table (READING_REGIONS_SAMPLE_PDF) gives cells inside the page."""

    def test_a_table_page_gives_cells(self):
        cells = pr.DoclingRegions(MODELS, 2).cells(Path(SAMPLE).read_bytes())
        self.assertGreater(len(cells), 0)
        for c in cells:
            self.assertTrue(0 <= c["left"] < c["left"] + c["width"] <= 1.000001)
            self.assertTrue(0 <= c["top"] < c["top"] + c["height"] <= 1.000001)


if __name__ == "__main__":
    unittest.main()
