# 0295 report: the context layer, parts 1 and 2 (context from the page's words and from Docling's table cells; the confirm step)

Branch: `feature/0295-context-layer`, from `feature/0295-context-layer-design`, which is from `next` `89c941ce`. Not merged (the owner merges).

Asked by the design chat at 08:33 on 9 Dec (owner 08:28): code 0295 from the approved design (`docs/work/0295-design.md`), CPU only, behind its switch, beside the proofs.

## What changed

New switch **`securedoc.detection.context-layer.enabled`**, default **off**. The startup settings line shows `contextLayer=on|off`.

1. **Context records** (`ContextLayer`, design steps 1–2, Source B: the reader's word boxes, no model):
   - **Text:** the value's sentence (words before and after it) and the sentence before, when the value's row is prose. A prose row has ordinary word gaps; a table's cells stand far apart. Sentence ends skip abbreviations ("No.", "Sec.").
   - **Table:** the header of the value's column, two or more rows up through aligned cells. The cell directly above stays the own-label rule's.
   - The kinds named come from the own-label rule's label phrases (`KindLabels`).
2. **Confirm step** (design step 5), in detection after the case's own values. A held value is decided (covered) only when two separate sources agree:
   - the context names its kind and no other (SSN and ITIN are one family);
   - and the value's own check passes: an issuable SSN written 3-2-4, a card number with Luhn and an issuer prefix, a routing number with its ABA check digit.

   Only holds of `STRONG_SHAPE_NO_LABEL`, `NO_OWN_LABEL` or `OTHER_LABEL_CLAIMS` are looked at. Kinds with no own check are never decided here. The step never removes a cover.
3. **Conflicts stay with a person:**
   - in a sentence, another label phrase right beside the value ("the loan number 412-…"; everyday words like "closing" or "payment" elsewhere in the sentence are not labels there);
   - another catalog kind named in the sentence or header.
4. A decided finding's label words are **only the naming phrase** ("Social Security Number"), never the sentence, which may hold other values.
5. Each held finding gets a `context` line in the debug trace: region, kinds, label, confirmed or not.
7. **Hold 4, a value split over two lines after its own label** (DET-25, same switch, in the rules reader).
   - Off: each piece waits for a person (`CHARACTERS_UNSURE`), as today.
   - On: when the joined value passes its kind's own check (ABA; Luhn with an issuer prefix), the label and the check are two sources, so both pieces are covered.
   - A join that fails the check stays with a person.
6. **True review vs system review** (owner 01:19, design §7): `ReviewKind` on each Review item. The API field is `reviewKind`; no table change, and it is not on screen yet.
   - `TRUE_REVIEW` only when the vision page check found the page's text unreadable, or a label stands with no letter or digit read after it and vision read nothing there either.
   - Everything else, and anything unsure, is `SYSTEM_REVIEW`.
   - Its split is measured against B's human-readable key before any screen shows it.

## Not yet

These follow in the design's order:
- showing the true/system review kind on screen, after it is measured;
- hold 6: vision's card form, two fields read as one line;
- Docling (Source A). **Docling is a new dependency** (a Python service and its weights), so I ask the owner before adding it.

Measurement comes first: a round with the switch on against off, on v6d/v6/v6e/v7/v7x and ts1w, plus the traps.

## Tests

| Test | What |
|---|---|
| `ContextLayerTest` (application, 10) | the sentence naming the kind (hold 1) is confirmed; the sentence before and a label after the value count; another kind or a label right beside the value is a conflict; a sentence naming nothing is no source; the value's own check must pass (area 666, Luhn, ABA; a date has no check); a column header two rows up confirms, the cell directly above alone is no column; a header naming another kind is a conflict; a form line is no sentence; sentence ends |
| `ContextLayerDetectionTest` (API, 2) | through the detection service and the real AI connector against a stub server: a contract's SSN named only by the sentence before is held for a person with the switch off and covered with it on |
| `OperationsLogLinesTest.task0295_*` (API, 1) | `contextLayer=off` by default, `on` when set |
| `Task0295SplitValueTest` (infrastructure, 3) | off: both pieces CHARACTERS_UNSURE; on: both covered when the joined routing number passes ABA; a failing join stays with a person |
| `Task0130RuleReadersTest` (infrastructure, 12, existing) | unchanged |
| `ReviewKindTest` (application, 2) | true review: the page unreadable; a label with nothing read after it. System review: characters read there, vision read it, every other reason, and when unsure |
| `FocusedReviewControllerSerializationTest` (API, 2, existing) | still passes with the new field |
| `ContextLayerTest` (application, +4 = 14) | part 2: hold 5's shape (the cell above names SSN, the next field's label nearer on the row): not confirmed from the lines, confirmed with cells; a label in the cell to the left naming something else is a conflict; a column header cell confirms a card and refuses another kind; a value in no cell, or in a cell naming nothing, reads as without cells |
| `Task0295CellContextTest` (application, 2) | the confirm step with cells: held without, covered with; the cells are asked once, for the pages with a held value only, and never when there is none |
| `ReadingServicePageRegionsTest` (API module, infrastructure package, 3) | against a stub server: one-page PDFs for the asked pages only; cells parsed; refused, another contract, a malformed cell, no service: the page is left out |
| `Task0295RegionsSettingTest` (API, 2) | reader-lines or unset: none; docling with an address: the client; docling without one, or an unknown value: refused |
| `OperationsLogLinesTest.task0295_*` (API, changed) | `contextRegions=READER_LINES` by default, `DOCLING` when set |
| `test_page_regions.py` (reading service, 7) | off: 404 `REGIONS_OFF`; on: cells and the source named in health; not a PDF: 400 and never converted; boxes as page fractions with spans and header flags, no text; a cell without a box left out; missing weights stop the start; with Docling installed: a real page's cells inside the page |
| `test_licence_list.py` (+2) | Docling's weights listed with repository, commit and licence (one without refuses); a package in both environments listed once |

## Part 2: Docling's table cells (Source A)

Owner 9 Dec 08:50 (design chat 08:51): yes to Docling as a product dependency, behind its own switch, **default off**; on by default only if the proof shows fewer system reviews and no new over-covering. Its OCR stays off, versions pinned, licences listed, weights packaged with the install. It only adds context; it never removes a cover.

1. **New setting `securedoc.detection.context-layer.regions`** = `reader-lines` (default: no cells; part 1 as is) or `docling`. Read only with the context layer on. STARTUP_SETTINGS shows `contextRegions=READER_LINES|DOCLING`. Address: `securedoc.detection.context-layer.regions-url`, by default the reading service's (`securedoc.reading.python.url`). `docling` without an address, or any other value, stops the start.
2. **Reading service, `POST /v1/regions`** (`reading-service/page_regions.py`, new; started with `--regions docling`): one page as a PDF in; its table cells out, as boxes (page fractions), rows, columns, spans and header flags. **No text.**
   - Docling's layout model and TableFormer run with Docling's **OCR off** and its **cell matching off**: TableFormer's own cell boxes, so a scanned page gets cells too. Checked on made-up v6d pages: with matching on, a scanned page's table had 0 cells; with it off, 8.
   - Weights pinned by size and SHA-256 (`DOCLING_MODELS`: layout model Apache-2.0, TableFormer CDLA-Permissive-2.0, with their repository commits); the service does not start with other files. Fetched once at install (`--fetch-regions-models`), never at run time.
   - It can run in the reading service or as its own service (`--engine tesseract-passthrough --regions docling` on another port), so Docling need not go into the docTR environment.
   - Contract: `docs/architecture/READING-SERVICE-CONTRACT.md` (new endpoint, codes `NOT_A_PDF`, `REGIONS_OFF`; health gains `regions`).
3. **LexaVault side:** `PageRegionsPort` (application), `ReadingServicePageRegions` (infrastructure). Only pages that still hold a value of the reasons the layer decides are asked, once per document. A failed page is left out (`PAGE_REGIONS_FAILED`, codes and counts only), and that page is read from its lines as in part 1.
4. **Cell context** (`ContextLayer.cell`, region `CELL`): a value inside a cell takes its label from its own cell (words before it), else the cell to its left, else the cell above, together with its column's and row's header cells. Our reader's words go into the cells by their middle. A label nearer on the page but in another cell (the next field's) is not the value's: **hold 5's shape**. A cell naming nothing falls back to the lines. The confirm rule is the same as part 1's (kind named, no other kind or label, and the value's own check).
5. **Packages:** `reading-service/requirements-docling.txt`: `docling-slim[convert-core,format-pdf,models-local]==2.157.0`, `docling-core==2.110.0`, `docling-ibm-models==4.0.5`, `docling-parse==7.29.0` (versions as measured in 0290). Not `docling` itself: its standard set installs rapidocr (Docling's OCR). Checked: the converter runs with every OCR package blocked from import.
6. **Licences:** the licence list script (`test-tools/licence-list`, task 0231) takes `--regions-venv` and lists the Docling environment's packages and the pinned weights. Run on the trial environment: **73 packages, 0 flagged**, no OCR package. Licences: MIT 35, BSD-3-Clause 11, Apache-2.0 9, other BSD and PSF; **MPL-2.0: certifi and tqdm** (file-level copyleft, used unchanged). `docs/release/THIRD-PARTY-LICENCES.md` is regenerated on the release build (the script says so); not by hand here.

Holds 6 and 7 (card forms read by vision) are not coded: hold 6's card number may now be decided through its cell (0290 found it in a cell under a "card" label), and hold 7 is a missed value, to be looked at on the page. Both are measured in the proof.

**Page replay (test tool, for the leak traps):** `REPLAY_CONTEXT_LAYER=on|off` (default off) sets the layer in detection and the rules; `REPLAY_CONTEXT_REGIONS=docling` with `REPLAY_CONTEXT_REGIONS_URL` (default `http://127.0.0.1:8786`) adds the cells. Both appear in the replay's trace line. Compiled with `mvn -o -q -Pdev-build -pl securedoc-api -am test-compile`.

**Not yet:** the install scripts (packaging the weights and a Docling environment on a customer machine) follow once the proof says Docling stays; until then `--regions` is off and nothing changes for an install.

## Proof (9 Dec, laptop 12:48-18:41)

Build `proof/0295-on-ts1w` `48daf373` (0295 parts 1 and 2 with 0289's rebuilt ts1w), python reading (docTR, CPU), Docling's regions service (CPU, the 0290 trial environment), `--fresh-db` each round. Script `queue/docs/check-0295-resume.sh`; log `queue/docs/check-0295-20261209-1248/times.txt`.

| Set | Layer | Leaks before review / as proposed | Wrong covers before review / as proposed | To Review | Time (s) |
|---|---|---|---|---|---|
| v6d | on | 0 / 0 | 0 / 0 | 1 of 30 | 1410 |
| v6 | on | 0 / 0 | 0 / 0 | 0 of 30 | 1419 |
| v6e | on | 0 / 0 | 0 / 0 | 2 of 30 | 1391 |
| ts1w | on | 0 / 34 | 0 / 91 | 45 of 60 | 3494 |
| ts1w | off | 0 / 37 | 0 / 92 | 45 of 60 | 3117 |

- Leak traps with the layer on: round traps 14 of 14 held; ts1w traps 14 of 15. The one kept (ts1w-06, state disclosure, page 1, SSN in a sentence) is not the layer: that SSN is missed in every ts1w run since 0289 built the set (`9806c86c`) and in the layer-off run; rules and AI find nothing on that digital page. It goes to the fix list.
- Docling region failures: 3 in the ts1w layer-on run.
- Benchmark reports: `lv-a-proof-0295/test-tools/owner-run/results/benchmark-20261209-234435.md` (on) and `-234436.md` (off).
- **Result:** the layer does not lower Review (45 of 60 either way), takes 3 leaks and 1 wrong cover off the as-proposed count, and costs 12 % run time on ts1w. It stays **off** (the default). The Docling holds analysis and the next step (a proof of concept outside the product, owner 18:37) are in `queue/docs/docling-holds-ts1w-20261209.md`.

## Round 13

0295 joins round 13 on top of A's stack (`merge/a-round13-0295`), switch off. The merge of `next` `e44dea55` interleaved methods in the rule adapter and the settings line test; both were rewritten by hand (`91c6aee3`) and the one test method the merge left open was closed (`cfd6db7c`). The stack with 0295 verified offline: domain 233, application 1,265, scan bridge 149, infrastructure 501, API 1,516, 0 failed (Postgres tests skipped there; B runs them on `merge/round13`).

## Commands run

From `backend`, `MAVEN_OPTS=-XX:ActiveProcessorCount=2`:
- `mvn -o -q -Pdev-build -pl securedoc-api -am test -Dtest='OperationsLogLinesTest,ContextLayerDetectionTest,ContextLayerTest' -Dsurefire.failIfNoSpecifiedTests=false`: OperationsLogLinesTest 13, ContextLayerDetectionTest 2, ContextLayerTest 10; 0 failed.
- Part 2: `mvn -o -q -B -Pdev-build -pl securedoc-api -am test -Dtest='ContextLayerTest,Task0295CellContextTest,ReadingServicePageRegionsTest,Task0295RegionsSettingTest,OperationsLogLinesTest,ContextLayerDetectionTest,Task0295SplitValueTest,ReviewKindTest' -Dsurefire.failIfNoSpecifiedTests=false`: 14 + 2 + 3 + 2 + 13 + 2 + 3 + 2 run, 0 failed.
- Part 2: `mvn -o -q -B -Pdev-build -pl securedoc-application -am test`: application **1144 run, 0 failed**.
- Reading service (`reading-venv`): `python -m unittest test_page_regions test_reading_service`: 23 run, 0 failed, 1 skipped (the real Docling test). With Docling (the 0290 trial environment, `READING_REGIONS_MODELS` and a one-page made-up scanned page): `python -m unittest test_page_regions`: 7 run, 0 failed (cells inside the page; the pinned weights match).
- Licence script: `python -m unittest test_licence_list`: 18 run, 0 failed.
- Full verify on `55f5dcba` (9 Dec 09:18-09:23): `cd backend; MAVEN_OPTS=-XX:ActiveProcessorCount=2 mvn -o -B -Pdev-build clean verify`: BUILD SUCCESS; domain 204, application 1144, scan bridge 149, infrastructure 423, API 1373, **0 failed**.

## Maps

- `01-detection/03-orchestration.md`: step 7c. Numbered 7c because 0298 holds 7b on its own branch.
- `11-operations.md`: the settings line.
- 243 line references remapped for the changed service, config and settings files (part 1); 239 more for part 2 (the service, config, settings line, `ContextLayer`, `reading_service.py`).
- Part 2: `03-orchestration.md` step 7c (Source A), `04-ocr-vision.md` (the reading service's `/v1/regions`), `11-operations.md` (`contextRegions=`), `14-build-ci-tools.md` (the licence script's `--regions-venv`).

No other product's name or behaviour in code.
