# 0299: the bulk overnight migration night kit

Date: 2026-12-09. Queue C. Requirement R11. Asked by the design chat 2026-12-09 03:58. Design: `docs/work/0299-design.md`.

Outcome: **tools built, unit-tested and proven on two small nights** (3 made-up cases each, one and two hard stops, coordination on and off: every document accounted for, nothing twice) on `feature/0299-night-kit` (test tools and docs only, no product change), not merged. The full 2,000-document night books a GPU night slot later.

## What changed

All new, in `test-tools/night-kit/`:

- `build-mig1.sh`: builds the made-up set `mig1` with B's 0289 generator (read-only, exported from B's branch; B said yes in QUEUE-C 04:02). It has its own seed (77029901) and 250 cases by default (about 2,000 PDFs). It refuses an output folder named like a timeshare part.
- `drop.mjs`: drips a set's cases into a watched folder in waves. Each case gets its PDFs first; the trigger file is copied beside the watched folder and renamed in last, so it appears whole. Writes `drops-<night>.json`, the "documents in" list. Refuses the timeshare parts.
- `buckets.mjs`: the reconciliation rules. Every dropped document goes into exactly one bucket: delivered (COMPLETED **and** an export record), in Review, stopped (LV code from the job, else the incident reason), refused at intake (LV code from the intake audit line), closed by a person, still working, or **unaccounted**. Doubles are counted: two cases for one drop, a file taken in twice, a document that was not dropped, an export cycle recorded twice, stage jobs done twice. The night is ok only with unaccounted 0 and doubles 0.
- `reconcile.mjs`: reads the throwaway database (SELECT only, through `docker exec psql`) and the watched folder's `_processing` and root. It refuses the five protected containers by name.
- `morning-report.mjs`: the operator's page. It shows the counts, then the stopped and refused cases by reason with the product's own title, who acts and what to do (from `lvErrorCodes.generated.ts`). It adds the LV-PRC-012 one-click retry line (task 0297), the time from first drop to last job, the time per 100 documents and per 100 pages, the work time by stage (from `CASE_FINISHED`), and whether the AI ran on GPU or CPU.
- `hw-sample.mjs`: samples GPU use (`nvidia-smi`) and the loaded models in GPU memory, once a minute, during a real-AI night.
- `night.mjs`: runs one night end to end:
  - starts a throwaway database `lv-night-<night>-pg` (removed at the end unless `--keep`), the built app, and a stand-in AI by default (no GPU);
  - drips the waves through `drop.mjs`, in its own process, so dropping carries on while the app is down;
  - hard-stops the app `--stops` times while cases are mid-pipeline, then starts it again;
  - waits until nothing moves, reconciles and writes the morning report.

  `--coordination on|off` picks the installed setting or owner-run's.
- Unit tests for each of the above (`*.test.mjs`), made-up rows and files only. `README.md`.
- Map `14-build-ci-tools.md`: one new row in the test tools table.

## What was run

- `node --test test-tools/night-kit/*.test.mjs`: **24 passed, 0 failed**. The first run of the report test failed: it looked up LV-PRC-012 in the product's code list, and that code comes with 0297, which is not in this branch's base (`next` 89c941ce). The test now gives the report a made-up list for that line. The test that reads the real list is unchanged.
- Trial build of `mig1` with 3 cases in a throwaway container (into a scratch folder, removed): 24 PDFs, about 1 minute. Counts only were printed.
- `python docs/architecture/maps/check-refs.py .`: 0 broken. `bash scripts/ci/check-product-names.sh`: clean.
- **Proof nights** (`night.mjs`, below-normal priority, stand-in AI, no GPU; 3 made-up `mig1` cases built with B's generator at `d0147631`, 24 PDFs; app jar from 0297's verified build; throwaway databases `lv-night-proof1-pg` and `lv-night-proof2-pg`, both removed by the runner):

  | Night | Coordination | Hard stops (stage jobs running at the stop) | Result |
  |---|---|---|---|
  | proof1 | on | 1 (2) | 24 in: 24 in Review, **unaccounted 0, doubles 0**; 6 min first drop to last job |
  | proof2 | off | 2 (8, then 10) | 24 in: 24 in Review, **unaccounted 0, doubles 0**; 6 min |

  All 24 went to Review because the stand-in AI finds nothing (the case checks hold them), as expected. Neither stop caught a drop mid-pickup (0 in `_processing` both times: the claim lasts well under a second for these small cases), so **F1 was not met by timing**; it stands from the code. Two stops did not use up a case's tries (F2 needs a third stop during the same job).
- **`mig1` built** (B's generator `d0147631`, seed 77029901, container 1 CPU, 05:23 to 07:35 including the check step; counts only): **250 cases, 2,286 PDFs**, eras 84 / 83 / 83 cases. Rendering: scanned 1,062, typed 468, image and scanned 404, image 341, typed with pictures inside 11. 67 damaged values (`not_human_readable`). 4,651 values to cover, 9,501 must-nots. In `C:\dev\lexavault	est-pdfs\migration-mig1`; its check log holds values and stays there.
- After the runs: the night log's times are marked UTC (`...Z`); `node --test test-tools/night-kit/*.test.mjs` again 24 passed.
- 10 Dec, after F6's fix: `node --test test-tools/night-kit/*.test.mjs`: **28 passed, 0 failed** (2 new for the hard stop).

## The mig1 night on Lambda (9 Dec, run by B)

B ran the kit on Lambda with C's command: the round 12 jar, python reading (docTR on CUDA), the real AI on the GPU, coordination on, 2 hard stops, 5 waves. Files: `C:\dev\lexavault\lambda-results\mig1-night-lambda1-20261209\` (morning report, night log, `reconciled.json`, `hw.jsonl`, and, copied later at C's request, `red005-lines.txt`, the night's app.log lines around each LV-RED-005, no values).

| | Documents |
|---|---|
| Dropped (250 cases) | 2,286 |
| Delivered | 0 |
| In Review | 1,874 |
| Stopped (LV-RED-005, 45 cases) | 412 |
| Refused at intake | 0 |
| **Unaccounted** | **0** |
| **Taken in twice** | **0** |

- **Reconciled:** every document is in exactly one bucket and nothing was taken in twice.
- **Time:** 266 minutes from the first drop to the last job; 12 minutes per 100 documents, 10 per 100 pages (2,597 pages). The AI was in GPU memory in 267 of 267 samples.

### Finding F6 (kit): the hard stops did not happen

- **What happened.** `night.mjs` stopped the app with `taskkill`, which Linux does not have. The first app kept running. Each "restart" then failed with "port in use" (`app-log-restart-failures.txt`, twice). The kit still printed "started again", because the old app answered the health check. The same flaw kept the kit from ending after the report: B stopped the app at 21:31.
- **What this night proves.** Reconciliation at 2,286 documents, not restarts. The laptop proof nights did real hard stops.
- **Fixed in the kit:**
  - A hard stop uses taskkill on Windows and SIGKILL elsewhere (`killNow`).
  - It waits until the process has ended (`stopAndWait`, 30 s, then it says so and stops).
  - A start counts as healthy only while its own process still runs.
  - Two new tests: the command per platform, and a real process stopped and waited for.
- **Not yet known: how often F2 happens** (a stop during a running stage costs a try). The next night with working stops will show it, so 0301 keeps its place after that night.

### Finding F7: 45 cases stopped by the final check (LV-RED-005), fail closed

- **Which documents.** In each stopped case exactly one document failed the burn check: 45 failures in `red005-lines.txt`. The other documents of the case are counted with it.
- **What the check found.** In every failure, all values that were found were covered (`expectedRedactions = coveredRedactions`). The final check then found one of those values again in the text of the output page (`in=PAGE_TEXT`), so the document was stopped and nothing was delivered.

| Value | Found as | Documents |
|---|---|---|
| SSN | a run of words | 22 |
| National ID | inside one word | 12 |
| Card number | a run of words | 9 |
| Birth date | a run of words | 2 |

- **National ID inside one word.** This is what A found on ts1w the same night (MERGE-SLOT 01:58). An ID card prints its number again inside its machine-readable lines, which read as one long word. The cover takes the printed number, and the zone keeps it.
- **The word runs (SSN, card, birth date).** The same value is printed a second time on the page, and no finding was made for that second place. The burn check is what stops the document then: it catches the value nobody covered. This matches the "word-run stops existing before round 13" that the design chat named at 02:08.
- **Which mig1 cases stop more often:**
  - scanned cases: 28 of 132, against 3 of 34 digital (14 of 84 mixed);
  - older eras: 17 of 84 (1975-1989), 19 of 83 (1990-2005) and 9 of 83 (2006-2026);
  - no single document type explains it. Credit applications are in 44 % of the stopped cases against 24 % of the others, and national IDs in 31 % against 12 %.
- **Why the documents cannot be named.** The night's database was removed by the kit (run without `--keep`), and the round 12 app logs no line that ties a package to its drop (B 02:03). So these 45 failures cannot be tied to their files. **Kit change for the next night:** run with `--keep`, and add the stopped documents' file names to the morning report from the database before it is removed.
- **Nothing was delivered wrongly.** Stopping is the right outcome. A migration with 1 case in 5 stopped is not, so this goes with the design chat's named item for the word-run stops (02:08). It is not a kit change.

### Finding F8: nothing was delivered; 1,874 documents wait in Review

- **What happened.** Every case that was not stopped is in Review: 205 cases. The kit counts Review but does not say why.
- **What C cannot tell.** Whether these are expected migration holds (for example the case-field check) or reasons that would also stop a real migration night.
- **Proposed for the kit:** the morning report lists Review reasons by code, read from the database before it is removed.
- **QUESTION (design chat):** build F7's file names and F8's Review reasons into the kit now, before the next night?

## Findings (no product change in this task)

See the design, section 6. F1 to F3 are from the code (file and line in the design). Design chat 9 Dec 05:35 (design approved as written):

- F1: coordination off is a test setting only; production runs with it on. Noted, no task.
- F2: **queued as 0301** (small), after the 2,000-document night shows how often it happens.
- F3: stays a documented rule (the trigger file is written last).
- F4: later (the 0294 record or the morning report), after January if needed.
- F5: the kit shows a refused drop's code from the audit text (`reconcile.mjs` `auditCodes`, in the morning report's reasons). Done in the kit.

- **F1.** With watched-folder coordination off, a drop half-picked-up when the app stops stays in `_processing` for good (`recoverStaleClaims` returns at once with fencing token 0).
- **F2.** Each stop during a running stage costs the job one attempt. The third in the same case stops it as LV-PRC-008.
- **F3.** Nothing checks that a PDF has finished copying. The trigger file must be written last.
- **F4.** The product records neither the time per document nor whether the AI ran on GPU or CPU.
- **F5.** A refused drop's LV code is only in the audit detail text.

## Not done

- A 2,000-document night with working hard stops (the 9 Dec Lambda night ran without them, F6).
- The trigger as XML or customer JSON (task 0293, not merged; it needs an entity folder and a saved mapping). `drop.mjs` can already drop those files (`--trigger xml|customer-json`). `night.mjs` uses the installed folder and the LexaVault manifest for now.

No other product's name or behaviour in code.

## Morning report names what F7 and F8 couldn't (design chat 2026-12-10 03:08: accepted)

Test tools only, branch `feature/0299-morning-details` (from 0301's `50bfee6a`).

- **Stopped documents** (F7): `reconcile.mjs` also reads every job that has a code (`pipeline_jobs.last_lv_code`) with
  its document's `file_name`, stage and status. The report lists them per stopped case, or "(the whole case)" when
  no job carries a code.
- **Waiting in Review, by reason** (F8): the product's own reason codes from each case's last
  `CASE_FINISHED … outcome=REVIEW` line in `app.log` (a later outcome takes the case out), counted per case, by
  reason (`LOW_CONFIDENCE`, `FINAL_CHECK`, …) and by reason with its kind. Review cases with no such line are
  counted and shown in bold. The kit doesn't copy the product's reason logic.
- `reconciled.json` now keeps each case's package id and these details, so the report can be rebuilt later from the
  files alone.

| Command | Result |
|---|---|
| `node --test test-tools/night-kit/*.test.mjs` | 30/30 (one new test: stopped files, review reasons, a later outcome, no line in the log) |
| `git add -N . && python docs/architecture/maps/check-refs.py .` | 0 broken |
| `bash scripts/ci/check-product-names.sh` | clean |

Not run against a real night yet: the next Lambda or laptop night uses it. No other product's name or behaviour in code.
