# reading-service (task 0218)

The Python reading service LexaVault uses when its platform setting `SECUREDOC_READING_ENGINE` is `PYTHON` (ours, not a customer setting). It uses the standard library only.

- Contract: [docs/architecture/READING-SERVICE-CONTRACT.md](../docs/architecture/READING-SERVICE-CONTRACT.md)
- Install on Windows: [docs/install/READING-SERVICE.md](../docs/install/READING-SERVICE.md)
- Run: `python reading_service.py` (127.0.0.1:8765)
- Tests: `python -m unittest -v` in this folder. The pass-through test needs Tesseract on the PATH, and is skipped otherwise.
- Word-for-word comparison with LexaVault's own reading: `ReadingServiceComparisonTest` (opt-in, `RUN_READING_SERVICE_TESTS=true`, the service running).
