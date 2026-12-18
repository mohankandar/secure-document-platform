# reading-service (task 0218)

The Python reading service LexaVault uses when its platform setting `SECUREDOC_READING_ENGINE` is `PYTHON` (ours, not a customer setting). Its default engine (Tesseract pass-through) uses the standard library only; the docTR engine (`--engine doctr`, task 0224) needs the packages in `requirements-doctr.txt` and the pinned models (`--fetch-models`).

**Table cells (task 0295, `--regions docling`, off by default):** `POST /v1/regions` answers a one-page PDF's table cells (boxes only, no text) from Docling's layout model and TableFormer, its OCR off. Install with `requirements-docling.txt` and fetch the pinned weights once with `--fetch-regions-models --regions-models DIR`. It can run in this service or as a second one on its own port (`--engine tesseract-passthrough --regions docling --port 8786`; LexaVault's `securedoc.detection.context-layer.regions-url`). Tests: `python -m unittest test_page_regions` (the Docling test runs where `READING_REGIONS_MODELS` and `READING_REGIONS_SAMPLE_PDF` are set).

- Contract: [docs/architecture/READING-SERVICE-CONTRACT.md](../docs/architecture/READING-SERVICE-CONTRACT.md)
- Install on Windows: [docs/install/READING-SERVICE.md](../docs/install/READING-SERVICE.md)
- Run: `python reading_service.py` (127.0.0.1:8765)
- Image clean-up (task 0266): `image_cleanup.py`, used only for a request with `cleanup=on` (LexaVault's internal switch `securedoc.reading.python.clean-up`, off by default); boxes are answered on the image sent. Needs numpy and OpenCV (`requirements-doctr.txt`).
- Turned text: `turned_text.py`, used only for a page read with `turned=on` (LexaVault's internal switch `securedoc.reading.python.turned-text`, off by default). A line printed sideways (a card number up the margin) is read again turned, and its words come back in the order read with their boxes on the page. Tests: `python -m unittest test_turned_text` (needs Pillow; the real-model tests run with `READING_DOCTR_MODELS`).
- Tests: `python -m unittest -v` in this folder. The pass-through test needs Tesseract on the PATH, and is skipped otherwise. The real docTR tests run with python-doctr installed and `READING_DOCTR_MODELS=models`. The clean-up tests (`test_image_cleanup.py`) need numpy and OpenCV and are skipped without them; its switch tests always run.
- Word-for-word comparison with LexaVault's own reading: `ReadingServiceComparisonTest` (opt-in, `RUN_READING_SERVICE_TESTS=true`, the service running).
- docTR against the standard reading on a test set (expected values found each way, counts only): `ReadingEngineValueComparisonTest` (opt-in, `RUN_READING_SERVICE_TESTS=true` and `LEXAVAULT_READING_SETS`).
