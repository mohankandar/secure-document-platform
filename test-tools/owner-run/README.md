# Owner test round, with a scorecard (task 0106)

One command runs the whole test set through LexaVault from a clean start and writes a scorecard. Every round starts from zero and is scored the same way, so rounds can be compared.

## Run a round

1. Docker Desktop and your local AI server are running, and the two models are named (see "The AI server" below). The backend is built (`.\Build-LexaVault-All.ps1`, or `C:\dev\lexavault\Update-And-Start.ps1`).
2. From the repository root:

```
node test-tools\owner-run\owner-run.mjs
```

or double-click `Run-OwnerRound.cmd`.

It takes about **15 minutes** on this laptop (both scorecards; the three long files and the vision readings take most of it). Your own LexaVault can keep running: the round uses its own ports.

What it does:

- starts the **test database** (container `lexavault-0106-pg`, port 55406; made the first time, used again after, see below) and LexaVault LOCAL against it, with the real models named in your AI settings (below);
- drops the test set from `C:\dev\lexavault\test-pdfs` into the watched folder: the 8 folders of `watched-drops-run2` (the 13 files and `long\*.pdf`), each with **new contract numbers**;
- waits until every case is finished or waits for a person, then **scores before anyone touches it** (scorecard 1, `before-review`);
- then, with no person, **accepts every proposal as it stands**: each value finding with a place is redacted as proposed, each page to check is marked checked with nothing added, and the case is approved. A finding without a place can't be redacted without a mark (task 0100), so its case stays held. Then it scores the delivered files again (scorecard 2, `as-proposed`). This shows what LexaVault's own proposals would deliver, so rounds can be compared without a person. `--no-accept` skips it;
- stops the app. The test database stays for the next round.

## One test database for every round (task 0223)

Rounds (and B's `--quick`) use **one** test database: the first round makes it, later rounds use it again. Its password is kept in `%TEMP%\lexavault-0106\db\password` (made by the tool, never printed), with the stored files beside it. Each round names its drops `<folder>~<round>`, so each is a new arrival, and the scorecard counts **only the cases this round's drops made**. The entity's settings are put back as the first round found them at the start of every round, with "Accept duplicate documents" on.

- `--fresh-db`: removes the test database and its files first, then makes a new one (for a clean comparison).
- `--drop-db`: removes the test database and its files, and stops (not while a round is kept or running).
- A round stops before it starts if the database still holds unfinished processing from an earlier round (`--fresh-db` then), or if any case was made before the round that its drops claim.

It never touches your containers (`securedoc-postgres`, `sdv-postgres`, `sdv-vault`, `lexa-keycloak`, `lexa-keycloak-db`), your normal database or your folders.

## The AI server (task 0139)

The product names no AI model, and neither does this runner. It takes the AI link and the two models from, in this order:

1. `--ai-link <url>`, `--text-model <name>`, `--vision-model <name>`;
2. the app's variables `SECUREDOC_AI_BASE_URL`, `SECUREDOC_AI_MODEL`, `SECUREDOC_AI_VISION_MODEL` (and `SECUREDOC_AI_VISION_BASE_URL`, `SECUREDOC_AI_API_KEY`);
3. `lexavault-ai.properties` at the repository root (not committed), the same file `Start-LexaVault-Local.ps1` reads: `securedoc.ai.base-url`, `securedoc.ai.model`, `securedoc.ai.vision.model`.

A link given nowhere is `http://localhost:11434`, as for `Start-LexaVault-Local.ps1`. A model given nowhere stops the round with a message saying where to name it. Before the round starts, the AI server must list both models (`GET /v1/models`). The app and the vision scoring speak the OpenAI-compatible chat format (`/v1/chat/completions`); how long a model stays loaded and its context length are the AI server's own settings. The scorecard's first line names the two models and the AI link (it named the Ollama version before task 0139). A round kept with `--review` is scored by `--after` with the models it ran with.

## The case-field check (task 0107)

The manifests keep their own contract and member numbers, the ones printed in the documents (since task 0223 the database is used again; the entity accepts duplicate documents, so each round's drops make new cases). Before export LexaVault looks for every case field in the documents; a case whose number is in none of its documents, or only as a look-alike, waits in Review. The scorecard's "Case field check" column shows the outcome per case (field names and outcomes, never a value). The unattended round keeps a held check as entered, like the other proposals.

- `--typo`: the first drop's contract number gets its last two digits swapped. That case must show `HELD: contract_number LOOKS_ALIKE`.
- `--new-numbers`: every drop gets a new contract number, as rounds did before 0107 (every case is then held by the check).
- `--debug-trace` (task 0181): the app writes the development debug trace of every test-set case (its manifest is marked `test_source`) to `<run>\debug\<contract>\<file>\page-<n>\`.
- `--scorer-vision-model <name>` (task 0225): the scorer reads pages with this vision model instead of the round's (default: the round's). A round that tries another vision model in the app is then scored by the same reader as the rounds it is compared with; the scorecard header names it when it differs. `--scorer-vision-url <url>` asks it at another AI server (default: the round's vision server), e.g. the local one while the round's models run on a remote server. With `--quick`, `--traps-ai-settings <file>` runs the 14 leak traps with that settings file (a candidate model's) instead of this checkout's `lexavault-ai.properties`.
- `--reading python` (task 0218): the round runs with the reading service (`SECUREDOC_READING_ENGINE=PYTHON`) at `--reading-url` (default `http://127.0.0.1:8765`; start it first, `docs/install/READING-SERVICE.md`). The round stops if the service does not answer `/v1/health`. The scorecard header names the reading. Default `standard`.
  The scorecard's first line gives the run's `READING_FALLBACK` count: the pages the app read the standard way instead (the service busy or away). A python run with any is marked **a mixed run** and is not a reading-service result (design chat 5 Dec 07:46).

## The result block (owner, 12 Dec)

Every scorecard ends with the owner's standard block per set: leaks, wrong covers (over-redaction), covered, Review (system / true), stopped (IT), clerk and assistants alone, the first check (Review + misses), with the manager, the second check (Review + what it caught). The names are the owner's (12 Dec 15:44); the manager's vision modes are "Flagged items" and "Full read" (today's). The console prints it after the as-proposed card; `qualify.mjs` puts it at the end of its sheet.

- `--final-check-vision off` (task 0338): the app starts with `securedoc.test.final-check-vision.enabled=false`. It works only under a test licence; the round stops unless the app's STARTUP_SETTINGS line shows `finalCheckVision=off-for-tests`. Only such a run measures what the first check misses on its own (the leaks as scored). Never on the owner's install. Default `on`.

## The working 10 and the ID-page split (owner, 14 Dec 08:56)

On the laptop a round runs on the working 10 (`--set ts1w-work10`, the same 10 contracts as `ts1w-b1`), never on a 60. A 60 runs only on Lambda, and only when the owner provides it. The rule is written here before any run. It is not tuned afterwards.

The second working 10 (`ts1w-work10b`, design chat 14 Dec, NOW B5) is held back: 10 other contracts with the same eras, modes and foreign IDs as `ts1w-b1`, and the nearest page types (`held_out` in `sets/ts1w-batches.json`). Nobody runs it while tuning or tunes on it. owner-run refuses it without `--held-back` (for the owner's word only), runs it alone, and shows its scores only.

- **ID pages:** a page whose key type (in `watched-drops-ts1w-expected.json`) is a US driver license copy, a foreign driving licence, a passport data page or a national ID card. These pages go to Review. They are not counted. An ID number typed on any other page (a licence number on a credit application) is counted.
- **The four numbers:**
  - non-ID leaks as proposed;
  - non-ID wrong covers as proposed;
  - contracts in system review for a non-ID reason (a person item on a non-ID page, or a held case-field check);
  - ID pages to review.
- **The goal** is 0, 0, 0 on the first three.
- **A stopped contract** is IT's: it stopped before review, or after every proposal was accepted (the check of the redacted copy, LV-RED-005). It is listed apart and never counted as Review. Its files are not delivered as proposed, so their values and must-nots are not scored. The block says how many contracts and items were not scored, because the three numbers can only be low there.
- **A must-not value OCR places nowhere** on the original page (dot matrix, fax, skew) used to be "unknown" or "reading differs" and was not scored. Since 14 Dec (NOW B4) it is judged at the answer key's place for it (`places`, taken from the generator's clean page): wrongly covered when a delivered cover lies over at least a tenth of that place, else kept. The score marks it `byKeyPlace`. A value OCR does place is still judged at OCR's place. Picture pages have no key places yet, so a must-not inside a picture stays unscored until the key gains its box.
- **A Review item for an ID page's own hold** (reason `ID_PAGE_TO_PERSON`, detector `id-page-check`, A 14 Dec 09:37) is on the ID line, wherever the key types the page.
- **The "ID and payment verification" page** (design chat 14 Dec 09:38) is an ordinary page with an ID picture on it. Items inside the picture's area go on the ID line. Everything else on it (the card number, signatures, typed fields) is counted. When the key can't place a value in or out of the picture, the value is counted (fail toward counting). Today the key gives each value's box but not the picture's, so every value on these pages is counted until the key gains the picture's box.
- `node test-tools/owner-run/work10-report.mjs <run folder>` prints the four numbers. It writes `queue/docs/work10/<round>.md`, which lists every non-ID leak, wrong cover and Review item with its file, page, kind, reason and trace link. It stops when a card is missing.

- **Doubtful values left visible (design chat 14 Dec 18:59), apart from the four numbers and never inside 0 leaks:** a value to cover that the truth marks (`queue/docs/readability-truth-marks.json`, T27) call doubtful, that no reader reads exactly on the delivered page (so the scorer counts it covered), and that has no delivered cover over at least half of its key place. A person could still partly read it. The first was ts1w-50's Wyoming card (NA-0051). A value printed twice that the key gives one place is counted once. A doubtful value without a key place is listed as not judged; a page whose key and scored values don't match up is listed, never guessed (`doubtfulLeftVisible` in `work10.mjs`).

## The field-check set v7 (task 0156)

```
node test-tools\v7-field-check\v7gen.mjs
node test-tools\owner-run\owner-run.mjs --set v7
```

The first command builds `C:\dev\lexavault\test-pdfs\watched-drops-v7`: 14 cases and 20 one-page documents, typed or scanned, with made-up numbers. It also writes `sets\watched-drops-v7-expected.json`. The second command drops them and scores each case **pass** or **hold** against what the case-field check must do:
- **Pass cases:** a match; not printed; a scan one digit off that a typed document or the member number confirms; spaced and hyphenated formats; a traded contract.
- **Hold cases:** typed one digit off; a document of another contract; a scan two digits off; a neighbouring contract on a scan-only case; a different value under its label.

The scorecard's trap table shows each case with "As expected" (yes/no), followed by the total. Each document's contract and member numbers count as must-not values, since business identifiers are never redacted. The 7c detection tasks add detection cases to v7 later.

## The v6 and v6b sets (tasks 0153, 0164)

```
node test-tools\owner-run\owner-run.mjs --set v6
node test-tools\owner-run\owner-run.mjs --set v6b
```

30 contracts and 104 documents each, scored as covered or missed per kind, must-not values wrongly covered and three field-check traps. Both expected files are in `sets\` (v6b's is the design chat's corrected file, 227 to cover, 418 must-not; its generator is `test-tools\v6b\v6bgen.py`). Each names the "Treat labeled last-four SSNs as sensitive" setting it was made for (`settings.mask_ssn_last_four`, on for both: a labelled last four is a value to cover); the round sets the entity to it before any drop and stops if it does not hold. **Task 0193:** v6's and v6b's expected files now follow the owner's settings as v6c, v6d and v6e do: EIN, ITIN and passport off (`kinds_off.py`, 24 values moved to must-not in each), so a v6 or v6b round switches them off. **Task 0203 (0199 for the MRZ line):** a must-not value is judged by its place on the original page, not by reading it again on the delivered copy: it counts as wrongly covered when a delivered cover (a redacted finding's box) lies over at least a tenth of its place, whatever OCR or the vision model read there; else kept. The place comes from Tesseract's words on the original page (`placeNear`): the value's own share of the one word that holds it (fixed-width type, fillers counted), else the run of words that holds it, else, for values of 7 or more letters and digits, the one run that holds it with one character read wrong, dropped or added (a stamp across a phone). A value placed nowhere, or at two places, keeps the reading test. A stamp across a value no longer counts as covered, and a covered value counts as covered however OCR reads around it.

## The v6c set: the owner's validation set (task 0170)

```
node test-tools\owner-run\owner-run.mjs --set v6c
```

The same 30 layouts, document types and traps as v6b, with new people and values (seed 198172148). PDFs are in `C:\dev\lexavault\test-pdfs\watched-drops-v6c` (and its zip). **The owner runs it first:** don't run it through the app before that. Its expected file (`sets\`) follows the owner's settings: labelled last fours are covered, and EIN, ITIN and passport are off, so their values are must-not (`settings.kinds_off`). The round switches those kinds off before any drop and stops if one stays on. 209 to cover, 452 must-not, 40 hard for OCR.

How it was built (`test-tools\v6b\`): `SETNAME=v6c LAST_FOUR=on python v6bgen.py OUT 198172148` (Pillow, reportlab, poppler and the Debian fonts, in a throwaway Linux container). Then `python kinds_off.py OUT\_index.json EIN ITIN PASSPORT_NUMBER`, then `python sets\check_v6.py OUT --annotate` (Tesseract) for the values OCR can't read. `kinds_off.py` is tested by `kinds_off_test.py`.

## The v6d set and the shared benchmark (tasks 0175, 0183)

```
node test-tools\owner-run\owner-run.mjs --set v6d
```

v6d is the owner's round-8 set (v6b's generator, seed 989196506; built by task 0175). Its expected file is `C:\dev\lexavault\queue\test-sets\watched-drops-v6d-expected.json`; its settings: labelled last fours covered, EIN, ITIN and passport off (must-not). Traps: v6d-02 hold, v6d-15 and v6d-28 pass.

## The v6e set (task 0182)

```
node test-tools\owner-run\owner-run.mjs --set v6e
```

v6e is the unseen set: the same 30 cases and traps as v6d, but built with `VARY=on`, so label spellings, label layouts (beside, above, column header, in a sentence), the document mix and order, type size and skew differ from v6 to v6d. Seed 110907586. Expected file `C:\dev\lexavault\queue	est-sets\watched-drops-v6e-expected.json` (its `varied.labels` lists the spellings used); same settings as v6d. Traps: v6e-02 hold, v6e-15 and v6e-28 pass. Built: `SETNAME=v6e LAST_FOUR=on VARY=on python v6bgen.py OUT 110907586`, then `kinds_off.py` and `check_v6.py --annotate` as for v6c.

### Score the owner's own exported v6e files (no app)

When the owner runs v6e in their own LexaVault and exports the results, score that folder with no app and no database:

```
node test-tools\owner-run\score-folder.mjs --exported <folder of exported files> --set v6e
```

- Each expected document is matched to the one exported PDF (any depth) whose name holds the original's name without `.pdf`. None: listed as not exported; more than one: listed, both left unscored.
- Values to cover: read again from the exported copy (text layer, OCR, and the vision model on pages that are pictures in the original; `--no-vision` leaves the model out). Readable = missed.
- Must-not values: placed on the original page by OCR. Wrongly covered when the exported page is black over at least a tenth more of that place than the original. A value placed nowhere uses the reading test.
- Writes `score-v6e.md` and `score-v6e.json` (kinds, files, pages and labels only, never a value) to `--out` (default a new folder under the system temp folder).
- Not measured (they need the app): Review, the field-check traps, timing.
- Also `--set v6d`, or `--expected <file> --originals <folder>` for another v6-format set. Needs Tesseract, Java 21 and the backend built once (PDFBox jars).

## The v6d-layered set (task 0209)

```
node test-tools\owner-run\owner-run.mjs --set v6d-layered
```

v6d with a scanner's searchable text layer: every v6d page without text of its own keeps its picture and gets Tesseract's invisible text over it, as scanners and OCR tools write it (`test-tools\layered-scans\LayerScans.java`, folder `test-pdfs\watched-drops-v6d-layered`). Same cases, expected file, settings and traps as v6d. In the shared benchmark it is the sixth set, reported apart (design chat 4 Dec 17:15): `--apart` below.

**One report for a benchmark of several sets** (round 8: v6d + real-v3 + real-v4, one round each, then):

```
node test-tools\owner-run\benchmark-summary.mjs --title "Shared benchmark" <run folder v6d> <run folder real-v3> <run folder real-v4> --apart <run folder v6d-layered>
```

A run folder after `--apart` is a set scored and shown on its own ("Reported apart" table and its own section), left out of the totals, the targets and the summed Review cost.

**The quick check per fix** (owner 5 Dec 00:14, from round 9 on): a fixed set of 60 cases, v6d (30) and v6 (30). It does not grow; the full benchmark runs only overnight, once a day.

```
node test-tools\owner-run\owner-run.mjs --quick --backend <worktree>\backend
```

One round of both sets on one app (`--sets v6d,v6`, below), then one summary over both (`benchmark-summary.mjs`, title "Quick check (v6d + v6)"; the 12% target is 7 of 60), with A's 14 leak traps (`test-tools\leak-traps\run-leak-traps.mjs`, this checkout's `lexavault-ai.properties`; design chat 5 Dec 00:36), whose result line is added to the summary, and the round's time, the traps' time and the total. A round that fails stops it, with no summary; a leak or a failed replay in the traps fails it; with no trap runner it stops before starting. `--quick` refuses `--set`, `--sets`, `--only`, `--review`, `--after`, `--stop` and `--rewrite` (`quick.mjs`).

The speed-ups (owner 5 Dec 08:01):

1. **As proposed reuses a before-review score only for the same file.** A delivered file whose bytes (SHA-256) and whose case's findings are the same as before review keeps its before-review result (`reuse-score.mjs`); anything else is scored again. The scorecard counts the files reused. This holds for every round, not only `--quick`.
2. **The scorer reads the new way** (`--scorer-cache`, task 0171, below). `--quick --prove-scorer-cache` scores each pass both ways instead and compares them field by field; a pass whose two ways differ fails the quick check, and the summary lists each pass's verdict. `--quick --old-scorer` reads the old way.
3. **One app start, both sets in one round.** `owner-run.mjs --sets v6d,v6` drops both sets' folders together into one app and, once every case is done, scores each set against its own expected file. The sets must switch on the same kinds and need the same settings, and their folders must have their own names, or the round stops before starting (`combined-round.mjs`). Each set's scorecards are named `<round>-<set>-<pass>.md` and its score files are in `<run>\sets\<set>` (the folder the summary reads, printed as "Set v6d run folder: ..."). Its time per stage counts its own cases (the app's log lines by their case); the waits per stage are the whole app's.
4. **The traps run alongside the scoring.** They start when the round's scoring starts, with their own app; only the AI server is shared.

**Speed per round** (design chat 4 Dec 17:15, for round 9):

```
node test-tools\owner-run\speed.mjs <run folder> <run folder> ...
```

From each run folder's app log, drops and scorecard: per kind of work (AI text calls, vision page reads, the final check before keeping and its vision pages, the text step with OCR, redaction less its final check) the summed time and the wall-clock time it was going on, within the round; the share of the round an AI call was going on; a case's time from taken to settled. Prints a Markdown table; times and counts only. First use: `docs/work/round8-speed-report.md`.

A run folder is the one each round names at its start. The report (`results\benchmark-<time>.md`) has, per set and in total, against the round-8 targets (0 leaks, 0 over-redaction, at most 12% of the cases (owner 4 Dec 20:11; 10% from 17:37, 1 in 100 before) to Review): leaks and over-redaction (must-not values covered; for real-v3/v4 the controls flagged), each with its file, page, kind and **the finding at the value's place** (kind, detector, status, reason; "no finding there", or "not placed" when OCR can't read the value on the original page); the **Review cost** table, per reason code and detector: items, cases, and the cases it **alone** sends to Review, ranked by that; field-check holds apart (a hold trap held only by the field check is not counted); and the time: first job queued to last job done, FIND and VISION working and waiting, and the most jobs waiting at once (the app's `PIPELINE_STATUS` lines). Each round's own scorecard has the same section for its set. A value's place comes from Tesseract's word boxes on the original page image, matched in memory (the run folder keeps Tesseract's `.tsv` beside each page image, like its other readings); a report never shows a value.

## The v7 additions (task 0166)

```
node test-tools\v7-additions\v7add.mjs
node test-tools\owner-run\owner-run.mjs --set v7x
node test-tools\owner-run\owner-run.mjs --set v7x-off
```

The first command builds `C:\dev\lexavault\test-pdfs\watched-drops-v7x`: 14 one-document cases for the own-label rule's edge cases (written-out dates of birth typed, scanned, skewed and photographed; last four in three forms; MRZ valid and with a wrong check digit; account numbers under a column header; an e-signed contract with an SSN that has no label; unreadable marks after "SSN" and a blank SSN field; prompt injection in the text and in a picture; a routing number split over two lines; labels of something else beside SSN- and account-shaped numbers). It writes two expected files to `sets\`: `watched-drops-v7x-expected.json` (last-four setting on) and `…-last-four-off.json` (off; the labelled last fours must stay visible). Every value has its box on the page (page shares), so the scorecard can say whether a redaction sits on its value. Values that must reach a person carry the reason, and pages that must be checked are listed. Made-up values from a recorded seed (`--seed`, default 20261201). Needs Java and PDFBox in the local Maven repository.

Tool tests (no app, no PDFs): `node --test test-tools\owner-run\matching.test.mjs test-tools\owner-run\measures.test.mjs test-tools\owner-run\review-cost.test.mjs test-tools\owner-run\must-not.test.mjs test-tools\owner-run\scorer-cache.test.mjs test-tools\v7-additions\v7add.test.mjs test-tools\lib\ai-settings.test.mjs`. The scorer's own vision read is tried again after a server error (HTTP 5xx), twice at most, with a small frequency penalty (a model that repeats itself on a redacted page is stopped by the server, the same way every time); the Time section says how many pages it read again.

## The scorer's new way and its proof (task 0171)

Most of a round's time is the scoring, not the app: every round read each set's original PDFs again, started a JVM per PDF, and read again the delivered files that accepting had not changed. The new way changes only how the scorer reads, never what it scores:

- **Page reads by content.** A PDF's page text and page images, and a page image's OCR text, are kept under the bytes they came from plus everything the read depends on: `PdfPages.java`, the PDFBox and Java versions, and Tesseract's version, its language data and its arguments. They are kept in `%TEMP%\lexavault-0106\scorer-cache`, outside every repository. It holds test-set pages only, never app data. A page read once is copied into the run folder where it was always read. Any other file, tool or setting gives another key and a fresh read. A failed OCR is not kept.
- **One JVM per pass.** `PdfPages.java` is compiled once into the cache, and `PdfPages --batch` reads every PDF of the pass in one JVM, with the same code as a single file.
- **The vision model's answers are not kept by `--scorer-cache`.** The model once answered differently on the same image. `--fast-score` keeps them since 14 Dec (see "Vision answers kept across runs").

```
node test-tools\owner-run\owner-run.mjs --set v6 --prove-scorer-cache
node test-tools\owner-run\owner-run.mjs --set v6 --scorer-cache
```

- **No switch (the default) reads the old way, as before 0171.** The 7c benchmark runs this way.
- **`--prove-scorer-cache`** scores each pass twice on the same live database: the old way first, which makes the scorecard as without the switch, then the new way into `read-new\`, taking the old way's vision answer for a byte-identical page image.
  - It writes `results\<round>-<pass>-scorer-proof.md`: EQUAL or the fields that differ (paths only), the read files compared by hash, and both ways' times.
  - Only `at` and `scoringVisionRetries` may differ.
- **`--scorer-cache`** reads only the new way. Owner 2 Dec: it is used for a gate only after the proof on v6 and v7x showed every measure equal.

## Vision answers kept across runs (owner 14 Dec 15:52, B3)

With `--fast-score`, the scorer keeps the vision model's answer to each page picture in `%TEMP%\lexavault-0106\vision-cache`, outside every repository (`vision-store.mjs`). The key is the picture's bytes, the scorer's vision model, its server address, the prompt and the request settings. Any change to one of them means a fresh read. A failed read is not kept. This applies to the test scorer only; the product never reads this store.

- **The bar it passed.** a7 to a10 were replayed in time order through the store. 465 answers came from the store and 0 differed from the answer the run itself got, so the item lists are identical with and without the store.
- **The weekly fresh read.** `--fast-score --fresh-vision` asks every page again and keeps the new answers, to catch drift in the model or the server. Run it once a week, on the first round of the week.
- **In the report.** The time paragraph reports how many answers were kept and how many were read fresh, and the score file has them as `scoringVisionStore`. `--prove-fast-score` allows that field to differ.

## The 24-contract set (task 0133)

```
node test-tools\owner-run\owner-run.mjs --set real-v3
```

Drops the 24 contract folders of `C:\dev\lexavault\test-pdfs\watched-drops-real-v3` (83 PDFs, 268 pages, fictional values; each folder has its own `manifest.json` with the contract number printed in its documents) and scores them against `watched-drops-real-v3-expected.json`. Without `--set` (or with `--set run2`) the round is the same as before. `--only real-01,real-07`, `--review` / `--after --set real-v3`, `--typo` and `--no-accept` work as for run 2. Expect well over an hour: there are many scanned pages.

The scorecard gets three more lines and two sections:

| Line | What it means | Good |
|---|---|---|
| **Cases to Review** | cases where a finding or the case field check waits for a person | round-5 target: at most 2 of 24 |
| **Controls flagged** | findings on something that must NOT be one: any finding in a control document (welcome letter, club rules and receipt), and in a document with a control value (reference number, payment references, a card already masked to the last 4 digits) a number or date finding of a kind that document holds none of, or a card number Review shows already masked | 0 |
| **Consistency per document type** | per document type (purchase agreement, credit application, ID copy, ...) and kind: findings automatic and findings sent to a person. **Mixed** = automatic in some files of that type and sent to a person in others: the same kind of page should give the same result | none mixed |

The expected values have no page numbers, so a value counts on any page of its file. The target line under the totals says whether 0 leaks and at most 2 to Review was met.

## Score again after your review

```
.\Stop-LexaVault-Local.ps1
node test-tools\owner-run\owner-run.mjs --review
```

The same round, but the app runs on port 8080 and **stays up** after the first scorecard. Start the screen if it isn't running (`.\restart-ui.cmd`), open http://localhost:5173 and review the waiting cases as usual. Then:

```
node test-tools\owner-run\owner-run.mjs --after
```

It waits for the exports your review released, scores again, shows what the review changed, and ends the round (app stopped; the test database stays). `--stop` ends a kept round without scoring.

`--port <n>` (task 0186) keeps the review round's app on another port when 8080 is in use; give the same `--port` to `--after` and `--stop`. The screen on 5173 talks to 8080, so a review on another port is for a browser pointed at that port (as 0186's screen check did).

## The scorecard

Markdown files per round in `test-tools\owner-run\results\`: `<round>-before-review.md`, then `<round>-as-proposed.md` (unattended round) or `<round>-after-review.md` (after `--after`), plus a short summary in the window. The second one also lists what changed since the first: per case, the status and each finding whose decision changed. It shows kinds, pages, counts and codes only, never a value from a document.

| Line | What it means | Good |
|---|---|---|
| **Leaks** | a value of a kind that is on for the entity (or locked: card, CVV, PIN) is still readable in a **delivered** file. Read three ways: the text layer (all text, also hidden or tiny), OCR, and the vision model for pages that were images in the original (scans, photos, handwriting, which OCR can't read). "read by" says which way found it. | 0 |
| **Extra redaction** | visible words of the original page that the delivered page lost, apart from where the sensitive values stand. Both pages are read the same way from what is visible, so hidden text that was removed doesn't count: by OCR, or by the vision model where the original page is an image (scans, handwriting). A covered label ("SSN", "DOB") or a name whose kind is off counts too. A few words can be reading noise. Pages LexaVault holds as unreadable are left out. | low |
| **Automatic** | cases finished with no person: no finding waiting in Review | high |
| **Sent to a person** | findings waiting in Review, with Review's reason (low confidence, place uncertain, policy) | low |
| **Without a place** | findings with no box on the page | 0 |
| **Unread pages** | pages LexaVault could not read and holds for a person | as expected (file 10, page 3) |
| **Intake** | each folder: taken (a case), refused (with its `LV-` code; meaning in `docs\api\error-codes.md`), or waiting (no manifest) | drop-14 refused, drop-15 waiting, the rest taken |
| **Time** | from the case being made until it was finished or waited for a person | |
| **Measures** (task 0166) | the test strategy's measures, one table per kind to paste: leaks before review and as proposed, covered automatically, sent to a person by reason (the finding's own reason code where the build stores it, else Review's reason), values of a kind turned off that were covered anyway, and box on/off its value (where the expected file has boxes); then must-not values wrongly covered, false page checks (a page check on a page with no value of a kind that is on and none expected), values expected to reach a person and pages expected to be checked (v7x), field-check traps, vision pages and time | leaks 0, false page checks 0 |

Expected answers: `expected.json` (files 01 to 13, from `test-pdfs\gen.py` and `test-pdfs\README.md`) and `test-pdfs\long\*-expected.txt`. A leak is counted only for a value whose kind is on, so switching a kind on in a later version can add leaks the earlier rounds could not show.

A file is scored only once it is delivered: LexaVault makes the redacted copy only after the review, and no one can download it before. So scorecard 1 scores only the cases that needed no person; scorecard 2 (or `--after`) scores the rest.

## If something fails

- "a round is kept for review" / "another round is running, or one was cut off": a round was kept with `--review`, is running, or was cut off (the laptop slept, the process was killed). End it with `--after` or `--stop`. Ctrl+C or closing the window ends a round cleanly by itself.
- "the container lexavault-0106-pg exists, but its password is not in ...": a container from before task 0223 (or one whose folder was removed). `--drop-db` removes it.
- "the test database holds ... unfinished processing step(s)": an earlier round was cut off mid-way. Run again with `--fresh-db`.
- "the backend jar was built ..., before the last backend commit": the round runs the jar in `backend\securedoc-api\target`, so build it first (`cd backend; mvn -Pdev-build -DskipTests package`). Otherwise the scorecard would name the new commit while scoring older code.
- "port 8080 is in use": stop LexaVault first (`.\Stop-LexaVault-Local.ps1`); only `--review` needs 8080.
- The run folder (printed at the start, under `%TEMP%\lexavault-0106\`) holds the logs, the delivered files and what each reading found. It holds made-up test values only.

## Update-And-Start and VS Code (task 0120)

`C:\dev\lexavault\Update-And-Start.ps1` refuses to start while VS Code's Java extension (redhat.java, its Java language server) runs: it holds files under `target\` and the build would fail halfway ("Failed to delete ...\target\classes"). It stops before changing anything, with:

> VS Code's Java extension is running and locks build files. Close VS Code (or run 'Java: Clean Java Language Server Workspace' and close it), then run this again.

It never stops that process itself. The check (`scripts\lib\LexaVault-JavaLanguageServer.ps1`, tested by `scripts\testing\Test-LexaVault-JavaLanguageServer.ps1`) runs before the pull and again just before the build. `Run-OwnerRound.cmd` builds nothing (it starts the jar already built), so it has no such check.

## ID barcodes (B17)

id1w's licence backs carry a PDF417 (made-up AAMVA text, drawn by `test-tools/lib/barcode/Barcode.java` with ZXing core
3.5.3, the product's own dependency). The answer key lists each as label "ID barcode" with the barcode's text and the box
where ZXing found it on the finished page. The scorers (`barcodes.mjs`) count it covered only when the delivered page no
longer decodes it (OCR and the vision model are not asked), whatever kinds are on; a barcode the original page does not
decode is never counted covered (fail closed). ZXing's jar is taken from `ZXING_JAR`, else the local Maven repository;
none stops the scoring.
