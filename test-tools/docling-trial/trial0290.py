"""Task 0290: Docling layout + TableFormer trial on CPU (trial only; nothing goes into the product).

Usage (from any folder, with the trial venv's python, run isolated):
  python -I trial0290.py download          # weights only: layout + TableFormer, no OCR models
  python -I trial0290.py run [SET ...]     # SET in v6d v6 v6e v7 v7x (default: all)
  python -I trial0290.py run-tesseract [SET ...]  # pages without a text layer, OCR by the machine's Tesseract

Docling's OCR is off (do_ocr=False): its OCR engine (rapidocr) uses PaddleOCR-derived
models, which the plan excludes. Layout and TableFormer read the page image and the
PDF's own text layer only.

Output is counts only, never values: per page the region labels, the tables, and for
each expected (answer-key) value whether it sits in a table cell, and whether that cell
has a column or row header in its table.
"""
import json
import re
import sys
import time
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
WORK = Path("C:/dev/lexavault/docling-trial")  # weights and results stay outside the repo
MODELS = WORK / "models"
OUT = WORK / "results"
PDFS = Path("C:/dev/lexavault/test-pdfs")
KEYS = HERE.parent / "owner-run" / "sets"
SETS = ["v6d", "v6", "v6e", "v7", "v7x"]


def compact(s):
    return re.sub(r"[^A-Za-z0-9]", "", s or "").upper()


def letters(s):
    return sum(ch.isalpha() for ch in s or "")


def is_label(text):
    """A cell that reads as a field label: some letters, at most two digits."""
    t = text or ""
    return letters(t) >= 3 and sum(ch.isdigit() for ch in t) <= 2


KIND_WORDS = [  # kind name start -> label words (lower case, compact) that name it
    ("ssn", ["ssn", "socialsecurity", "taxpayerid", "tin"]),
    ("date of birth", ["dob", "dateofbirth", "birth", "born"]),
    ("bank account", ["account", "acct"]),
    ("bank routing", ["routing", "aba", "transit"]),
    ("credit card", ["card"]),
    ("cvv", ["cvv", "cvc", "securitycode"]),
    ("driver", ["driver", "license", "licence", "dl"]),
    ("credit score", ["score", "fico"]),
    ("passport", ["passport"]),
    ("itin", ["itin", "taxpayer"]),
    ("ein", ["ein", "employerid"]),
]


def names_kind(kind, text):
    k = kind.lower()
    t = re.sub(r"[^a-z]", "", (text or "").lower())
    for start, words in KIND_WORDS:
        if k.startswith(start):
            return any(w in t for w in words)
    return False


def answer_key(setname):
    """documents with folder, file, expected [(kind, value, page)]."""
    idx = PDFS / f"watched-drops-{setname}" / "_index.json"
    if not idx.exists():
        idx = KEYS / f"watched-drops-{setname}-expected.json"
    return json.loads(idx.read_text(encoding="utf-8"))["documents"]


def download():
    from docling.utils.model_downloader import download_models

    MODELS.mkdir(exist_ok=True)
    download_models(
        output_dir=MODELS, progress=False,
        with_layout=True, with_tableformer=True,
        with_form_field_classifier=False, with_code_formula=False,
        with_picture_classifier=False, with_rapidocr=False,
    )
    for p in sorted(MODELS.iterdir()):
        print("downloaded:", p.name)


TESSERACT = "C:/Program Files/Tesseract-OCR/tesseract.exe"
OCR = None  # None: Docling's OCR off; "tesseract": the machine's own Tesseract 5.4 (no Paddle models)


def converter():
    from docling.datamodel.accelerator_options import AcceleratorDevice, AcceleratorOptions
    from docling.datamodel.base_models import InputFormat
    from docling.datamodel.pipeline_options import PdfPipelineOptions, TableFormerMode
    from docling.document_converter import DocumentConverter, PdfFormatOption

    opts = PdfPipelineOptions(artifacts_path=str(MODELS), do_ocr=OCR is not None, do_table_structure=True)
    if OCR == "tesseract":
        from docling.datamodel.pipeline_options import TesseractCliOcrOptions
        opts.ocr_options = TesseractCliOcrOptions(lang=["eng"], tesseract_cmd=TESSERACT, force_full_page_ocr=True)
    opts.table_structure_options.mode = TableFormerMode.ACCURATE
    opts.table_structure_options.do_cell_matching = True
    opts.accelerator_options = AcceleratorOptions(device=AcceleratorDevice.CPU, num_threads=4)
    return DocumentConverter(format_options={InputFormat.PDF: PdfFormatOption(pipeline_options=opts)})


def find_pdf(setname, folder, file):
    """The folder on disk may carry a suffix after the answer key's folder name."""
    base = PDFS / f"watched-drops-{setname}"
    exact = base / folder / file
    if exact.exists():
        return exact
    hits = [p / file for p in base.glob(folder + "-*") if (p / file).exists()]
    return hits[0] if len(hits) == 1 else exact


def page_of(item):
    return item.prov[0].page_no if getattr(item, "prov", None) else None


def run(sets):
    conv = converter()
    OUT.mkdir(exist_ok=True)
    for setname in sets:
        rows = []
        for d in answer_key(setname):
            if OCR and d.get("rendering") == "typed":
                continue  # the Tesseract pass is for pages without a text layer
            pdf = find_pdf(setname, d["folder"], d["file"])
            if not pdf.exists():
                rows.append({"folder": d["folder"], "file": d["file"], "error": "missing"})
                continue
            t0 = time.perf_counter()
            try:
                doc = conv.convert(str(pdf)).document
            except Exception as ex:  # report, never guess
                rows.append({"folder": d["folder"], "file": d["file"], "error": type(ex).__name__})
                continue
            secs = time.perf_counter() - t0
            npages = max(1, len(doc.pages))
            labels = Counter()
            text_chars = Counter()
            for item, _lvl in doc.iterate_items():
                p = page_of(item)
                labels[(p, str(item.label))] += 1
                text_chars[p] += len(getattr(item, "text", "") or "")
            tables = []
            cells = []  # (page, table index, compact text, has header in table for this cell)
            for ti, t in enumerate(doc.tables):
                p = page_of(t)
                tc = t.data.table_cells
                col_hdr = {(c.start_col_offset_idx) for c in tc if c.column_header}
                row_hdr = {(c.start_row_offset_idx) for c in tc if c.row_header}
                tables.append({"page": p, "rows": t.data.num_rows, "cols": t.data.num_cols,
                               "header_cells": sum(1 for c in tc if c.column_header or c.row_header),
                               "empty_cells": sum(1 for c in tc if not (c.text or "").strip())})
                grid = {}
                for c in tc:
                    for r in range(c.start_row_offset_idx, c.end_row_offset_idx):
                        for k in range(c.start_col_offset_idx, c.end_col_offset_idx):
                            grid[(r, k)] = c
                for c in tc:
                    is_hdr_cell = c.column_header or c.row_header
                    hdr = (not is_hdr_cell) and ((c.start_col_offset_idx in col_hdr)
                                                 or (c.start_row_offset_idx in row_hdr))
                    left = grid.get((c.start_row_offset_idx, c.start_col_offset_idx - 1))
                    above = grid.get((c.start_row_offset_idx - 1, c.start_col_offset_idx))
                    near = [n for n in (left, above) if n is not None and n is not c and is_label(n.text)]
                    hdr_texts = [h.text for h in tc if (h.column_header and h.start_col_offset_idx == c.start_col_offset_idx)
                                 or (h.row_header and h.start_row_offset_idx == c.start_row_offset_idx)]
                    label_texts = [n.text for n in near] + hdr_texts + [c.text]
                    cells.append((p, ti, compact(c.text), hdr, bool(near), is_hdr_cell, label_texts))
            found = []
            for exp in d.get("expected", []):
                kind, value, page = exp[0], exp[1], exp[2]
                v = compact(value)
                hit = [c for c in cells if v and v in c[2] and (page is None or c[0] == page)]
                found.append({"kind": kind, "page": page,
                              "in_table": bool(hit), "header_over_it": any(c[3] for c in hit),
                              "label_beside": any(c[4] for c in hit),
                              "label_in_cell": any(letters(c[2].replace(v, "", 1)) >= 3 for c in hit),
                              "in_header_cell": any(c[5] for c in hit),
                              "right_label": any(names_kind(kind, t) for c in hit for t in c[6])})
            rows.append({
                "folder": d["folder"], "file": d["file"], "rendering": d.get("rendering"),
                "pages": npages, "seconds": round(secs, 2), "seconds_per_page": round(secs / npages, 2),
                "regions": {f"{p}:{lab}": n for (p, lab), n in sorted(labels.items(), key=str)},
                "text_chars_by_page": {str(p): n for p, n in text_chars.items()},
                "tables": tables, "expected": found,
            })
            print(setname, d["folder"], d["file"], f"{secs:.1f}s", len(tables), "tables", flush=True)
        (OUT / f"{setname}{'-' + OCR if OCR else ''}.json").write_text(json.dumps(rows, indent=1), encoding="utf-8")


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "download":
        download()
    elif len(sys.argv) > 1 and sys.argv[1] == "run":
        run(sys.argv[2:] or SETS)
    elif len(sys.argv) > 1 and sys.argv[1] == "run-tesseract":
        OCR = "tesseract"
        run(sys.argv[2:] or SETS)
    else:
        print(__doc__)
