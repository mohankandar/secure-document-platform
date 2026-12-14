# Report 0181: debug trace in local mode, and a page-replay tool

Date: 2026-12-03
Branch: `feature/0181-debug-trace`, from `next` `a0e128fb`.
Outcome: **DONE**, merged into `next` under the slot (see the slot line for the pre-merge test).

## Plan check
As written in QUEUE-C 09:55. One choice that the task did not settle: **how a case counts as test-set.** A watched-folder case holds a copy in `watched-intake`, so its path never shows `test-pdfs`. The benchmark tool (`owner-run.mjs`) already rewrites each drop's manifest, so it now also writes `metadata.test_source = "<set>/<folder>"`. The app traces only cases that carry this, unless `lexavault.debug.trace-other-cases` is on.

## Change
- **`DebugTrace`** (application, `debug`): a static facade that does nothing unless a writer is installed.
  - Each pipeline job gets one scope, opened in `StagedProcessingService.runInContext`.
  - `carry()` hands the scope to the AI adapter's thread pool.
  - The final check's steps are recorded under the `finalCheck.` prefix.
  - If the writer fails, the trace is lost and the job is not: the log gets the code `DEBUG_TRACE_NOT_WRITTEN` and nothing else.
- **Hooks** record the reading, route, straightening, AI and vision requests (prompt, raw answer, ms), proposals, rule evidence and decisions, the merge, drops, findings with boxes, and the final check. The list of steps, each with file:line, is in `DETECTION-MAP.md` section 8.
- **`DebugTraceWriter` / `DebugTraceSetup`** (api):
  - The writer produces `.run\debug\<case>\<file>\page-<n>\trace.json`, `trace.md`, `routed.png`, `straightened.png`, `vision-sent-*.png`, `finalCheck-*.png` and `boxes.png` (labelled, coloured by layer). Steps that cover the whole document go in `<file>\document\`.
  - Folder names are sanitised and cannot leave the root.
  - With the trace on and any profile but `local`, the start is refused with **LV-CFG-001**. When on, the start prints a loud banner and logs `DEBUG_TRACE_ON`.
- **Settings:** `lexavault.debug.trace`, `trace-other-cases` and `trace-dir`, all off or default (`application.yml:346`). There is a start-script switch, `Start-LexaVault-Local.ps1 -DebugTrace`, and an `owner-run.mjs --debug-trace` option.
- **Page replay:** `test-tools\page-replay\Replay-Page.ps1`, which drives the test-scope class `PageReplayTool`. It is never in the jar.
- **Normal logs are unchanged:** codes only.
- **Maps:** DETECTION-MAP (settings row, new section 8), 01-rules, 03-orchestration, 04-ocr-vision and 14-build-ci-tools. REGISTER gets **LV-270** (the trace writes values to disk; low; GUARDED). The hooks moved code lines, so 555 references in 14 map files were moved to the new lines (old to new mapping by diff). check-refs: 0 broken.

## Usage
- **App:** `.\Start-LexaVault-Local.ps1 -DebugTrace`. The bundle goes under `.run\debug\`. Only cases from owner-run drops (`test_source`) are traced.
- **Benchmark:** `node test-tools\owner-run\owner-run.mjs --set v6d --debug-trace`. The bundle goes under `<run>\debug`.
- **One page, no app or database:**
  - `.\test-tools\page-replay\Replay-Page.ps1 -File <pdf> [-Pages 2,4-5] [-Case name]` runs rules only.
  - `-Ai live` asks the models in `lexavault-ai.properties`.
  - `-Answers .run\debug\<case>\<file>` reuses the AI and vision answers of an earlier bundle, so no model is asked.
  - Options: `-Kinds`, `-LastFourOff`, `-Out`.
  - The replay runs the product's reader, rule readers, own-label rule, detection service, redaction and final check, and also writes `finished.pdf`.

## Proof
Tests:
- `DebugTraceTest`, 6 tests:
  - off: nothing written;
  - test set: written when the scope closes;
  - other cases: skipped unless allowed;
  - the scope carried to the pool;
  - the final-check phase;
  - a nested scope, and a failing writer.
- `DebugTraceSetupTest`, 4 tests:
  - on in any profile but local: the start is refused with LV-CFG-001;
  - off: nothing installed and nothing written;
  - on in local: a page's bundle is written, and each job adds to it;
  - a case or file name cannot leave the trace folder.
- `DebugTraceDetection0181Test`, 2 tests:
  - a scanned-card detection run with the trace on writes the bundle with OCR words, rule decisions, findings and boxes, and the captured normal log lines carry none of the values;
  - with the trace off, nothing is written.

**v6d-26 paystub replay** (`463633326710-02-paystub.pdf` p1):
- `rules.evidence` SSN "5130" `otherLabel=FoundLabel[words=Employee, place=SAME_ROW_BEFORE]` leads to `rules.decision` DROP: "Employee" claims the row, so the SSN value is dropped.
- Written to QUEUE-B (09:53), with the exact full-precision word boxes B asked for (10:15).

Commands (from `backend`):
- `mvn -o -B -Pdev-build clean test -pl securedoc-api -am -Dtest='DebugTrace*Test' -Dsurefire.failIfNoSpecifiedTests=false`: 12 tests, 0 failures, BUILD SUCCESS.
- `mvn -o -B -q -Pdev-build clean test -pl securedoc-domain,securedoc-application,securedoc-infrastructure,securedoc-ai -am`: 0 failures in every module (domain 176, application 615, infrastructure 337 with 107 skipped, the database-gated tests). The AI module has no tests.
- `python docs/architecture/maps/check-refs.py .`: 0 broken.
- Full pre-merge backend clean verify: in the MERGE-SLOT line. No frontend change, so the frontend is skipped (owner 09:31).

## Notes
- Drops without a manifest (`test_source` missing) are not traced. That is the intended fail-closed default.
- In recorded mode (`-Answers`), vision runs only if the earlier bundle has `vision.decided`. Recorded vision boxes on quarter-turned pages are approximate.
- The 555 moved map references keep any drift they already had. Only line moves made by this change were followed.
- Fingerprints of the touched classes change. That has no effect, because each round uses a new database.
- No schema change, no dependency change. `.run\` is already git-ignored.

No other product's name or behaviour in code.

## Next
0177 (ID-card labels, parked on `feature/0177-id-card-labels`). The design chat's condition: record in this trace the words the sparse second reading added.
