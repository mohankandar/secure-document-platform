"""Task 0295 (Source A; owner 9 Dec 08:50): a page's table cells from Docling's layout model and TableFormer.

LexaVault's context layer asks for the cells of a page that still has a held value: a value in a cell takes its context
from its own cell, the cell beside or above it, and its column's or row's header. This module gives the cells' boxes
only. Docling's OCR is off (its OCR models are PaddleOCR-derived and never used) and so is its cell matching: the cells
are TableFormer's own boxes, on a typed page and a scanned page alike. LexaVault puts its own reader's words into them.

Nothing about the page is logged or kept, and the answer holds no text: boxes, rows, columns and header flags only.

Install (only with --regions docling): python -m pip install -r requirements-docling.txt, and the weights (layout and
TableFormer, no OCR models) in --regions-models, packaged with the install (fetched once with --fetch-regions-models,
never at run time).
"""
from __future__ import annotations

import io
import logging
import threading

log = logging.getLogger("reading-service")

# The weights, pinned by size and SHA-256 (Docling fetches the layout model at "main"; the files decide). Licences from
# each model card (task 0290): the layout model Apache-2.0, TableFormer CDLA-Permissive-2.0. No OCR model.
DOCLING_MODELS = {
    "layout": {"file": "docling-project--docling-layout-heron/model.safetensors", "bytes": 171658996,
               "sha256": "00333a43451945aaf89db8ca9c0a17e75d1537c17db60fdb91aa95f4c7929e0c",
               "repo": "docling-project/docling-layout-heron", "commit": "8f39ad3c0b4c58e9c2d2c84a38465abf757272d8",
               "licence": "Apache-2.0"},
    "tables": {"file": "docling-project--docling-models/model_artifacts/tableformer/accurate/tableformer_accurate.safetensors",
               "bytes": 212758388, "sha256": "2a7d6c924b3cd12fb99a09280ca9c33a89c5d60b93253617d2e088c1a40374d9",
               "repo": "docling-project/docling-models", "commit": "fc0f2d45e2218ea24bce5045f58a389aed16dc23",
               "licence": "CDLA-Permissive-2.0"},
}
DOCLING_VERSION = "2.157.0"


def check_pinned(models_dir: str) -> None:
    """Each pinned weight file in models_dir, by size and SHA-256; RuntimeError (the service does not start) otherwise."""
    import os
    from reading_service import sha256_of

    for role, pin in DOCLING_MODELS.items():
        path = os.path.join(models_dir, pin["file"])
        if not os.path.isfile(path) or os.path.getsize(path) != pin["bytes"] or sha256_of(path) != pin["sha256"]:
            log.error("Docling weights missing or not the pinned file role=%s", role)
            raise RuntimeError("Docling weights missing or not the pinned file: " + role)


def load_docling(models_dir: str, threads: int):
    """Docling's converter for one-page PDFs: layout + TableFormer (accurate), no OCR, no cell matching, CPU."""
    from docling.datamodel.accelerator_options import AcceleratorDevice, AcceleratorOptions
    from docling.datamodel.base_models import InputFormat
    from docling.datamodel.pipeline_options import PdfPipelineOptions, TableFormerMode
    from docling.document_converter import DocumentConverter, PdfFormatOption

    opts = PdfPipelineOptions(artifacts_path=models_dir, do_ocr=False, do_table_structure=True)
    opts.table_structure_options.mode = TableFormerMode.ACCURATE
    opts.table_structure_options.do_cell_matching = False
    opts.accelerator_options = AcceleratorOptions(device=AcceleratorDevice.CPU, num_threads=threads)
    converter = DocumentConverter(format_options={InputFormat.PDF: PdfFormatOption(pipeline_options=opts)})

    def convert(pdf: bytes):
        from docling.datamodel.base_models import DocumentStream
        return converter.convert(DocumentStream(name="page.pdf", stream=io.BytesIO(pdf))).document

    return convert


def fetch_regions_models(models_dir: str) -> int:
    """Install step: the layout and TableFormer weights only (no OCR, no other model)."""
    from docling.utils.model_downloader import download_models
    from pathlib import Path

    download_models(output_dir=Path(models_dir), progress=False, with_layout=True, with_tableformer=True,
                    with_form_field_classifier=False, with_code_formula=False, with_picture_classifier=False,
                    with_rapidocr=False)
    try:
        check_pinned(models_dir)
    except RuntimeError as e:
        print(str(e) + "; the fetched weights are not the pinned ones", file=__import__("sys").stderr)
        return 1
    print("Docling weights fetched and checked")
    return 0


def _clip(v: float) -> float:
    return min(1.0, max(0.0, v))


def cells_of(document) -> list[dict]:
    """The tables of a converted one-page document as cells with boxes in page fractions, top-left origin."""
    cells = []
    for index, table in enumerate(getattr(document, "tables", []) or []):
        prov = getattr(table, "prov", None)
        if not prov:
            continue
        size = document.pages[prov[0].page_no].size
        if not size or size.width <= 0 or size.height <= 0:
            continue
        for c in table.data.table_cells:
            if c.bbox is None:
                continue
            box = c.bbox.to_top_left_origin(page_height=size.height)
            left, top = _clip(box.l / size.width), _clip(box.t / size.height)
            right, bottom = _clip(box.r / size.width), _clip(box.b / size.height)
            if right <= left or bottom <= top:
                continue
            cells.append({"table": index, "row": c.start_row_offset_idx, "col": c.start_col_offset_idx,
                          "rowSpan": max(1, c.end_row_offset_idx - c.start_row_offset_idx),
                          "colSpan": max(1, c.end_col_offset_idx - c.start_col_offset_idx),
                          "columnHeader": bool(c.column_header), "rowHeader": bool(c.row_header),
                          "left": left, "top": top, "width": right - left, "height": bottom - top})
    return cells


class DoclingRegions:
    """One page at a time (the converter is not shared between threads)."""

    name = "docling"

    def __init__(self, models_dir: str, threads: int = 4, load=None):
        if load is None:
            check_pinned(models_dir)
        self._convert = (load or load_docling)(models_dir, threads)
        self._lock = threading.Lock()

    def version(self) -> str:
        try:
            from importlib.metadata import version
            return "docling " + version("docling")
        except Exception:  # noqa: BLE001 - a test's converter has no package
            return "docling"

    def cells(self, pdf: bytes) -> list[dict]:
        with self._lock:
            return cells_of(self._convert(pdf))
