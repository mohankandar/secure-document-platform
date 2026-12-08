# reading-service (task 0218)

The Python reading service LexaVault uses when its platform setting `SECUREDOC_READING_ENGINE` is `PYTHON` (ours, not a customer setting). Its default engine (Tesseract pass-through) uses the standard library only; the docTR engine (`--engine doctr`, task 0224) needs the packages in `requirements-doctr.txt` and the pinned models (`--fetch-models`).

- Contract: [docs/architecture/READING-SERVICE-CONTRACT.md](../docs/architecture/READING-SERVICE-CONTRACT.md)
- Install on Windows: [docs/install/READING-SERVICE.md](../docs/install/READING-SERVICE.md)
- Run: `python reading_service.py` (127.0.0.1:8765)
- Image clean-up (task 0266): `image_cleanup.py`, used only for a request with `cleanup=on` (LexaVault's internal switch `securedoc.reading.python.clean-up`, off by default); boxes are answered on the image sent. Needs numpy and OpenCV (`requirements-doctr.txt`).
- Tests: `python -m unittest -v` in this folder. The pass-through test needs Tesseract on the PATH, and is skipped otherwise. The real docTR tests run with python-doctr installed and `READING_DOCTR_MODELS=models`. The clean-up tests (`test_image_cleanup.py`) need numpy and OpenCV and are skipped without them; its switch tests always run.
- Word-for-word comparison with LexaVault's own reading: `ReadingServiceComparisonTest` (opt-in, `RUN_READING_SERVICE_TESTS=true`, the service running).
- docTR against the standard reading on a test set (expected values found each way, counts only): `ReadingEngineValueComparisonTest` (opt-in, `RUN_READING_SERVICE_TESTS=true` and `LEXAVAULT_READING_SETS`).
