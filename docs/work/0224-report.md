# Report 0224: docTR reading engine in the Python service

Date: 2026-12-05
Branch: `feature/0224-doctr-engine`, stacked on A's `feature/0218-reading-service` `3236ae2d` (not for `next` before PR #79, and after 0218). Built and tested in worktree `lv-c-base`.
Outcome: **built; proof 1 done; proof 2 (`--quick` side by side) waits for `--quick` in `next`**. The model weights' licence is the owner's call (open).

## Plan check
QUEUE-C 5 Dec 01:32 (design chat), task file `queue/0224-task.md`; C's 0219 pick (QUEUE-C 01:19), A's agreement on the contract (QUEUE-C 01:05). No schema change. No Java product code. No frozen area. The Python packages are new for the service only (listed below for the owner); nothing is added to the Java build.

## Change
`reading-service/reading_service.py`:
- **`--engine doctr`** (`DoctrWithTesseractSparse`, answer `engine` = `doctr+tesseract-sparse`):
  - a page reading is docTR, using the pinned `fast_base` detection and `crnn_vgg16_bn` recognition models;
  - a sparse reading is Tesseract mode 11, run exactly as the pass-through runs it. 0177's net is unchanged.
  - The default engine stays `tesseract-passthrough`.
- **The contract's words** (`words_from_doctr`):
  - docTR's 0–1 boxes become pixels of the image sent, clamped inside it;
  - confidence × 100 (`-1` where there is none);
  - block, line and word are numbered as docTR orders them, one paragraph per block;
  - no tab or line break in a word.
- **`--device cpu|cuda`, cpu by default.** Beside both Ollama models the 16 GB card has about 370 MiB to spare (0219). `cuda` where there is none: not ready.
- **Pinned models, offline:**
  - `DOCTR_MODELS` holds each file's name, size and SHA-256. `pinned_model_paths` checks them at start-up, and `load_doctr` builds the models with no pretrained or backbone download, then loads the local files.
  - `--fetch-models` downloads the two files once at install and checks them before keeping them.
  - A missing or other file answers 503 `ENGINE_NOT_READY`, and LexaVault reads the standard way, logged `READING_FALLBACK`.
- **One page at a time through docTR;** a page over `--timeout` answers 504 `ENGINE_TIMEOUT`.
- **`--max-reads` 16 by default for docTR** (with 0218's `--wait-seconds`, merged in, a page over the limit waits for a slot rather than being refused) (4 for the pass-through). In round 9's first python run the service had 4, the app read more pages at once, and 45 of the first 210 reads were answered 503 BUSY, so those pages were read the standard way. docTR still reads one page at a time; the others wait in line, inside the timeout.
- **Logging:** a failure logs its type only, never page text.
- **`Service.read`** tells an engine with `read_mode` the mode; the pass-through engine and A's tests are unchanged.

Also in this change:
- `reading-service/requirements-doctr.txt`;
- `.gitignore`: `models/`, so the weights are never committed;
- README;
- `docs/install/READING-SERVICE.md` section 5: packages, models, options and what "not ready" means;
- maps `01-detection/04-ocr-vision.md` and `14-build-ci-tools.md`.

## For the owner: packages (service only)
| Package | Version | Licence | Size |
|---|---|---|---|
| torch | 2.15.0 (CPU build; GPU build `+cu132` optional) | BSD-3-Clause | CPU about 0.55 GB, GPU about 2.9 GB |
| torchvision | 0.29.2 | BSD-3-Clause | small |
| python-doctr | 1.2.0 | Apache-2.0 | small; it pulls in numpy, opencv-python, Pillow, scipy, shapely, pyclipper, rapidfuzz, h5py, huggingface-hub, onnx, pypdfium2 and others |
| models | `fast_base-688a8b34.pt` (65.8 MB), `crnn_vgg16_bn-0417f351.pt` (63.3 MB) | **not stated in writing (see below)** | 124 MB |

## Licence of the models (asked in writing)
docTR's **code** is Apache-2.0 (README "Distributed under the Apache 2.0 License", LICENSE; the docs say "Apache 2.0, free for commercial use"). I found **no written licence for the released weights** or their training data:
- not in the README, LICENSE or release notes v0.8.1 and v0.12.0;
- no model card (Mindee has no public models on Hugging Face).

The design chat put this to the owner (QUEUE-C 02:17). Until the owner decides, the engine stays off by default and nothing ships.

## Proof
**Python tests:** `python -m unittest -v` in `reading-service`, with the standard library only: 26 run, 0 failed, 3 skipped (the real-model tests). That is A's 13 (after 0218's waiting slots, `24a06824`, merged in), plus 10 new in `test_doctr_engine.py` and 3 real-model ones:
- pixels and confidence;
- numbering;
- boxes clamped, a blank word left out, no tab or line break;
- a sparse read is Tesseract mode 11;
- a page read goes through docTR, not Tesseract;
- models missing or not pinned: not ready on every call;
- a failing load is not ready and logs its type only;
- a page over the timeout answers 504;
- over HTTP, both modes and the engine's name;
- the command line defaults: the pass-through with 4 reads at once, doctr on cpu with 16, and a given `--max-reads` wins.

**Real models** (`READING_DOCTR_MODELS=models`, the throwaway venv with python-doctr 1.2.0), 3 pass:
- ready from the pinned files only;
- a page read into valid contract words;
- **the same words as docTR's own pretrained predictor**.

With an empty docTR cache the engine **downloads nothing** (0 files).

`--fetch-models`: both files fetched and checked against their SHA-256.

**Quick set through LexaVault's own reading** (new opt-in `ReadingEngineValueComparisonTest`, Java test only; `TesseractOcrAdapter` Standard vs PYTHON with the docTR service on cpu; v6 + v6d, 240 pages; counts only):

| | Standard | docTR (cpu) |
|---|---|---|
| expected values found in the page text | 401 / 418 | **417 / 418** |
| found by this one only | 0 | 16 |
| must-not values found in the text | 854 / 883 | 876 / 883 |
| time for 240 pages | 124 s (0.51 s/page) | 188 s (0.78 s/page, HTTP included) |

Fallbacks: 0; every service answer was 200. This is the page reading as the Text, Find and Vision steps use it; the final check and the burn check stay Standard.

**Java:** `ReadingEngineValueComparisonTest` compiles (`mvn -o -B -q -Pdev-build test-compile -pl securedoc-api -am`). It runs only with `RUN_READING_SERVICE_TESTS=true` and `LEXAVAULT_READING_SETS`.

**Still to do:** proof 2, one `--quick` with `--reading python` (cpu) beside one Standard run (0 leaks and 0 over-redaction both ways on both; Review and time side by side). It waits for B's `--quick` in `next`, after PR #79.

**Maps:** `01-detection/04-ocr-vision.md` (0224 after 0218), `14-build-ci-tools.md` (the reading-service row). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
