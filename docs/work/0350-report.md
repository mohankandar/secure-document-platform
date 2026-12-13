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
