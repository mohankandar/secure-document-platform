# 0350: the per-page worker trace (report)

Asked by the design chat (MERGE-SLOT 13 Dec 10:47 and 10:50, the owner's words 10:27-10:48). Branch `feature/0350-worker-trace`, from `next` `831e6c64`. Development and test builds only: the trace is off by default and refused outside the local profile (LV-CFG-001), as the 0181 debug trace it is built on. Task number 0350 as proposed in MERGE-SLOT 10:5x; the design chat may renumber it.

## What changed

1. **One plain-text file per page** (`WorkerTraceText`, new, `securedoc-api/.../api/debug`). The 0181 writer (`DebugTraceWriter`) now also turns each page's steps into `<trace dir>\<case>\<document>-p<N>.txt` and copies the routed page picture to `-p<N>.png`.
   - **Header:** run id, build, case, document, page, page size in points, and the version of every reader, model and worker that read the page.
   - **Sections, in line order:** readers, router, pattern-rules, text-ai, labeller, picture-ai, merge, clerk, manager, final.
   - **One fixed verb per line:** `READ`, `WORD`, `ROUTE`, `PROPOSE`, `DROP`, `PROOF`, `DECIDE`, `SUSPECT`, `ASK`, `REPLY`, `ANSWER`, `CHECK`, `HOLD`, `FINAL`.
   - **Numbering and boxes:** each item keeps its number from `PROPOSE` to `FINAL`. Boxes are page fractions (top-left origin).
   - **AI answers** are written verbatim between `BEGIN-ANSWER worker=<w>` and `END-ANSWER`, never parsed. The manager's picture answers were already recorded (`finalCheck.vision.request`) and are written in the manager section.
   - **A trace that can't be written** logs `WORKER_TRACE_NOT_WRITTEN` and never stops a job.
2. **The run and build in the header:** two new settings, `lexavault.debug.trace-run` and `lexavault.debug.trace-build` (default `unknown`), in `DebugTraceSetup`. owner-run sets them.
3. **The case folder is the drop's name** for a test-set case: it is taken from its `test_source` (`StagedProcessingService.dropFolder`). The index can then find each case's pages.
4. **owner-run**:
   - `--trace` writes to `C:\dev\lexavault\trace\<run id>\` (`LV_TRACE_ROOT` overrides it).
   - **Before the app starts:** it keeps the last 3 traced runs plus any folder holding a `keep` file, deletes the older ones, and logs which and the space freed.
   - **After each scoring:** it writes `index.html`: the result block at the top, then every case with Review first, each page opening its picture beside its trace text. No server. It links `worker-report.md` when the design chat has put one there.
   - **The scorecard** gives the trace size.
   - `--clear-traces` (and `test-tools\owner-run\Clear-Traces.cmd`) deletes every unmarked run folder. A deletion outside the trace root is refused (`trace-folder.mjs`).
5. **The candidate profile (design chat 13 Dec 11:22):** `--profile candidate` reads C's trial-switch list (`C:\dev\lexavault\queue\docs\trial-switches.md`, `LV_TRIAL_SWITCHES` overrides).
   - Every row with status PASSED is passed to the app as `--<switch>=true`; ON BY DEFAULT rows are only named.
   - The start line and the scorecard name the profile, its switches and the clerk on/off.
   - Fails closed: a missing list, or one without its table, stops the run. `--profile default` (the default) adds nothing.
   - On C's list of 11:10 there is no PASSED switch yet; six are on by default.
6. **Maps:**
   - `DETECTION-MAP.md` section 8 and its settings row (two line numbers there were out of date and are corrected);
   - `14-build-ci-tools.md`;
   - `REGISTER.md` LV-270 (guard line number; the worker trace follows the same guards).

## Not yet in it

- **The clerk's section** renders only when the clerk's steps are present: `clerk.question`, `clerk.reply` and `clerk.decision`, which are 0336's, not yet on `next`. Its raw answer text is not yet recorded; that comes with 0336's port.
- **The combined round (`--group-sets`)** passes the trace to the app, but writes no `index.html` yet: one more call per set.
- **B's part** (the answer key per item and the per-worker scorer) reads these files and is not in this branch.

## Tests (commands run, 13 Dec)

- `cd backend; mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=WorkerTraceTextTest,DebugTraceSetupTest,DebugTraceTest,DebugTraceDetection0181Test,Task0350TraceCaseFolderTest,StagedProcessing*Test" -Dsurefire.failIfNoSpecifiedTests=false`: all passed, 0 failures:

  | Test class | Tests |
  |---|---|
  | `WorkerTraceTextTest` (new) | 6 |
  | `Task0350TraceCaseFolderTest` (new) | 1 |
  | `DebugTraceSetupTest` | 4 |
  | `DebugTraceTest` | 6 |
  | `DebugTraceDetection0181Test` | 2 |

  - **Test change, said plainly:** `DebugTraceSetupTest`'s constructor calls gained the two new arguments (`"unknown", "unknown"`). That is a signature change only; no expectation changed.
- `StagedPipelinePostgresTest` on a throwaway Postgres (`LEXAVAULT_TEST_PG_*`): 37 tests, 0 failures.
- `cd test-tools/owner-run; node --test trace-folder.test.mjs result-block.test.mjs`: 9 of 9.
  - The 4 new tests cover keep-3 with a `keep` mark, clear-traces, refusal outside the root, and the index with Review first.
- `node --test candidate-profile.test.mjs trace-folder.test.mjs result-block.test.mjs`: 13 of 13 (the 4 new tests: the table rows and statuses, PASSED on with ON BY DEFAULT named, fail closed, default adds nothing).
- `node --check owner-run.mjs`: OK. `profileFor('candidate')` on C's real list: no PASSED switch, six on by default.
- **Tried by hand:** `LV_TRACE_ROOT=<scratch> node owner-run.mjs --clear-traces` deleted the unmarked run folder. It kept the `keep`-marked folder and a folder that isn't a run.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

No database change, no new dependency. No other product's name or behaviour in code.

## The lean trace (design chat 13 Dec 13:42)

The first traced run (fs1w, round `20261213-175145`) wrote about 760 MB within the first hour: `.txt` 3 MB, page pictures (`.png`) 266 MB, the 0181 bundle about 490 MB. On the design chat's yes to both:

- **`--trace` is lean.** A case not named in the new setting `lexavault.debug.trace-full-cases` keeps only each page's `trace.json` (the trace text is made from it), the `.txt` and the page picture. No bundle pictures, `trace.md` or `boxes.png`. The setting's default is `*` (every case), so `--debug-trace`, the app's `-DebugTrace` and the page-replay tool keep the full bundle as before.
- **`--trace-full <case>`** keeps the full bundle for that one case (and turns the trace on).
- **The page picture is a JPEG at most 1,400 px wide** (quality 0.85; digits on a fax stay readable). It is the routed page, else the first picture the page has. A picture that cannot be read is left out (`WORKER_TRACE_PICTURE_NOT_READ`); the text is written either way. The index's page viewer opens `<stem>.jpg`.

**Tests:**
- `WorkerTraceTextTest`: 2 new tests.
  - `theLeanTraceKeepsOnlyTraceJsonTheTextAndASmallPictureAndTheNamedCaseKeepsItsBundle`: the lean case's page folder has only `trace.json`; the routed page wins over a later picture; the named case keeps all six bundle files.
  - `aPageWithoutTheRoutedPictureShowsItsFirstPictureAndAnUnreadablePictureIsLeftOut`.
- Changed tests:
  - `theWriterPutsTheFileBesideTheCaseAndKeepsThePagePicture` now writes a real 2000×2600 picture and expects a 1400×1820 `.jpg` (it expected a `.png` copy of 3 bytes).
  - `DebugTraceSetupTest`'s four constructor calls take the new argument `*`.
  - `trace-folder.test.mjs` expects `<img src="doc-p1.jpg"`.

**Commands:**
- `cd backend; mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=WorkerTraceTextTest,DebugTraceSetupTest,DebugTraceDetection0181Test,DebugTrace*Test,PageReplayTool*Test,Task0350TraceCaseFolderTest"`: green.

  | Test class | Tests |
  |---|---|
  | `WorkerTraceTextTest` | 8 |
  | `DebugTraceSetupTest` | 4 |
  | `DebugTraceTest` | 6 |
  | `DebugTraceDetection0181Test` | 2 |
  | `PageReplayToolSettingsTest` | 2 |
  | `PageReplayToolKeepingTest` | 1 |
  | `Task0350TraceCaseFolderTest` | 1 |

- `node --test trace-folder.test.mjs candidate-profile.test.mjs`: 8 of 8.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.

Maps: DETECTION-MAP §8 and the settings row, 14-build-ci-tools, REGISTER LV-270 (line number). No other product's name or behaviour in code.

## Keep 5 traced runs (owner 13 Dec 14:56)

`KEEP_RUNS` is 5 (was 3); folders marked `keep` still stay. `trace-folder.test.mjs` now starts from six runs and expects the oldest unmarked one deleted (and 5 for Clear-Traces). `node --test trace-folder.test.mjs`: 4 of 4. Maps 14 and DETECTION-MAP say 5. No other product's name or behaviour in code.

## 0356, the trace half: every proposal ends in a decision or a drop (design chat 13 Dec 15:00, batch 1 item 1)

**What looked like a silent loss was not one.** ts1w-01's foreign passport, picture AI's DOB: the code dropped it with a record (`vision.dropped kind=DATE_OF_BIRTH dropReason=OTHER_LABEL`). The trace numbered the drop apart from its proposal, because PROPOSE took the model's characters while DECIDE took the page words in the box, and a GOVERNMENT_ID decided as a licence number changed kind. Its DROP line also carried no number. (Why it was dropped is the other half of 0356: a date written "DD MM YYYY" with spaces is no date to the own-label rule.)

- `VisionFindings` records `vision.item` (index, the model's kind, characters, label, box) as it walks the answer. It is debug trace only; no decision changes.
- `WorkerTraceText`:
  - prints PROPOSE from it and keeps that number for the item's DECIDE and DROP;
  - aliases the decided kind with the model's characters and the box words, so the merge's finding keeps the number too;
  - counts a DROP as an outcome;
  - writes **`LOST item=<n> worker=<w>`** for every proposal that ends with no decision and no drop.
- Item numbers come from a counter (aliases leave no clash).

**Test:** `eachAnsweredPictureItemKeepsOneNumberToItsDecisionOrDropAndALostOneIsNamed`, new.

**Commands:** `mvn -o -q -Pdev-build -pl securedoc-api -am test "-Dtest=WorkerTraceTextTest,DebugTrace*Test,Task0350TraceCaseFolderTest,*Vision*Test,Task0344ChecksumRunTest"`: 65 tests, green once my new test's alias was fixed (it first failed on its own merge assertion: the alias used the box words only; now the model's characters too). Then `WorkerTraceTextTest` 9 of 9.

| Test class | Tests |
|---|---|
| `WorkerTraceTextTest` | 9 |
| `VisionModelAdapterTest` | 36 |
| `VisionFindingsTest` | 15 |
| `Task0184VisionOwnWordsTest` | 17 |
| `VisionDetectionTest` | 11 |
| `Task0195VisionPlacesTest` | 9 |
| `FinalPatternCheckVisionTest` | 9 |
| the other vision and debug classes | 2-6 each |

No other product's name or behaviour in code.
