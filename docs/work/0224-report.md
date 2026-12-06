# Report 0224: docTR reading engine in the Python service

Date: 2026-12-05
Branch: `feature/0224-doctr-engine`, stacked on A's `feature/0218-reading-service` `3236ae2d` (not for `next` before PR #79, and after 0218). Built and tested in worktree `lv-c-base`.
Outcome: **built; proof 1 passed; proof 2 (`--quick` side by side, B 08:06) not passed: 0 leaks both ways, but 2 over-redactions as proposed with docTR (0 with Standard)**, traced to the MRZ line read as one word; fixed in this branch (design chat 08:20), the +1 widening still open. Packages approved and the weights' use decided by the owner (08:01).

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

The design chat put this to the owner (QUEUE-C 02:17). **Owner 5 Dec 08:01:** torch, torchvision and python-doctr are approved as the Python service's dependencies; the docTR weights are used now, and the owner writes to Mindee in parallel for a written confirmation. The engine stays off by default (`tesseract-passthrough`).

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

**Proof 2** (B, QUEUE-B 5 Dec 08:06; `--quick` on preview/round9 `eb1e5dc5`, 60 cases + 14 leak traps; docTR on cpu, `--max-reads 16`; `READING_FALLBACK` 0 in both rounds):

| | Standard (06:44) | Python, docTR cpu |
|---|---|---|
| leaks before review / as proposed | 0 / 0 | 0 / 0 |
| over-redaction before review / as proposed | 0 / 0 | **0 / 2** |
| to Review (target at most 7 of 60) | 8 | 8 |
| leak traps | 14 of 14 | 14 of 14 |
| processing, v6d + v6 | 515 + 483 s | 352 + 383 s |
| `--quick` total | 63 min 48 s | 54 min 29 s |

**Not passed:** the 2 over-redactions (one v6d, one v6 passport case, page 1) are the MRZ line's passport number (kind off) under the `DATE_OF_BIRTH` box from `own-label-rule-mrz`, which comes from the MRZ share of the word's box. Traced (C, 5 Dec):
- docTR reads each MRZ line as **one word** of the whole line (box from the line's first to its last character, confidence about 50). Tesseract splits it into several words.
- docTR's character count for the line is not steady: the same page read at 150, 200, 220 and 300 dpi and at the image's own size gives 43, 44 or 45 characters (the fillers at the end).
- Line not read as 44 characters: the MRZ date of birth is `CHARACTERS_UNSURE`, and its box is the union of its words (0169). With docTR that is the **whole line**, number included (the app's box: 0.115 to 0.742 of the page width, the docTR word plus the pad). With Tesseract it is only the date's own word.
- Before review the item goes to a person (0 over-redaction). Accepted as proposed, the whole line is covered and the passport number (kind off) with it.

**The MRZ fix** (design chat 5 Dec 08:20, "approved, narrowed"; built in this branch): `FindingLocationMapper.mrzDateInWholeLineWord`, called from `resolveBoundingBox` for `own-label-rule-mrz` when the 44-character share (0169) gives nothing.
- The date (characters 14-19), in one word that holds the whole line, is boxed by its share of that word's **44 printed characters**. docTR's box is the line's ink whatever count it read; the read count's pitch put the box's right edge into the sex field.
- Widened by the count error (|read − 44|) on each side; the 0.002 pad is held inside characters 11-20.
- A box that would reach characters 1-10 (number, check digit) or 21 (sex) gets no box: a person places it.
- The passport number, and a line read as several words (Tesseract), keep the rule before.
- **Open with the design chat:** 08:20 said widen by "count error + 1". Built without the +1 (`MRZ_DATE_EXTRA_WIDENING` 0). With +1, every ±1 read reaches character 21 and goes to a person with no box, so neither passport's date would be covered (asked in QUEUE-C 08:25). One constant changes if the design chat says +1.

Tests:
- New `Task0224MrzWholeLineWordTest`, 5 tests: 43 and 45 boxed inside 11-20; 42 and 46 no box; 44 keeps 0169's share; several words and the passport number unchanged.
  - 2 fail without the change (the call taken out once, then put back).
  - `Task0169CopiesTest` 12 and `Task0179MrzAgreementTest` 5 unchanged and green.
- Unit set: `mvn -o -B -Pdev-build test -pl securedoc-api -am -Dtest='com.securedoc.platform.application.**.*Test,com.securedoc.platform.infrastructure.detection.**.*Test,com.securedoc.platform.infrastructure.ocr.**.*Test,VisionModelAdapterTest,*Vision*Test,FinalCheck*Test,FinalPattern*Test,SecondCheck*Test,Task019*Test,Task018*Test,Task020*Test,Task021*Test,Task022*Test,DetectorVersionLengthTest' -Dsurefire.failIfNoSpecifiedTests=false`: application 885, infrastructure 148, api 357 (37 opt-in skipped), 0 failed.
- No test changed or removed.

Replay (`PageReplayTool`, new option `REPLAY_READING=python`, rules only, kinds as B's run with passport off; docTR service on cpu). Black share of each place on MRZ line 2, with the place as the scorer's reading puts it:

| | number (1-9) | date (14-19) | sex (21) |
|---|---|---|---|
| no cover (the ink alone) | 0.29-0.30 | 0.29-0.32 | 0.24 |
| B's run before the fix (the whole word, 0.115-0.742) | **1.00** | 1.00 | 1.00 |
| v6-14 docTR, the product's own kept file (all proposals taken) | 0.30 | **1.00** | 0.30 |
| v6d-24 docTR, its date box accepted (box 0.285-0.400) | 0.29 | **1.00** | 0.35 |
| Standard, both (unchanged) | 0.29-0.30 | 1.00 | 0.24 |

- v6d-24 with docTR, rules only: the file is held by the final check (the printed date left readable, `LEFT_READABLE`, with no AI), so there is no kept file. Its date box was accepted by hand on the page image instead.
- The sex field's 0.30-0.35: the box ends at character 21's edge in docTR's geometry. The scorer's own reading puts that edge a pixel or two further left.

**Maps:** `01-detection/04-ocr-vision.md` (0224 after 0218), `14-build-ci-tools.md` (the reading-service row), `01-detection/01-rules.md` (MRZ: the 0224 rule; `resolveMrzWordBox` lines moved), `01-detection/DETECTION-MAP.md` (`REPLAY_READING`), REGISTER LV-295 (high, FIXED; counts high 19/31, total FIXED 66/268; numbered LV-295 at the round 9 batch, as 0222 took LV-294 first). `python docs/architecture/maps/check-refs.py .`: 0 broken.

No other product's name or behaviour in code.
