# Reading service contract (task 0218, contract 1)

The reading service runs beside LexaVault on the same machine, as Ollama does. It takes one page image and returns its words, each with its place and confidence: the same shape LexaVault's own OCR (Tesseract) gives today. Detection rules, vision, the final check, Review, redaction and scoring are unchanged on both paths.

- **Who uses it:** LexaVault, when its platform setting `securedoc.reading.engine` is `PYTHON` (environment `SECUREDOC_READING_ENGINE`; default `PYTHON` since task 0230; `STANDARD` turns it off). It is read once at start-up and logged (`READING_ENGINE engine= service=`). Task C1: LexaVault also checks the `engine` the service names (health and every reading) against `securedoc.reading.python.engine` (default `doctr`; `doctr+tesseract-sparse` counts as `doctr`); another engine is a page not read (`OTHER_ENGINE`) and a service down for the check. The setting is ours, for every entity at once; customers never see it (owner, 4 Dec 20:40). The owner-run and benchmark tools set it per run.
- **Which readings:** only the reading for finding values (the Text, Find and Vision steps, and the page router in the Text step).
- **Never:** the burn check and the final check's re-read always read the standard way, whatever the setting. The safety net never depends on the new reader.
- **The skeleton** (`reading-service/reading_service.py`) uses the Python standard library only. Its one engine, `tesseract-passthrough`, runs Tesseract exactly as LexaVault does, so both paths can be compared word for word (`ReadingServiceComparisonTest`).

## Endpoints

Base URL: `securedoc.reading.python.url` (environment `SECUREDOC_READING_PYTHON_URL`), default `http://127.0.0.1:8765` (task 0230). Blank means there is no service. The service binds `127.0.0.1` by default.

### `GET /v1/health`

`200` `{"status":"ok","contract":"1","engine":"tesseract-passthrough","engineVersion":"tesseract v5.4.0...","regions":"off"}` (`regions`: `docling` when started with `--regions docling`, task 0295), or `503` `{"status":"not ready","contract":"1","error":"ENGINE_NOT_READY"}`.

### `POST /v1/read?mode=page|sparse&language=eng&psm=3`

The body is the page image: `Content-Type: image/png` (or `image/jpeg`), at most 40 MB.

| Query | Meaning |
|---|---|
| `mode` | `page`: a page reading (default). `sparse`: the second reading that finds small field codes beside a photo (task 0177). |
| `language` | The OCR language, as `securedoc.ocr.tesseract.language` (letters, digits, `_` and `+`). |
| `psm` | A hint for Tesseract-based engines: the page mode for `mode=page` (0 to 13). A sparse reading is always Tesseract's sparse-text mode (11). Other engines may ignore it. |
| `cleanup` | Task 0266: `on` cleans the page image before it is read (straighten, flatten a photo, contrast, fade a pale watermark, remove fax specks; each only where the page needs it), `off` (default) reads it as sent. LexaVault sends `on` only with its internal switch `securedoc.reading.python.clean-up` (off by default). Another value is `400 BAD_REQUEST`. |
| `turned` | `on` reads again any text printed sideways (page mode only): a column of word boxes much taller than wide, or ink no word box covers shaped as a turned line (taller than wide, about one line of text wide), is cropped, read turned a quarter each way, and the more confident turn's words replace the upright reading's pieces there, as one block of their own in the order read, with boxes on the page sent. `off` (default) reads as before. A turned reading under 60 confidence, or one that fails, keeps the upright reading. LexaVault sends `on` only with its internal switch `securedoc.reading.python.turned-text`. |

`200` answer:

```json
{"contract":"1","engine":"tesseract-passthrough","engineVersion":"tesseract v5.4.0.20240606","mode":"page",
 "width":1870,"height":2420,
 "words":[{"block":1,"paragraph":1,"line":1,"word":1,"left":180,"top":201,"width":96,"height":30,"confidence":96.5,"text":"Name"}]}
```

- `width` and `height` are the image's, when the service can tell (PNG). LexaVault refuses an answer for an image of another size.
- **Words** are in the engine's own reading order:
  - `block`, `paragraph`, `line` and `word` number them as Tesseract's TSV does: words on one line share block, paragraph and line.
  - `left`, `top`, `width` and `height` are in pixels of the image sent, all whole numbers from 0.
  - `confidence` is on Tesseract's scale, 0 to 100 (`-1` = none).
  - `text` is one word, with no tab or line break.
- Task 0266, with `cleanup=on`: the words are read from the cleaned image, and every box is given **on the image sent** (each word's four corners taken back through the clean-up's inverse matrix; the smallest upright box around them, rounded outwards, inside the page). `width` and `height` stay those of the image sent. The answer adds `"cleanup":"on"` and `"cleanupSteps"` (the steps that changed the page, possibly none). If the clean-up fails, the page is read as sent and the answer says `"cleanup":"failed"`. A service from before 0266 ignores the query and reads the page as sent (no `cleanup` in its answer), so the contract number stays 1.
- LexaVault turns each word into a Tesseract TSV word row and builds the page from those rows exactly as from its own reading:
  - It rebuilds the reading order from the page's geometry.
  - It joins a sparse reading only where the page reading has no word.
  - It averages word confidence to give the page confidence.
  - It straightens the page and tries quarter turns before asking, and puts the words' places back on the page as given. The orientation check itself stays LexaVault's (Tesseract).

### `POST /v1/regions` (task 0295; only with `--regions docling`)

The context layer's table cells (Source A; LexaVault `securedoc.detection.context-layer.regions=docling`, address `securedoc.detection.context-layer.regions-url`, by default the base URL above). The body is **one page** as a PDF: `Content-Type: application/pdf`, at most 40 MB. Docling's layout model and TableFormer read it with Docling's OCR off and its cell matching off, so a typed page and a scanned page give cells alike.

`200` `{"contract":"1","regions":"docling","regionsVersion":"docling 2.157.0","cells":[{"table":0,"row":1,"col":0,"rowSpan":1,"colSpan":1,"columnHeader":false,"rowHeader":false,"left":0.1,"top":0.2,"width":0.3,"height":0.05}]}`. Boxes are page fractions with a top-left origin, as the read words' spans in LexaVault. **No text**: LexaVault puts its own reader's words into the cells. A page with no table answers `"cells":[]`.

LexaVault asks only for the pages that still hold a value after the rules (about one in ten), once per document. Any failure leaves that page out (`PAGE_REGIONS_FAILED`, codes and counts only), and the layer reads the page's lines instead: the cells only add context, never remove a cover.

The weights (layout model Apache-2.0, TableFormer CDLA-Permissive-2.0) are pinned by size and SHA-256 in `page_regions.py` (`DOCLING_MODELS`); the service does not start with others. They are fetched once at install (`--fetch-regions-models`), never at run time.

### Errors

Every error body is `{"contract":"1","error":"<CODE>"}`. It holds a code only, never page text.

| Status | Code | When |
|---|---|---|
| 400 | `UNREADABLE_IMAGE` | Not a PNG or JPEG, or not sent as one |
| 400 | `BAD_REQUEST` | Unknown mode, a bad language or psm |
| 400 | `NOT_A_PDF` | `/v1/regions`: not a PDF, or not sent as one |
| 404 | `REGIONS_OFF` | `/v1/regions` on a service started without `--regions docling` |
| 404 | `NOT_FOUND` | Another path |
| 411 | `LENGTH_REQUIRED` | No `Content-Length` |
| 413 | `IMAGE_TOO_LARGE` | Over 40 MB |
| 500 | `ENGINE_FAILED` | The engine failed |
| 503 | `ENGINE_NOT_READY` / `BUSY` | The engine is not installed or not ready, or a page waited longer than `--wait-seconds` (default 30) for a free slot while the service read as many pages as it may (`--max-reads`, default 4). A page over the limit waits; it is not refused at once |
| 504 | `ENGINE_TIMEOUT` | The engine took longer than its own timeout |

## Timeouts and fallback (LexaVault side)

- **Timeouts:** connecting waits `securedoc.reading.python.connect-timeout-ms` (default 2000). An answer waits as long as the standard reading may take (`securedoc.ocr.tesseract.timeout-seconds`, default 60).
- **Fallback:** anything other than a whole, well-formed contract-1 answer means **that page is read the standard way**: no URL, refused connection, timeout, any non-200, a body that is not JSON, another contract, another image size, a malformed word. If the page needs both a page reading and a sparse reading, both come from the service or neither does; a page never mixes the two.
- **It is never silent.** Each such page logs `READING_FALLBACK page=<n> reason=<code> reading=STANDARD` (warning) and a `reading.fallback` line in the development debug trace.
  - Reason codes: `NOT_CONFIGURED`, `CONNECT_FAILED`, `CONNECT_TIMEOUT`, `TIMEOUT`, `INTERRUPTED`, `HTTP_<status>[_<CODE>]`, `BAD_ANSWER`, `OTHER_CONTRACT`, `OTHER_IMAGE_SIZE`.
- A page the service reads logs `READING_SERVICE page= engine= version= words= ms=` at debug level, and a `reading.service` trace line.

## Privacy

- **The service** never logs or keeps page text or images. Its log lines hold the method, the path (without the query) and the status. The image goes to Tesseract on its standard input, never to disk. An unexpected failure logs its type only.
- **LexaVault's log lines** hold page numbers, codes, counts and the engine's name and version only.

## Changing the contract

A new contract number is a new major version: the service answers `contract`, and LexaVault refuses any number it does not know (`OTHER_CONTRACT`), reading the page the standard way. Engines chosen later (task 0219) keep this contract; each library they need is named to the owner before it is added.
