# Report 0290: Docling layout model and TableFormer trial (CPU)

Date: 2026-12-09
Branch: `feature/0290-docling-trial`, from `next` `89c941ce`. Not merged (the owner merges).
Asked by: design chat 20:40 (January plan, week 1; R3/R4); 22:12 (install the code into a trial venv only; weights from Docling's own repository; run after C's "0292 done"); 23:47 (Docling's OCR off agreed).

**Nothing in the product changed.** The trial ran in a venv outside the repository, on CPU only, after C's "0292 done" (00:14), beside B's GPU round.

## Answer in short
- **Tables on typed pages: yes.** On pages with a text layer, 254 of 300 expected values (85 %) sit in a table cell. 253 of them have a label in the cell beside or above them, in their own cell, or a table header. **225 (75 %) have a label that names their kind** (SSN, account, routing, card, birth and so on).
  - v6d 83 of 100, v6 93 of 106, v6e 49 of 80 (v6e's varied layouts are weaker).
- **"The header over each value": mostly not a header, a label beside it.** Docling reads our forms as tables of label and value cells. A real column or row header sits over only 105 of 300 values (35 %); the label is the cell to the left or above. A context layer must use the neighbour cell, not only headers.
- **Scanned pages need an OCR.** Docling's own OCR is off (below), so on pages without a text layer it still finds the tables (175 tables on 116 of 208 pages) but their cells are empty.
  - With the machine's own **Tesseract 5.4** as Docling's OCR (no Paddle models), 179 of 355 values (50 %) sit in a cell and 152 (43 %) have a label naming their kind.
  - This is a lower bound: a value counts only when Tesseract read it exactly.
  - It is best on clean scans (v6d 12 of 16) and worst on photo copies (8 to 13 of 30 to 38).
- **Free-text pages have no tables.** v7 and v7x (sentences, letters, statements) give 0 tables on all 34 files. **Five of the seven detection holds in 0295 are v7x pages**, so for them the context layer must take its regions from the reader's lines (the fallback in the 0295 design), not from Docling.
  - Of the two card-form holds, Docling (with Tesseract) put v6e-09's card number in a table cell under a "card" label; it found no table on v6e-16's card form.
- **No "form" or "key-value" regions.** Of the layout model's labels only text, section header, table, list item, picture, caption and footnote came out (v6d: 256 text, 181 section headers, 172 tables, 32 list items, 13 pictures, 1 caption).
- **CPU time:** median **2.0 s per page** (90 % under 5.1 s) with OCR off, on 4 threads, 402 pages. With Tesseract on the 208 pages without a text layer: median 3.8 s, 90 % under 5.7 s.
  - For comparison, C's 0292: the whole product with both AIs on CPU is 0.72 pages a minute (about 83 s a page). Docling would add 2 to 4 s a page.

## Licences
- Code (PyPI, in `C:\dev\lexavault\docling-trialenv`):
  - `docling` 2.157.0 (MIT), `docling-core` 2.110.0 (MIT), `docling-ibm-models` 4.0.5 (MIT), `torch` 2.15.0+cpu (BSD-3-Clause with bundled Apache-2.0, BSD-2-Clause, BSL-1.0, ISC and similar parts).
  - Every dependency's licence is in `docling-trialenv\licences.txt`, and exact versions in `freeze.txt`.
  - All are MIT, BSD, Apache-2.0 or PSF, except `certifi` (MPL-2.0). **No GPL.**
- Weights from `docling-project` on Hugging Face (669 MB), licence from each model card:
  - Layout model `docling-layout-heron` (and its ONNX copy): **Apache-2.0**.
  - TableFormer, `docling-models`: **CDLA-Permissive-2.0**.
- **Docling's OCR is not used.** Its OCR dependency `rapidocr` 3.10.1 was installed with Docling, but its models come from PaddleOCR, which the plan excludes; they were not downloaded and `do_ocr` is off. The second pass used the Tesseract already on the machine (`TesseractCliOcrOptions`), which the product already uses.

## How it was measured
- `test-tools/docling-trial/trial0290.py` (new, a test tool; map `14-build-ci-tools.md`): Docling's `DocumentConverter` with `do_table_structure=True`, TableFormer ACCURATE, cell matching on, CPU, 4 threads.
- For each file of v6d (104), v6 (104), v6e (105), v7 (20) and v7x (14), per page:
  - the regions and their labels, and the tables with their size and header cells;
  - for each value of the answer key (`_index.json` or `owner-run/sets/*-expected.json`): is it in a table cell (letters and digits compared, page checked), is a header over it, a label cell beside or above it, a label in its own cell, and does any of these name its kind (a short word list per kind, e.g. "routing", "aba", "transit").
- `run-tesseract`: the same for files without a text layer, with Tesseract as Docling's OCR (`force_full_page_ocr`).
- `summary0290.py` prints counts. **Results hold no values**: kind, page and true or false only. They are in `C:\dev\lexavault\docling-trial\results` (outside the repo).
- Limits:
  - the kind word list is mine, not the product's `KindLabels`;
  - the answer keys give no boxes, so on scans a value is matched by its text, which Tesseract may misread;
  - v7 has no values to cover (a field-check set), so it gives only regions and time.

## What it means for 0295 (the context layer)
1. Typed forms: Docling's table cells give "this value sits beside a label naming its kind" for about three in four values, and a region for nine in ten. That is the region and context input 0295 needs for typed forms.
2. Scanned forms: worth it only with our own reader's words in the cells. Docling's Tesseract run is a second OCR, so the product should put our reader's words into Docling's cell boxes instead of reading again. That is a design point for 0295, not measured here.
3. Free text (letters, statements, e-signed agreements): Docling adds nothing. The 0295 fallback (the reader's lines and sentences) is required, and it is where five of the seven holds are.
4. 0295's expectation of 5 of 7 holds decided does not rest on Docling. It rests on the fallback lines, the card check and the sentence context, and it stays a hypothesis until measured.

## Commands run
```
python -m venv C:\dev\lexavault\docling-trialenv ; pip install docling docling-ibm-models (torch CPU)   (22:12 approval; 8 Dec)
docling-trialenv\Scripts\python.exe -I trial0290.py download          (layout + TableFormer only)
docling-trialenv\Scripts\python.exe -I trial0290.py run               (v6d, v6, then v6e v7 v7x after a folder-name fix)
docling-trialenv\Scripts\python.exe -I trial0290.py run-tesseract     (v6d v6 v6e v7; v7x after an answer-key fix)
docling-trialenv\Scripts\python.exe -I summary0290.py <set>[-tesseract] ...
```
- 347 files, 0 errors. Two fixes during the run:
  - v6e, v7 and v7x folders carry a suffix after the answer key's folder name; the file is now looked up by prefix.
  - v7x answer-key entries have more than three fields.
- No tests: a trial tool, nothing in the product.

## Not done
- Docling in the product: not planned by this task. If 0295 takes it, it goes behind a switch, default off, with a licence entry (0231's list), and Paddle models never.
- Feeding our reader's words into Docling's cells (point 2 above): a 0295 step.

No other product's name or behaviour in code.
